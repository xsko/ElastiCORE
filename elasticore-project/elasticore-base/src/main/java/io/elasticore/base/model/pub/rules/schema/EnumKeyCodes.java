package io.elasticore.base.model.pub.rules.schema;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiPredicate;

/**
 * A key that is an enumeration held the constant's number until 3.1 and holds its code since: JPA applies no converter to an
 * id, and Hibernate took the number there. Every column that holds such a key had the number with it - a reference's, a
 * list's, that of a subclass's table and of an audit table. In a key of several fields an enumeration had the code where a
 * Java class is mapped by annotations, and the number in Kotlin and with {@code mapping: xml}.
 *
 * The DDL said the code's type all along, so two schemas compared show no change, while no row made before is found any
 * more. These are the statements that give those rows the code, for the two forms such a column can have: a number, as
 * Hibernate makes it, and a text with the number in it, as the project's script had it.
 */
public final class EnumKeyCodes {

    /** The field whose value a column holds, and what is kept for each constant of its enumeration, in their order. */
    public static final class Key {
        final String entity;
        final String field;
        final List<String> codes;

        public Key(String entity, String field, List<String> codes) {
            this.entity = entity;
            this.field = field;
            this.codes = codes;
        }

        @Override
        public String toString() {
            return entity + "." + field;
        }
    }

    /** What a migration, the build and elcoreMigrationCheck say of such columns, and MigrationSquash knows one by. */
    public static final String SAID = "the constant's number until 3.1, and holds its code since";

    private static final class Held {
        final Table table;
        final List<Column> columns = new ArrayList<Column>();

        Held(Table table) {
            this.table = table;
        }

        boolean any(List<String> names) {
            for (Column c : columns) if (names.contains(c.name)) return true;
            return false;
        }
    }

    private final Schema schema;
    private final List<Held> held = new ArrayList<Held>();

    private EnumKeyCodes(Schema schema) {
        this.schema = schema;
    }

    /** The columns of a schema that hold such a key, those the caller asks for. */
    public static EnumKeyCodes in(Schema schema, BiPredicate<Table, Column> wanted) {
        EnumKeyCodes out = new EnumKeyCodes(schema);
        for (Table t : schema.tables()) {
            Held of = new Held(t);
            for (Column c : t.columns()) if (c.enumKey != null && wanted.test(t, c)) of.columns.add(c);
            if (!of.columns.isEmpty()) out.held.add(of);
        }
        return out;
    }

    public boolean isEmpty() {
        return held.isEmpty();
    }

