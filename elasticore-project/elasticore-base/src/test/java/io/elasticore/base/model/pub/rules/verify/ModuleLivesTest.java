package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * One life of a project of three modules, lived twice. In the one every build has all the modules; in the other some are
 * left out now and then, as mvn -pl or a part of a Gradle build does. The same changes of the DSL go into both, the same
 * edits of generated classes, and domains that move to another module. After a last build of everything the two have to be
 * the same: every file, the base of the merge, the state of the migrations. Lives at random; Seeds has the line for one.
 */
@Nightly
class ModuleLivesTest {

    private static final List<String> MODULES = Arrays.asList("core", "app", "batch");
    private static final String[] TYPES = {"string(20)", "int", "date", "money", "boolean"};
    private static final String[] NAMES = {"note", "label", "count", "visitDay", "price", "open", "code", "rank"};
    private static final String[] ENTITIES = {"Stock", "Member", "Order", "Shelf", "Visit", "Ticket"};

    /** The DSL as it is at a step: domain, entity, field, type. */
    private static final class World {
        final Map<String, String> moduleOf = new TreeMap<String, String>();
        final Map<String, Map<String, Map<String, String>>> domains =
                new TreeMap<String, Map<String, Map<String, String>>>();

        String domainOf(String entity) {
            for (Map.Entry<String, Map<String, Map<String, String>>> d : domains.entrySet())
                if (d.getValue().containsKey(entity)) return d.getKey();
            return null;
        }

        /** The other modules whose entities a module's refer to. */
        Set<String> needs(String module) {
            Set<String> out = new TreeSet<String>();
            for (Map.Entry<String, Map<String, Map<String, String>>> d : domains.entrySet()) {
                if (!moduleOf.get(d.getKey()).equals(module)) continue;
                for (Map<String, String> fields : d.getValue().values()) {
                    String to = domainOf(String.valueOf(fields.get("owner")));
                    if (to != null) out.add(moduleOf.get(to));
                }
            }
            out.remove(module);
            return out;
        }

        boolean refersTo(String entity) {
            return domains.values().stream()
                    .anyMatch(d -> d.values().stream().anyMatch(f -> entity.equals(f.get("owner"))));
        }
    }

    /** One change: "field Order3 note int". One that no longer fits, in a life made smaller, does nothing. */
    private static void apply(World w, String change) {
        String[] c = change.split(" ");
        String domain = c.length > 1 ? w.domainOf(c[1]) : null;
        Map<String, String> fields =
                domain == null ? null : w.domains.get(domain).get(c[1]);
        if (c[0].equals("domain") && !w.domains.containsKey(c[1])) {
            w.moduleOf.put(c[1], c[2]);
            w.domains.put(c[1], new TreeMap<String, Map<String, String>>());
        }
        if (c[0].equals("entity") && w.domains.containsKey(c[2])) {
            Map<String, String> of = new TreeMap<String, String>();
            of.put(c[3], c[4]);
            w.domains.get(c[2]).put(c[1], of);
        }
        if (c[0].equals("move") && w.moduleOf.containsKey(c[1])) w.moduleOf.put(c[1], c[2]);
        if (fields == null) return;
        if (c[0].equals("field")) fields.put(c[2], c[3]);
        if (c[0].equals("owner") && w.domainOf(c[2]) != null) fields.put("owner", c[2]);
        if (c[0].equals("drop") && fields.size() > 1) fields.remove(c[2]);
        if (c[0].equals("gone") && w.domains.get(domain).size() > 1 && !w.refersTo(c[1]))
            w.domains.get(domain).remove(c[1]);
    }

    /** What happens before a build, and which modules the build of the second project leaves out. */
    private static final class Step {
        final List<String> changes = new ArrayList<String>();
        final Set<String> leftOut = new TreeSet<String>();

        Step copy() {
            Step s = new Step();
            s.changes.addAll(changes);
            s.leftOut.addAll(leftOut);
            return s;
        }

        @Override
        public String toString() {
            return changes + (leftOut.isEmpty() ? "" : ", built without " + leftOut);
        }
    }

    private static final class Life {
        String mode;
        String architecture;
        String language;
        String config = "";
        boolean flyway;

        /** The controllers of one domain go to the module core. */
        boolean redirect;

        /** One domain has a database of its own. */
        boolean separate;

