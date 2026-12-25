package io.elasticore.base.model.pub.rules.verify;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * The life of a project's tables: after each build its new migrations are run on two databases. One has a row of each
 * entity, a value of its own in every field, and is asked after it for the value in the column the generated code now
 * reads the field from. The other is empty; there the statements that wait for review are run too, and it has to end as
 * the schema written for a new database.
 */
final class MigrationHistory implements AutoCloseable {

    final BuiltProject project;

    /** What each build found wrong, "build 2: ...". */
    final List<String> wrong = new ArrayList<String>();

    private final TestDatabase inUse = new TestDatabase();
    private final TestDatabase empty = new TestDatabase();

    /** False once a statement under review did not go through on the rows: what follows is the developer's to decide. */
    private boolean followed = true;

    private final Set<String> run = new HashSet<String>();
    private int builds;

    /** The value each field was given, and where: "Member.home.role". */
    private final Map<String, String> values = new LinkedHashMap<String, String>();

    private final Map<String, String> keys = new LinkedHashMap<String, String>();
    private int number;

    MigrationHistory(BuiltProject project) throws SQLException {
        this.project = project;
        project.set("elasticore.ddl.databases", "h2").set("elasticore.ddl.migration", "flyway");
    }

    /** A build of a model whose fields all keep their values. */
    MigrationHistory build(BuiltProject.Generator generator) throws Exception {
        return build(generator, field -> true);
    }

    /**
     * A build, and its migrations.
     *
     * @param kept whether a field ("Member.home.role") has to have the value it was given; the others are in a new column,
     *     as after another @column
     */
    MigrationHistory build(BuiltProject.Generator generator, Predicate<String> kept) throws Exception {
        // What the first build does not get right is not this generator's.
        if (builds == 1 && !wrong.isEmpty()) return this;
        builds++;
        project.set("elasticore.ddl.now", String.format("202601%02d000000", builds));
        int code = project.run(generator);
        if (code != 0) {
            wrong("the build ended with " + code + ":\n" + project.said());
            return this;
        }
        for (Map.Entry<String, String> file :
                project.texts("src/main/resources/db/migration").entrySet()) {
            if (!file.getKey().endsWith(".sql") || !run.add(file.getKey())) continue;
            migrate(file.getKey().replaceAll(".*/", ""), file.getValue());
        }
        sameAsNew();
        if (followed && !partly) {
            Map<String, WrittenColumns.Rows> rows = WrittenColumns.of(project.dir, project.mode);
            read(rows, kept);
            insert(rows);
        }
        return this;
    }

    /**
     * A build that writes a part of the project only: its migrations are run, and the values looked for once a whole
     * build is through.
     */
    MigrationHistory partly(BuiltProject.Generator generator) throws Exception {
        partly = true;
        try {
            return build(generator);
        } finally {
            partly = false;
        }
    }

    private boolean partly;

    /** The entity has another name from the next build on. */
    MigrationHistory renamed(String from, String to) {
        Map<String, String> were = new LinkedHashMap<String, String>(values);
        values.clear();
        for (Map.Entry<String, String> v : were.entrySet())
            values.put(
                    v.getKey().startsWith(from + ".") ? to + v.getKey().substring(from.length()) : v.getKey(),
                    v.getValue());
        if (keys.containsKey(from)) keys.put(to, keys.remove(from));
        return this;
    }

    private void wrong(String what) {
        wrong.add((builds == 1 ? "the first build: " : "build " + builds + ": ") + what);
    }

    private void migrate(String name, String text) {
        int review = text.indexOf("-- ---- to review");
        String runs = review < 0 ? text : text.substring(0, review);
        List<String> waiting = review < 0 ? new ArrayList<String>() : waiting(text.substring(review));
        try {
            empty.run(runs);
            for (String s : waiting) empty.run(s);
        } catch (SQLException e) {
            wrong("migration " + name + " fails on tables without a row: " + first(e));
        }
        if (!followed) return;
        try {
            inUse.run(runs);
        } catch (SQLException e) {
            wrong("migration " + name + " fails on tables with a row each: " + first(e));
            followed = false;
        }
        for (String s : waiting) {
            try {
                if (followed) inUse.run(s);
            } catch (SQLException e) {
                followed = false;
            }
        }
    }

    /** The statements that wait: in each block behind the line that says what it is about. */
    private static List<String> waiting(String review) {
        List<String> out = new ArrayList<String>();
        for (String block : review.split("\n\n")) {
            List<String> lines = Arrays.asList(block.trim().split("\n"));
            StringBuilder sql = new StringBuilder();
            for (String line : lines.subList(1, lines.size()))
                sql.append(line.replaceFirst("^-- ?", "")).append('\n');
            if (sql.toString().trim().length() > 0) out.add(sql.toString());
        }
        return out;
    }

    private static String first(SQLException e) {
        return e.getMessage().replaceAll("\\s+", " ");
    }

