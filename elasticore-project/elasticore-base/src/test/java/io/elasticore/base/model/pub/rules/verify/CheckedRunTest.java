package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The rules every run of the generator in a test is held to (CheckedRun), on logs that keep and that break them. */
class CheckedRunTest {

    private static final String DTO = "    dto          src/main/java/io/acme/dto/OrderKeyDTO.java  ";

    private static List<String> broken(String... lines) {
        return CheckedRun.broken(String.join("\n", lines) + "\n");
    }

    /** The log of a build of these modules. */
    private static List<String> broken(List<File> modules, String... lines) {
        String paths = modules.stream().map(File::getPath).collect(Collectors.joining(","));
        return broken("[elcore3] project   : .\n[elcore3] modules   : " + paths + "\n" + String.join("\n", lines));
    }

    private static void one(String expected, List<String> broken) {
        assertEquals(1, broken.size(), broken.toString());
        assertTrue(broken.get(0).contains(expected), broken.get(0));
    }

    @Test
    @DisplayName("a source file written twice with two texts breaks the rule, and the message has both lines")
    void twoTexts() {
        List<String> broken = broken(DTO + "WROTE", DTO + "WROTE");
        one("one run wrote a source file twice", broken);
        assertEquals(3, broken.get(0).split("\n").length, broken.get(0));
        one("OrderKeyDTO.java  MERGED", broken(DTO + "UNCHANGED", DTO + "MERGED(your edits kept)"));
    }

    @Test
    @DisplayName("two names that differ in case only are one file, whatever the second write says")
    void twoNamesOnWindows() {
        one("orderKeyDTO", broken(DTO + "WROTE", DTO.replace("OrderKey", "orderKey") + "UNCHANGED"));
    }

    @Test
    @DisplayName("the same text again, a file left alone, and other files keep it")
    void whatKeepsIt() {
        assertEquals(Collections.emptyList(), broken(DTO + "WROTE", DTO + "UNCHANGED"));
        assertEquals(Collections.emptyList(), broken(DTO + "WROTE", DTO + "SKIP(user-owned)"));
        assertEquals(Collections.emptyList(), broken(DTO + "WROTE", DTO.replace("OrderKey", "Order") + "WROTE"));
        // The log of a build of Maven has a run for each project it builds.
        String run = "[elcore3] project   : shop";
        assertEquals(Collections.emptyList(), broken(run, DTO + "WROTE", run, DTO + "WROTE"));
    }

    @Test
    @DisplayName("a line that announces a write is none: a class nobody edited, generated again, is written once")
    void anAnnouncedWrite() {
        String announced = DTO + "REGENERATED(owned, never edited)";
        assertEquals(Collections.emptyList(), broken(announced, DTO + "WROTE"));
        one("twice", broken(announced, DTO + "WROTE", DTO + "WROTE"));
        one("twice", broken(DTO + "WROTE", announced, DTO + "WROTE"));
        // The other words are said of a file the run is done with.
        for (String word : new String[] {
            "MERGED(your edits kept)",
            "RENAMED(your edits kept; the runtime's packages, runtimePackages)",
            "KEPT(yours - the DSL's changes to it do not merge)",
            "UNCHANGED(your edits kept)",
            "CONFLICT"
        }) one("twice", broken(DTO + word, DTO + "WROTE"));
    }

    @Test
    @DisplayName("the generator says no word of a file that the rules do not know")
    void theWordsOfTheGenerator() throws Exception {
        String source = new String(
                Files.readAllBytes(
                        new File("src/main/java/io/elasticore/base/model/pub/rules/verify/RulesGenRunner.java")
                                .toPath()),
                StandardCharsets.UTF_8);
        Matcher said =
                Pattern.compile("label \\+ (?:\\([^?;]*\\? )?\"  ([A-Z]+)\\b").matcher(source);
        TreeSet<String> words = new TreeSet<String>();
        while (said.find()) words.add(said.group(1));
        // REMOVED comes behind the path alone, for a file no longer asked for: no line of a write.
        assertEquals(
                "[CONFLICT, ERROR, KEPT, MERGED, REGENERATED, REMOVED, RENAMED, SKIP, UNCHANGED, WROTE]",
                words.toString(),
                "a new word: one that is printed before the write it speaks of goes into CheckedRun.ANNOUNCED");
    }

