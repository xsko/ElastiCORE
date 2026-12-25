package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The rules every run of the generator in a test is held to (CheckedRun), on logs that keep and that break them. */
class CheckedRunTest {

    private static final String DTO = "    dto          src/main/java/io/acme/dto/OrderKeyDTO.java  ";

    private static List<String> broken(String... lines) {
        return CheckedRun.broken(String.join("\n", lines) + "\n", EnumSet.allOf(CheckedRun.Rule.class));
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

    /** The rules themselves, and two that run the generator of another version. */
    private static final List<String> MAY =
            Arrays.asList("CheckedRun.java", "CheckedRunTest.java", "ReleasedGenerator.java", "NestedRowsOffTest.java");

    @Test
    @DisplayName("every test runs the generator through CheckedRun: the models of all of them are cases of the rules")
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
        List<String> past = new ArrayList<String>();
        try (Stream<Path> all = Files.walk(Paths.get("src/test/java"))) {
            for (Path f : all.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList())) {
                String name = f.getFileName().toString();
                if (MAY.contains(name)) continue;
                String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                if (PAST.matcher(text).find()) past.add(name);
            }
        }
        assertEquals(
                Collections.emptyList(),
                past,
                "these run RulesGenRunner itself: write CheckedRun.run(), CheckedRun.main() for a model that has to pass,"
                        + " and CheckedRun as the main class of a JVM");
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
    @DisplayName("a run without a rule gives its reason")
    void aReason() {
        assertThrows(IllegalArgumentException.class, () -> CheckedRun.runWithout(CheckedRun.Rule.NO_STACK_TRACE, " "));
    }
}
