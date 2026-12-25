package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The column of every field, everywhere the generator says one: models made at random (ColumnModel), whose columns are
 * worked out by the rule of the guide and compared with the generated class or orm.xml, the mapper XML, the tables and
 * indexes the DDL makes on H2, schema.yml and the semantic model. Seeds: see Seeds, which has the line for one again.
 */
class RandomColumnsTest {

    /** Models to a project, a domain each: one run of the generator for all of them. */
    private static final int MODELS = 12;

    private static final String[][] PROJECTS = {
        {"layered", "java", "jpa", ""},
        {"ddd", "java", "jpa", ""},
        {"hexagonal", "java", "jpa", "    mapping: xml\n"},
        {"layered", "kotlin", "jpa", ""},
        {"hexagonal", "kotlin", "jpa", ""},
        {"layered", "java", "mybatis", ""},
        {"hexagonal", "java", "mybatis", ""},
        {"ddd", "kotlin", "mybatis", ""}
    };

    @TestFactory
    @DisplayName(
            "each field of a random model is in the column the DSL names: class, orm.xml, mapper, DDL, schema.yml, Ossie")
    Stream<DynamicTest> eachFieldIsInItsColumn() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        for (long seed : Seeds.of(1)) {
            for (String[] p : PROJECTS) {
                String project = p[2] + " " + p[0] + " " + p[1] + (p[3].isEmpty() ? "" : ", mapping: xml");
                tests.add(dynamicTest(
                        "seed " + seed + ", " + MODELS + " models, " + project, () -> check(seed, project, p)));
            }
        }
        return tests.stream();
    }

    private static void check(long seed, String project, String[] p) throws Exception {
        Random random = new Random(seed * 31 + project.hashCode());
        List<ColumnModel> models = new ArrayList<ColumnModel>();
        for (int i = 0; i < MODELS; i++) models.add(ColumnModel.random(random, p[2]));
        Map<ColumnModel, List<String>> wrong = wrong(p, models);
        if (wrong.isEmpty()) return;
        StringBuilder message = new StringBuilder(wrong.size() + " of " + MODELS + " models of seed " + seed + ", "
                + project + ", have a field in another column than the DSL names. Again: "
                + Seeds.again(seed, RandomColumnsTest.class));
        for (ColumnModel m : wrong.keySet()) {
            // The same thing wrong: "the DDL has no index".
            String what = kind(wrong.get(m).get(0));
            ColumnModel least = Shrunk.of(
                    m,
                    ColumnModel::smaller,
                    smaller -> wrong(p, Arrays.asList(smaller)).getOrDefault(smaller, Arrays.asList("")).stream()
                            .anyMatch(w -> kind(w).equals(what)));
            message.append("\n\nThe smallest model that shows it:\n")
                    .append(entities(least))
                    .append("What is wrong:\n  ")
                    .append(String.join(
                            "\n  ",
                            wrong(p, Arrays.asList(least)).values().iterator().next()));
        }
        throw new AssertionError(message);
    }

    private static String kind(String wrong) {
        return String.join(" ", Arrays.asList(wrong.split(" ")).subList(0, Math.min(4, wrong.split(" ").length)));
    }

    private static String entities(ColumnModel m) {
        String yaml = m.yaml("", false);
        return yaml.substring(yaml.indexOf("entity:\n"));
    }

    /** What is wrong with each of the models, of those with something wrong. */
    private static Map<ColumnModel, List<String>> wrong(String[] p, List<ColumnModel> models) throws Exception {
        Map<ColumnModel, List<String>> out = new LinkedHashMap<ColumnModel, List<String>>();
        try (BuiltProject project = new BuiltProject(p[0], p[1], p[2])) {
            project.set("elasticore.ddl.databases", "h2").set("elasticore.publisher.rules.add", "ossie-export");
            project.set("elasticore.ddl.comments", "true");
            for (int i = 0; i < models.size(); i++) {
                project.domain("d" + i, p[3], models.get(i).yaml(i, !p[0].equals("layered")));
            }
            try (TestDatabase db = new TestDatabase()) {
                try {
                    project.build();
                    db.run(project.text("src/main/resources/db/schema-h2.sql"));
                } catch (Exception | AssertionError e) {
                    // Which of them it is: each alone.
                    if (models.size() == 1) out.put(models.get(0), Arrays.asList(String.valueOf(e)));
                    else for (ColumnModel m : models) out.putAll(wrong(p, Arrays.asList(m)));
                    if (out.isEmpty()) throw e;
                    return out;
                }
                String schema = project.text("src/main/resources/blueprint/schema.yml");
                JsonNode semantic = new ObjectMapper(new YAMLFactory())
                        .readTree(project.text("src/main/resources/blueprint/semantic_model.yml"));
                // Kotlin over JPA is read by the DDL alone.
                boolean read = p[1].equals("java") || p[2].equals("mybatis");
                Map<String, WrittenColumns.Rows> written =
                        read ? WrittenColumns.of(project.dir, p[2]) : new HashMap<String, WrittenColumns.Rows>();
                for (int i = 0; i < models.size(); i++) {
                    List<String> found = new ArrayList<String>();
                    if (read) code(project, p, written.get("Member" + i), "Member" + i, models.get(i), found);
                    tables(db, "member" + i, models.get(i), found);
                    documents(schema, semantic, "Member" + i, models.get(i), found);
                    if (!found.isEmpty()) out.put(models.get(i), found);
                }
            }
        }
        return out;
    }

    private static void code(
            BuiltProject project,
            String[] p,
            WrittenColumns.Rows rows,
            String entity,
            ColumnModel m,
            List<String> found)
            throws Exception {
        Map<String, String> expected = m.columns();
        Map<String, String> written = rows == null ? new HashMap<String, String>() : rows.columns;
        for (Map.Entry<String, String> f : expected.entrySet()) {
            String column = written.get(f.getKey());
            if (!f.getValue().equals(column)) found.add(differs("the code", f.getKey(), column, f.getValue()));
        }
        if (p[2].equals("mybatis")) {
            for (String[] s : WrittenColumns.statements(project.dir, entity)) {
                String column = expected.get(s[1]);
                if (s[1].equals("memberId")) column = "member_id";
                if (column != null && !column.equals(s[2]))
                    found.add(differs("the mapper's " + s[0], s[1], s[2], column));
            }
        }
    }

    private static String differs(String where, String field, String has, String expected) {
        return where + " keeps " + field + " in " + has + ", the DSL says " + expected;
    }

    private static void tables(TestDatabase db, String table, ColumnModel m, List<String> found) throws Exception {
        Map<String, String> made = db.columns(table);
        Map<String, String> types = m.types();
        Set<String> expected = new TreeSet<String>(types.keySet());
        expected.add("member_id");
        same("the table of the DDL", made.keySet(), expected, found);
        for (Map.Entry<String, String> t : types.entrySet()) {
            String type = made.get(t.getKey());
            if (type != null && t.getValue() != null && !type.equals(t.getValue()))
                found.add("the DDL makes " + t.getKey() + " a " + type + ", its field is a " + t.getValue());
        }
        Set<String> required = m.required();
        required.add("member_id");
        if (!db.required(table).equals(required))
            found.add("the DDL makes " + db.required(table) + " NOT NULL, the fields that write them say " + required);
        Map<String, String> labels = m.labels();
        if (!db.comments(table).equals(labels))
            found.add("the DDL says of its columns " + db.comments(table) + ", the DSL " + labels);
        for (String column : m.indexed()) {
            if (!db.indexes(table).contains(Arrays.asList(column)))
                found.add("the DDL has no index on " + column + ": " + db.indexes(table));
        }
    }

    private static void documents(String schema, JsonNode semantic, String entity, ColumnModel m, List<String> found) {
        Matcher part = Pattern.compile("(?ms)^  " + entity + ":\n(.*?)(?=^  \\w+:|\\z)")
                .matcher(schema);
        if (!part.find()) {
            found.add("schema.yml has no " + entity);
            return;
        }
        Matcher line = Pattern.compile("(?m)^      (\\w+): .*?@Column\\(name = \"([^\"]+)\"")
                .matcher(part.group(1));
        Map<String, String> listed = new LinkedHashMap<String, String>();
        while (line.find()) listed.put(line.group(1), WrittenColumns.snake(line.group(2)));
        Set<String> expected = new TreeSet<String>(m.columns().values());
        expected.add("member_id");
        for (Map.Entry<String, String> f : m.columns().entrySet()) {
            if (f.getKey().contains(".")) continue;
            // Without a name there the column is the field's own.
            String said = listed.containsKey(f.getKey()) ? listed.get(f.getKey()) : WrittenColumns.snake(f.getKey());
            if (!said.equals(f.getValue())) found.add(differs("schema.yml", f.getKey(), said, f.getValue()));
        }
        for (JsonNode dataset : semantic.path("datasets")) {
            if (!dataset.path("name").asText().equals(entity)) continue;
            Set<String> columns = new TreeSet<String>();
            for (JsonNode field : dataset.path("fields")) {
                String sql = field.path("expression").path("sql").asText();
                columns.add(WrittenColumns.snake(sql.replace("\"", "")));
            }
            same("the semantic model", columns, expected, found);
            return;
        }
        found.add("the semantic model has no dataset " + entity);
    }

    private static void same(String where, Collection<String> has, Set<String> expected, List<String> found) {
        Set<String> more = new TreeSet<String>(has);
        more.removeAll(expected);
        Set<String> less = new TreeSet<String>(expected);
        less.removeAll(has);
        if (!more.isEmpty() || !less.isEmpty())
            found.add(where + " has columns the DSL does not name " + more + ", and not " + less);
    }
}
