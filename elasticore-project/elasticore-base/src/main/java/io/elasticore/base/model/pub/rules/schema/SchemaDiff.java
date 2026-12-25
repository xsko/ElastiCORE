package io.elasticore.base.model.pub.rules.schema;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What changed between the schema the migrations have built (the state) and
 * the one the model needs now, as statements per database.
 *
 * What only adds or widens - a table, a column that may be empty, a longer
 * text, a foreign key, an index - runs as written. What can lose data or
 * fail on rows already there - dropping a table or a column, narrowing or
 * changing a type, making a column NOT NULL, a new NOT NULL column - is
 * written as a comment to review: the migration is the developer's file from
 * then on, and a statement that destroys data is theirs to uncomment.
 */
public final class SchemaDiff {

    /** One change: a short description, and whether it runs as written or waits for review. */
    public static final class Change {
        public final String description;
        /** Runs as written - except on the databases it waits on ({@link #safeOn(Database)} says per database). */
        public final boolean safe;
        /** The statements per database, in order. */
        private final java.util.Map<Database, List<String>> sql = new java.util.EnumMap<Database, List<String>>(Database.class);

        /** The databases this change waits on for review although it runs as written elsewhere. */
        private final java.util.Set<Database> reviewOn = java.util.EnumSet.noneOf(Database.class);

        /** What to look at first, below the description: comments of the migration. */
        private final List<String> notes = new ArrayList<String>();

        /** The databases this change is for, when not every one: it is not in the others' migrations. */
        private final java.util.Set<Database> only = java.util.EnumSet.noneOf(Database.class);

        Change(String description, boolean safe) {
            this.description = description;
            this.safe = safe;
        }

        void reviewOn(Database db) {
            reviewOn.add(db);
        }

        /** Whether the change runs as written on this database. */
        public boolean safeOn(Database db) {
            return safe && !reviewOn.contains(db);
        }

        void only(Database db) {
            only.add(db);
        }

        /** Whether the change is for this database: every one's, unless it is for some only. */
        public boolean on(Database db) {
            return only.isEmpty() || only.contains(db);
        }

        Change sql(Database db, String statement) {
            List<String> l = sql.get(db);
            if (l == null) sql.put(db, l = new ArrayList<String>());
            l.add(statement);
            return this;
        }

        public List<String> sql(Database db) {
            List<String> l = sql.get(db);
            return l == null ? new ArrayList<String>() : l;
        }
    }

    private SchemaDiff() {
    }

    /** The changes a database's migration holds: every one but those for other databases only. */
    public static List<Change> on(List<Change> changes, Database db) {
        List<Change> out = new ArrayList<Change>();
        for (Change c : changes) if (c.on(db)) out.add(c);
        return out;
    }

