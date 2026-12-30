package io.elasticore.base.model.pub.rules.schema;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The tables and sequences a project's model needs in its database, in the
 * database-neutral words of {@link Column}. Built from the model
 * (MyBatisTables, JpaSchemaReader), written per database by
 * {@link SchemaWriter}, compared with the last one written by
 * {@link SchemaDiff}, and kept between runs as JSON (the migration state).
 */
public final class Schema {

    private final Map<String, Table> tables = new LinkedHashMap<String, Table>();
    private final Map<String, Sequence> sequences = new LinkedHashMap<String, Sequence>();
    /** The databases a migration history has been started for. */
    private final Set<String> databases = new LinkedHashSet<String>();
    /**
     * Keys and indexes the state names as this model would name them, though a
     * history of the project's own made them (-PddlBaseline): the database may
     * call them otherwise - Hibernate names a key by a hash - or hold a unique
     * one as a constraint, so a statement by that name waits for review.
     */
    private final Set<String> takenOver = new LinkedHashSet<String>();
    /**
     * The databases whose history the names were taken over from - a database
     * added after the baseline starts from the model, by the model's names.
     * None said: every database.
     */
    private final Set<String> takenOverOn = new LinkedHashSet<String>();
    /** The Oracle version the tables are for (ddl { oracleVersion }); 0 when unsaid, as below 23. */
    private int oracleVersion;

    /** Whether an enumeration's column has the name the DSL gives it. A state that does not say so has each by the field's. */
    private boolean enumColumns;

    /** Whether a key that is an enumeration has its code. A state that does not say so may have the constant's number. */
    private boolean enumKeys;

    /**
     * What a table ("mbr") and a column ("mbr.mbr_id") the naming dictionary named would be called without it; none
     * without a dictionary. By it a name the dictionary gives otherwise is told from one the DSL changed.
     */
    private final Map<String, Set<String>> withoutNaming = new LinkedHashMap<String, Set<String>>();

    /** Adds a table; one already there by the name stays and the new one's columns are added to it. */
    public Table table(Table t) {
        Table had = tables.get(t.name);
        if (had == null) {
            tables.put(t.name, t);
            return t;
        }
        for (Column c : t.columns()) had.column(c);
        if (t.comments()) had.comments(true);
        for (Table.ForeignKey fk : t.foreignKeys()) had.foreignKey(fk);
        for (Table.Index i : t.indexes()) had.index(i);
        if (had.primaryKey().isEmpty()) had.primaryKey(t.primaryKey());
        return had;
    }

    public Table table(String name) {
        return tables.get(name);
    }

    /** Puts a table in place of the one of its name, where that one was. */
    public void replace(Table t) {
        tables.put(t.name, t);
    }

    public List<Table> tables() {
        return new ArrayList<Table>(tables.values());
    }

    public void sequence(Sequence s) {
        if (!sequences.containsKey(s.name)) sequences.put(s.name, s);
    }

    public List<Sequence> sequences() {
        return new ArrayList<Sequence>(sequences.values());
    }

    public Set<String> databases() {
        return databases;
    }

    public Set<String> takenOver() {
        return takenOver;
    }

    public Set<String> takenOverOn() {
        return takenOverOn;
    }

    public Map<String, Set<String>> withoutNaming() {
        return withoutNaming;
    }

    public int oracleVersion() {
        return oracleVersion;
    }

    public Schema oracleVersion(int version) {
        this.oracleVersion = version;
        return this;
    }

    /** Every key and index of the schema, as named by a history this state takes over. */
    public void takeOverKeysAndIndexes() {
        for (Table t : tables.values()) {
            for (Table.ForeignKey fk : t.foreignKeys()) takenOver.add(fk.name);
            for (Table.Index i : t.indexes()) takenOver.add(i.name);
        }
    }

    /** The same, from the histories of these databases only. */
    public void takeOverKeysAndIndexes(java.util.Collection<String> databases) {
        takeOverKeysAndIndexes();
        takenOverOn.addAll(databases);
    }