    private void sameAsNew() throws Exception {
        try (TestDatabase made = new TestDatabase()) {
            try {
                made.run(project.text("src/main/resources/db/schema-h2.sql"));
            } catch (SQLException e) {
                wrong("schema-h2.sql does not run on a new database: " + first(e));
                return;
            }
            Map<String, Set<String>> expected = made.structure();
            Map<String, Set<String>> has = empty.structure();
            Set<String> tables = new TreeSet<String>(expected.keySet());
            tables.addAll(has.keySet());
            for (String table : tables) {
                Set<String> less = new TreeSet<String>(expected.getOrDefault(table, new TreeSet<String>()));
                less.removeAll(has.getOrDefault(table, new TreeSet<String>()));
                Set<String> more = new TreeSet<String>(has.getOrDefault(table, new TreeSet<String>()));
                more.removeAll(expected.getOrDefault(table, new TreeSet<String>()));
                if (!less.isEmpty() || !more.isEmpty())
                    wrong("the migrations end with another table " + table + " than schema-h2.sql: they lack " + less
                            + " and have " + more);
            }
        }
    }

    /** Each field where the code now reads it, against the value it was given. */
    private void read(Map<String, WrittenColumns.Rows> rows, Predicate<String> kept) throws SQLException {
        for (Map.Entry<String, String> v : values.entrySet()) {
            String entity = v.getKey().substring(0, v.getKey().indexOf('.'));
            WrittenColumns.Rows now = rows.get(entity);
            String column = now == null ? null : now.columns.get(v.getKey().substring(entity.length() + 1));
            if (column == null || !kept.test(v.getKey())) continue;
            String has;
            try {
                List<List<String>> found = inUse.rows(
                        "SELECT " + column + " FROM " + now.table + " WHERE " + now.key + " = ?", keys.get(entity));
                has = found.isEmpty() ? "no row" : found.get(0).get(0);
            } catch (SQLException e) {
                has = first(e);
            }
            if (!v.getValue().equals(has))
                wrong(v.getKey() + " had the value " + v.getValue() + ", and its column now, " + now.table + "."
                        + column + ", has " + has);
        }
    }

    /** A new row of each entity, through the columns the code has now. */
    private void insert(Map<String, WrittenColumns.Rows> rows) throws SQLException {
        values.clear();
        keys.clear();
        Map<String, String[]> references = new LinkedHashMap<String, String[]>();
        for (String[] key : inUse.foreignKeys()) references.put(key[0] + "." + key[1], key);
        for (Map.Entry<String, WrittenColumns.Rows> e : rows.entrySet()) {
            WrittenColumns.Rows r = e.getValue();
            if (r.ambiguous()) {
                wrong(e.getKey() + " has two fields in one column: " + r);
                continue;
            }
            Map<String, String> types = inUse.columns(r.table);
            if (types.isEmpty() || r.key == null) continue;
            Map<String, String> row = new LinkedHashMap<String, String>();
            row.put(r.key, value(types.get(r.key)));
            for (Map.Entry<String, String> field : r.columns.entrySet()) {
                String type = types.get(field.getValue());
                String[] leads = references.get(r.table + "." + field.getValue());
                if (type == null) continue;
                String value = leads == null ? value(type) : related(type, leads[2], leads[3]);
                if (leads != null && value == null) continue;
                row.put(field.getValue(), value);
                if (value != null) values.put(e.getKey() + "." + field.getKey(), value);
            }
            if (r.discriminator != null) row.put(r.discriminator, r.discriminatorValue);
            keys.put(e.getKey(), row.get(r.key));
            String marks = String.join(", ", java.util.Collections.nCopies(row.size(), "?"));
            try (PreparedStatement st = inUse.connection.prepareStatement(
                    "INSERT INTO " + r.table + " (" + String.join(", ", row.keySet()) + ") VALUES (" + marks + ")")) {
                int i = 0;
                for (String value : row.values()) st.setString(++i, value);
                st.executeUpdate();
            } catch (SQLException x) {
                wrong("no row of " + e.getKey() + " can be stored, " + row + ": " + first(x));
            }
        }
    }

    /** The key of a new row of the table a foreign key leads to, which fits into both; null where none can be made. */
    private String related(String type, String table, String key) throws SQLException {
        String there = inUse.columns(table).get(key);
        boolean text = type.startsWith("CHARACTER") && there.startsWith("CHARACTER");
        if (!text && !type.equals(there)) return null;
        String value = value(text && there.length() == type.length() && there.compareTo(type) < 0 ? there : type);
        if (value == null) return null;
        try (PreparedStatement st =
                inUse.connection.prepareStatement("INSERT INTO " + table + " (" + key + ") VALUES (?)")) {
            st.setString(1, value);
            st.executeUpdate();
            return value;
        } catch (SQLException e) {
            // It needs more than its key, as the column it is for had none before.
            return null;
        }
    }

    /** Another one each time, so that a value tells whose it is; null for a type no value is made for. */
    private String value(String type) {
        number++;
        if (type.startsWith("CHARACTER")) {
            int length = Integer.parseInt(type.replaceAll("\\D", ""));
            String text = "v" + number;
            return text.length() <= length ? text : text.substring(text.length() - length);
        }
        if (type.equals("BOOLEAN")) return "TRUE";
        if (type.equals("DATE")) return "2026-01-" + (10 + number % 20);
        // A place in a list of up to 127.
        if (type.equals("TINYINT")) return String.valueOf(number % 127);
        return type.matches("(BIG|SMALL)?INT(EGER)?") ? String.valueOf(number) : null;
    }

    @Override
    public void close() throws Exception {
        inUse.close();
        empty.close();
        project.close();
    }
}