    public static List<Change> between(Schema state, Schema after) {
        List<Change> out = new ArrayList<Change>();
        // The columns first: what follows compares by name, and a name may have gone from one to another.
        Schema before = renamed(state, after, out);
        int now = after.oracleVersion();

        for (Schema.Sequence s : after.sequences()) {
            Schema.Sequence was = null;
            for (Schema.Sequence b : before.sequences()) if (b.name.equals(s.name)) was = b;
            if (was == null) {
                Change c = new Change("sequence " + s.name, true);
                for (Database db : Database.values()) {
                    if (!s.on(db)) continue;
                    c.sql(db, db.createSequence(s));
                    c.only(db);
                }
                out.add(c);
            } else if (was.start != s.start || was.increment != s.increment) {
                out.add(new Change(String.format("sequence %s now starts at %d and counts by %d (was %d, %d) - ALTER SEQUENCE"
                        + " by hand", s.name, s.start, s.increment, was.start, was.increment), false));
            }
        }

        // A schema a new table is the first of.
        Set<String> had = SchemaWriter.schemas(before);
        for (String schema : SchemaWriter.schemas(after)) {
            if (had.contains(schema)) continue;
            Change c = new Change("schema " + schema, true);
            for (Database db : Database.values()) c.sql(db, db.createSchema(schema));
            out.add(c);
        }

        // An index name the model now gives another table - a table renamed (table.prefix, @table, the
        // entity's name) whose old table is kept for its rows, or an index moved: PostgreSQL, Oracle and H2
        // hold an index name once in a schema, so the old table's index goes first, before the new one is
        // made under its name (issue 329). It drops an index, not rows.
        Set<String> moved = new java.util.HashSet<String>();
        for (Table t : after.tables()) {
            for (Table.Index i : t.indexes()) {
                for (Table old : before.tables()) {
                    if (old.name.equals(t.name) || stillHolds(after.table(old.name), i.name)) continue;
                    for (Table.Index o : old.indexes()) {
                        if (!o.name.equalsIgnoreCase(i.name) || !moved.add(key(o.name))) continue;
                        Change c = byName(
                                String.format("drop index %s of %s - %s takes its name", o.name, old.name, t.name),
                                takenOverOn(before, o.name),
                                before);
                        for (Database db : Database.values()) c.sql(db, db.dropIndex(old.name, o.name));
                        out.add(c);
                    }
                }
            }
        }

        // New tables, then the keys and indexes that may point at them.
        List<Table> added = new ArrayList<Table>();
        for (Table t : after.tables()) {
            if (before.table(t.name) != null) continue;
            added.add(t);
            Change c = new Change("table " + t.name, true);
            for (Database db : Database.values()) {
                c.sql(db, SchemaWriter.createTable(t, db, now).trim().replaceAll(";$", ""));
                for (String comment : SchemaWriter.comments(t, db)) c.sql(db, comment);
            }
            out.add(c);
        }
        Set<Database> none = java.util.EnumSet.noneOf(Database.class);
        for (Table t : added) {
            for (Table.ForeignKey fk : t.foreignKeys()) out.add(addForeignKey(t, fk, none, before));
            for (Table.Index i : t.indexes()) out.add(createIndex(t, i, none, before));
        }

        // A name the state took over from a history of the project's own may not be the database's:
        // what drops it, or makes it again after a drop, waits for review - where it was taken over.
        boolean sqlServer =
                before.databases().contains(Database.SQLSERVER.id) && takenOverFrom(before, Database.SQLSERVER);
        for (Table t : after.tables()) {
            Table old = before.table(t.name);
            if (old == null) continue;
            // What goes, first: SQL Server alters no column an index or a key is still on.
            for (Table.ForeignKey fk : old.foreignKeys()) {
                if (!t.foreignKeys().contains(fk) && canBeThere(fk, before)) {
                    Change c = byName("drop foreign key " + fk.name, takenOverOn(before, fk.name), before);
                    for (Database db : Database.values()) c.sql(db, db.dropConstraint(t.name, fk.name));
                    out.add(c);
                }
            }
            for (Table.Index i : old.indexes()) {
                // Dropped above already, when another table takes its name.
                if (!t.indexes().contains(i) && !moved.contains(key(i.name))) {
                    Change c = byName("drop index " + i.name, takenOverOn(before, i.name), before);
                    for (Database db : Database.values()) c.sql(db, db.dropIndex(t.name, i.name));
                    out.add(c);
                }
            }
            columns(
                    before,
                    old,
                    t,
                    out,
                    sqlServer ? before.takenOver() : java.util.Collections.<String>emptySet(),
                    before.oracleVersion(),
                    now);
            if (!old.primaryKey().equals(t.primaryKey())) {
                out.add(new Change(String.format("the key of %s is now (%s), was (%s) - change it by hand",
                        t.name, String.join(", ", t.primaryKey()), String.join(", ", old.primaryKey())), false));
            }
            for (Table.ForeignKey fk : t.foreignKeys()) {
                if (old.foreignKeys().contains(fk)) continue;
                Change c = addForeignKey(t, fk, takenOverOn(before, fk.name), before);
                // The rows are there and the table they are to point at is not filled: an entity called otherwise.
                boolean empty = before.table(fk.table) == null && after.table(fk.table) != null;
                for (String column : fk.columns) empty &= old.column(column) != null;
                out.add(empty ? waiting(c, fk.table + " is new and empty: move the rows there first") : c);
            }
            for (Table.Index i : t.indexes()) {
                if (old.indexes().contains(i)) continue;
                Change c = createIndex(t, i, takenOverOn(before, i.name), before);
                if (i.unique && !uniqueBy(old, i.columns)) {
                    String key = String.join(", ", i.columns);
                    c.notes.add("It fails where rows share a value. These are the ones to look at first:");
                    c.notes.add("SELECT " + key + " FROM " + t.name + " GROUP BY " + key + " HAVING COUNT("
                            + (i.columns.size() == 1 ? key : "*") + ") > 1;");
                }
                out.add(c);
            }
        }

        enumKeys(before, after, out);

        for (Table t : before.tables()) {
            if (after.table(t.name) != null) continue;
            Change c = new Change("table " + t.name + " is no longer in the model - drop it once its rows are not needed", false);
            for (Database db : Database.values()) c.sql(db, db.dropTable(t.name));
            out.add(c);
        }
        for (Schema.Sequence s : before.sequences()) {
            boolean kept = false;
            for (Schema.Sequence n : after.sequences()) kept |= n.name.equals(s.name);
            if (!kept) out.add(new Change("sequence " + s.name + " is no longer used - drop it by hand", false));
        }
        return out;
    }

