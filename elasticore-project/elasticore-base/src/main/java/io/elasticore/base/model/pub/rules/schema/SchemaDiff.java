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

        /** The same change, waiting for review on every database. */
        Change(Change of, String why) {
            this(of.description + why, false);
            sql.putAll(of.sql);
            notes.addAll(of.notes);
            only.addAll(of.only);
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
        // The names first: what follows compares by name, and a name may have gone from one to another.
        Map<String, List<Table>> divided = new java.util.LinkedHashMap<String, List<Table>>();
        Schema before = renamed(lists(state, after, divided, out), after, out);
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
            for (Table.ForeignKey fk : t.foreignKeys()) out.add(addForeignKey(t, fk, none, before, after));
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
                if (t.foreignKeys().contains(fk)) {
                    // It stays in the model, and the types its columns have now are not one to a database that had it.
                    Change c = dropForeignKey(old, fk, before, after);
                    if (c != null)
                        out.add(widens(fk, old, t, before, after) ? c : waiting(c, "with the change of its column"));
                } else if (canBeThere(fk, before)) {
                    out.add(dropForeignKey(old, fk, before, null));
                }
            }
            for (Table.Index i : old.indexes()) {
                // Dropped above already, when another table takes its name.
                if (!t.indexes().contains(i) && !moved.contains(key(i.name))) {
                    Change c = byName("drop index " + i.name, takenOverOn(before, i.name), before);
                    for (Database db : Database.values()) {
                        // H2 drops no index a foreign key that stays is kept by: the key is made again without it.
                        List<Table.ForeignKey> on = new ArrayList<Table.ForeignKey>();
                        for (Table.ForeignKey fk : old.foreignKeys()) {
                            if (db == Database.H2
                                    && t.foreignKeys().contains(fk)
                                    && i.columns.get(0).equals(fk.columns.get(0))) on.add(fk);
                        }
                        for (Table.ForeignKey fk : on) c.sql(db, db.dropConstraint(t.name, fk.name));
                        c.sql(db, db.dropIndex(t.name, i.name));
                        for (Table.ForeignKey fk : on) c.sql(db, db.addForeignKey(t.name, fk));
                    }
                    out.add(c);
                }
            }
            columns(
                    before,
                    after,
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
                if (old.foreignKeys().contains(fk)) {
                    // A database that refused it for the types of its columns takes it now.
                    Change taken = null;
                    for (Database db : Database.values()) {
                        if (db.takes(old, fk, before) || !db.takes(t, fk, after)) continue;
                        if (taken == null)
                            taken = new Change(
                                    "foreign key " + fk.name + " - rows that point at nothing make it fail: look first",
                                    false);
                        taken.sql(db, db.addForeignKey(t.name, fk));
                        taken.only(db);
                    }
                    if (taken != null) out.add(taken);
                    continue;
                }
                Change c = addForeignKey(t, fk, takenOverOn(before, fk.name), before, after);
                // The rows are there and the table they are to point at is not filled: an entity called otherwise.
                boolean empty = before.table(fk.table) == null && after.table(fk.table) != null;
                for (String column : fk.columns) empty &= old.column(column) != null;
                out.add(empty ? waiting(c, fk.table + " is new and empty: move the rows there first") : c);
            }
            for (Table.Index i : t.indexes()) {
                if (old.indexes().contains(i)) continue;
                Change c = createIndex(t, i, takenOverOn(before, i.name), before);
                if (i.toReview) c = new Change(c, " - rows that share a value make it fail: look first");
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

        for (Map.Entry<String, List<Table>> rows : divided.entrySet()) {
            for (Table t : rows.getValue()) out.add(copied(before.table(rows.getKey()), t, rows.getValue()));
        }
        for (Table t : before.tables()) {
            if (after.table(t.name) != null) continue;
            List<Table> into = divided.get(t.name);
            Change c = new Change(
                    "table " + t.name + " is no longer in the model - drop it once its rows are "
                            + (into == null ? "not needed" : "in " + named(into)),
                    false);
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
            Schema state, Schema after, Table old, Table t, List<Change> out, Set<String> takenOver, int was, int now) {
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
            boolean typeWaits = false;
            if (storageDiffers(o, c)) {
                boolean widens = widens(o, c);
                typeWaits = !widens || keyColumn || !around.isEmpty();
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
                for (Database db : Database.values())
                    alterAround(ch, db, state, after, old, t, c, db.alterType(t.name, typed, now));
                out.add(ch);
            } else if (!Database.ORACLE.type(o, was).equals(Database.ORACLE.type(c, now))) {
                out.add(oracleRetyped(old, t, o, was, now));
            }
            if (!o.nullable && c.nullable && !keyColumn && t.readRequired(c.name)) {
                // Until 3.1 the relation's NOT NULL was the column's where its line was the first of the two.
                Change ch = new Change(
                        String.format(
                                "%s.%s may now be empty: the field that writes it is not required, the relation read"
                                        + " through it is. Mark the field required (!) and the column stays NOT NULL",
                                t.name, c.name),
                        false);
                for (Database db : Database.values())
                    alterAround(ch, db, state, after, old, t, c, db.alterNullable(t.name, c));
                out.add(ch);
            } else if (o.nullable != c.nullable && !keyColumn) {
                Change ch = new Change(
                        String.format(
                                "%s.%s %s%s",
                                t.name,
                                c.name,
                                c.nullable ? "may now be empty" : "is now required: give empty rows a value first",
                                around),
                        c.nullable);
                // SQL Server says the type with it: run alone it would change a type that waits for a review.
                if (typeWaits || !around.isEmpty()) ch.reviewOn(Database.SQLSERVER);
                for (Database db : Database.values())
                    alterAround(ch, db, state, after, old, t, c, db.alterNullable(t.name, c));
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
     * The state with the tables of lists called as the model calls them, and the renames that make it so. A list has a
     * table of its own, which is named after the class that declares it or the entity, and by the prefix of a value object
     * where the entity has it twice: with a second entity on the class, or a second place for the value, the name is
     * another one and the rows are the list's as before. {@code divided}: the tables that kept the rows of several lists,
     * each with the tables of the model that are to have them.
     */
    private static Schema lists(Schema state, Schema after, Map<String, List<Table>> divided, List<Change> out) {
        Map<String, List<Table>> claims = new java.util.LinkedHashMap<String, List<Table>>();
        for (Table t : after.tables()) {
            if (t.list() == null || t.list().endsWith(AUDIT)) continue;
            Table same = state.table(t.name);
            if (same != null && (same.list() == null || same.list().equals(t.list()))) continue;
            for (Table old : state.tables()) {
                if (!sameList(old, t) || old.name.equals(t.name)) continue;
                Table now = after.table(old.name);
                // A name that is still in the model is the other list's only where the state says whose it was.
                if (now != null && (old.list() == null || old.list().equals(now.list()))) continue;
                if (!claims.containsKey(old.name)) claims.put(old.name, new ArrayList<Table>());
                claims.get(old.name).add(t);
            }
        }
        Map<String, Table> renamed = new java.util.LinkedHashMap<String, Table>();
        for (Map.Entry<String, List<Table>> claim : claims.entrySet()) {
            Table old = state.table(claim.getKey());
            if (claim.getValue().size() == 1
                    && owners(old).size() < 2
                    && samePlaces(old, claim.getValue().get(0))) {
                renamed.put(old.name, claim.getValue().get(0));
            } else if (after.table(old.name) == null) {
                divided.put(old.name, claim.getValue());
            }
        }
        // The history of a list goes with it (Envers).
        for (Map.Entry<String, Table> list : new java.util.LinkedHashMap<String, Table>(renamed).entrySet()) {
            Table old = audited(state, state.table(list.getKey()));
            Table now = audited(after, list.getValue());
            if (old != null && now != null && !old.name.equals(now.name) && samePlaces(old, now))
                renamed.put(old.name, now);
        }
        if (renamed.isEmpty()) return state;
        // The tables as they are called step by step: a name is taken once the table that has it has its own.
        Map<String, Table> tables = new java.util.LinkedHashMap<String, Table>();
        for (Table t : state.tables()) tables.put(t.name, t);
        while (!renamed.isEmpty()) {
            String from = null;
            for (Map.Entry<String, Table> each : renamed.entrySet())
                if (from == null && !tables.containsKey(each.getValue().name)) from = each.getKey();
            if (from != null) {
                Table now = renamed.remove(from);
                tables.put(now.name, called(tables.remove(from), now, state, out));
                continue;
            }
            // One that is another list's, which the model has no more, or one of two that change names: aside.
            String name = renamed.values().iterator().next().name;
            String free = ColumnRename.between(name, tables.keySet(), names(after));
            Change c = new Change("table " + name + " gives its name to another list: " + free, true);
            for (Database db : Database.values()) c.sql(db, db.renameTable(name, free));
            out.add(c);
            Table was = called(tables.remove(name), java.util.Collections.<String, String>emptyMap(), free);
            tables.put(free, keeping(was, java.util.Collections.<Table.ForeignKey>emptyList(), state, out));
            if (renamed.containsKey(name)) renamed.put(free, renamed.remove(name));
        }
        return state.withTables(tables.values());
    }

    private static Set<String> names(Schema schema) {
        Set<String> out = new LinkedHashSet<String>();
        for (Table t : schema.tables()) out.add(t.name);
        return out;
    }

    private static final String AUDIT = " (audit)";

    /** Whether a table of the state is that of a list of the model: by its path, or by what a state of before says of it. */
    private static boolean sameList(Table old, Table t) {
        String entity = t.source.substring(0, Math.max(0, t.source.lastIndexOf('.')));
        String field = t.source.substring(t.source.lastIndexOf('.') + 1);
        if (old.list() != null) return old.list().equals(t.list()) && old.source.equals(t.source);
        // The table of the class that declares the list, one for all that have it: named after the first of them alone.
        List<String> had = java.util.Arrays.asList(old.source.split("\\.", -1));
        if (had.size() < 3 || !had.get(had.size() - 1).equals(field)) return false;
        return old.source.equals(entity + "." + field) || !java.util.Collections.disjoint(owners(old), owners(t));
    }

    /** The tables of the entities whose lists it keeps: those the key it begins with points at. */
    private static Set<String> owners(Table t) {
        Set<String> out = new LinkedHashSet<String>();
        List<String> key = t.foreignKeys().isEmpty() ? null : t.foreignKeys().get(0).columns;
        for (Table.ForeignKey fk : t.foreignKeys()) if (fk.columns.equals(key)) out.add(fk.table);
        return out;
    }

    /**
     * Whether the columns of two tables of a list stand for the same: the key of the entity, then the values. The values
     * may have another type now, as those of an enumeration that is kept by its code do: the change of it is any column's.
     */
    private static boolean samePlaces(Table old, Table t) {
        List<Column> had = old.columns();
        List<Column> has = t.columns();
        int key = old.foreignKeys().isEmpty()
                ? 1
                : old.foreignKeys().get(0).columns.size();
        if (had.size() != has.size() || key > had.size()) return false;
        for (int i = 0; i < key; i++) if (had.get(i).type != has.get(i).type) return false;
        return true;
    }

    private static Table audited(Schema schema, Table list) {
        for (Table t : schema.tables()) {
            if (!t.source.equals(list.source + AUDIT)) continue;
            if (list.list() == null || t.list() == null || t.list().equals(list.list() + AUDIT)) return t;
        }
        return null;
    }

    /**
     * The table and its columns called as the model's, by their places in it. A key that is named after the table goes at
     * once, for another table may have the name by now; the model's own is made with the rest of the diff.
     */
    private static Table called(Table old, Table t, Schema state, List<Change> out) {
        Change table = new Change("table " + old.name + " is now called " + t.name + ", and has its rows", true);
        for (Database db : Database.values()) table.sql(db, db.renameTable(old.name, t.name));
        out.add(table);
        Map<String, String> due = new java.util.LinkedHashMap<String, String>();
        Map<String, String> calls = new java.util.HashMap<String, String>();
        for (int i = 0; i < old.columns().size(); i++) {
            String was = old.columns().get(i).name;
            String now = t.columns().get(i).name;
            calls.put(was, now);
            if (!was.equals(now)) due.put(now, was);
        }
        for (String[] step : ColumnRename.steps(due, calls.keySet(), due.keySet())) {
            Change c = new Change(String.format("%s.%s is now called %s", t.name, step[0], step[1]), true);
            for (Database db : Database.values()) c.sql(db, db.renameColumn(t.name, step[0], step[1]));
            out.add(c);
        }
        return keeping(called(old, calls, t.name).list(t.list()), t.foreignKeys(), state, out);
    }

    /** The table with these of its keys alone; the others are dropped, and give their names. */
    private static Table keeping(Table t, List<Table.ForeignKey> keys, Schema state, List<Change> out) {
        Table made = new Table(t.name, t.source).comments(t.comments()).list(t.list());
        for (Column c : t.columns()) made.column(c);
        made.primaryKey(t.primaryKey());
        for (Table.Index i : t.indexes()) made.index(i);
        for (Table.ForeignKey fk : t.foreignKeys()) {
            if (keys.contains(fk)) {
                made.foreignKey(fk);
            } else if (canBeThere(fk, state)) {
                out.add(dropForeignKey(t, fk, state, null));
            }
        }
        return made;
    }

    /** The rows of one list out of a table that had those of several: said, for no one can tell whose they are. */
    private static Change copied(Table old, Table t, List<Table> all) {
        Change c = new Change(
                String.format(
                        "%s: an earlier release kept the rows of %s in the one table %s, and does not say whose each is."
                                + " Copy them into each, then take out of each what is not its own",
                        t.name, named(all), old.name),
                false);
        List<String> to = new ArrayList<String>();
        List<String> from = new ArrayList<String>();
        for (Column column : t.columns()) to.add(column.name);
        for (Column column : old.columns()) from.add(column.name);
        if (!samePlaces(old, t)) return c;
        Table.ForeignKey key =
                t.foreignKeys().isEmpty() ? null : t.foreignKeys().get(0);
        String mine = key == null || key.columns.size() != 1 || owners(old).size() < 2
                ? ""
                : " WHERE " + from.get(0) + " IN (SELECT " + key.referenced.get(0) + " FROM " + key.table + ")";
        for (Database db : Database.values()) {
            c.sql(
                    db,
                    "INSERT INTO " + t.name + " (" + String.join(", ", to) + ") SELECT DISTINCT "
                            + String.join(", ", from) + " FROM " + old.name + mine);
        }
        return c;
    }

    private static String named(List<Table> tables) {
        List<String> names = new ArrayList<String>();
        for (Table t : tables) names.add(t.name);
        return String.join(" and ", names);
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
            Table made = called(old, calls, old.name);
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

    /** The table under the name, with each column called as said; one that is not said keeps its name. */
    private static Table called(Table old, Map<String, String> calls, String name) {
        Table out = new Table(name, old.source).comments(old.comments()).list(old.list());
        for (Column c : old.columns()) {
            // named() is for a key another table holds; here it is the same column.
            out.column(c.named(calls.containsKey(c.name) ? calls.get(c.name) : c.name)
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
    private static void alterAround(
            Change ch, Database db, Schema before, Schema after, Table old, Table t, Column c, String alter) {
        List<Table.Index> around = new ArrayList<Table.Index>();
        List<Table.ForeignKey> keys = new ArrayList<Table.ForeignKey>();
        if (db == Database.SQLSERVER) {
            for (Table.Index i : old.indexes()) {
                if (i.columns.contains(c.name) && t.indexes().contains(i)) around.add(i);
            }
            for (Table.ForeignKey fk : old.foreignKeys()) {
                if (!fk.columns.contains(c.name) || !t.foreignKeys().contains(fk)) continue;
                if (!db.takes(old, fk, before) || !db.takes(t, fk, after)) continue;
                keys.add(fk);
                // The key it points at has another type now too, which is changed by hand: it is made again after that.
                if (retyped(before.table(fk.table), after.table(fk.table), fk.referenced)) ch.reviewOn(db);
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
    private static Change addForeignKey(
            Table t, Table.ForeignKey fk, Set<Database> again, Schema before, Schema after) {
        Change c = byName("foreign key " + fk.name, again, before);
        Set<Database> on = java.util.EnumSet.noneOf(Database.class);
        for (Database db : Database.values()) if (db.takes(t, fk, after)) on.add(db);
        for (Database db : on) c.sql(db, db.addForeignKey(t.name, fk));
        return onlyOn(c, on);
    }

    /**
     * The drop of a key, on the databases that made it; {@code after}: only on those of them that take it no more, and null
     * where there is none.
     */
    private static Change dropForeignKey(Table t, Table.ForeignKey fk, Schema before, Schema after) {
        Set<Database> on = java.util.EnumSet.noneOf(Database.class);
        for (Database db : Database.values()) {
            if (db.takes(t, fk, before) && (after == null || !db.takes(after.table(t.name), fk, after))) on.add(db);
        }
        if (on.isEmpty()) return null;
        Change c = byName("drop foreign key " + fk.name, takenOverOn(before, fk.name), before);
        for (Database db : on) c.sql(db, db.dropConstraint(t.name, fk.name));
        return onlyOn(c, on);
    }

    private static Change onlyOn(Change c, Set<Database> on) {
        if (on.size() < Database.values().length) for (Database db : on) c.only(db);
        return c;
    }

    /** Whether one of the columns is of another type than it was. */
    private static boolean retyped(Table old, Table t, List<String> columns) {
        if (old == null || t == null) return false;
        for (String name : columns) {
            Column was = old.column(name);
            Column now = t.column(name);
            if (was != null && now != null && storageDiffers(was, now)) return true;
        }
        return false;
    }

    /** Whether what made the types of a key differ runs as written: its own column got longer, and the other stayed. */
    private static boolean widens(Table.ForeignKey fk, Table old, Table t, Schema before, Schema after) {
        if (retyped(before.table(fk.table), after.table(fk.table), fk.referenced)) return false;
        for (String name : fk.columns) {
            Column was = old.column(name);
            Column now = t.column(name);
            if (was == null || now == null) continue;
            if (t.primaryKey().contains(name) || !widens(was, now)) return false;
        }
        return true;
    }

    /** The same change, for review. */
    private static Change waiting(Change c, String why) {
        Change out = new Change(c.description + " - " + why, false);
        for (Database db : Database.values()) for (String s : c.sql(db)) out.sql(db, s);
        out.only.addAll(c.only);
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
                for (String note : c.notes) sb.append("-- ").append(note).append("\n");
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