    @Test
    @DisplayName("each module has a file of its own by one name: the log names it from the module on")
    void aModuleEach() throws Exception {
        try (BuiltProject p = new BuiltProject("layered", "java", "jpa")) {
            List<File> modules = new ArrayList<File>();
            for (String domain : new String[] {"app/shop", "app/crm", "web/desk", "web/crm"}) {
                File module = new File(p.dir, domain.split("/")[0]);
                File env = new File(module, "src/main/resources/blueprint/" + domain.split("/")[1] + "/env.yml");
                assertTrue(env.getParentFile().mkdirs() && env.createNewFile());
                if (!modules.contains(module)) modules.add(module);
            }
            List<String> none = Collections.emptyList();
            assertEquals(none, broken(modules, "[shop]", DTO + "WROTE", "[desk]", DTO + "WROTE"));
            assertEquals(none, broken(modules, "[shop]", DTO + "WROTE", "[crm]", DTO + "UNCHANGED"));
            // Two domains of one name are of two modules, in the order of the modules.
            assertEquals(none, broken(modules, "[crm]", DTO + "WROTE", "[crm]", DTO + "WROTE"));
            one("OrderKeyDTO", broken(modules, "[shop]", DTO + "WROTE", "[crm]", DTO + "WROTE"));
            one("OrderKeyDTO", broken(modules, "[crm]", "[desk]", DTO + "WROTE", "[crm]", DTO + "WROTE"));
            // A namespace of shop names web, whose own domain writes the same file.
            File file = new File(p.dir, "web/" + DTO.trim().split(" +")[1]);
            assertTrue(file.getParentFile().mkdirs() && file.createNewFile());
            one("OrderKeyDTO", broken(modules, "[shop]", DTO + "WROTE", "[desk]", DTO + "WROTE"));
        }
    }

    @Test
    @DisplayName("a warning that names the class and says that the two are one file is enough")
    void aWarningIsEnough() {
        String warning =
                "model.yml:8: [shop] DTO OrderKeyDTO here and OrderKeyDTO of Order on line 2 are written as one"
                        + " file, io.acme.dto.OrderKeyDTO, and only one of them is left; rename one";
        assertEquals(Collections.emptyList(), broken(DTO + "WROTE", DTO + "WROTE", warning));
        one("twice", broken(DTO + "WROTE", DTO + "WROTE", warning.replace("OrderKeyDTO", "ShelfKeyDTO")));
    }

    @Test
    @DisplayName("the 2.x-compatible output writes the key class of an entity for each of its DTOs, as 2.x did")
    void theKeyClassOf2x() {
        String mode = "[elcore3] mode      : 2.x-compatible - rules v2";
        assertEquals(Collections.emptyList(), broken(mode, DTO + "WROTE", DTO + "WROTE"));
        one("orderKeyDTO", broken(mode, DTO + "WROTE", DTO.replace("OrderKey", "orderKey") + "WROTE"));
        String order = DTO.replace("OrderKey", "Order");
        one("OrderDTO", broken(mode, order + "WROTE", order + "WROTE"));
        one("OrderKeyDTO", broken(mode.replace("2.x-compatible", "v3"), DTO + "WROTE", DTO + "WROTE"));
    }

    @Test
    @DisplayName("a stack trace breaks the rule, and the message has the exception; a sentence with 'at' does not")
    void aStackTrace() {
        List<String> broken = broken(
                "[elcore3] style     : as written",
                "java.lang.IllegalArgumentException: NOT FOUND TBL NAME: Order",
                "\tat io.elasticore.base.model.repo.SqlQueryInfo.initialize(SqlQueryInfo.java:156)",
                "\tat io.elasticore.base.model.loader.FileBasedModelLoader.load(FileBasedModelLoader.java:310)");
        one("NOT FOUND TBL NAME: Order", broken);
        assertEquals(Collections.emptyList(), broken("   look at Order.total (model.yml:3)"));
    }

