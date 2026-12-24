package io.elasticore.base.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What a build's settings are to the generator, for the Gradle and the Maven plugin alike. */
public class BuildSettingsTest {

    private static final Function<String, String> NOTHING_GIVEN = name -> null;
    private static final List<String> ONE_MODULE = Collections.emptyList();

    @TempDir
    Path dir;

    private static BuildSettings gradle() {
        return new BuildSettings(BuildSettings.Tool.GRADLE);
    }

    private static Function<String, String> given(String... namesAndValues) {
        Map<String, String> given = new HashMap<String, String>();
        for (int i = 0; i < namesAndValues.length; i += 2) given.put(namesAndValues[i], namesAndValues[i + 1]);
        return given::get;
    }

    /** What is passed beside the project's directory, which always is. */
    private Map<String, String> rest(Map<String, String> properties) {
        assertEquals(dir.toFile().getAbsolutePath(), properties.get("elasticore.base.path"));
        Map<String, String> rest = new TreeMap<String, String>(properties);
        rest.remove("elasticore.base.path");
        return rest;
    }

    private Map<String, String> passed(BuildSettings settings, Function<String, String> commandLine) {
        return rest(settings.generatorProperties(dir.toFile(), ONE_MODULE, commandLine));
    }

    @Test
    @DisplayName("a build that says nothing passes nothing but where it is")
    public void silence() {
        assertEquals(Collections.emptyMap(), passed(gradle(), NOTHING_GIVEN));
        BuildSettings empty = gradle();
        empty.modules = empty.rules = empty.suppress = empty.ddlDatabases = Collections.emptyList();
        empty.runtimePackages = Collections.emptyMap();
        empty.ddlComments = false;
        empty.check();
        assertEquals(Collections.emptyMap(), passed(empty, NOTHING_GIVEN));
        assertEquals(Collections.emptyMap(), rest(empty.ruleEngineProperties(dir.toFile(), ONE_MODULE, NOTHING_GIVEN)));
    }

    @Test
    @DisplayName("every setting is the generator's property of it")
    public void everySetting() {
        BuildSettings s = gradle();
        s.architecture = "hexagonal";
        s.language = "kotlin";
        s.output = " v3 ";
        s.springBoot = "4.0.10";
        s.rules = Arrays.asList("com.acme.A", "com.acme.B");
        s.suppress = Arrays.asList("jpa-comment", "spring-api-errors");
        s.ossieName = "acme";
        s.guides = "ko";
        s.merge = false;
        s.ddlDatabases = Arrays.asList("h2", "oracle");
        s.ddlMigration = "flyway";
        s.ddlComments = true;
        s.ddlOracleVersion = 23;

        Map<String, String> expected = new TreeMap<String, String>();
        expected.put("elasticore.architecture", "hexagonal");
        expected.put("elasticore.language", "kotlin");
        expected.put("elasticore.rules.v3", "true");
        expected.put("elasticore.springBoot", "4.0.10");
        expected.put("elasticore.publisher.rules.add", "com.acme.A,com.acme.B");
        expected.put("elasticore.publisher.suppress", "jpa-comment,spring-api-errors");
        expected.put("elasticore.ossie.name", "acme");
        expected.put("elasticore.guides", "ko");
        expected.put("elasticore.merge", "false");
        expected.put("elasticore.ddl.databases", "h2,oracle");
        expected.put("elasticore.ddl.migration", "flyway");
        expected.put("elasticore.ddl.comments", "true");
        expected.put("elasticore.ddl.oracleVersion", "23");
        assertEquals(expected, passed(s, NOTHING_GIVEN));

        Map<String, String> modules =
                s.generatorProperties(dir.toFile(), Arrays.asList("/p/core", "/p/app"), NOTHING_GIVEN);
        assertEquals("/p/core,/p/app", modules.get("elasticore.modules"));
    }