        final List<Step> steps = new ArrayList<Step>();

        Life with(List<Step> other) {
            Life l = new Life();
            l.mode = mode;
            l.architecture = architecture;
            l.language = language;
            l.config = config;
            l.flyway = flyway;
            l.redirect = redirect;
            l.separate = separate;
            l.steps.addAll(other);
            return l;
        }

        @Override
        public String toString() {
            StringBuilder out = new StringBuilder(mode + " " + architecture + " " + language
                    + (config.isEmpty() ? "" : ", mapping: xml") + (flyway ? ", migrations" : ", no migrations")
                    + (redirect ? ", the controllers of job in core" : "")
                    + (separate ? ", job in a database of its own" : ""));
            for (int i = 0; i < steps.size(); i++)
                out.append("\n  step ").append(i + 1).append(": ").append(steps.get(i));
            return out.toString();
        }
    }

    private static Life random(long seed) {
        Random r = new Random(seed * 41);
        Life life = new Life();
        life.mode = r.nextInt(3) == 0 ? "mybatis" : "jpa";
        life.architecture = one(r, "layered", "ddd", "hexagonal");
        life.language = one(r, "java", "java", "kotlin");
        life.flyway = r.nextInt(4) > 0;
        life.redirect = r.nextInt(5) < 2;
        life.separate = r.nextInt(3) == 0;
        if (life.mode.equals("jpa")
                && life.language.equals("java")
                && !life.architecture.equals("layered")
                && r.nextBoolean()) life.config = "    mapping: xml\n";
        World w = new World();
        int[] number = {0};
        int steps = 4 + r.nextInt(3);
        for (int i = 0; i < steps; i++) {
            Step s = new Step();
            if (i == 0) {
                for (String[] d : new String[][] {{"base", "core"}, {"shop", "app"}, {"job", "batch"}}) {
                    s.changes.add("domain " + d[0] + " " + d[1]);
                    s.changes.add(entity(r, d[0], number));
                    if (r.nextBoolean()) s.changes.add(entity(r, d[0], number));
                }
            } else {
                for (int k = r.nextInt(3); k >= 0; k--) s.changes.add(change(r, w, number, s));
                if (r.nextInt(10) < 7) s.changes.add("edit " + r.nextInt(100));
                if (r.nextBoolean()) {
                    String domain = any(r, w.domains.keySet());
                    String to = any(r, MODULES);
                    // Where the controllers of a domain are written, the domain itself is not.
                    if (!(life.redirect && domain.equals("job") && to.equals("core")))
                        s.changes.add("move " + domain + " " + to);
                }
                for (String m : MODULES) if (r.nextInt(3) == 0 && s.leftOut.size() < 2) s.leftOut.add(m);
            }
            for (String c : s.changes) apply(w, c);
            life.steps.add(s);
        }
        return life;
    }

    private static String entity(Random r, String domain, int[] number) {
        return "entity " + one(r, ENTITIES) + ++number[0] + " " + domain + " " + one(r, NAMES) + " " + one(r, TYPES);
    }

    private static String change(Random r, World w, int[] number, Step s) {
        String domain = any(r, w.domains.keySet());
        String entity = any(r, w.domains.get(domain).keySet());
        int what = r.nextInt(7);
        if (what == 2) return entity(r, domain, number);
        if (what == 3)
            return "drop " + entity + " "
                    + any(r, w.domains.get(domain).get(entity).keySet());
        if (what == 4) return "gone " + entity;
        if (what == 5) {
            // To an entity of a module before its own, as a build file has them depend on each other.
            Set<String> before = new TreeSet<String>();
            for (String d : w.domains.keySet()) {
                if (MODULES.indexOf(w.moduleOf.get(d)) < MODULES.indexOf(w.moduleOf.get(domain)))
                    before.addAll(w.domains.get(d).keySet());
            }
            if (!before.isEmpty()) return "owner " + entity + " " + any(r, before);
        }
        if (what == 6) {
            String extra = "extra" + ++number[0];
            s.changes.add("domain " + extra + " " + any(r, MODULES));
            return entity(r, extra, number);
        }
        return "field " + entity + " " + one(r, NAMES) + " " + one(r, TYPES);
    }

    private static String one(Random r, String... of) {
        return of[r.nextInt(of.length)];
    }