    /** The generator called, handed on as a method, or named as the main class of a JVM of its own. */
    private static final Pattern PAST = Pattern.compile("RulesGenRunner(?:\\s*(?:\\.|::)\\s*(?:run|main|class)\\b|\")");

    /**
     * The rules themselves, two that run the generator of another version, one that writes no file and asks the rules, and
     * one with a run that has to ask the clock: CheckedRun gives each run a time of its own.
     */
    private static final List<String> MAY = Arrays.asList(
            "CheckedRun.java",
            "CheckedRunTest.java",
            "ReleasedGenerator.java",
            "NestedRowsOffTest.java",
            "RunsOfOneProjectTest.java",
            "WordProbes.java");

    @Test
    @DisplayName(
            "every test of every module runs the generator through CheckedRun: the models of all of them are cases of the rules")
    void everyTest() throws Exception {
        for (String way : new String[] {
            "code = RulesGenRunner.run(new String[0]);",
            "RulesGenRunner.main(args);",
            "RulesGenRunner\n        .run(args)",
            "build(RulesGenRunner::run)",
            "import static io.elasticore.base.model.pub.rules.verify.RulesGenRunner.run;",
            "generate(project, RulesGenRunner.class.getName())",
            "command.add(\"io.elasticore.base.model.pub.rules.verify.RulesGenRunner\");"
        }) assertTrue(PAST.matcher(way).find(), way);
        assertFalse(PAST.matcher("RulesGenRunner.runOf(x); /** What RulesGenRunner writes. */")
                .find());
        File[] modules = new File("..").listFiles(File::isDirectory);
        assertTrue(modules != null && modules.length > 5, "runs from the elasticore-base directory");
        List<String> past = new ArrayList<String>();
        for (File module : modules) {
            for (String part : new String[] {"src/test/java", "src/test/kotlin", "tests"}) {
                Path root = new File(module, part).toPath();
                if (!Files.isDirectory(root)) continue;
                List<Path> sources;
                try (Stream<Path> all = Files.walk(root)) {
                    sources = all.filter(f -> f.toString().matches(".*\\.(java|kt)"))
                            .collect(Collectors.toList());
                }
                for (Path f : sources) {
                    String name = f.getFileName().toString();
                    String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                    if (!MAY.contains(name) && PAST.matcher(text).find()) past.add(module.getName() + "/" + name);
                }
            }
        }
        Collections.sort(past);
        assertEquals(
                Collections.emptyList(),
                past,
                "these run RulesGenRunner itself: write CheckedRun.run(), CheckedRun.main() for a model that has to pass,"
                        + " and CheckedRun as the main class of a JVM. Another module has the class with"
                        + " testImplementation files(project(':elasticore-project:elasticore-base').sourceSets.test.output.classesDirs)");
    }

    @Test
    @DisplayName("a model that is refused is an error of the test that says it passes, and the JVM goes on")
    void aRefusal() throws Exception {
        BuiltProject.Generator main = () -> {
            CheckedRun.main(new String[0]);
            return 0;
        };
        String shop = "enumeration:\n  Mood:\n    meta: enum @db(code)\n    fields:\n      code: string(1)\n    enum:\n"
                + "      GOOD: G\n";
        try (BuiltProject p = new BuiltProject("layered", "java", "jpa")) {
            assertEquals(0, p.domain("shop", "", shop).run(main), p.log);
            p.domain("shop", "", shop.replace("GOOD: G", "GOOD: TOO"));
            AssertionError refused = assertThrows(AssertionError.class, () -> p.run(main));
            assertTrue(refused.getMessage().contains("GOOD: TOO"), refused.getMessage());
        }
    }