    @Test
    @DisplayName("a switch of the command line is passed by the generator's name for it")
    public void theSwitches() {
        Map<String, String> expected = new TreeMap<String, String>();
        expected.put("elasticore.domain", "hr,bbs");
        expected.put("elasticore.ddl.baseline", "");
        expected.put("elasticore.rules.force", "true");
        expected.put("elasticore.rules.v2", "true");
        expected.put("elasticore.rules.v3", "true");
        expected.put("elasticore.rules.kt", "true");
        expected.put("elasticore.rules.ts", "true");
        expected.put("elasticore.rules.list", "true");
        expected.put("mode", "valid");
        Map<String, String> all = new HashMap<String, String>();
        for (String name : new String[] {"ddlBaseline", "force", "v2", "v3", "kt", "ts", "listRules"}) {
            all.put(name, "");
        }
        all.put("domain", "hr,bbs");
        all.put("mode", "valid");
        assertEquals(expected, passed(gradle(), all::get));

        // mode=<property>:<value> is the 2.x generator's; the rule engine is told the property.
        Function<String, String> mode = given("mode", "elasticore.domain:hr");
        assertNull(passed(gradle(), mode).get("elasticore.domain"));
        assertEquals(
                "hr",
                gradle().ruleEngineProperties(dir.toFile(), ONE_MODULE, mode).get("elasticore.domain"));
        assertEquals(
                1,
                rest(gradle().ruleEngineProperties(dir.toFile(), ONE_MODULE, given("mode", ":x")))
                        .size());
    }

    @Test
    @DisplayName("output = 'v2' is 2.x's code, of layered Java and no rule set but the Ossie export")
    public void theTwoXCode() {
        BuildSettings s = gradle();
        assertFalse(s.keepsTwoX());
        s.output = "v3";
        assertFalse(s.keepsTwoX());
        s.output = "v2";
        s.architecture = "layered";
        s.language = "java";
        s.rules = Collections.singletonList(" ossie-export ");
        assertTrue(s.keepsTwoX());
        assertEquals("true", passed(s, NOTHING_GIVEN).get("elasticore.rules.v2"));
        assertNull(passed(s, NOTHING_GIVEN).get("elasticore.rules.v3"));

        s.rules = Arrays.asList("ossie-export", "com.acme.A");
        assertEquals(
                "elasticore { output = 'v2' } keeps the code 2.x generates, which is layered Java with no rule sets of"
                        + " the project's own - remove output, or architecture = 'layered', language = 'java' and rules",
                refusalOf(s));
        s.rules = null;
        s.architecture = "ddd";
        assertTrue(refusalOf(s).endsWith("remove output, or architecture = 'ddd', language = 'java'"), refusalOf(s));
        s.architecture = null;
        s.language = "kotlin";
        assertTrue(refusalOf(s).endsWith("architecture = 'layered', language = 'kotlin'"), refusalOf(s));
        s.output = "v4";
        assertEquals("elasticore { output = 'v4' } - write 'v3' (the default) or 'v2'", refusalOf(s));
    }

    @Test
    @DisplayName("a message writes a setting as the build tool does")
    public void theMavenWords() {
        BuildSettings s = new BuildSettings(BuildSettings.Tool.MAVEN);
        s.output = "v4";
        assertEquals("<output>v4</output> - write 'v3' (the default) or 'v2'", refusalOf(s));
        s.output = "v2";
        s.architecture = "ddd";
        assertEquals(
                "<output>v2</output> keeps the code 2.x generates, which is layered Java with no rule sets of the"
                        + " project's own - remove output, or <architecture>ddd</architecture>, <language>java</language>",
                refusalOf(s));
        s.architecture = null;
        s.runtimePackages = Collections.singletonMap("io.elasticore.runtime", "com.acme.rt");
        assertEquals(
                Collections.singletonList("runtimePackages is ignored: it rewrites the 3.0 code, and this build keeps"
                        + " the code 2.x generates (<output>v2</output>)"),
                s.warnings());
        s.runtimePackages = Collections.singletonMap("com.acme", "com.acme.rt");
        assertTrue(refusalOf(s).startsWith("runtimePackages: the key 'com.acme' is not"), refusalOf(s));
    }

