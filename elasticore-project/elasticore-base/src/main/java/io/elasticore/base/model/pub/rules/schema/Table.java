package io.elasticore.base.model.pub.rules.schema;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A table of the schema: its columns in order, its key, the foreign keys
 * that leave it and the indexes on it. What made it - the entity of which
 * domain - is kept for the messages.
 */
public final class Table {

    public final String name;
    /** "Domain.Entity", for messages; not part of what the table is. */
    public final String source;
    private final Map<String, Column> columns = new LinkedHashMap<String, Column>();
    private final List<String> primaryKey = new ArrayList<String>();
    private final List<ForeignKey> foreignKeys = new ArrayList<ForeignKey>();
    private final List<Index> indexes = new ArrayList<Index>();

    /** The entity whose rows, or whose history or list of values, it keeps; null for a table of none. */
    private String entity;

    /**
     * The list it keeps, by its path from the entity: roles, or home.helpers for one of a value object; null for any other
     * table, and for one a state written before 3.1.0-rc6 has. The name may change with the model - a second place for the
     * value, a second entity on an @abstract class - and the rows stay the list's (SchemaDiff.lists).
     */
    private String list;

    public Table list(String path) {
        this.list = path;
        return this;
    }

    public String list() {
        return list;
    }

    /** Where the rows of several entities lie in it: the column that tells them, and its value for each, as SQL. */
    private String discriminator;

    private final Map<String, String> rows = new LinkedHashMap<String, String>();

    /** Where the values of an enumeration field were before 3.1 and are now, in the rows of an entity (ColumnRename). */
    static final class Move {
        final String entity;
        final String was;
        final String now;

        /** Whether the last build did not have the field. */
        final boolean fresh;

        Move(String entity, String was, String now, boolean fresh) {
            this.entity = entity;
            this.was = was;
            this.now = now;
            this.fresh = fresh;
        }
    }

    private final List<Move> moves = new ArrayList<Move>();

    /** The columns each field was read with, by entity.field; none for a table that is not read off a class. */
    private final Map<String, java.util.Set<String>> read = new java.util.HashMap<String, java.util.Set<String>>();

    /** Whether the DDL says what its columns hold (ddl comments on for its domain): only then are they compared. */
    private boolean comments;

    public Table(String name, String source) {
        this.name = name;
        this.source = source;
    }

    public Table comments(boolean comments) {
        this.comments = comments;
        return this;
    }

    public boolean comments() {
        return comments;
    }

    /** The columns that only a relation has named so far, which reads them (@joinBy) and writes none. */
    private final java.util.Set<String> onlyRead = new java.util.HashSet<String>();

    /** The columns a required relation reads. */
    private final java.util.Set<String> readRequired = new java.util.HashSet<String>();

    /** Adds a column; one already there by the name is kept, unless a relation only reads it: it is as its writer says. */
    public Table column(Column c) {
        Column had = columns.get(c.name);
        if (had == null) columns.put(c.name, c);
        else if (onlyRead.remove(c.name)) columns.put(c.name, c.alsoSaid(had));
        return this;
    }

    /**
     * Adds a column a relation reads and another field of the row writes: what it is comes from that field, whichever of
     * the two is first. The relation says what it holds where the field says nothing.
     */
    public Table columnRead(Column c) {
        if (!c.nullable) readRequired.add(c.name);
        Column had = columns.get(c.name);
        if (had == null) {
            columns.put(c.name, c);
            onlyRead.add(c.name);
        } else {
            boolean first = onlyRead.contains(c.name)
                    && had.comment != null
                    && c.comment != null
                    && c.comment.compareTo(had.comment) < 0;
            columns.put(c.name, (first ? had.comment(c.comment) : had).alsoSaid(c));
        }
        return this;
    }

    /** Whose table it is, by the entity's name in the DSL. */
    public Table of(String entity) {
        this.entity = entity;
        return this;
    }

    public String entity() {
        return entity;
    }

    /** Says what the rows of an entity have in the column that tells them. */
    public Table rows(String column, String entity, String value) {
        this.discriminator = column;
        rows.put(entity, value);
        return this;
    }

    String discriminator() {
        return discriminator;
    }

    Map<String, String> rows() {
        return Collections.unmodifiableMap(rows);
    }

    /** The columns whose values may be another's: {name, the other}. */
    private final Map<String, String> left = new LinkedHashMap<String, String>();

    void left(String name, String other) {
        left.put(name, other);
    }

    Map<String, String> left() {
        return left;
    }

    void moved(String entity, String was, String now, boolean fresh) {
        moves.add(new Move(entity, was, now, fresh));
    }

    List<Move> moves() {
        return Collections.unmodifiableList(moves);
    }

    /** Says that a class has the field in the column; a value object's field is the entity's that holds the value. */
    public void read(String entity, String field, String column) {
        String key = entity + "." + field;
        if (!read.containsKey(key)) read.put(key, new java.util.HashSet<String>());
        read.get(key).add(column);
    }