    /** The rows keyed by an enumeration that are there from before 3.1: the schema shows nothing of it (EnumKeyCodes). */
    private static void enumKeys(final Schema before, Schema after, List<Change> out) {
        // A number column (with mapping: xml the DDL had one) is replaced; a text with the number in it takes the code.
        final boolean[] number = new boolean[1];
        EnumKeyCodes keys = EnumKeyCodes.in(after, (t, c) -> {
            Column had =
                    before.table(t.name) == null ? null : before.table(t.name).column(c.name);
            if (had == null) return false;
            number[0] |= hadNumber(had, c);
            return hadNumber(had, c) || (!before.enumKeys() && had.type == c.type);
        });
        if (keys.isEmpty() || (!number[0] && keys.numbersInPlace(Database.H2).isEmpty())) return;
        Change ch = new Change(
                keys + " - a key that is an enumeration held " + EnumKeyCodes.SAID
                        + ": the rows made before have to take it" + (keys.onceOnly() ? ", once only" : ""),
                false);
        for (Database db : Database.values()) {
            List<String> statements =
                    number[0] ? keys.numbersReplaced(db, after.oracleVersion()) : keys.numbersInPlace(db);
            for (String s : statements) ch.sql(db, s);
        }
        out.add(ch);
    }

    /** Whether the column of such a key was the constant's number, and is the code's type now. */
    private static boolean hadNumber(Column had, Column c) {
        return c.enumKey != null && had.type == ColumnType.TINYINT && c.type != ColumnType.TINYINT;
    }

    private static boolean uniqueBy(Table t, List<String> columns) {
        for (Table.Index i : t.indexes()) if (i.unique && i.columns.equals(columns)) return true;
        return t.primaryKey().equals(columns);
    }

    /** Whether a table of the model still has an index of this name: then the name is not another table's to take. */
    private static boolean stillHolds(Table t, String index) {
        if (t == null) return false;
        for (Table.Index i : t.indexes()) if (i.name.equalsIgnoreCase(index)) return true;
        return false;
    }

    /** An index name as the database compares it: unquoted names ignore case. */
    private static String key(String name) {
        return name.toLowerCase(java.util.Locale.ROOT);
    }

    /** Said of a statement that names a key or an index by a name the state took over. */
    private static final String TAKEN_OVER =
            " - its name was taken over with -PddlBaseline and the database may call it"
                    + " otherwise (Hibernate names a key by a hash, and holds a unique index as a constraint): use the name it has there";