    private static String any(Random r, java.util.Collection<String> of) {
        return new ArrayList<String>(of).get(r.nextInt(of.size()));
    }

    @TestFactory
    @DisplayName(
            "a build that leaves modules out changes nothing but the time: after a whole one the project is the same")
    Stream<DynamicTest> livedTwice() {
        return Seeds.of(20).stream().map(seed -> {
            Life life = random(seed);
            String title = "seed " + seed + ", " + life.steps.size() + " steps, " + life.mode + " " + life.architecture
                    + " " + life.language;
            return dynamicTest(title, () -> {
                List<String> wrong = live(life);
                if (wrong.isEmpty()) return;
                String what = kind(wrong.get(0));
                Life least = Shrunk.of(
                        life, ModuleLivesTest::smaller, l -> live(l).stream().anyMatch(x -> kind(x).equals(what)));
                throw new AssertionError(title + ": the project is another one where modules were left out. Again: "
                        + Seeds.again(seed, ModuleLivesTest.class) + "\nThe smallest life that shows it: " + least
                        + "\nWhat is wrong:\n  " + String.join("\n  ", live(least)));
            });
        });
    }

    private static String kind(String wrong) {
        return wrong.substring(0, wrong.indexOf(':'));
    }

    private static List<Life> smaller(Life life) {
        List<Life> out = new ArrayList<Life>();
        for (int i = life.steps.size() - 1; i > 0; i--) {
            List<Step> steps = copy(life.steps);
            steps.remove(i);
            out.add(life.with(steps));
        }
        for (int i = life.steps.size() - 1; i >= 0; i--) {
            for (int c = life.steps.get(i).changes.size() - 1; c >= 0; c--) {
                if (life.steps.get(i).changes.get(c).startsWith("domain ")) continue;
                List<Step> steps = copy(life.steps);
                steps.get(i).changes.remove(c);
                out.add(life.with(steps));
            }
            for (String module : life.steps.get(i).leftOut) {
                List<Step> steps = copy(life.steps);
                steps.get(i).leftOut.remove(module);
                out.add(life.with(steps));
            }
        }
        return out;
    }

    private static List<Step> copy(List<Step> steps) {
        return steps.stream().map(Step::copy).collect(Collectors.toList());
    }

    /** Lives it in both projects: what is not the same at the end. */
    private static List<String> live(Life life) throws Exception {
        List<String> wrong = new ArrayList<String>();
        World w = new World();
        try (BuiltProject whole = project(life);
                BuiltProject parts = project(life)) {
            List<String> edits = new ArrayList<String>();
            for (int i = 0; i < life.steps.size(); i++) {
                Step step = life.steps.get(i);
                Map<String, String> before = new TreeMap<String, String>(w.moduleOf);
                for (String c : step.changes) {
                    if (!c.startsWith("edit ")) apply(w, c);
                    else if (i > 0) edit(Integer.parseInt(c.substring(5)), i, life.language, edits, whole, parts);
                }
                for (BuiltProject p : Arrays.asList(whole, parts)) write(p, w, before, life);
                String failed = build(whole, MODULES, i + 1);
                if (failed == null) failed = build(parts, built(w, step.leftOut), i + 1);
                if (failed != null) {
                    wrong.add("a build fails: at step " + (i + 1) + "\n" + failed);
                    return wrong;
                }
            }
            for (int last = 20; last < 22; last++) {
                for (BuiltProject p : Arrays.asList(whole, parts)) {
                    String failed = build(p, MODULES, last);
                    if (failed != null) wrong.add("the last build fails: " + failed);
                }
            }
            Map<String, String> a = files(whole);
            Map<String, String> b = files(parts);
            Set<String> names = new TreeSet<String>(a.keySet());
            names.addAll(b.keySet());
            for (String f : names) {
                if (!a.containsKey(f)) wrong.add("a file too many: " + f);
                else if (!b.containsKey(f)) wrong.add("a file missing: " + f);
                else if (!a.get(f).equals(b.get(f)))
                    wrong.add("a file differs: " + f + "\n" + difference(a.get(f), b.get(f)));
            }
            for (String method : edits) {
                int times = times(b, method);
                if (times != times(a, method) || times > 1)
                    wrong.add("an edit is lost or doubled: " + method + " is there " + times + " times, and "
                            + times(a, method) + " where every build had all modules");
            }
            if (life.flyway) for (BuiltProject p : Arrays.asList(whole, parts)) migrate(p, wrong);
        }
        return wrong;
    }