    private static String refusalOf(BuildSettings s) {
        return assertThrows(IllegalArgumentException.class, s::check).getMessage();
    }

    @Test
    @DisplayName("runtimePackages reaches the rule engine, sorted, and never the 2.x generator")
    public void theRuntimePackages() {
        BuildSettings s = gradle();
        s.runtimePackages = new LinkedHashMap<String, String>();
        s.runtimePackages.put("io.elasticore.springboot3", " com.acme.sb ");
        s.runtimePackages.put("io.elasticore.runtime", "com.acme.rt");
        s.check();
        String sorted = "io.elasticore.runtime=com.acme.rt,io.elasticore.springboot3=com.acme.sb";
        assertEquals(
                sorted,
                s.ruleEngineProperties(dir.toFile(), ONE_MODULE, NOTHING_GIVEN).get(BuildSettings.RUNTIME_PACKAGES));
        assertNull(passed(s, NOTHING_GIVEN).get(BuildSettings.RUNTIME_PACKAGES));
        assertEquals(Collections.emptyList(), s.warnings());

        s.output = "v2";
        assertEquals(1, s.warnings().size());
        assertTrue(s.warnings().get(0).endsWith("(output = 'v2')"), s.warnings().toString());
        assertNull(
                s.ruleEngineProperties(dir.toFile(), ONE_MODULE, NOTHING_GIVEN).get(BuildSettings.RUNTIME_PACKAGES));
        assertEquals(BuildSettings.GRAPHQL_WRITER, s.graphQlWriter());

        s.output = null;
        assertEquals("com.acme.sb.graphql.GraphQlSchemaWriter", s.graphQlWriter());
        s.runtimePackages.put("io.elasticore.springboot3.graphql", "com.acme.gql");
        s.runtimePackages.put("io.elasticore.springboot3.graph", "com.acme.no");
        assertEquals("com.acme.gql.GraphQlSchemaWriter", s.graphQlWriter());
        s.runtimePackages = Collections.singletonMap("io.elasticore.runtime", "com.acme.rt");
        assertEquals(BuildSettings.GRAPHQL_WRITER, s.graphQlWriter());
    }

    @Test
    @DisplayName("the naming dictionary reaches the rule engine by its full path, and never the 2.x generator")
    public void theNaming() {
        BuildSettings s = gradle();
        s.namingDictionary = "meta/../words.yml";
        s.namingTable = "{area}_{words}";
        s.namingUnknownWord = "warn";
        s.namingLetterCase = "upper";
        Map<String, String> expected = new TreeMap<String, String>();
        expected.put("elasticore.naming.dictionary", dir.resolve("words.yml").toString());
        expected.put("elasticore.naming.table", "{area}_{words}");
        expected.put("elasticore.naming.unknownWord", "warn");
        expected.put("elasticore.naming.letterCase", "upper");
        assertEquals(expected, rest(s.ruleEngineProperties(dir.toFile(), ONE_MODULE, NOTHING_GIVEN)));
        assertEquals(Collections.emptyMap(), passed(s, NOTHING_GIVEN));
        assertEquals(Collections.emptyList(), s.warnings());

        String elsewhere = dir.resolve("elsewhere/words.yml").toString();
        s.namingDictionary = elsewhere;
        assertEquals(
                elsewhere,
                s.ruleEngineProperties(new File("other"), ONE_MODULE, NOTHING_GIVEN)
                        .get("elasticore.naming.dictionary"));

        // The code 2.x generates keeps its names: a build that says anything of them there is told.
        s.output = "v2";
        assertEquals(
                Collections.singletonMap("elasticore.rules.v2", "true"),
                rest(s.ruleEngineProperties(dir.toFile(), ONE_MODULE, NOTHING_GIVEN)));
        String ignored = "naming is ignored: it names the tables of the 3.0 code, and this build keeps the code 2.x"
                + " generates (output = 'v2')";
        assertEquals(Collections.singletonList(ignored), s.warnings());
        s.namingDictionary = null;
        assertEquals(Collections.singletonList(ignored), s.warnings());
        s.namingTable = null;
        assertEquals(Collections.singletonList(ignored), s.warnings());
        s.namingUnknownWord = null;
        assertEquals(Collections.singletonList(ignored), s.warnings());
        s.namingLetterCase = null;
        assertEquals(Collections.emptyList(), s.warnings());
    }