    /**
     * The changes of a table's columns. {@code takenOver}: the names SQL Server's
     * drop-and-make-again around an altered column must not trust - empty where
     * the history is not for SQL Server. {@code was}, {@code now}: the Oracle
     * versions the state's tables and the model's are for.
     */
    private static void columns(
            Schema state, Table old, Table t, List<Change> out, Set<String> takenOver, int was, int now) {
        for (Column c : t.columns()) {
            Column o = old.column(c.name);
            if (o == null) {
                if (c.nullable || c.identity) {
                    Change ch = new Change("column " + t.name + "." + c.name, true);
                    for (Database db : Database.values()) ch.sql(db, db.addColumn(t.name, c, now));
                    comment(ch, t, null, c);
                    out.add(ch);
                } else {
                    // NOT NULL on a table with rows needs a value first: added empty, closed by hand.
                    Change ch = new Change("column " + t.name + "." + c.name, true);
                    for (Database db : Database.values()) ch.sql(db, db.addColumn(t.name, c.nullable(true), now));
                    comment(ch, t, null, c);
                    out.add(ch);
                    Change close = new Change(String.format("%s.%s is required: give the rows a value, then make it NOT NULL",
                            t.name, c.name), false);
                    for (Database db : Database.values()) close.sql(db, db.alterNullable(t.name, c));
                    out.add(close);
                }
                continue;
            }
            boolean keyColumn = t.primaryKey().contains(c.name);
            String around = takenOverAround(old, t, c, takenOver);
            // Its type goes with its values (enumKeys): changed alone it would keep the numbers.
            if (hadNumber(o, c)) continue;
            if (storageDiffers(o, c)) {
                boolean widens = widens(o, c);
                Change ch = new Change(
                        String.format(
                                "%s.%s: %s -> %s%s%s",
                                t.name,
                                c.name,
                                describe(o),
                                describe(c),
                                keyColumn
                                        ? " - a column of the key; change it by hand"
                                        : widens ? "" : " - narrows or changes the type; check the rows first",
                                around),
                        widens && !keyColumn);
                // Only SQL Server drops and makes again what is around the column.
                if (!around.isEmpty()) ch.reviewOn(Database.SQLSERVER);
                // The type alone: a NOT NULL the change also brings is its own step (below), and a review one.
                Column typed = c.nullable(o.nullable);
                for (Database db : Database.values()) alterAround(ch, db, old, t, c, db.alterType(t.name, typed, now));
                out.add(ch);
            } else if (!Database.ORACLE.type(o, was).equals(Database.ORACLE.type(c, now))) {
                out.add(oracleRetyped(old, t, o, was, now));
            }
            if (o.nullable != c.nullable && !keyColumn) {
                Change ch = new Change(
                        String.format(
                                "%s.%s %s%s",
                                t.name,
                                c.name,
                                c.nullable ? "may now be empty" : "is now required: give empty rows a value first",
                                around),
                        c.nullable);
                if (!around.isEmpty()) ch.reviewOn(Database.SQLSERVER);
                for (Database db : Database.values()) alterAround(ch, db, old, t, c, db.alterNullable(t.name, c));
                out.add(ch);
            }
            if (o.identity != c.identity) {
                out.add(new Change(String.format("%s.%s %s generated by the database - change it by hand", t.name, c.name,
                        c.identity ? "is now" : "is no longer"), false));
            }
            // A native key is an identity column where the database prefers one: there only, it changes.
            if (o.nativeKey != c.nativeKey && !c.identity && !o.identity) {
                Change ch = new Change(
                        String.format(
                                "%s.%s %s generated by the database (Hibernate's native key)" + " - change it by hand",
                                t.name, c.name, c.nativeKey ? "is now" : "is no longer"),
                        false);
                for (Database db : Database.values()) if (db.nativeIdentity()) ch.only(db);
                out.add(ch);
            }
            // What the column holds is not how it is stored: a change of it runs as written, and loses nothing.
            if (t.comments() && !java.util.Objects.equals(o.comment, c.comment)) {
                Change ch = new Change("comment of " + t.name + "." + c.name, true);
                comment(ch, t, o, c);
                out.add(ch);
            }
        }
        for (Column o : old.columns()) {
            if (t.column(o.name) != null) continue;
            if (t.neverFilled(o, state)) {
                Change ch = new Change(
                        String.format("%s.%s was in the DDL alone: no row could be stored past it", t.name, o.name),
                        true);
                for (Database db : Database.values()) ch.sql(db, db.dropColumn(t.name, o.name));
                out.add(ch);
                continue;
            }
            // Where an enumeration had its values here until 3.1, they may be the new column's.
            String taker = old.left().get(o.name);
            Change ch = new Change(
                    String.format(
                                    "%s.%s is no longer in the model - drop it once its values are not needed",
                                    t.name, o.name)
                            + (taker == null
                                    ? ""
                                    : String.format(
                                            ": those of %s were kept in it before 3.1, copy them first if they are",
                                            taker)),
                    false);
            for (Database db : Database.values()) ch.sql(db, db.dropColumn(t.name, o.name));
            out.add(ch);
        }
    }