    /** The names of an earlier state taken over that this schema still has a key or an index by. */
    public void keepTakenOver(Schema earlier) {
        for (Table t : tables.values()) {
            for (Table.ForeignKey fk : t.foreignKeys()) if (earlier.takenOver.contains(fk.name)) takenOver.add(fk.name);
            for (Table.Index i : t.indexes()) if (earlier.takenOver.contains(i.name)) takenOver.add(i.name);
        }
        if (!takenOver.isEmpty()) takenOverOn.addAll(earlier.takenOverOn);
    }

    public boolean isEmpty() {
        return tables.isEmpty() && sequences.isEmpty();
    }

    /** A sequence a key is taken from. */
    public static final class Sequence {
        public final String name;
        public final long start;
        public final int increment;
        /** The sequence of a native key ({@link Column#nativeKey}): not made where the key is an identity column. */
        public final boolean nativeOnly;

        public Sequence(String name, long start, int increment) {
            this(name, start, increment, false);
        }

        public Sequence(String name, long start, int increment, boolean nativeOnly) {
            this.name = name;
            this.start = start;
            this.increment = increment;
            this.nativeOnly = nativeOnly;
        }

        /** Whether the database has this sequence. */
        public boolean on(Database db) {
            return !(nativeOnly && db.nativeIdentity());
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Sequence
                    && ((Sequence) o).name.equals(name)
                    && ((Sequence) o).start == start
                    && ((Sequence) o).increment == increment
                    && ((Sequence) o).nativeOnly == nativeOnly;
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }
    }

    /**
     * The same schema with every name in upper case, as naming { letterCase = 'upper' } writes it. The state
     * keeps the names in lower case, so turning the setting on or off is no change of the schema.
     */
    public Schema upperCase() {
        Schema out = new Schema().oracleVersion(oracleVersion).enumColumns(enumColumns);
        out.enumKeys = enumKeys;
        out.databases.addAll(databases);
        out.takenOver.addAll(upper(takenOver));
        out.takenOverOn.addAll(takenOverOn);
        for (Table t : tables.values()) {
            Table copy = new Table(upper(t.name), t.source).comments(t.comments());
            for (Column c : t.columns()) {
                // named() is for a key another table holds; here it is the same column.
                copy.column(c.named(upper(c.name))
                        .identity(c.identity)
                        .nativeKey(c.nativeKey)
                        .comment(c.comment));
            }
            copy.primaryKey(upper(t.primaryKey()));
            for (Table.ForeignKey fk : t.foreignKeys()) {
                copy.foreignKey(
                        new Table.ForeignKey(upper(fk.name), upper(fk.columns), upper(fk.table), upper(fk.referenced)));
            }
            for (Table.Index i : t.indexes())
                copy.index(new Table.Index(upper(i.name), upper(i.columns), i.unique, i.toReview));
            copy.of(t.entity()).list(t.list());
            for (Map.Entry<String, String> r : t.rows().entrySet())
                copy.rows(upper(t.discriminator()), r.getKey(), r.getValue());
            for (Table.Move m : t.moves()) copy.moved(m.entity, upper(m.was), upper(m.now), m.fresh);
            out.tables.put(copy.name, copy);
        }
        for (Sequence s : sequences.values()) {
            out.sequence(new Sequence(upper(s.name), s.start, s.increment, s.nativeOnly));
        }
        return out;
    }

    /** Says that the columns of enumerations have the names of the DSL, as they do since 3.1. */
    private Schema enumColumns(boolean named) {
        this.enumColumns = named;
        return this;
    }

    /** The same, where a table has a column that is called otherwise for it (ColumnRename.mark). */
    public Schema enumColumnsAsMarked() {
        for (Table t : tables.values()) for (Table.Move m : t.moves()) enumColumns |= !m.was.equals(m.now);
        return this;
    }

    /** The same, where the state it goes on from says so: that is said once and for good. */
    public Schema enumColumnsAsIn(Schema state) {
        enumColumns |= state.enumColumns;
        return this;
    }

    public boolean enumColumns() {
        return enumColumns;
    }

    /** Says that the keys that are enumerations have their codes, where a table has one, or the state before said so. */
    public Schema enumKeysAsIn(Schema state) {
        enumKeys |= state.enumKeys;
        for (Table t : tables.values()) for (Column c : t.columns()) enumKeys |= c.enumKey != null;
        return this;
    }