    @Test
    @DisplayName("each run has a second of its own, however quick the machine: no two migrations of one version")
    void aSecondOfItsOwn() {
        List<String> versions = new ArrayList<String>();
        for (int i = 0; i < 5; i++) versions.add(CheckedRun.nextSecond());
        assertEquals(new ArrayList<String>(new TreeSet<String>(versions)), versions);
    }

    @Test
    @DisplayName("a run of several modules leaves the project the test has, whose second build is of all of them")
    void theProjectAfterModules() throws Exception {
        String[] after = new String[1];
        try (BuiltProject p = new BuiltProject("layered", "java", "jpa")) {
            for (String module : new String[] {"app", "web"}) {
                String blueprint = module + "/src/main/resources/blueprint/" + module;
                p.write(
                        blueprint + "/env.yml",
                        "elasticore:\n  enable: true\n  config:\n    domainName: " + module
                                + "\n    framework: springboot\n    mode: jpa\n    j2ee: jakarta\n"
                                + "  namespace:\n    base: io.acme." + module + "\n");
                p.write(
                        blueprint + "/model/model.yml",
                        "entity:\n  Tag" + module + ":\n    fields:\n      tagId: long @id\n");
            }
            p.set("elasticore.modules", new File(p.dir, "app") + "," + new File(p.dir, "web"));
            p.build(() -> {
                int code = CheckedRun.run();
                after[0] = System.getProperty("elasticore.base.path");
                return code;
            });
            assertEquals(p.dir.getAbsolutePath(), after[0]);
        }
    }

    @Test
    @DisplayName("a run that passes and names no file is no case of the rules, and fails the test that asked for it")
    void aRunThatWritesNowhere() throws Exception {
        // What the generator sets while it asks itself for the code of 2.x: each text is kept, and none is written.
        Field captured = RulesGenRunner.class.getDeclaredField("captured");
        captured.setAccessible(true);
        try (BuiltProject p = new BuiltProject("layered", "java", "jpa")) {
            p.domain("shop", "", "entity:\n  Tag:\n    fields:\n      tagId: long @id\n");
            captured.set(null, new HashMap<String, String>());
            AssertionError nowhere;
            try {
                nowhere = assertThrows(AssertionError.class, () -> p.run(CheckedRun::run));
            } finally {
                captured.set(null, null);
            }
            assertTrue(nowhere.getMessage().contains("named no file"), nowhere.getMessage());
            assertEquals(0, p.run(CheckedRun::run), p.log);
            // Again, where every file is as it was: each is named all the same.
            assertEquals(0, p.run(CheckedRun::run), p.log);
        }
    }

    @Test
    @DisplayName("a run without a rule gives its reason")
    void aReason() {
        assertThrows(IllegalArgumentException.class, () -> CheckedRun.runWithout(CheckedRun.Rule.NO_STACK_TRACE, " "));
    }

    @Test
    @DisplayName("a run without a rule breaks it: the reason goes with the defect it names")
    void aReasonThatIsGone() throws Exception {
        assertFalse(CheckedRun.isKept(CheckedRun.Rule.NO_FILE_TWICE, DTO + "WROTE\n" + DTO + "WROTE"));
        assertTrue(CheckedRun.isKept(CheckedRun.Rule.NO_FILE_TWICE, DTO + "WROTE"));
        assertFalse(CheckedRun.isKept(CheckedRun.Rule.SECOND_BUILD_CHANGES_NOTHING, DTO + "WROTE"));
        BuiltProject.Generator without =
                () -> CheckedRun.runWithout(CheckedRun.Rule.NO_FILE_TWICE, "a defect that is fixed");
        try (BuiltProject p = new BuiltProject("layered", "java", "jpa")) {
            p.domain("shop", "", "entity:\n  Tag:\n    fields:\n      tagId: long @id\n");
            AssertionError kept = assertThrows(AssertionError.class, () -> p.run(without));
            assertTrue(kept.getMessage().contains("this run keeps NO_FILE_TWICE"), kept.getMessage());
        }
    }
}