    /**
     * The state with its columns called as the model calls them (ColumnRename), and the renames that make it so: the
     * values, NOT NULL and the indexes stay with a column. Said of the table as it is, so an index on it is compared by
     * the column it is on.
     */
    private static Schema renamed(Schema state, Schema after, List<Change> out) {
        // Once: a state that has the names of the DSL changes as the DSL does.
        if (state.enumColumns() || !after.enumColumns()) return state;
        Map<String, Table> tables = new java.util.HashMap<String, Table>();
        for (Table t : after.tables()) {
            Table old = state.table(t.name);
            if (old == null) continue;
            ColumnRename.Plan plan = ColumnRename.plan(old, t);
            Map<String, String> due = plan.renames;
            if (due.isEmpty() && plan.copies.isEmpty() && plan.left.isEmpty()) continue;
            Map<String, String> calls = new java.util.HashMap<String, String>();
            for (Column c : old.columns()) calls.put(c.name, c.name);
            List<String> names = new ArrayList<String>();
            for (Column c : t.columns()) names.add(c.name);
            for (String[] step : ColumnRename.steps(due, calls.keySet(), names)) {
                boolean last = due.containsKey(step[1]);
                Change ch = new Change(
                        String.format(
                                last ? "%s.%s is now called %s" : "%s.%s gives its name to another column: %s",
                                t.name,
                                step[0],
                                step[1]),
                        true);
                for (Database db : Database.values()) ch.sql(db, db.renameColumn(t.name, step[0], step[1]));
                out.add(ch);
                for (Map.Entry<String, String> en : calls.entrySet()) {
                    if (en.getValue().equals(step[0])) en.setValue(step[1]);
                }
            }
            Table made = called(old, calls);
            copies(plan, made, t, after.oracleVersion(), out);
            for (Map.Entry<String, String> left : plan.left.entrySet())
                made.left(calls.get(left.getKey()), left.getValue());
            tables.put(t.name, made);
        }
        return tables.isEmpty() ? state : state.with(tables);
    }

    /**
     * The columns that take values of another in the rows of some entities: made first where the table has none, then one
     * statement for the rows of an entity, which reads every column before it writes one. The one they were in stays with
     * the others that use it.
     */
    private static void copies(ColumnRename.Plan plan, Table made, Table t, int oracleVersion, List<Change> out) {
        Map<Map<String, String>, List<String>> same = new java.util.LinkedHashMap<Map<String, String>, List<String>>();
        for (Map.Entry<String, Map<String, String>> of : plan.copies.entrySet()) {
            for (String name : of.getValue().keySet()) {
                if (made.column(name) != null) continue;
                Column empty = t.column(name).nullable(true);
                Change ch = new Change("column " + t.name + "." + name, true);
                for (Database db : Database.values()) ch.sql(db, db.addColumn(t.name, empty, oracleVersion));
                comment(ch, t, null, empty);
                out.add(ch);
                made.column(empty);
            }
            if (!same.containsKey(of.getValue())) same.put(of.getValue(), new ArrayList<String>());
            same.get(of.getValue()).add(of.getKey());
        }
        for (Map.Entry<Map<String, String>, List<String>> each : same.entrySet()) {
            List<String> sets = new ArrayList<String>();
            for (Map.Entry<String, String> set : each.getKey().entrySet())
                sets.add(set.getKey() + " = " + set.getValue());
            List<String> values = new ArrayList<String>();
            for (String entity : each.getValue())
                if (t.rows().containsKey(entity)) values.add(t.rows().get(entity));
            boolean told = values.size() == each.getValue().size();
            Change ch = new Change(
                    String.format(
                            "%s: the rows of %s take %s along, which others of the table keep%s",
                            t.name,
                            String.join(", ", each.getValue()),
                            String.join(
                                    ", ",
                                    new LinkedHashSet<String>(each.getKey().values())),
                            told ? "" : " - say which rows they are"),
                    told);
            String sql = "UPDATE " + t.name + " SET " + String.join(", ", sets)
                    + (told ? " WHERE " + t.discriminator() + " IN (" + String.join(", ", values) + ")" : "");
            for (Database db : Database.values()) {
                // SQL Server reads a script as a whole first, where a column it adds is not there yet.
                ch.sql(db, db == Database.SQLSERVER ? "EXEC('" + sql.replace("'", "''") + "')" : sql);
            }
            out.add(ch);
        }
    }