    private static BuiltProject project(Life life) throws IOException {
        BuiltProject p = new BuiltProject(life.architecture, life.language, life.mode);
        p.set("elasticore.publisher.rules.add", "ossie-export").set("elasticore.ddl.databases", "h2");
        if (life.flyway) p.set("elasticore.ddl.migration", "flyway");
        return p;
    }

    /** Those that are built: a module goes with the ones that need it, and one with a domain is left. */
    private static List<String> built(World w, Set<String> leftOut) {
        List<String> modules = new ArrayList<String>(MODULES);
        for (String out : leftOut) {
            List<String> rest = new ArrayList<String>(modules);
            rest.remove(out);
            if (rest.stream().allMatch(m -> rest.containsAll(w.needs(m)))
                    && rest.stream().anyMatch(w.moduleOf::containsValue)) modules = rest;
        }
        return modules;
    }

    private static String build(BuiltProject p, List<String> modules, int step) throws Exception {
        p.set(
                "elasticore.modules",
                modules.stream().map(m -> new File(p.dir, m).getPath()).collect(Collectors.joining(",")));
        p.set("elasticore.ddl.now", String.format("202601%02d000000", step));
        try {
            return p.run(CheckedRun::run) == 0 ? null : p.said();
        } catch (AssertionError e) {
            return e.getMessage();
        }
    }

    private static void write(BuiltProject p, World w, Map<String, String> before, Life life) throws IOException {
        for (Map.Entry<String, String> d : before.entrySet()) {
            if (w.moduleOf.get(d.getKey()).equals(d.getValue())) continue;
            Path from = new File(p.dir, folder(d.getValue(), d.getKey())).toPath();
            Path to = new File(p.dir, folder(w.moduleOf.get(d.getKey()), d.getKey())).toPath();
            Files.createDirectories(to.getParent());
            Files.move(from, to);
        }
        for (Map.Entry<String, Map<String, Map<String, String>>> d : w.domains.entrySet()) {
            String name = d.getKey();
            boolean job = name.equals("job");
            String folder = folder(w.moduleOf.get(name), name);
            p.write(
                    folder + "/env.yml",
                    "elasticore:\n  enable: true\n  config:\n    domainName: " + name
                            + "\n    framework: springboot\n    mode: " + life.mode + "\n    j2ee: jakarta\n"
                            + (life.separate && job ? "    ddl:\n      separate: true\n" : "") + life.config
                            + "  namespace:\n    base: io.acme." + name + "\n"
                            + (life.redirect && job ? "    control: core://io.acme.job.web\n" : ""));
            StringBuilder model = new StringBuilder("entity:\n");
            for (Map.Entry<String, Map<String, String>> e : d.getValue().entrySet()) {
                String id =
                        Character.toLowerCase(e.getKey().charAt(0)) + e.getKey().substring(1) + "Id";
                model.append("  ")
                        .append(e.getKey())
                        .append(":\n    meta: entity @dto @expose(20)\n    fields:\n      ");
                model.append(id).append(": long @id @sequence\n");
                for (Map.Entry<String, String> f : e.getValue().entrySet()) {
                    model.append("      ").append(f.getKey()).append(": ").append(f.getValue());
                    model.append(f.getKey().equals("owner") ? " @ManyToOne\n" : "\n");
                }
            }
            p.write(folder + "/model/model.yml", model.toString());
        }
    }

    private static String folder(String module, String domain) {
        return module + "/src/main/resources/blueprint/" + domain;
    }

    /** A method of the developer's in the same generated service of both. */
    private static void edit(
            int which, int step, String language, List<String> edits, BuiltProject whole, BuiltProject parts)
            throws IOException {
        String end = language.equals("kotlin") ? "Service.kt" : "Service.java";
        List<String> both = new ArrayList<String>();
        Map<String, String> in = files(parts);
        for (String f : files(whole).keySet())
            if (f.endsWith(end) && !f.startsWith(BASE) && in.containsKey(f)) both.add(f);
        if (both.isEmpty()) return;
        String file = both.get(which % both.size());
        String name = "mine" + step + "(";
        String method = language.equals("kotlin")
                ? "    fun " + name + "): Int = " + step + "\n"
                : "    public int " + name + ") {\n        return " + step + ";\n    }\n";
        for (BuiltProject p : Arrays.asList(whole, parts)) {
            String text = p.text(file).trim();
            // A Kotlin class may have no body yet.
            int close = text.endsWith("}") ? text.lastIndexOf('}') : -1;
            p.write(file, (close < 0 ? text + " {\n" : text.substring(0, close)) + method + "}\n");
        }
        edits.add(name);
    }

