package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * Projects that begin with the last release and go on with this generator: it builds the same models, then each after
 * an edit, twice. The migrations are run over rows (MigrationHistory): a field keeps its value while the DSL keeps its
 * column, and the tables end as those of a new database. Models and edits at random; Seeds has the line for one again.
 */
class RandomHistoriesTest {

    /** Histories to a project, a domain each. */
    private static final int HISTORIES = 10;

    /** The builds of a history: the release's, this generator's of the same model, and one after each edit. */
    private static final int BUILDS = 4;

    private static final String[][] PROJECTS = {
        {"layered", "java", "jpa", ""},
        {"hexagonal", "java", "jpa", "    mapping: xml\n"},
        {"layered", "java", "mybatis", ""},
        {"ddd", "kotlin", "mybatis", ""}
    };

    @TestFactory
    @DisplayName(
            "rows of the last release keep their values through the upgrade and two edits, and the tables are those of a new database")
    Stream<DynamicTest> rowsKeepTheirValues() throws Exception {
        ReleasedGenerator.get();
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        for (long seed : Seeds.of(1)) {
            for (String[] p : PROJECTS) {
                String project = p[2] + " " + p[0] + " " + p[1] + (p[3].isEmpty() ? "" : ", mapping: xml");
                tests.add(dynamicTest(
                        "seed " + seed + ", " + HISTORIES + " histories, " + project, () -> check(seed, project, p)));
            }
        }
        return tests.stream();
    }

    private static void check(long seed, String project, String[] p) throws Exception {
        Random random = new Random(seed * 37 + project.hashCode());
        List<ColumnModel> first = new ArrayList<ColumnModel>();
        for (int i = 0; i < 2 * HISTORIES; i++) first.add(ColumnModel.random(random, p[2]));
        List<List<ColumnModel>> histories = new ArrayList<List<ColumnModel>>();
        for (ColumnModel m : released(p, first).subList(0, HISTORIES)) {
            List<ColumnModel> history = new ArrayList<ColumnModel>(Arrays.asList(m, m));
            while (history.size() < BUILDS)
                history.add(history.get(history.size() - 1).edited(random));
            histories.add(history);
        }
        List<String> all = wrong(p, histories);
        if (all.isEmpty()) return;
        StringBuilder message = new StringBuilder("Histories of seed " + seed + ", " + project
                + ", lose a value or end with other tables. Again: " + Seeds.again(seed, RandomHistoriesTest.class));
        int shown = 0;
        for (List<ColumnModel> history : histories) {
            List<String> wrong = wrong(p, Arrays.asList(history));
            if (wrong.isEmpty() || shown++ == 3) continue;
            String what = kind(wrong.get(0));
            List<ColumnModel> least = Shrunk.of(
                    history, RandomHistoriesTest::smaller, smaller -> wrong(p, Arrays.asList(smaller)).stream()
                            .anyMatch(w -> kind(w).equals(what)));
            message.append("\n\nThe smallest history that shows it:\n").append(told(least));
            message.append("What is wrong:\n  ").append(String.join("\n  ", wrong(p, Arrays.asList(least))));
        }
        // Not one of them alone: what it took all of them for.
        if (shown == 0) message.append("\n\nOnly together:\n  ").append(String.join("\n  ", all));
        throw new AssertionError(message);
    }

    /**
     * The models as the last release can have them. It may keep a field in another column than this generator: without
     * those whose fields share one there, and without an @Index on a column that is not there.
     */
    private static List<ColumnModel> released(String[] p, List<ColumnModel> models) throws Exception {
        try (BuiltProject project = new BuiltProject(p[0], p[1], p[2])) {
            domains(project, p, models);
            project.build(ReleasedGenerator.get());
            Map<String, WrittenColumns.Rows> rows = WrittenColumns.of(project.dir, p[2]);
            List<ColumnModel> out = new ArrayList<ColumnModel>();
            for (int i = 0; i < models.size(); i++) {
                ColumnModel m = models.get(i);
                WrittenColumns.Rows there = rows.get("Member" + i);
                if (there.ambiguous()) continue;
                for (String index : m.indexes()) {
                    if (!there.columns.containsValue(WrittenColumns.snake(index))) m = m.without("index:" + index);
                }
                out.add(m);
            }
            return out;
        }
    }

    private static void domains(BuiltProject project, String[] p, List<ColumnModel> models) throws Exception {
        for (int i = 0; i < models.size(); i++)
            project.domain("d" + i, p[3], models.get(i).yaml(i, !p[0].equals("layered")));
    }

    /** What is wrong without the names in it: "migration fails", "had the value". */
    private static String kind(String wrong) {
        if (wrong.startsWith("the first build")) return "the first build";
        for (String kind : new String[] {
            "fails on tables without",
            "fails on tables with",
            "had the value",
            "end with another table",
            "ended with",
            "no row of",
            "two fields in one"
        }) if (wrong.contains(kind)) return kind;
        return wrong;
    }

    /** A build less, or a part less in each of the models. */
    private static List<List<ColumnModel>> smaller(List<ColumnModel> history) {
        List<List<ColumnModel>> out = new ArrayList<List<ColumnModel>>();
        for (int i = history.size() - 1; i > 0 && history.size() > 2; i--) {
            List<ColumnModel> less = new ArrayList<ColumnModel>(history);
            less.remove(i);
            out.add(less);
        }
        Set<String> parts = new LinkedHashSet<String>();
        for (ColumnModel m : history) parts.addAll(m.parts());
        for (String part : parts) {
            List<ColumnModel> less = new ArrayList<ColumnModel>();
            for (ColumnModel m : history) less.add(m.without(part));
            if (!less.contains(null)) out.add(less);
        }
        return out;
    }

    private static String told(List<ColumnModel> history) {
        StringBuilder out = new StringBuilder();
        String before = "";
        for (int i = 0; i < history.size(); i++) {
            String yaml = history.get(i).yaml("", false);
            yaml = yaml.substring(yaml.indexOf("entity:\n"));
            out.append(
                    i == 0
                            ? "build 1, by the last release:\n"
                            : "build " + (i + 1) + ", by this generator:"
                                    + (yaml.equals(before) ? " the same\n" : "\n"));
            if (!yaml.equals(before)) out.append(yaml);
            before = yaml;
        }
        return out.toString();
    }

    private static List<String> wrong(String[] p, List<List<ColumnModel>> histories) throws Exception {
        BuiltProject project = new BuiltProject(p[0], p[1], p[2]);
        try (MigrationHistory life = new MigrationHistory(project)) {
            for (int step = 0; step < histories.get(0).size(); step++) {
                // The fields whose column the DSL has not changed since the build before.
                Map<String, String> before = new LinkedHashMap<String, String>();
                Map<String, String> now = new LinkedHashMap<String, String>();
                List<ColumnModel> models = new ArrayList<ColumnModel>();
                for (int i = 0; i < histories.size(); i++) {
                    ColumnModel m = histories.get(i).get(step);
                    models.add(m);
                    for (Map.Entry<String, String> c : m.columns().entrySet())
                        now.put("Member" + i + "." + c.getKey(), c.getValue());
                    if (step == 0) continue;
                    for (Map.Entry<String, String> c :
                            histories.get(i).get(step - 1).columns().entrySet())
                        before.put("Member" + i + "." + c.getKey(), c.getValue());
                }
                domains(project, p, models);
                life.build(
                        step == 0 ? ReleasedGenerator.get() : CheckedRun::run,
                        field -> now.containsKey(field) && now.get(field).equals(before.get(field)));
            }
            return new ArrayList<String>(life.wrong);
        }
    }
}