    /** The table with each column called as said. */
    private static Table called(Table old, Map<String, String> calls) {
        Table out = new Table(old.name, old.source).comments(old.comments());
        for (Column c : old.columns()) {
            // named() is for a key another table holds; here it is the same column.
            out.column(c.named(calls.get(c.name))
                    .identity(c.identity)
                    .nativeKey(c.nativeKey)
                    .comment(c.comment));
        }
        out.primaryKey(called(old.primaryKey(), calls));
        for (Table.ForeignKey fk : old.foreignKeys())
            out.foreignKey(new Table.ForeignKey(fk.name, called(fk.columns, calls), fk.table, fk.referenced));
        for (Table.Index i : old.indexes()) out.index(new Table.Index(i.name, called(i.columns, calls), i.unique));
        return out;
    }

    private static List<String> called(List<String> columns, Map<String, String> calls) {
        List<String> out = new ArrayList<String>();
        for (String c : columns) out.add(calls.containsKey(c) ? calls.get(c) : c);
        return out;
    }

    /**
     * A column whose type on Oracle is another for the version the DDL is now for - a boolean, BOOLEAN
     * from 23 and NUMBER(1) below. Oracle changes the type of an empty column only (ORA-01439), so the
     * values are copied into a new column, which takes the old one's place: its nullability, the indexes
     * it was in and its comment are made again. A change of those in the same run is a change of its own.
     */
    private static Change oracleRetyped(Table old, Table t, Column o, int was, int now) {
        Database oracle = Database.ORACLE;
        Change ch = new Change(
                String.format(
                        "%s.%s: %s -> %s, the DDL being for %s now - on Oracle only; its values are"
                                + " copied into a new column, which takes the old one's place",
                        t.name, o.name, oracle.type(o, was), oracle.type(o, now), oracle.title(now)),
                true);
        ch.only(oracle);
        ch.reviewOn(oracle);
        String copy = o.name + "_new";
        while (old.column(copy) != null) copy += "_";
        ch.sql(oracle, oracle.addColumn(t.name, o.named(copy).nullable(true), now));
        ch.sql(oracle, "UPDATE " + t.name + " SET " + copy + " = " + o.name);
        ch.sql(oracle, oracle.dropColumn(t.name, o.name));
        ch.sql(oracle, "ALTER TABLE " + t.name + " RENAME COLUMN " + copy + " TO " + o.name);
        if (!o.nullable) ch.sql(oracle, oracle.alterNullable(t.name, o));
        for (Table.Index i : old.indexes()) {
            if (i.columns.contains(o.name) && t.indexes().contains(i)) ch.sql(oracle, oracle.createIndex(t, i));
        }
        if (old.comments() && o.comment != null) ch.sql(oracle, oracle.comment(t.name, o.name, o.comment));
        return ch;
    }

    /** The statement that makes the column say what it now holds - none where nothing changes or comments are off. */
    private static void comment(Change ch, Table t, Column old, Column c) {
        String was = old == null ? null : old.comment;
        if (!t.comments() || java.util.Objects.equals(was, c.comment)) return;
        for (Database db : Database.values()) {
            ch.sql(db, c.comment == null ? db.dropComment(t.name, c.name) : db.comment(t.name, c.name, c.comment));
        }
    }

    /** Whether a database holds the two differently: the type each one says, compared on every database. */
    static boolean storageDiffers(Column o, Column c) {
        for (Database db : Database.values()) if (!db.type(o).equals(db.type(c))) return true;
        return false;
    }

    /**
     * Whether the change only widens: on every database the same type, only
     * longer, or more digits on both sides of the point - with the defaults a
     * column that said none has (255, DECIMAL(38,2)). A text that grows past
     * what Oracle keeps inline becomes a CLOB there, which no ALTER makes of a
     * VARCHAR2: a type change, for review.
     */
    static boolean widens(Column o, Column c) {
        for (Database db : Database.values()) {
            String a = db.type(o), b = db.type(c);
            if (!base(a).equals(base(b))) return false;
            int[] x = sizes(a), y = sizes(b);
            if (x.length != y.length) return false;
            if (x.length >= 1 && y[0] < x[0]) return false;
            if (x.length == 2 && (y[1] < x[1] || (y[0] - y[1]) < (x[0] - x[1]))) return false;
        }
        return true;
    }