    private static int times(Map<String, String> files, String method) {
        int n = 0;
        for (Map.Entry<String, String> f : files.entrySet()) {
            if (f.getKey().startsWith(BASE)) continue;
            Matcher m = Pattern.compile("\\b" + Pattern.quote(method)).matcher(f.getValue());
            while (m.find()) n++;
        }
        return n;
    }

    private static final String BASE = "the merge base: ";

    /** Every file, and those of the merge base; without the guides, the logs and the migrations, whose names tell the build. */
    private static Map<String, String> files(BuiltProject p) throws IOException {
        Map<String, String> out = new TreeMap<String, String>();
        List<Path> all;
        try (Stream<Path> walk = Files.walk(p.dir.toPath())) {
            all = walk.filter(Files::isRegularFile).collect(Collectors.toList());
        }
        for (Path f : all) {
            String name = p.dir.toPath().relativize(f).toString().replace('\\', '/');
            if (name.matches("(.*/)?build/.*|.*/migration/h2/.*|.*(-guide|history)\\.md")) continue;
            if (name.endsWith(".zip")) {
                try (ZipFile zip = new ZipFile(f.toFile())) {
                    for (ZipEntry e : Collections.list(zip.entries()))
                        out.put(BASE + e.getName(), text(zip.getInputStream(e)));
                }
                continue;
            }
            String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8).replace("\r\n", "\n");
            if (name.endsWith("schema-state.json")) {
                ObjectNode state = (ObjectNode) new ObjectMapper().readTree(text);
                state.remove(Arrays.asList("version", "last", "migration", "written"));
                text = state.toString();
            }
            out.put(name, text.replace(p.dir.getName(), "the project"));
        }
        return out;
    }

    private static String text(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] part = new byte[8192];
        for (int n = in.read(part); n > 0; n = in.read(part)) out.write(part, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String difference(String whole, String parts) {
        List<String> a = Arrays.asList(whole.split("\n"));
        List<String> b = Arrays.asList(parts.split("\n"));
        StringBuilder out = new StringBuilder();
        a.stream().filter(l -> !b.contains(l)).limit(4).forEach(l -> out.append("      not there: ")
                .append(cut(l)));
        b.stream().filter(l -> !a.contains(l)).limit(4).forEach(l -> out.append("      too many:  ")
                .append(cut(l)));
        return out.length() == 0 ? "      the same lines, another order or number of them" : out.toString();
    }

    private static String cut(String line) {
        return (line.length() > 300 ? line.substring(0, 300) + "..." : line) + "\n";
    }

    /** The migrations of a project in their order: they run, and none makes a table again. */
    private static void migrate(BuiltProject p, List<String> wrong) throws Exception {
        Map<String, String> migrations = new TreeMap<String, String>();
        for (Map.Entry<String, String> f : p.texts("").entrySet()) {
            if (f.getKey().matches(".*/V\\d+__[^/]*\\.sql") && !f.getKey().matches("(.*/)?build/.*"))
                migrations.put(f.getKey().replaceAll(".*/", "") + " " + f.getKey(), f.getValue());
        }
        Set<String> made = new TreeSet<String>();
        try (TestDatabase db = new TestDatabase()) {
            for (Map.Entry<String, String> f : migrations.entrySet()) {
                Matcher m = Pattern.compile("(?m)^CREATE TABLE (\\w+)").matcher(f.getValue());
                while (m.find()) if (!made.add(m.group(1))) wrong.add("a table is made twice: " + m.group(1));
                try {
                    db.run(f.getValue());
                } catch (SQLException e) {
                    wrong.add("a migration fails: " + f.getKey() + " "
                            + e.getMessage().replaceAll("\\s+", " "));
                }
            }
        }
    }
}