    /** The columns the class has the field in; null where no class was read. */
    java.util.Set<String> columnsOf(String entity, String field) {
        return read.get(entity + "." + field);
    }

    /** A column the DDL of before gave the table and nothing ever wrote, and the tables that show it was so. */
    private String unfilled;

    private List<String> shownBy = new ArrayList<String>();

    /**
     * Says that the table has not the discriminator a DDL of before gave it: NOT NULL, and not written by Hibernate, so
     * that no row could be stored. {@code below}: the tables of the entities under this one. Where the state has one of
     * them, the hierarchy had a table for each already; under a single table there is none, and the column has values.
     */
    public Table neverFilled(String column, List<String> below) {
        unfilled = column;
        shownBy = new ArrayList<String>(below);
        return this;
    }

    /** Whether a column of the state's table is that one. */
    boolean neverFilled(Column c, Schema state) {
        if (!c.name.equals(unfilled) || c.nullable) return false;
        for (String table : shownBy) if (state.table(table) != null) return true;
        return false;
    }

    /** Puts a column in place of the one of its name. */
    public Table replace(Column c) {
        columns.put(c.name, c);
        return this;
    }

    /** Whether a relation that has to be there reads the column. */
    boolean readRequired(String column) {
        return readRequired.contains(column);
    }

    public Table primaryKey(String... names) {
        primaryKey.clear();
        Collections.addAll(primaryKey, names);
        return this;
    }

    public Table primaryKey(List<String> names) {
        primaryKey.clear();
        primaryKey.addAll(names);
        return this;
    }

    public Table foreignKey(ForeignKey fk) {
        for (ForeignKey f : foreignKeys) if (f.name.equals(fk.name)) return this;
        foreignKeys.add(fk);
        return this;
    }

    public Table index(Index i) {
        for (Index x : indexes) {
            if (x.name.equals(i.name) || (x.columns.equals(i.columns) && x.unique == i.unique)) return this;
        }
        indexes.add(i);
        return this;
    }

    public Column column(String name) {
        return columns.get(name);
    }

    public List<Column> columns() {
        return new ArrayList<Column>(columns.values());
    }

    public List<String> primaryKey() {
        return Collections.unmodifiableList(primaryKey);
    }

    public List<ForeignKey> foreignKeys() {
        return Collections.unmodifiableList(foreignKeys);
    }

    /** Marks the unique index on that column alone (Index.toReview). */
    public void uniqueToReview(String column) {
        for (int i = 0; i < indexes.size(); i++) {
            Index x = indexes.get(i);
            if (!x.unique || x.columns.size() != 1 || !x.columns.get(0).equalsIgnoreCase(column)) continue;
            indexes.set(i, new Index(x.name, x.columns, true, true));
        }
    }

    public List<Index> indexes() {
        return Collections.unmodifiableList(indexes);
    }

    /** A foreign key: its columns and the table and columns they point at. */
    public static final class ForeignKey {
        public final String name;
        public final List<String> columns;
        public final String table;
        public final List<String> referenced;

        public ForeignKey(String name, List<String> columns, String table, List<String> referenced) {
            this.name = name;
            this.columns = Collections.unmodifiableList(new ArrayList<String>(columns));
            this.table = table;
            this.referenced = Collections.unmodifiableList(new ArrayList<String>(referenced));
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ForeignKey)) return false;
            ForeignKey f = (ForeignKey) o;
            return name.equals(f.name) && columns.equals(f.columns) && table.equals(f.table) && referenced.equals(f.referenced);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }
    }

    /** An index, or a unique constraint said as one. */
    public static final class Index {
        public final String name;
        public final List<String> columns;
        public final boolean unique;

        /** A rule asks for it and not the model: where a table with rows gets it, it waits for review. */
        public final boolean toReview;

        public Index(String name, List<String> columns, boolean unique) {
            this(name, columns, unique, false);
        }

        public Index(String name, List<String> columns, boolean unique, boolean toReview) {
            this.name = name;
            this.columns = Collections.unmodifiableList(new ArrayList<String>(columns));
            this.unique = unique;
            this.toReview = toReview;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Index)) return false;
            Index i = (Index) o;
            return name.equals(i.name) && columns.equals(i.columns) && unique == i.unique;
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }
    }

    /**
     * {prefix}{table}_{suffix}, cut to 30 characters - Oracle's limit before
     * 12.2 - with a hash of the whole name keeping two long ones apart.
     */
    public static String constraintName(String prefix, String table, String suffix) {
        String name = (prefix + table.replace('.', '_') + "_" + suffix).toLowerCase(java.util.Locale.ROOT);
        if (name.length() <= 30) return name;
        String hash = Integer.toHexString(name.hashCode() & 0x7fffffff);
        return name.substring(0, 29 - hash.length()) + "_" + hash;
    }
}