    /** {@code Topic.kind: topic.kind, remark.topic_kind; Rack.level: rack.level} */
    @Override
    public String toString() {
        Map<String, List<String>> byKey = new LinkedHashMap<String, List<String>>();
        for (Held h : held) {
            for (Column c : h.columns) {
                String key = c.enumKey.toString();
                if (!byKey.containsKey(key)) byKey.put(key, new ArrayList<String>());
                byKey.get(key).add(h.table.name + "." + c.name);
            }
        }
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, List<String>> en : byKey.entrySet())
            out.add(en.getKey() + ": " + String.join(", ", en.getValue()));
        return String.join("; ", out);
    }

    /** What tells whether there is anything to do: a number in the first of the columns. */
    public String look() {
        Held first = held.get(0);
        return "SELECT DISTINCT " + first.columns.get(0).name + " FROM " + first.table.name;
    }

    /**
     * Whether the project's columns take the statements once alone: a code that is the number of another constant is taken
     * for that number the second time.
     */
    public boolean onceOnly() {
        for (Held h : held) {
            for (Column c : h.columns) {
                for (int i = 0; i < c.enumKey.codes.size(); i++) {
                    int other = c.enumKey.codes.indexOf(number(c, i));
                    if (other >= 0 && other != i) return true;
                }
            }
        }
        return false;
    }

    // ---- a text with the number in it --------------------------------------------------

    /** The column has the code's type and the number in it. None where every code is its constant's number. */
    public List<String> numbersInPlace(Database db) {
        // PostgreSQL looks at a key row by row: 0 becomes 1 while the row that had 1 still waits for its code.
        if (db == Database.POSTGRESQL && onceOnly()) return numbersReplaced(db, 0);
        List<String> updates = new ArrayList<String>();
        for (Held h : held) {
            for (Column c : h.columns) {
                List<String> cases = new ArrayList<String>();
                List<String> numbers = new ArrayList<String>();
                for (int i = 0; i < c.enumKey.codes.size(); i++) {
                    String code = c.enumKey.codes.get(i);
                    if (code.equals(number(c, i))) continue;
                    numbers.add(value(c, number(c, i), db));
                    cases.add("WHEN " + value(c, number(c, i), db) + " THEN " + value(c, code, db));
                }
                // A value that is no number of a constant stays, and so does a code: the statement may run again.
                if (!cases.isEmpty())
                    updates.add("UPDATE " + h.table.name + " SET " + c.name + " = CASE " + c.name + " "
                            + String.join(" ", cases) + " END WHERE " + c.name + " IN (" + String.join(", ", numbers)
                            + ")");
            }
        }
        if (updates.isEmpty()) return updates;
        List<String> out = new ArrayList<String>();
        for (Table t : schema.tables())
            for (Table.ForeignKey fk : keysOf(t, db)) out.add(db.dropConstraint(t.name, fk.name));
        out.addAll(updates);
        for (Table t : schema.tables()) for (Table.ForeignKey fk : keysOf(t, db)) out.add(db.addForeignKey(t.name, fk));
        return out;
    }

    /** The foreign keys of a table that are on such a column, and that the database has. */
    private List<Table.ForeignKey> keysOf(Table t, Database db) {
        List<Table.ForeignKey> out = new ArrayList<Table.ForeignKey>();
        for (Held h : held) {
            if (h.table != t) continue;
            for (Table.ForeignKey fk : t.foreignKeys()) if (h.any(fk.columns) && db.takes(t, fk, schema)) out.add(fk);
        }
        return out;
    }

    /** The constant's number as the column holds it: 0 is false in a column of booleans, and any other number true. */
    private static String number(Column c, int i) {
        return c.type == ColumnType.BOOLEAN ? String.valueOf(i != 0) : String.valueOf(i);
    }

    private static String value(Column c, String text, Database db) {
        // Oracle's NUMBER(1) and SQL Server's BIT have no true.
        boolean asNumber = db == Database.ORACLE || db == Database.SQLSERVER;
        if (c.type == ColumnType.BOOLEAN && asNumber) return Boolean.parseBoolean(text) ? "1" : "0";
        if (c.type != ColumnType.TEXT) return text;
        boolean national = db == Database.SQLSERVER && !text.matches("\\p{ASCII}*");
        return (national ? "N'" : "'") + text.replace("'", "''") + "'";
    }

    // ---- a number ----------------------------------------------------------------------

    /**
     * The column is a number, or a text with the number in it since the new code started with {@code ddl-auto: update}: one of
     * the code's type takes its place. What is on it goes with it, by whatever name Hibernate made of a hash, and is made
     * again.
     */
    public List<String> numbersReplaced(Database db, int oracleVersion) {
        List<String> out = new ArrayList<String>();
        for (Table t : schema.tables()) {
            for (Table.ForeignKey fk : keysOf(t, db)) {
                if (db == Database.H2) out.add(dropByColumn(t.name, fk.columns.get(0)));
            }
        }
        if (db == Database.SQLSERVER) {
            for (Held h : held) for (Column c : h.columns) out.add(freed(h.table.name, c.name));
        }
        for (Held h : held) {
            Table t = h.table;
            Map<String, String> made = new LinkedHashMap<String, String>();
            for (Column c : h.columns) {
                String name = c.name + "_new";
                while (t.column(name) != null) name += "_";
                made.put(c.name, name);
                out.add(db.addColumn(t.name, c.named(name).nullable(true), oracleVersion));
                StringBuilder cases = new StringBuilder();
                for (int i = 0; i < c.enumKey.codes.size(); i++) {
                    // What is replaced has the number itself, whatever type the code is of.
                    cases.append(" WHEN ")
                            .append(c.type == ColumnType.TEXT ? value(c, String.valueOf(i), db) : String.valueOf(i));
                    cases.append(" THEN ").append(value(c, c.enumKey.codes.get(i), db));
                }
                Column read = c.type == ColumnType.TEXT
                        ? c.length(Math.max(c.length, 10))
                        : c.type == ColumnType.BOOLEAN ? Column.of(c.name, ColumnType.INTEGER) : null;
                String had = read == null ? c.name : "CAST(" + c.name + " AS " + db.type(read, oracleVersion) + ")";
                // A number is no boolean, so what is none of the constants' is not kept in such a column.
                String rest = c.type == ColumnType.BOOLEAN ? "" : " ELSE " + had;
                String update = "UPDATE " + t.name + " SET " + name + " = CASE " + had + cases + rest + " END";
                // SQL Server reads a script as a whole first, where a column it adds is not there yet.
                out.add(db == Database.SQLSERVER ? "EXEC('" + update.replace("'", "''") + "')" : update);
            }
            boolean inKey = h.any(t.primaryKey());
            if (db == Database.H2) {
                if (inKey) out.add("ALTER TABLE " + t.name + " DROP PRIMARY KEY");
                for (Table.Index i : t.indexes())
                    if (h.any(i.columns)) out.add(db.dropIndex(t.name, "IF EXISTS " + i.name));
            }
            for (Map.Entry<String, String> c : made.entrySet()) {
                out.add(db.dropColumn(t.name, c.getKey())
                        + (db == Database.POSTGRESQL
                                ? " CASCADE"
                                : db == Database.ORACLE ? " CASCADE CONSTRAINTS" : ""));
                out.add(db.renameColumn(t.name, c.getValue(), c.getKey()));
            }
            for (Column c : h.columns) if (!c.nullable) out.add(db.alterNullable(t.name, c));
            if (inKey)
                out.add("ALTER TABLE " + t.name + " ADD PRIMARY KEY (" + String.join(", ", t.primaryKey()) + ")");
            for (Table.Index i : t.indexes()) if (h.any(i.columns)) out.add(db.createIndex(t, i));
        }
        for (Table t : schema.tables()) for (Table.ForeignKey fk : keysOf(t, db)) out.add(db.addForeignKey(t.name, fk));
        return out;
    }

    /** H2: a foreign key of the column, whatever it is called; nothing where there is none. */
    private static String dropByColumn(String table, String column) {
        int dot = table.lastIndexOf('.');
        String in = dot > 0 ? "TABLE_SCHEMA = '" + upper(table.substring(0, dot)) + "' AND " : "";
        return "EXECUTE IMMEDIATE COALESCE((SELECT 'ALTER TABLE " + table
                + " DROP CONSTRAINT \"' || CONSTRAINT_NAME || '\"' FROM"
                + " INFORMATION_SCHEMA.KEY_COLUMN_USAGE WHERE " + in + "TABLE_NAME = '"
                + upper(table.substring(dot + 1)) + "' AND COLUMN_NAME = '" + upper(column)
                + "' AND POSITION_IN_UNIQUE_CONSTRAINT IS NOT NULL LIMIT 1), 'SET @NONE = 0')";
    }

    private static String upper(String name) {
        return name.toUpperCase(Locale.ROOT);
    }

    /** SQL Server: every foreign key, key, check and index the column is in, whatever they are called. */
    private static String freed(String table, String column) {
        String id = "OBJECT_ID(N'" + table + "')";
        String drop =
                "QUOTENAME(OBJECT_SCHEMA_NAME(%1$s)) + N'.' + QUOTENAME(OBJECT_NAME(%1$s)) + N' DROP CONSTRAINT '";
        String sql = "DECLARE @d NVARCHAR(MAX) = N''; "
                + "SELECT @d = @d + N'ALTER TABLE ' + " + String.format(drop, "f.parent_object_id")
                + " + QUOTENAME(f.name) + N'; ' FROM sys.foreign_keys f WHERE EXISTS (SELECT 1 FROM"
                + " sys.foreign_key_columns c WHERE c.constraint_object_id = f.object_id AND ((c.parent_object_id = "
                + id
                + " AND COL_NAME(c.parent_object_id, c.parent_column_id) = N'" + column
                + "') OR (c.referenced_object_id = " + id
                + " AND COL_NAME(c.referenced_object_id, c.referenced_column_id) = N'" + column + "'))); "
                + "SELECT @d = @d + N'ALTER TABLE ' + " + String.format(drop, "k.parent_object_id")
                + " + QUOTENAME(k.name) + N'; ' FROM sys.check_constraints k WHERE k.parent_object_id = " + id
                + " AND COL_NAME(k.parent_object_id, k.parent_column_id) = N'" + column + "'; "
                + "SELECT @d = @d + CASE WHEN i.is_primary_key = 1 OR i.is_unique_constraint = 1 THEN N'ALTER TABLE ' + "
                + String.format(drop, "i.object_id")
                + " + QUOTENAME(i.name) ELSE N'DROP INDEX ' + QUOTENAME(i.name) + N' ON ' +"
                + " QUOTENAME(OBJECT_SCHEMA_NAME(i.object_id)) + N'.' + QUOTENAME(OBJECT_NAME(i.object_id)) END + N'; '"
                + " FROM sys.indexes i WHERE i.object_id = " + id
                + " AND EXISTS (SELECT 1 FROM sys.index_columns c WHERE c.object_id = i.object_id AND c.index_id ="
                + " i.index_id AND COL_NAME(c.object_id, c.column_id) = N'" + column + "'); "
                + "EXEC(@d);";
        // In a scope of its own: a script may hold several.
        return "EXEC(N'" + sql.replace("'", "''") + "')";
    }
}