    public boolean enumKeys() {
        return enumKeys;
    }

    /** The same schema with these tables in place of those of their names. */
    Schema with(Map<String, Table> others) {
        Schema out = new Schema().oracleVersion(oracleVersion).enumColumns(enumColumns);
        out.enumKeys = enumKeys;
        out.databases.addAll(databases);
        out.takenOver.addAll(takenOver);
        out.takenOverOn.addAll(takenOverOn);
        out.withoutNaming.putAll(withoutNaming);
        for (Table t : tables.values()) out.tables.put(t.name, others.containsKey(t.name) ? others.get(t.name) : t);
        for (Sequence s : sequences.values()) out.sequence(s);
        return out;
    }

    /** The same schema with these tables in place of its own. */
    Schema withTables(java.util.Collection<Table> others) {
        Schema out = with(java.util.Collections.<String, Table>emptyMap());
        out.tables.clear();
        for (Table t : others) out.tables.put(t.name, t);
        return out;
    }

    private static String upper(String name) {
        return name.toUpperCase(java.util.Locale.ROOT);
    }

    private static List<String> upper(java.util.Collection<String> names) {
        List<String> out = new ArrayList<String>();
        for (String n : names) out.add(upper(n));
        return out;
    }

    // ---- as JSON -------------------------------------------------------------

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public String toJson() {
        ObjectNode root = JSON.createObjectNode();
        root.put("comment", "The schema the migrations in this directory build, written by ElastiCORE after each one."
                + " Commit it with them; the next change of the model is a migration from this.");
        ArrayNode dbs = root.putArray("databases");
        for (String d : databases) dbs.add(d);
        // Only when said: a state of a history without it reads as it did.
        if (oracleVersion > 0) root.put("oracleVersion", oracleVersion);
        // Only where the DSL names one: no other state has two readings.
        if (enumColumns) root.put("enumColumns", "named");
        // Only where a table is keyed by an enumeration.
        if (enumKeys) root.put("enumKeys", "coded");
        if (!takenOver.isEmpty()) {
            // Only when there is one: a state of a history these migrations built reads as it did.
            ArrayNode to = root.putArray("takenOver");
            for (String n : takenOver) to.add(n);
            if (!takenOverOn.isEmpty()) {
                ArrayNode on = root.putArray("takenOverOn");
                for (String d : takenOverOn) on.add(d);
            }
        }
        if (!withoutNaming.isEmpty()) {
            // Only with a naming dictionary.
            ObjectNode without = root.putObject("withoutNaming");
            for (Map.Entry<String, Set<String>> n : withoutNaming.entrySet()) {
                ArrayNode names = without.putArray(n.getKey());
                for (String name : n.getValue()) names.add(name);
            }
        }
        ArrayNode ts = root.putArray("tables");
        for (Table t : tables.values()) {
            ObjectNode tn = ts.addObject();
            tn.put("name", t.name);
            tn.put("source", t.source);
            if (t.list() != null) tn.put("list", t.list());
            ArrayNode cs = tn.putArray("columns");
            for (Column c : t.columns()) {
                ObjectNode cn = cs.addObject();
                cn.put("name", c.name);
                cn.put("type", c.type.name());
                if (c.length > 0) cn.put("length", c.length);
                if (c.precision > 0) {
                    cn.put("precision", c.precision);
                    cn.put("scale", c.scale);
                }
                if (!c.nullable) cn.put("nullable", false);
                if (c.identity) cn.put("identity", true);
                if (c.nativeKey) cn.put("nativeKey", true);
                if (c.ascii) cn.put("ascii", true);
                // Only with ddl comments on: a state of a history without them reads as it did.
                if (c.comment != null) cn.put("comment", c.comment);
            }
            ArrayNode pk = tn.putArray("primaryKey");
            for (String p : t.primaryKey()) pk.add(p);
            ArrayNode fks = tn.putArray("foreignKeys");
            for (Table.ForeignKey fk : t.foreignKeys()) {
                ObjectNode fn = fks.addObject();
                fn.put("name", fk.name);
                ArrayNode fc = fn.putArray("columns");
                for (String s : fk.columns) fc.add(s);
                fn.put("table", fk.table);
                ArrayNode fr = fn.putArray("referenced");
                for (String s : fk.referenced) fr.add(s);
            }
            ArrayNode ix = tn.putArray("indexes");
            for (Table.Index i : t.indexes()) {
                ObjectNode in = ix.addObject();
                in.put("name", i.name);
                ArrayNode ic = in.putArray("columns");
                for (String s : i.columns) ic.add(s);
                if (i.unique) in.put("unique", true);
            }
        }
        ArrayNode ss = root.putArray("sequences");
        for (Sequence s : sequences.values()) {
            ObjectNode sn = ss.addObject();
            sn.put("name", s.name);
            sn.put("start", s.start);
            sn.put("increment", s.increment);
            if (s.nativeOnly) sn.put("nativeOnly", true);
        }
        try {
            return JSON.writeValueAsString(root) + "\n";
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Schema fromJson(String text) {
        Schema s = new Schema();
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (IOException e) {
            throw new IllegalArgumentException("The schema state is not JSON: " + e.getMessage(), e);
        }
        for (JsonNode d : root.path("databases")) s.databases.add(d.asText());
        s.oracleVersion = root.path("oracleVersion").asInt(0);
        s.enumColumns = "named".equals(root.path("enumColumns").asText());
        s.enumKeys = "coded".equals(root.path("enumKeys").asText());
        for (JsonNode n : root.path("takenOver")) s.takenOver.add(n.asText());
        for (JsonNode d : root.path("takenOverOn")) s.takenOverOn.add(d.asText());
        java.util.Iterator<Map.Entry<String, JsonNode>> without =
                root.path("withoutNaming").fields();
        while (without.hasNext()) {
            Map.Entry<String, JsonNode> n = without.next();
            s.withoutNaming.put(n.getKey(), new LinkedHashSet<String>(texts(n.getValue())));
        }
        for (JsonNode tn : root.path("tables")) {
            Table t = new Table(tn.path("name").asText(), tn.path("source").asText(""))
                    .list(tn.hasNonNull("list") ? tn.get("list").asText() : null);
            for (JsonNode cn : tn.path("columns")) {
                t.column(new Column(
                        cn.path("name").asText(),
                        ColumnType.valueOf(cn.path("type").asText()),
                        cn.path("length").asInt(0),
                        cn.path("precision").asInt(0),
                        cn.path("scale").asInt(0),
                        cn.path("nullable").asBoolean(true),
                        cn.path("identity").asBoolean(false),
                        cn.path("nativeKey").asBoolean(false),
                        cn.path("ascii").asBoolean(false),
                        cn.hasNonNull("comment") ? cn.get("comment").asText() : null));
                // Kept only with ddl comments on: a column that has one says so of its table.
                if (cn.hasNonNull("comment")) t.comments(true);
            }
            List<String> pk = new ArrayList<String>();
            for (JsonNode p : tn.path("primaryKey")) pk.add(p.asText());
            t.primaryKey(pk);
            for (JsonNode fn : tn.path("foreignKeys")) {
                t.foreignKey(new Table.ForeignKey(fn.path("name").asText(), texts(fn.path("columns")),
                        fn.path("table").asText(), texts(fn.path("referenced"))));
            }
            for (JsonNode in : tn.path("indexes")) {
                t.index(new Table.Index(in.path("name").asText(), texts(in.path("columns")), in.path("unique").asBoolean(false)));
            }
            s.tables.put(t.name, t);
        }
        for (JsonNode sn : root.path("sequences")) {
            s.sequence(new Sequence(
                    sn.path("name").asText(),
                    sn.path("start").asLong(1),
                    sn.path("increment").asInt(1),
                    sn.path("nativeOnly").asBoolean(false)));
        }
        return s;
    }

    private static List<String> texts(JsonNode array) {
        List<String> out = new ArrayList<String>();
        for (JsonNode n : array) out.add(n.asText());
        return out;
    }
}