    /** VARCHAR2(30 CHAR) -> VARCHAR2 CHAR; NUMBER(12,2) -> NUMBER. */
    private static String base(String type) {
        return type.replaceAll("\\(\\s*\\d+(\\s*,\\s*\\d+)?", "(").replaceAll("\\s+", " ").trim();
    }

    /** The numbers in a type's parentheses: (30) -> [30], (12,2) -> [12, 2], MAX or none -> []. */
    private static int[] sizes(String type) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\(\\s*(\\d+)(?:\\s*,\\s*(\\d+))?").matcher(type);
        if (!m.find()) return new int[0];
        return m.group(2) == null ? new int[]{Integer.parseInt(m.group(1))}
                : new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
    }

    /**
     * An ALTER COLUMN, with what SQL Server needs around it: it changes no
     * column an index is on, so the indexes the column is in - the ones that
     * stay - are dropped first and made again after.
     */
    private static void alterAround(Change ch, Database db, Table old, Table t, Column c, String alter) {
        List<Table.Index> around = new ArrayList<Table.Index>();
        List<Table.ForeignKey> keys = new ArrayList<Table.ForeignKey>();
        if (db == Database.SQLSERVER) {
            for (Table.Index i : old.indexes()) {
                if (i.columns.contains(c.name) && t.indexes().contains(i)) around.add(i);
            }
            for (Table.ForeignKey fk : old.foreignKeys()) {
                if (fk.columns.contains(c.name) && t.foreignKeys().contains(fk)) keys.add(fk);
            }
        }
        for (Table.ForeignKey fk : keys) ch.sql(db, db.dropConstraint(t.name, fk.name));
        for (Table.Index i : around) ch.sql(db, db.dropIndex(t.name, i.name));
        ch.sql(db, alter);
        for (Table.Index i : around) ch.sql(db, db.createIndex(t, i));
        for (Table.ForeignKey fk : keys) ch.sql(db, db.addForeignKey(t.name, fk));
    }

    /**
     * What SQL Server's drop-and-make-again around an altered column would name
     * by a name taken over, said as the reason the change waits - "" if nothing.
     */
    private static String takenOverAround(Table old, Table t, Column c, Set<String> takenOver) {
        List<String> names = new ArrayList<String>();
        for (Table.Index i : old.indexes()) {
            if (i.columns.contains(c.name) && t.indexes().contains(i) && takenOver.contains(i.name)) names.add(i.name);
        }
        for (Table.ForeignKey fk : old.foreignKeys()) {
            if (fk.columns.contains(c.name) && t.foreignKeys().contains(fk) && takenOver.contains(fk.name))
                names.add(fk.name);
        }
        return names.isEmpty()
                ? ""
                : " - on SQL Server it drops and makes again " + String.join(", ", names)
                        + ", whose names were taken over with -PddlBaseline: use the names they have there";
    }

    /**
     * Whether a database can have the key: it points at the whole key of a table, or at what a unique index holds. The
     * states of 3.0 have one on a part of a key, which every database refuses - to drop it would fail as well.
     */
    private static boolean canBeThere(Table.ForeignKey fk, Schema before) {
        Table to = before.table(fk.table);
        if (to == null || to.primaryKey().isEmpty()) return true;
        Set<String> referenced = new java.util.HashSet<String>(fk.referenced);
        if (referenced.equals(new java.util.HashSet<String>(to.primaryKey()))) return true;
        for (Table.Index i : to.indexes()) {
            if (i.unique && referenced.equals(new java.util.HashSet<String>(i.columns))) return true;
        }
        return false;
    }

    /** Whether the state's names were taken over from this database's history - none said: every one's. */
    private static boolean takenOverFrom(Schema before, Database db) {
        return before.takenOverOn().isEmpty() || before.takenOverOn().contains(db.id);
    }

    /** The databases where a statement by this name names what the state took over. */
    static Set<Database> takenOverOn(Schema before, String name) {
        Set<Database> on = java.util.EnumSet.noneOf(Database.class);
        if (!before.takenOver().contains(name)) return on;
        for (Database db : Database.values()) if (takenOverFrom(before, db)) on.add(db);
        return on;
    }