    @Test
    @DisplayName("a key outside io.elasticore, or a value that is no package of the project's own, is refused")
    public void aWrongRuntimePackage() {
        String[][] refused = {
            {"io.elasticorex.runtime", "com.acme", "elasticore { runtimePackages }: the key 'io.elasticorex.runtime'"},
            {"io.elasticore.1x", "com.acme", "elasticore { runtimePackages }: the key 'io.elasticore.1x'"},
            {"io.elasticore.runtime", null, "the value '' of 'io.elasticore.runtime' is not a Java package name"},
            {"io.elasticore.runtime", "com.in.rt", "the value 'com.in.rt' of 'io.elasticore.runtime' is not"},
            {"io.elasticore.runtime", "io.elasticore", "is under io.elasticore"},
            {"io.elasticore.runtime", "io.elasticore.x", "is under io.elasticore"},
        };
        for (String[] each : refused) {
            BuildSettings s = gradle();
            s.runtimePackages = Collections.singletonMap(each[0], each[1]);
            assertTrue(refusalOf(s).contains(each[2]), refusalOf(s));
        }
        BuildSettings.checkRuntimePackage("runtimePackages", "io.elasticore.runtime", "io.elasticorex");
    }

    @Test
    @DisplayName("the 2.x generator runs for 2.x's code, a project without a domain, and mode=clean")
    public void whichGenerator() throws IOException {
        File base = dir.toFile();
        BuildSettings s = gradle();
        assertTrue(s.runsTheExtractor(base, ONE_MODULE, NOTHING_GIVEN), "no domain: it asks for one");
        write("src/main/resources/blueprint/notes/readme.txt", "x");
        assertTrue(s.runsTheExtractor(base, ONE_MODULE, NOTHING_GIVEN), "a folder without an env.yml is no domain");
        write("src/main/resources/blueprint/shop/env.yml", "elasticore:\n");
        assertFalse(s.runsTheExtractor(base, ONE_MODULE, NOTHING_GIVEN));
        assertTrue(s.runsTheExtractor(base, ONE_MODULE, given("v2", "")));
        assertTrue(s.runsTheExtractor(base, ONE_MODULE, given("mode", "clean")));
        assertFalse(s.runsTheExtractor(base, ONE_MODULE, given("mode", "valid")));
        // A v2 beside what only the 3.0 code carries: the rule engine refuses the pair.
        for (String name : new String[] {"v3", "kt", "ts"}) {
            assertFalse(s.runsTheExtractor(base, ONE_MODULE, given("v2", "", name, "")), name);
        }
        s.rules = Collections.singletonList("com.acme.A");
        assertFalse(s.runsTheExtractor(base, ONE_MODULE, given("v2", "")));
        s.rules = null;
        s.architecture = "ddd";
        assertFalse(s.runsTheExtractor(base, ONE_MODULE, given("v2", "")));
        s.architecture = null;
        s.output = "v3";
        assertFalse(s.runsTheExtractor(base, ONE_MODULE, given("v2", "")));
        s.output = "v2";
        assertTrue(s.runsTheExtractor(base, ONE_MODULE, NOTHING_GIVEN));

        // Across modules, theirs count and not the project's own; 2.x reads no clean across them.
        s.output = null;
        write("core/src/main/resources/blueprint/hr/env.yml", "elasticore:\n");
        List<String> none = Collections.singletonList(new File(base, "app").getPath());
        List<String> modules = Arrays.asList(new File(base, "app").getPath(), new File(base, "core").getPath());
        assertTrue(s.runsTheExtractor(base, none, NOTHING_GIVEN));
        assertFalse(s.runsTheExtractor(base, modules, NOTHING_GIVEN));
        assertFalse(s.runsTheExtractor(base, modules, given("mode", "clean")));
    }