    /**
     * A change by a name taken over on some databases: it waits there - everywhere when that is
     * every database of the state, only there when a database was added after the baseline.
     */
    private static Change byName(String description, Set<Database> on, Schema before) {
        if (on.isEmpty()) return new Change(description, true);
        boolean everywhere = true;
        for (String id : before.databases()) everywhere &= on.contains(Database.of(id));
        if (everywhere) return new Change(description + TAKEN_OVER, false);
        // Said in every database's file, so it names where it holds.
        List<String> ids = new ArrayList<String>();
        for (Database db : on) ids.add(db.id);
        Change c = new Change(description + " - on " + String.join(", ", ids) + "," + TAKEN_OVER.substring(2), true);
        for (Database db : on) c.reviewOn(db);
        return c;
    }

    /** {@code again}: where it is by a name taken over that this change drops first, so it waits with the drop. */
    private static Change addForeignKey(Table t, Table.ForeignKey fk, Set<Database> again, Schema before) {
        Change c = byName("foreign key " + fk.name, again, before);
        for (Database db : Database.values()) c.sql(db, db.addForeignKey(t.name, fk));
        return c;
    }

    /** The same change, for review. */
    private static Change waiting(Change c, String why) {
        Change out = new Change(c.description + " - " + why, false);
        for (Database db : Database.values()) for (String s : c.sql(db)) out.sql(db, s);
        return out;
    }

    private static Change createIndex(Table t, Table.Index i, Set<Database> again, Schema before) {
        Change c = byName((i.unique ? "unique index " : "index ") + i.name, again, before);
        for (Database db : Database.values()) c.sql(db, db.createIndex(t, i));
        return c;
    }

    private static String describe(Column c) {
        return c.type + (c.length > 0 ? "(" + c.length + ")" : "") + (c.precision > 0 ? "(" + c.precision + "," + c.scale + ")" : "");
    }

    /**
     * A migration's SQL for one database: what runs, then what waits for
     * review, as comments under a heading saying why.
     */
    public static String render(List<Change> changes, Database db, int oracleVersion, String title) {
        StringBuilder sb = new StringBuilder();
        sb.append("-- ")
                .append(title)
                .append(", for ")
                .append(db.title(oracleVersion))
                .append(".\n");
        sb.append("-- Written by ElastiCORE from the change of the model; yours from now on - it is never written again.\n");
        List<Change> review = new ArrayList<Change>();
        for (Change c : changes) if (!c.safeOn(db)) review.add(c);
        if (!review.isEmpty()) {
            sb.append("-- REVIEW: ").append(review.size()).append(review.size() == 1 ? " change waits" : " changes wait")
              .append(" for you at the end, commented out - each can lose data or fail on rows already there.\n");
        }
        sb.append("\n");
        for (Change c : changes) {
            if (!c.safeOn(db)) continue;
            sb.append("-- ").append(c.description).append("\n");
            for (String note : c.notes) sb.append("-- ").append(note).append("\n");
            for (String s : c.sql(db)) sb.append(s).append(";\n");
            sb.append("\n");
        }
        if (!review.isEmpty()) {
            sb.append("-- ---- to review ----------------------------------------------------------\n\n");
            for (Change c : review) {
                sb.append("-- ").append(c.description).append("\n");
                for (String s : c.sql(db)) {
                    for (String line : s.split("\n")) sb.append("-- ").append(line).append("\n");
                    sb.setLength(sb.length() - 1);
                    sb.append(";\n");
                }
                sb.append("\n");
            }
        }
        return sb.toString().trim() + "\n";
    }

    /** A few words of what changed, for the migration's file name: add_order_note, change_customer ... */
    public static String summary(List<Change> changes) {
        Set<String> words = new LinkedHashSet<String>();
        for (Change c : changes) {
            String d = c.description;
            if (d.startsWith("table ") && c.safe) words.add("create_" + d.substring(6).split(" ")[0]);
            else if (d.startsWith("column ")) words.add("add_" + d.substring(7).split(" ")[0].replace('.', '_'));
            else {
                int dot = d.indexOf('.');
                String table = dot > 0 ? d.substring(0, dot).replaceAll(".*\\s", "") : null;
                words.add(table != null && !table.isEmpty() ? "change_" + table : "change");
            }
        }
        String s = String.join("_and_", words).replaceAll("[^A-Za-z0-9_]", "_").toLowerCase(java.util.Locale.ROOT);
        return s.length() > 60 ? s.substring(0, 60).replaceAll("_+$", "") : s;
    }
}