    @Test
    @DisplayName("the modules are the ones named, else those with a blueprint")
    public void theModules() throws IOException {
        File base = dir.toFile();
        File core = new File(base, "core");
        File app = new File(base, "app");
        write("core/src/main/resources/blueprint/hr/env.yml", "elasticore:\n");
        BuildSettings s = gradle();
        assertEquals(Collections.singletonList(core.getAbsolutePath()), s.moduleDirs(base, Arrays.asList(app, core)));
        s.modules = Collections.emptyList();
        assertEquals(1, s.moduleDirs(base, Arrays.asList(app, core)).size());
        s.modules = Arrays.asList("app", "core");
        assertEquals(
                Arrays.asList(app.getAbsolutePath(), core.getAbsolutePath()),
                s.moduleDirs(base, Collections.<File>emptyList()));
    }

    @Test
    @DisplayName("GraphQL is used where an env.yml says it, or a schema of ours is left")
    public void graphQl() throws IOException {
        File base = dir.toFile();
        assertFalse(BuildSettings.usesGraphQl(base));
        write("src/main/resources/blueprint/shop/env.yml", "elasticore:\n  config:\n    mode: jpa\n");
        write("src/main/resources/graphql/mine.graphqls", "type Mine\n");
        assertFalse(BuildSettings.usesGraphQl(base));
        write(
                "src/main/resources/blueprint/shop/env.yml",
                "elasticore:\n  config:\n    graphql:\n      enable: true\n");
        assertTrue(BuildSettings.usesGraphQl(base));
        write("src/main/resources/blueprint/shop/env.yml", "elasticore:\n");
        write("src/main/resources/blueprint/env.yml", "elasticore:\n  config:\n    graphql:\n");
        assertTrue(BuildSettings.usesGraphQl(base));
        write("src/main/resources/blueprint/env.yml", "elasticore:\n");
        assertFalse(BuildSettings.usesGraphQl(base));
        write("src/main/resources/graphql/shop.graphqls", BuildSettings.GRAPHQL_HEADER + " - do not edit\n");
        assertTrue(BuildSettings.usesGraphQl(base));
        assertFalse(BuildSettings.ownsGraphQl(new File(base, "none.graphqls")));
    }

    @Test
    @DisplayName("a failed check says its reason and the report, or where the reason is")
    public void theFailure() throws IOException {
        File failure = dir.resolve("validate.failure").toFile();
        long started = System.currentTimeMillis();
        String unsaid = "elasticore:validate failed (exit value 1) - the reason is in its output above";
        assertEquals(unsaid, BuildSettings.failureMessage("elasticore:validate", 1, failure, started));
        write("validate.failure", "too long\n/p/validate.md\n");
        assertEquals(
                "elasticore:validate failed: too long - the report: /p/validate.md",
                BuildSettings.failureMessage("elasticore:validate", 1, failure, started));
        write("validate.failure", "too long\n\n");
        assertEquals(
                "elasticore:validate failed: too long",
                BuildSettings.failureMessage("elasticore:validate", 1, failure, started));
        write("validate.failure", "\n");
        assertEquals(unsaid, BuildSettings.failureMessage("elasticore:validate", 1, failure, started));
        // An earlier run's.
        write("validate.failure", "too long\n");
        assertTrue(failure.setLastModified(started - 60_000L));
        assertEquals(unsaid, BuildSettings.failureMessage("elasticore:validate", 1, failure, started));
    }

    private void write(String path, String text) throws IOException {
        Path file = dir.resolve(path);
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }
}
