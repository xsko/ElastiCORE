package io.elasticore.gradle;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The plugin driven by a real Gradle build, because that is the only place it
 * has ever had to work.
 *
 * Asserting on the plugin's Java in isolation would prove that a method
 * returns a list. What a project depends on is different: that applying one
 * line produces tasks, that a build declaring nothing passes nothing, and that
 * a multi-module sweep finds the modules with blueprints and no others. Only a
 * build says those.
 *
 * The runs stop before generation - the framework jar is not on a test's
 * classpath and downloading it would make this a network test - so what is
 * checked is the wiring: the tasks, their arguments, and what the build
 * decided to pass. What happens after the process starts is covered where the
 * process is real, in the sample modules.
 */
public class ElastiCorePluginTest {

    @TempDir
    Path projectDir;

    @Test
    @DisplayName("applying the plugin registers the generation tasks")
    public void theTasksAppear() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }");

        String output = run("tasks", "--group=elasticore").getOutput();

        assertTrue(output.contains("elcore "), output);
        assertTrue(output.contains("elcore3 "), output);
        // TypeScript is a second output, not a language to choose, so its
        // task is registered always - running it stays opt-in.
        assertTrue(output.contains("elcore3ts "), output);
        // And the check before a project moves (2.x -> 3.0, 3.0 -> 3.1), run only when asked.
        assertTrue(output.contains("elcoreMigrationCheck - Reports what the next build would do"), output);
        // And the check for CI.
        assertTrue(output.contains("elcoreValidate - Checks the DSL"), output);
        // A step the build runs by itself is not listed as a command.
        assertTrue(!output.contains("elcoreGraphQl"), output);
        assertTrue(!output.contains("elcoreReloadTrigger"), output);
    }

    @Test
    @DisplayName("a build that declares nothing passes no rule properties")
    public void silenceStaysSilent() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }", REPORTER);

        String reported = reportOf(run("reportElcore"));

        // The plugin invents no declaration: the generator tells a build that
        // said nothing from one that chose, and only then checks whether the
        // project holds 2.x's code before writing the 3.0 code over it.
        assertTrue(!reported.contains("elasticore.architecture"), reported);
        assertTrue(!reported.contains("elasticore.language"), reported);
        assertTrue(!reported.contains("elasticore.rules.v2"), reported);
        assertTrue(!reported.contains("elasticore.rules.v3"), reported);
        assertTrue(reported.contains("elasticore.base.path"), reported);
    }

    @Test
    @DisplayName("a declared Spring Boot generation reaches the generator; none is invented")
    public void theSpringBootGenerationIsPassed() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }", "elasticore { springBoot = '4' }", REPORTER);
        String reported = reportOf(run("reportElcore"));
        assertTrue(reported.contains("elasticore.springBoot=4"), reported);
    }

    /** What org.jetbrains.kotlin.plugin.allopen registers: its getter is internal to Kotlin, so its name has a suffix. */
    private static final String ALL_OPEN = String.join(
            "\n",
            "class AllOpen {",
            "    private final List<String> names = []",
            "    void annotation(String name) { names << name }",
            "    List<String> getMyAnnotations$kotlin_allopen_common() { names }",
            "}",
            "extensions.create('allOpen', AllOpen)",
            "allOpen { annotation 'org.springframework.stereotype.Component' }",
            "");

    @Test
    @DisplayName("the generator is told whose Kotlin classes the build opens itself, and that it opens none")
    public void theAllOpenPluginIsSeen() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }", ALL_OPEN, REPORTER);
        String component = "elasticore.kotlin.allOpen=org.springframework.stereotype.Component";
        assertTrue(reportOf(run("reportElcore")).contains(component));

        writeBuild("plugins { id 'io.elasticore' }", ALL_OPEN, "extensions.add('kotlin', 'another')", REPORTER);
        assertTrue(reportOf(run("reportElcore")).contains(component));

        writeBuild("plugins { id 'io.elasticore' }", "extensions.add('kotlin', 'without the plugin')", REPORTER);
        assertTrue(reportOf(run("reportElcore")).contains("elasticore.kotlin.allOpen=none"));

        writeBuild("plugins { id 'io.elasticore' }", REPORTER);
        assertTrue(!reportOf(run("reportElcore")).contains("elasticore.kotlin.allOpen"));

        // What cannot be read is not said to open none.
        writeBuild("plugins { id 'io.elasticore' }", "extensions.add('allOpen', 'of another make')", REPORTER);
        assertTrue(!reportOf(run("reportElcore")).contains("elasticore.kotlin.allOpen"));

        writeBuild(
                "plugins { id 'io.elasticore' }",
                ALL_OPEN,
                "allOpen { annotation 'jakarta.persistence.Entity' }",
                REPORTER);
        String reported = reportOf(run("reportElcore"));
        assertTrue(reported.contains(component + ",jakarta.persistence.Entity"), reported);
    }

    @Test
    @DisplayName("the two words are passed as written, not resolved here")
    public void theDeclarationIsPassedThrough() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }",
                "elasticore { architecture = 'ddd'; language = 'kotlin' }",
                REPORTER);

        String reported = reportOf(run("reportElcore"));

        // The plugin holds no table. RulesConfig turns the pair into a bundle
        // and into the language switch, so a build and the initialization
        // wizard cannot reach different conclusions about one project.
        assertTrue(reported.contains("elasticore.architecture=ddd"), reported);
        assertTrue(reported.contains("elasticore.language=kotlin"), reported);
        assertTrue(!reported.contains("ddd-springboot"),
                "the plugin composed a bundle name itself: " + reported);
    }

    @Test
    @DisplayName("the project's own rule sets are passed to be added to the bundle")
    public void theProjectsRulesArePassed() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }",
                "elasticore { architecture = 'hexagonal'; rules = ['com.acme.rules.AcmeRules', 'com.acme.rules.More'] }",
                REPORTER);

        String reported = reportOf(run("reportElcore"));
        assertTrue(reported.contains("elasticore.publisher.rules.add=com.acme.rules.AcmeRules,com.acme.rules.More"), reported);
    }

    @Test
    @DisplayName("rule ids switched off for every domain are passed")
    public void suppressionIsPassed() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }",
                "elasticore { architecture = 'hexagonal'; suppress = ['spring-api-errors', 'jpa-comment'] }",
                REPORTER);
        assertTrue(reportOf(run("reportElcore")).contains("elasticore.publisher.suppress=spring-api-errors,jpa-comment"));
    }

    @Test
    @DisplayName("merging edited generated files is passed as said, and left to the generator when unsaid")
    public void mergeIsPassed() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }", "elasticore { merge = true }", REPORTER);
        assertTrue(reportOf(run("reportElcore")).contains("elasticore.merge=true"));

        writeBuild("plugins { id 'io.elasticore' }", "elasticore { merge = false }", REPORTER);
        assertTrue(reportOf(run("reportElcore")).contains("elasticore.merge=false"));

        writeBuild("plugins { id 'io.elasticore' }", "elasticore { }", REPORTER);
        String reported = reportOf(run("reportElcore"));
        assertTrue(!reported.contains("elasticore.merge"), reported);
    }

    @Test
    @DisplayName("a name for the Ossie model is passed, and only when one is given")
    public void theOssieNameIsPassed() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }",
                "elasticore { rules = ['ossie-export']; ossieName = 'acme_erp' }",
                REPORTER);
        assertTrue(reportOf(run("reportElcore")).contains("elasticore.ossie.name=acme_erp"));

        // Unset, the exporter names the model after its domains, as before.
        writeBuild("plugins { id 'io.elasticore' }", "elasticore { rules = ['ossie-export'] }", REPORTER);
        String reported = reportOf(run("reportElcore"));
        assertTrue(!reported.contains("elasticore.ossie.name"), reported);
    }

    @Test
    @DisplayName("runtimePackages is passed as from=to pairs, and only when given")
    public void theRuntimePackagesArePassed() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore {\n"
                        + "    architecture = 'hexagonal'\n"
                        + "    runtimePackages = [\n"
                        + "        'io.elasticore.springboot3': 'com.test.springboot',\n"
                        + "        'io.elasticore.runtime'    : 'com.test.runtime',\n"
                        + "        'io.elasticore.base.util'  : 'com.test.util',\n"
                        + "    ]\n"
                        + "}",
                RULE_ENGINE_REPORTER);
        String reported = run("reportRuleEngine").getOutput();
        // Every task that runs the rule engine gets it ...
        for (String task :
                new String[] {"elcore3", "elcore3ts", "elcoreDdl", "elcoreMigrationCheck", "elcoreValidate"}) {
            assertTrue(
                    reported.contains("<<<" + task + ":elasticore.runtime.packages="
                            + "io.elasticore.base.util=com.test.util,io.elasticore.runtime=com.test.runtime,"
                            + "io.elasticore.springboot3=com.test.springboot>>>"),
                    task + ": " + reported);
        }
        // ... and the 2.x generator, which never rewrites, does not.
        assertTrue(reported.contains("<<<elcore:none>>>"), reported);

        // Unset, nothing is passed and the generated code is what it always was.
        writeBuild("plugins { id 'io.elasticore' }", "elasticore { architecture = 'hexagonal' }", RULE_ENGINE_REPORTER);
        reported = run("reportRuleEngine").getOutput();
        assertTrue(!reported.contains("elasticore.runtime.packages"), reported);
    }

    /** Each generation task's runtimePackages property, as <<<task:value>>> or <<<task:none>>>. */
    private static final String RULE_ENGINE_REPORTER = "tasks.register('reportRuleEngine') {\n"
            + "    doLast {\n"
            + "        ['elcore', 'elcore3', 'elcore3ts', 'elcoreDdl', 'elcoreMigrationCheck', 'elcoreValidate'].each { n ->\n"
            + "            def v = tasks.getByName(n).systemProperties['elasticore.runtime.packages']\n"
            + "            println '<<<' + n + ':' + (v == null ? 'none' : 'elasticore.runtime.packages=' + v) + '>>>'\n"
            + "        }\n"
            + "    }\n"
            + "}";

    @Test
    @DisplayName("with runtimePackages the GraphQL schema writer is the project's copy of it")
    public void theGraphQlWriterFollowsTheRuntimePackages() throws IOException {
        String writer = "tasks.register('reportWriter') {\n"
                + "    doLast { println '<<<' + tasks.getByName('elcoreGraphQl').mainClass.get() + '>>>' }\n"
                + "}";
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { runtimePackages = ['io.elasticore.springboot3': 'com.test.springboot',"
                        + " 'io.elasticore.springboot3.graphql': 'com.test.gql'] }",
                writer);
        assertEquals("com.test.gql.GraphQlSchemaWriter", reportOf(run("reportWriter")));

        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { runtimePackages = ['io.elasticore.springboot3': 'com.test.springboot'] }",
                writer);
        assertEquals("com.test.springboot.graphql.GraphQlSchemaWriter", reportOf(run("reportWriter")));

        writeBuild("plugins { id 'io.elasticore' }", writer);
        assertEquals("io.elasticore.springboot3.graphql.GraphQlSchemaWriter", reportOf(run("reportWriter")));
    }

    @Test
    @DisplayName("a runtimePackages key outside io.elasticore, or a value that is no package, fails the build")
    public void aMistypedRuntimePackageFails() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { runtimePackages = ['com.acme.runtime': 'com.test.runtime'] }");
        String key = runAndFail("help").getOutput();
        assertTrue(key.contains("the key 'com.acme.runtime' is not an ElastiCORE runtime package"), key);

        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { runtimePackages = ['io.elasticore.runtime': 'com.1test'] }");
        String value = runAndFail("help").getOutput();
        assertTrue(
                value.contains("the value 'com.1test' of 'io.elasticore.runtime' is not a Java package name"), value);

        // The code may be Kotlin: a Kotlin keyword is no package name there.
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { runtimePackages = ['io.elasticore.runtime': 'com.fun.rt'] }");
        String kotlin = runAndFail("help").getOutput();
        assertTrue(kotlin.contains("the value 'com.fun.rt' of 'io.elasticore.runtime'"), kotlin);

        // A value under io.elasticore could be a key's, or under one: rewritten twice.
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { runtimePackages = ['io.elasticore.springboot3': 'io.elasticore.x',"
                        + " 'io.elasticore.x.security': 'com.b'] }");
        String under = runAndFail("help").getOutput();
        assertTrue(
                under.contains("the value 'io.elasticore.x' of 'io.elasticore.springboot3' is under io.elasticore"),
                under);
    }

    @Test
    @DisplayName("runtimePackages beside output = 'v2' is said to be ignored, and not passed")
    public void theRuntimePackagesAreIgnoredForTheTwoXCode() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { output = 'v2'; runtimePackages = ['io.elasticore.runtime': 'com.test.runtime'] }",
                RULE_ENGINE_REPORTER);
        BuildResult result = run("reportRuleEngine");
        assertTrue(result.getOutput().contains("runtimePackages is ignored"), result.getOutput());
        // elcore3 by hand writes the 2.x-compatible code here: no task is told.
        assertTrue(!result.getOutput().contains("elasticore.runtime.packages="), result.getOutput());
        assertTrue(result.getOutput().contains("<<<elcore3:none>>>"), result.getOutput());
    }

    @Test
    @DisplayName("the naming dictionary is passed to every task that runs the rule engine, and watched")
    public void theNamingIsPassed() throws IOException {
        String report = "tasks.register('reportNaming') {\n"
                + "    doLast {\n"
                + "        ['elcore', 'elcore3', 'elcore3ts', 'elcoreDdl', 'elcoreMigrationCheck', 'elcoreValidate'].each"
                + " { n ->\n"
                + "            def t = tasks.getByName(n)\n"
                + "            def p = t.systemProperties.findAll { k, v -> k.startsWith('elasticore.naming.') }\n"
                + "            println '<<<' + n + ':' + p.collect { k, v -> k.substring(18) + '='"
                + " + v.toString().replace('\\\\', '/') }.sort().join(';') + '>>>'\n"
                + "            println '<<<' + n + ':watched ' + t.inputs.files.files.any { it.name == 'words.yml' } + '>>>'\n"
                + "        }\n"
                + "    }\n"
                + "}";
        // The generator's classpath is an input too; a jar named here keeps it off any repository.
        String jar = "dependencies { elasticore files('elasticore-base.jar') }";
        String naming = "naming { dictionary = 'meta/words.yml'; table = '{area}_{words}'; unknownWord = 'warn';"
                + " letterCase = 'upper' }";
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }", jar, "elasticore { " + naming + " }", report);
        String reported = run("reportNaming").getOutput();
        String words = projectDir.toRealPath().toString().replace('\\', '/') + "/meta/words.yml";
        for (String task :
                new String[] {"elcore3", "elcore3ts", "elcoreDdl", "elcoreMigrationCheck", "elcoreValidate"}) {
            assertTrue(
                    reported.contains("<<<" + task + ":dictionary=" + words + ";letterCase=upper;table={area}_{words};"
                            + "unknownWord=warn>>>"),
                    task + ": " + reported);
            assertTrue(reported.contains("<<<" + task + ":watched true>>>"), task + ": " + reported);
        }
        assertTrue(reported.contains("<<<elcore:>>>"), reported);

        // The code 2.x generates keeps its names: said once, and no task is told.
        writeBuild("plugins { id 'io.elasticore' }", jar, "elasticore { output = 'v2'; " + naming + " }", report);
        reported = run("reportNaming").getOutput();
        assertTrue(reported.contains("naming is ignored"), reported);
        assertTrue(reported.contains("<<<elcore3:>>>") && reported.contains("<<<elcoreDdl:>>>"), reported);

        // Unset, nothing is passed.
        writeBuild("plugins { id 'io.elasticore' }", jar, report);
        reported = run("reportNaming").getOutput();
        assertTrue(reported.contains("<<<elcore3:>>>") && !reported.contains("naming is ignored"), reported);
    }

    @Test
    @DisplayName("ddl comments are passed when they are on, and not otherwise")
    public void theDdlCommentsArePassedWhenOn() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { ddl { databases = ['h2']; comments = true } }",
                REPORTER);
        assertTrue(reportOf(run("reportElcore")).contains("elasticore.ddl.comments=true"));

        // Off, as by default: a state written without comments stays without them.
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { ddl { databases = ['h2']; comments = false } }",
                REPORTER);
        String reported = reportOf(run("reportElcore"));
        assertTrue(!reported.contains("elasticore.ddl.comments"), reported);
        writeBuild("plugins { id 'io.elasticore' }", "elasticore { ddl { databases = ['h2'] } }", REPORTER);
        reported = reportOf(run("reportElcore"));
        assertTrue(!reported.contains("elasticore.ddl.comments"), reported);
    }

    @Test
    @DisplayName("elcoreDdl passes an option's properties when it is given, and nothing of it otherwise")
    public void theTablesOtherOutputsAreOptionsOfElcoreDdl() throws IOException {
        // Said by the task itself once the command line has been read: an option is set after the build script ran.
        // Nothing is launched: no classpath to fetch, and the action replaced.
        String report = "['elcoreDdl', 'elcore3'].each { name ->\n"
                + "    tasks.named(name) {\n"
                + "        classpath = files()\n"
                + "        actions.clear()\n"
                + "        doLast { println '<<<' + systemProperties.collect { k, v -> k + '=' + v }.join(';') + '>>>' }\n"
                + "    }\n"
                + "}";
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { ddl { databases = ['postgresql', 'oracle'] } }",
                report);
        for (String task : new String[] {"elcoreDdl", "elcore3"}) {
            String reported = reportOf(run(task));
            assertTrue(!reported.contains("elasticore.erd"), task + ": " + reported);
            assertTrue(!reported.contains("elasticore.ddl.squash"), task + ": " + reported);
        }

        String erd = reportOf(run("elcoreDdl", "--erd")).replace('\\', '/');
        assertTrue(erd.contains("elasticore.erd=true"), erd);
        assertTrue(erd.contains("elasticore.erd.name=single"), erd);
        assertTrue(erd.contains("/build/elasticore/erd"), erd);
        assertTrue(erd.contains("elasticore.ddl.databases=postgresql,oracle"), erd);
        assertTrue(!erd.contains("elasticore.ddl.squash"), erd);

        String squash = reportOf(run("elcoreDdl", "--squash"));
        assertTrue(squash.contains("elasticore.ddl.squash=true"), squash);
        assertTrue(!squash.contains("elasticore.erd"), squash);

        String help = run("help", "--task", "elcoreDdl").getOutput();
        assertTrue(help.contains("--erd") && help.contains("--squash"), help);
    }

    @Test
    @DisplayName("the Oracle version the DDL is for is passed when said, and not otherwise")
    public void theOracleVersionIsPassedWhenSaid() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { ddl { databases = ['oracle']; oracleVersion = 23 } }",
                REPORTER);
        assertTrue(reportOf(run("reportElcore")).contains("elasticore.ddl.oracleVersion=23"));

        // Unset, as by default: the DDL is for an Oracle below 23.
        writeBuild("plugins { id 'io.elasticore' }", "elasticore { ddl { databases = ['oracle'] } }", REPORTER);
        String reported = reportOf(run("reportElcore"));
        assertTrue(!reported.contains("elasticore.ddl.oracleVersion"), reported);
    }

    @Test
    @DisplayName("the guides' language is passed, and only when one is given")
    public void theGuidesLanguageIsPassed() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }", "elasticore { guides = 'ko' }", REPORTER);
        assertTrue(reportOf(run("reportElcore")).contains("elasticore.guides=ko"));

        // Unset, the generator copies the English guides.
        writeBuild("plugins { id 'io.elasticore' }", "elasticore { architecture = 'hexagonal' }", REPORTER);
        String reported = reportOf(run("reportElcore"));
        assertTrue(!reported.contains("elasticore.guides"), reported);
    }

    @Test
    @DisplayName("a framework version the project declares is left as written")
    public void aDeclaredFrameworkIsLeftAlone() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }",
                "dependencies { elasticore 'io.elasticore:elasticore-base:1.2.3' }",
                "tasks.register('reportTools') {\n"
                        + "    doLast {\n"
                        + "        def deps = configurations.elasticore.allDependencies.collect { it.name + ':' + it.version }\n"
                        + "        println '<<<' + deps.join(';') + '>>>'\n"
                        + "    }\n"
                        + "}");

        assertEquals("elasticore-base:1.2.3", reportOf(run("reportTools")));
    }

    @Test
    @DisplayName("rules alone put the build on the rule engine, which is what reads them")
    public void rulesAloneChooseTheRuleEngine() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'java'; id 'io.elasticore' }",
                "elasticore { rules = ['com.acme.rules.AcmeRules'] }");

        String output = run("compileJava", "--dry-run").getOutput();
        assertTrue(output.contains(":elcore3"), output);
    }

    @Test
    @DisplayName("nor do the modules the rules module depends on")
    public void theRulesModulesDependenciesAreNotACycle() throws IOException {
        writeSettings("single", "rules", "shared");
        write("shared/build.gradle", "plugins { id 'java' }\n");
        write("rules/build.gradle", "plugins { id 'java' }\ndependencies { implementation project(':shared') }\n");
        writeBuild("plugins { id 'java'; id 'io.elasticore' }",
                "dependencies { elasticore project(':rules') }",
                "elasticore { architecture = 'hexagonal'; rules = ['com.acme.rules.AcmeRules'] }");

        BuildResult result = run("compileJava", "--dry-run");
        assertTrue(result.getOutput().contains(":shared:compileJava"), result.getOutput());
    }

    @Test
    @DisplayName("also when the root script configures compile tasks eagerly")
    public void eagerConfigurationIsNotACycle() throws IOException {
        writeSettings("single", "rules", "kernel");
        write("kernel/build.gradle", "plugins { id 'java' }\n");
        write("rules/build.gradle", "plugins { id 'java' }\ndependencies { implementation project(':kernel') }\n");
        writeBuild("plugins { id 'java'; id 'io.elasticore' }",
                "subprojects { tasks.withType(JavaCompile) { options.encoding = 'UTF-8' } }",
                "dependencies { elasticore project(':rules') }",
                "elasticore { architecture = 'hexagonal'; rules = ['com.acme.rules.AcmeRules'] }");

        BuildResult result = run("compileJava", "--dry-run");
        assertTrue(result.getOutput().contains(":kernel:compileJava"), result.getOutput());
    }

    @Test
    @DisplayName("a rules module the generator runs does not wait for generation")
    public void theRulesModuleIsNotACycle() throws IOException {
        writeSettings("single", "rules");
        write("rules/build.gradle", "plugins { id 'java' }\n");
        writeBuild("plugins { id 'java'; id 'io.elasticore' }",
                "dependencies { elasticore project(':rules') }",
                "elasticore { architecture = 'hexagonal'; rules = ['com.acme.rules.AcmeRules'] }");

        // Resolving the task graph is enough: the cycle is refused there.
        BuildResult result = run("compileJava", "--dry-run");
        assertTrue(result.getOutput().contains(":rules:compileJava"), result.getOutput());
    }

    @Test
    @DisplayName("adding a rules jar to the generator keeps the framework on its classpath")
    public void theFrameworkStaysOnTheClasspath() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }",
                "dependencies { elasticore files('acme-rules.jar') }",
                "tasks.register('reportTools') {\n"
                        + "    doLast {\n"
                        + "        def deps = configurations.elasticore.allDependencies.collect { (it.group ?: '') + ':' + it.name }\n"
                        + "        println '<<<' + deps.join(';') + '>>>'\n"
                        + "    }\n"
                        + "}");

        String reported = reportOf(run("reportTools"));
        // Declaring anything used to replace the framework; the generator's
        // main class then went missing.
        assertTrue(reported.contains("io.elasticore:elasticore-base"), reported);
    }

    @Test
    @DisplayName("a multi-module build sweeps the modules that carry a blueprint")
    public void modulesAreFound() throws IOException {
        writeSettings("multi", "core-domain", "app-admin", "app-report");
        blueprintIn("core-domain");
        blueprintIn("app-admin");
        // app-report has none, and must not be swept in.

        writeBuild("plugins { id 'io.elasticore' }", REPORTER);
        moduleBuild("core-domain");
        moduleBuild("app-admin");
        moduleBuild("app-report");

        String reported = reportOf(run("reportElcore"));

        assertTrue(reported.contains("core-domain"), reported);
        assertTrue(reported.contains("app-admin"), reported);
        assertTrue(!reported.contains("app-report"),
                "a module with no blueprint was swept in: " + reported);
    }

    @Test
    @DisplayName("naming the modules explicitly overrides the sweep")
    public void modulesCanBeNamed() throws IOException {
        writeSettings("multi", "core-domain", "app-admin");
        blueprintIn("core-domain");
        blueprintIn("app-admin");

        writeBuild("plugins { id 'io.elasticore' }",
                "elasticore { modules = ['core-domain'] }",
                REPORTER);
        moduleBuild("core-domain");
        moduleBuild("app-admin");

        String reported = reportOf(run("reportElcore"));

        // A module can hold a blueprint that should not take part, and the
        // sweep cannot know that.
        assertTrue(reported.contains("core-domain"), reported);
        assertTrue(!reported.contains("app-admin"), reported);
    }

    /** kapt and KSP read the Kotlin sources before compileKotlin does, and the sources jar packs them. */
    @Test
    public void whatReadsTheSourcesComesAfterGeneration() throws IOException {
        writeSettings("single");
        // Named as the Kotlin plugins name them.
        writeBuild("plugins { id 'io.elasticore'; id 'java' }\njava { withSourcesJar() }\n"
                + "['kaptGenerateStubsKotlin', 'kspKotlin'].each { tasks.register(it) }");
        for (String task : new String[] {"kaptGenerateStubsKotlin", "kspKotlin", "sourcesJar"}) {
            String output = run(task, "--dry-run").getOutput();
            assertTrue(output.contains(":elcore3 SKIPPED"), output);
            assertTrue(output.indexOf(":elcore3 SKIPPED") < output.indexOf(":" + task + " SKIPPED"), output);
        }
    }

    @Test
    @DisplayName("compilation waits for generation - the rule engine, by default")
    public void compileDependsOnGeneration() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore'; id 'java' }");

        String output = run("compileJava", "--dry-run").getOutput();

        // Gradle is otherwise free to compile the previous tree, whose symptom
        // is a compile error in generated code that no longer matches the
        // model and whose cause is invisible from there. Since 3.0.261028-rc3 a
        // build that declares nothing is on the rule engine: ":elcore3
        // SKIPPED", and not the 2.x generator - ":elcore SKIPPED" exactly,
        // since the loose ":elcore" is also satisfied by :elcore3.
        assertTrue(output.contains(":elcore3 SKIPPED"), output);
        assertTrue(!output.contains(":elcore SKIPPED"), output);
    }

    @Test
    @DisplayName("a build that keeps 2.x's code waits for the 2.x generator, and says so to elcore3")
    public void outputV2KeepsTheTwoXGenerator() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { output = 'v2' }",
                REPORTER);

        String output = run("compileJava", "--dry-run").getOutput();
        assertTrue(output.contains(":elcore SKIPPED"), output);
        assertTrue(!output.contains(":elcore3 SKIPPED"), output);

        // elcore3 run by hand on the same project writes the 2.x-compatible
        // code too, rather than the default it would otherwise take.
        String reported = reportOf(run("reportElcore"));
        assertTrue(reported.contains("elasticore.rules.v2=true"), reported);
        assertTrue(!reported.contains("elasticore.rules.v3"), reported);
    }

    @Test
    @DisplayName("a build that keeps 2.x's code may export the Ossie model, and still not add rule sets of its own")
    public void outputV2KeepsTheOssieExport() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { output = 'v2'; rules = ['ossie-export'] }",
                REPORTER);

        String output = run("compileJava", "--dry-run").getOutput();
        assertTrue(output.contains(":elcore SKIPPED"), output);
        String reported = reportOf(run("reportElcore"));
        assertTrue(reported.contains("elasticore.rules.v2=true"), reported);
        assertTrue(reported.contains("elasticore.publisher.rules.add=ossie-export"), reported);

        writeBuild(
                "plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { output = 'v2'; rules = ['ossie-export', 'com.acme.rules.AcmeRules'] }");
        String refused = runAndFail("compileJava", "--dry-run").getOutput();
        assertTrue(refused.contains("output = 'v2'") && refused.contains("and rules"), refused);
    }

    @Test
    @DisplayName(
            "the DDL of a build keeping 2.x's code comes with elcore, and before the resources only when it generates before compiling")
    public void theDdlFollowsTheBuildsGeneration() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { output = 'v2'; ddl { databases = ['h2'] } }");
        String resources = run("processResources", "--dry-run").getOutput();
        assertTrue(resources.contains(":elcoreDdl SKIPPED"), resources);
        String elcore = run("elcore", "--dry-run").getOutput();
        assertTrue(elcore.contains(":elcoreDdl SKIPPED"), elcore);

        // Generation only by hand: a build copies its resources without loading the model.
        writeBuild(
                "plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { output = 'v2'; generateBeforeCompile = false; ddl { databases = ['h2'] } }");
        resources = run("processResources", "--dry-run").getOutput();
        assertTrue(!resources.contains(":elcoreDdl"), resources);
        elcore = run("elcore", "--dry-run").getOutput();
        assertTrue(elcore.contains(":elcoreDdl SKIPPED"), "elcore still writes the DDL: " + elcore);
    }

    /** What a run of elcore runs, in order, and what elcore itself would: the task's main class. */
    private String elcoreRuns(String... arguments) {
        String[] dryRun = new String[arguments.length + 2];
        dryRun[0] = "elcore";
        System.arraycopy(arguments, 0, dryRun, 1, arguments.length);
        dryRun[arguments.length + 1] = "--dry-run";
        StringBuilder tasks = new StringBuilder();
        for (String line : run(dryRun).getOutput().split("\r?\n")) {
            if (line.matches(":elcore\\S* SKIPPED"))
                tasks.append(line.substring(1, line.indexOf(' '))).append(' ');
        }
        String[] report = new String[arguments.length + 1];
        report[0] = "reportElcoreTask";
        System.arraycopy(arguments, 0, report, 1, arguments.length);
        return tasks + reportOf(run(report));
    }

    private static final String ELCORE_TASK = "tasks.register('reportElcoreTask') {\n"
            + "    doLast { def t = tasks.getByName('elcore')\n"
            + "        println '<<<' + (t.enabled ? t.mainClass.get().tokenize('.').last() : 'nothing') + '>>>' }\n"
            + "}";

    private static final String BY_ELCORE3 = "elcore3 elcore nothing";
    private static final String BY_THE_EXTRACTOR = "elcore ModelExtractor";

    /**
     * elcore was the 2.x generator in every project, and wrote 2.x's code over a project's 3.0 code - the edits
     * with it. It generates what the build does now.
     */
    @Test
    @DisplayName("elcore generates what the project is set to")
    public void elcoreFollowsTheProject() throws IOException {
        writeSettings("single");
        write("src/main/resources/blueprint/shop/env.yml", "elasticore:\n");
        String plugins = "plugins { id 'java'; id 'io.elasticore' }";

        for (String block : new String[] {
            "",
            "elasticore { output = 'v3' }",
            "elasticore { architecture = 'hexagonal' }",
            "elasticore { language = 'kotlin' }",
            "elasticore { rules = ['com.acme.rules.AcmeRules'] }"
        }) {
            writeBuild(plugins, block, ELCORE_TASK);
            assertEquals(BY_ELCORE3, elcoreRuns(), block);
        }
        writeBuild(plugins, "", ELCORE_TASK);
        assertEquals(BY_ELCORE3, elcoreRuns("-Pdomain=shop", "-PddlBaseline"));
        assertEquals("elcoreValidate elcore nothing", elcoreRuns("-Pmode=valid"));
        // Deletes the files 2.x stamped, and writes none.
        assertEquals(BY_THE_EXTRACTOR, elcoreRuns("-Pmode=clean"));
        // 2.x's code for this run - and the pair the rule engine refuses goes to it.
        assertEquals(BY_THE_EXTRACTOR, elcoreRuns("-Pv2"));
        writeBuild(plugins, "elasticore { architecture = 'hexagonal' }", ELCORE_TASK);
        assertEquals(BY_ELCORE3, elcoreRuns("-Pv2"));

        writeBuild(plugins, "elasticore { output = 'v2' }", ELCORE_TASK);
        assertEquals(BY_THE_EXTRACTOR, elcoreRuns());
        assertEquals(BY_THE_EXTRACTOR, elcoreRuns("-Pmode=valid"));

        // The client the build writes with its server comes with elcore too.
        writeBuild(plugins, "elasticore { typescriptClient = true }", ELCORE_TASK);
        assertEquals("elcore3 elcore3ts elcore nothing", elcoreRuns());
    }

    @Test
    @DisplayName("elcore in a project without a domain asks for one, whatever the project is set to")
    public void elcoreStartsAnEmptyProject() throws IOException {
        writeSettings("multi", "core-domain", "app");
        String[] blocks = {"", "elasticore { architecture = 'hexagonal' }", "elasticore { output = 'v2' }"};
        for (String block : blocks) {
            writeBuild("plugins { id 'java'; id 'io.elasticore' }", block, ELCORE_TASK);
            assertEquals(BY_THE_EXTRACTOR, elcoreRuns(), block);
        }
        // A folder without an env.yml is no domain.
        write("src/main/resources/blueprint/notes/readme.txt", "x");
        // The configuration cache keeps the generator's classpath, so there is one to resolve.
        writeBuild(
                "plugins { id 'java'; id 'io.elasticore' }",
                "dependencies { elasticore files('elasticore-base.jar') }");
        String empty = run("elcore", "--dry-run", "--configuration-cache").getOutput();
        assertTrue(empty.contains(":elcore SKIPPED") && !empty.contains(":elcore3"), empty);
        // The domain the questions wrote, seen by the next run of a build whose configuration was kept.
        write("src/main/resources/blueprint/shop/env.yml", "elasticore:\n");
        String started = run("elcore", "--dry-run", "--configuration-cache").getOutput();
        assertTrue(started.contains(":elcore3 SKIPPED"), started);
    }

    @Test
    @DisplayName("in a multi-module build the modules' domains count")
    public void elcoreFollowsTheModules() throws IOException {
        writeSettings("multi", "core-domain", "app");
        write("core-domain/src/main/resources/blueprint/shop/env.yml", "elasticore:\n");
        blueprintIn("app");
        moduleBuild("core-domain");
        moduleBuild("app");
        writeBuild("plugins { id 'java'; id 'io.elasticore' }", ELCORE_TASK);
        assertEquals(BY_ELCORE3, elcoreRuns());
        // The 2.x generator reads no clean across modules: it generated, and does so with the project's own generator.
        assertEquals(BY_ELCORE3, elcoreRuns("-Pmode=clean"));
    }

    @Test
    @DisplayName("-Pmode=<property>:<value> reaches the rule engine as the property")
    public void aModeThatIsAPropertyIsPassed() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "tasks.register('reportElcore3') {\n"
                        + "    doLast { println '<<<' + tasks.getByName('elcore3')"
                        + ".systemProperties['elasticore.domain'] + '>>>' }\n"
                        + "}");
        assertEquals("hr", reportOf(run("reportElcore3", "-Pmode=elasticore.domain:hr")));
    }

    @Test
    @DisplayName("output = 'v3' is passed as the choice it is")
    public void outputV3IsPassed() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore' }",
                "elasticore { output = 'v3' }",
                REPORTER);

        String reported = reportOf(run("reportElcore"));
        assertTrue(reported.contains("elasticore.rules.v3=true"), reported);
        assertTrue(!reported.contains("elasticore.rules.v2"), reported);
    }

    @Test
    @DisplayName("graphql: in blueprint/env.yml wires the schema writer as it does in a domain's env.yml")
    public void theRootEnvTurnsTheGraphQlWriterOn() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'java'; id 'io.elasticore' }");
        write(
                "src/main/resources/blueprint/shop/env.yml",
                "elasticore:\n  config:\n    domainName: shop\n  namespace:\n    dto:\n");
        String none = run("processResources", "--dry-run").getOutput();
        assertTrue(!none.contains(":elcoreGraphQl"), none);

        // Every domain inherits blueprint/env.yml (issue 248), so graphql: there is graphql: in each.
        write(
                "src/main/resources/blueprint/env.yml",
                "elasticore:\n  config:\n    mode: jpa\n    graphql:\n      enable: true\n      path: /graphql\n");
        String root = run("processResources", "--dry-run").getOutput();
        assertTrue(root.contains(":elcoreGraphQl SKIPPED"), root);

        // As in the domain's own file, which it did before.
        write("src/main/resources/blueprint/env.yml", "elasticore:\n  config:\n    mode: jpa\n");
        write(
                "src/main/resources/blueprint/shop/env.yml",
                "elasticore:\n  config:\n    domainName: shop\n    graphql:\n      enable: true\n");
        String domain = run("processResources", "--dry-run").getOutput();
        assertTrue(domain.contains(":elcoreGraphQl SKIPPED"), domain);
    }

    @Test
    @DisplayName("graphql: in a module's blueprint wires the schema writer of the modules")
    public void theGraphQlOfAModuleIsWritten() throws IOException {
        writeSettings("multi", "core", "web");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                // The generator is not what is asked here.
                "elasticore { generateBeforeCompile = false }");
        for (String module : new String[] {"core", "web"}) write(module + "/build.gradle", "plugins { id 'java' }\n");
        write(
                "core/src/main/resources/blueprint/shop/env.yml",
                "elasticore:\n  config:\n    domainName: shop\n  namespace:\n    dto:\n");
        String none = run("processResources", "--dry-run").getOutput();
        assertTrue(!none.contains(":elcoreGraphQl"), none);

        write(
                "core/src/main/resources/blueprint/shop/env.yml",
                "elasticore:\n  config:\n    domainName: shop\n    graphql:\n      enable: true\n");
        // The controllers may be put into another module by the namespace: each has the task, and one without any skips
        // it.
        String both = run("processResources").getOutput();
        assertTrue(both.contains(":core:elcoreGraphQl SKIPPED") && both.contains(":web:elcoreGraphQl SKIPPED"), both);

        // One with a controller runs it - and here finds no runtime library to run it with.
        write("web/src/main/java/a/ShopGraphQlController.java", "package a;\n\nclass ShopGraphQlController {}\n");
        String refused = runAndFail("processResources", "--continue").getOutput();
        assertTrue(
                refused.contains(":web:elcoreGraphQl FAILED") && refused.contains(":core:elcoreGraphQl SKIPPED"),
                refused);
        assertTrue(refused.contains("GraphQlSchemaWriter"), refused);
    }

    @Test
    @DisplayName("2.x's code cannot be asked of a hexagon, and an unknown output is refused")
    public void outputV2RefusesWhatOnlyTheRuleEngineReads() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { output = 'v2'; architecture = 'hexagonal' }");
        String refused = runAndFail("compileJava", "--dry-run").getOutput();
        assertTrue(refused.contains("output = 'v2'"), refused);

        writeBuild("plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { output = 'v4' }");
        String unknown = runAndFail("compileJava", "--dry-run").getOutput();
        assertTrue(unknown.contains("'v3' (the default) or 'v2'"), unknown);
    }

    @Test
    @DisplayName("a build on the rule engine waits for the rule engine")
    public void theOrderingFollowsTheDeclaration() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { architecture = 'hexagonal' }");

        String output = run("compileJava", "--dry-run").getOutput();

        // Waiting for the other generator would let compilation start against
        // a tree nothing had written - the same class of failure as compiling
        // before generation, arrived at from the other side.
        assertTrue(output.contains(":elcore3"), output);
        assertTrue(!output.contains(":elcore SKIPPED"),
                "a rule-engine project also waits for the 2.x extractor: " + output);
    }

    @Test
    @DisplayName("the TypeScript client is written with the build when asked for, and only then")
    public void theTypescriptClientRunsWithTheBuildWhenAsked() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { architecture = 'hexagonal' }");
        String off = run("compileJava", "--dry-run").getOutput();
        // Registered, never run by a build: the client went stale after every model change.
        assertTrue(!off.contains(":elcore3ts"), off);
        // Named by hand, the client comes after the server's code in whichever order they are named.
        String both = run("elcore3ts", "elcore3", "--dry-run").getOutput();
        assertTrue(both.indexOf(":elcore3 SKIPPED") < both.indexOf(":elcore3ts SKIPPED"), both);

        writeBuild(
                "plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { architecture = 'hexagonal'; typescriptClient = true }",
                "tasks.register('reportElcore3') {\n"
                        + "    doLast {\n"
                        + "        def t = tasks.getByName('elcore3')\n"
                        + "        println '<<<' + t.systemProperties.collect { k, v -> k + '=' + v }.join(';') + '>>>'\n"
                        + "    }\n"
                        + "}",
                "tasks.register('reportElcore3ts') {\n"
                        + "    doLast {\n"
                        + "        def t = tasks.getByName('elcore3ts')\n"
                        + "        println '<<<' + t.systemProperties.collect { k, v -> k + '=' + v }.join(';') + '>>>'\n"
                        + "    }\n"
                        + "}");
        String on = run("compileJava", "--dry-run").getOutput();
        assertTrue(on.contains(":elcore3 SKIPPED"), on);
        assertTrue(on.contains(":elcore3ts SKIPPED"), on);
        assertTrue(on.indexOf(":elcore3 SKIPPED") < on.indexOf(":elcore3ts SKIPPED"), on);
        assertTrue(on.indexOf(":elcore3ts SKIPPED") < on.indexOf(":compileJava SKIPPED"), on);
        // elcore3 is told, so it does not warn of a client it did not refresh.
        assertTrue(reportOf(run("reportElcore3")).contains("elasticore.rules.tsWithBuild=true"));
        // And so is the client's run: what the server's run said about the DSL is not said twice (issue 370).
        assertTrue(reportOf(run("reportElcore3ts")).contains("elasticore.rules.tsWithBuild=true"));
    }

    @Test
    @DisplayName("elcoreValidate runs the build's own configuration as a check, and never with the build")
    public void theValidationIsTheBuildsOwnCheck() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { architecture = 'hexagonal'; language = 'java' }",
                "tasks.register('reportValidate') {\n"
                        + "    doLast {\n"
                        + "        def t = tasks.getByName('elcoreValidate')\n"
                        + "        println '<<<' + t.systemProperties.collect { k, v -> k + '=' + v }.join(';') + '>>>'\n"
                        + "    }\n"
                        + "}");
        String build = run("compileJava", "--dry-run").getOutput();
        assertTrue(!build.contains(":elcoreValidate"), build);
        String plain = reportOf(run("reportValidate"));
        assertTrue(plain.contains("elasticore.validate=true"), plain);
        assertTrue(plain.contains("elasticore.architecture=hexagonal"), plain);
        assertTrue(!plain.contains("elasticore.validate.strict"), plain);
        assertTrue(reportOf(run("reportValidate", "-Pstrict")).contains("elasticore.validate.strict=true"));

        // A build that keeps 2.x's code: the 2.x generator's own check.
        writeBuild(
                "plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { output = 'v2' }",
                "tasks.register('reportValidate') {\n"
                        + "    doLast {\n"
                        + "        def t = tasks.getByName('elcoreValidate')\n"
                        + "        println '<<<' + t.mainClass.get() + ';' + t.systemProperties.collect { k, v -> k + '=' + v }"
                        + ".join(';') + '>>>'\n"
                        + "    }\n"
                        + "}");
        String twoX = reportOf(run("reportValidate"));
        assertTrue(twoX.startsWith("io.elasticore.base.extract.ModelExtractor;"), twoX);
        assertTrue(twoX.contains("mode=valid"), twoX);
    }

    @Test
    @DisplayName("a failed check says its first reason and the report, or where the reason is")
    public void aFailedCheckSaysWhy() throws IOException {
        File failure =
                projectDir.resolve("build/elasticore/migration-check.failure").toFile();
        long started = System.currentTimeMillis();
        assertEquals(
                "elcoreMigrationCheck failed (exit value 1) - the reason is in its output above",
                ElastiCorePlugin.failureMessage("elcoreMigrationCheck", 1, failure, started));
        write("build/elasticore/migration-check.failure", "[shop] enum Channel.STORE: too long\n/p/report.md\n");
        assertEquals(
                "elcoreMigrationCheck failed: [shop] enum Channel.STORE: too long - the report: /p/report.md",
                ElastiCorePlugin.failureMessage("elcoreMigrationCheck", 1, failure, started));
        // A file an earlier run left - one the task could not delete, held open - is not this run's reason.
        assertTrue(failure.setLastModified(started - 60_000L));
        assertEquals(
                "elcoreMigrationCheck failed (exit value 1) - the reason is in its output above",
                ElastiCorePlugin.failureMessage("elcoreMigrationCheck", 1, failure, started));
        write("build/elasticore/migration-check.failure", "2 model check failure(s)\n\n");
        assertEquals(
                "elcoreValidate failed: 2 model check failure(s)",
                ElastiCorePlugin.failureMessage("elcoreValidate", 1, failure, started));
        write("build/elasticore/migration-check.failure", "\n");
        assertTrue(ElastiCorePlugin.failureMessage("elcoreValidate", 2, failure, started)
                .endsWith("(exit value 2) - the" + " reason is in its output above"));
    }

    /**
     * The check's process stands in for the generator: it writes the reason
     * where the plugin told it, and exits 1 - or 0. Run with the configuration
     * cache, which the task's actions must survive.
     */
    @Test
    @DisplayName("elcoreMigrationCheck and elcoreValidate fail with the generator's reason, not the exit value")
    public void aFailingCheckFailsTheTaskWithItsReason() throws IOException {
        writeSettings("single");
        write(
                "src/main/java/Refuse.java",
                "import java.nio.file.*;\n"
                        + "public class Refuse {\n"
                        + "    public static void main(String[] args) throws Exception {\n"
                        + "        if (args[0].equals(\"pass\")) return;\n"
                        + "        Path p = Paths.get(System.getProperty(\"elasticore.failure.file\"));\n"
                        + "        Files.createDirectories(p.getParent());\n"
                        + "        Files.write(p, java.util.Arrays.asList(\"[shop] enum Channel.STORE: field 'code'"
                        + " value 'STORE' (length 5) exceeds max length 3.\", \"/p/migration-check.md\"));\n"
                        + "        System.exit(1);\n"
                        + "    }\n"
                        + "}\n");
        String standIn = "elasticore { generateBeforeCompile = false }\n"
                + "['elcoreMigrationCheck', 'elcoreValidate'].each { n ->\n"
                + "    tasks.named(n) { classpath = sourceSets.main.runtimeClasspath; mainClass = 'Refuse'; args 'ARG' }\n"
                + "}";
        writeBuild("plugins { id 'java'; id 'io.elasticore' }", standIn.replace("ARG", "refuse"));

        for (String task : new String[] {"elcoreMigrationCheck", "elcoreValidate"}) {
            String output = runAndFail(task, "--configuration-cache").getOutput();
            assertTrue(
                    output.contains("> " + task + " failed: [shop] enum Channel.STORE: field 'code' value 'STORE'"
                            + " (length 5) exceeds max length 3. - the report: /p/migration-check.md"),
                    output);
            assertTrue(!output.contains("non-zero exit value"), output);
            assertTrue(!output.contains("Configuration cache problems found"), output);
        }
        // A build that set ignoreExitValue itself keeps it: the task does not fail.
        writeBuild(
                "plugins { id 'java'; id 'io.elasticore' }",
                standIn.replace("ARG", "refuse"),
                "tasks.named('elcoreMigrationCheck') { ignoreExitValue = true }");
        run("elcoreMigrationCheck", "--configuration-cache");
        assertTrue(runAndFail("elcoreValidate", "--configuration-cache")
                .getOutput()
                .contains("> elcoreValidate failed: [shop] enum Channel.STORE"));
        // Passing: the task passes, and the reason the last run left is gone.
        writeBuild("plugins { id 'java'; id 'io.elasticore' }", standIn.replace("ARG", "pass"));
        run("elcoreMigrationCheck", "--configuration-cache");
        assertTrue(!projectDir
                .resolve("build/elasticore/migration-check.failure")
                .toFile()
                .exists());
    }

    @Test
    @DisplayName("turning the ordering off leaves compilation alone")
    public void theOrderingCanBeDeclined() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore'; id 'java' }",
                "elasticore { generateBeforeCompile = false }");

        String output = run("compileJava", "--dry-run").getOutput();

        assertTrue(!output.contains(":elcore"), output);
    }

    @Test
    @DisplayName("the DSL files are the generation tasks' inputs, without the files generation writes there")
    public void theBlueprintIsWatched() throws IOException {
        writeSettings("single", "app");
        moduleBuild("app");
        write("src/main/resources/blueprint/env.yml", "namespace: {}\n");
        write("src/main/resources/blueprint/shop/model/entity.yml", "entity: {}\n");
        write("src/main/resources/blueprint/shop/env.yaml", "x: 1\n");
        write("src/main/resources/blueprint/schema.yml", "written: by generation\n");
        write("src/main/resources/blueprint/semantic_model.yml", "written: by generation\n");
        write("src/main/resources/blueprint/elasticore-dsl-guide.md", "# copied by generation\n");
        write("app/src/main/resources/blueprint/order/model/entity.yml", "entity: {}\n");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { modules = ['.', 'app'] }",
                // The generator's classpath is an input too; a jar named here keeps it off any repository.
                "dependencies { elasticore files('elasticore-base.jar') }",
                "tasks.register('reportInputs') {\n"
                        + "    doLast {\n"
                        + "        ['elcore', 'elcore3', 'elcore3ts'].each { n ->\n"
                        + "            def t = tasks.getByName(n)\n"
                        + "            def names = t.inputs.files.files.collect { projectDir.toPath().relativize(it.toPath())"
                        + ".toString().replace('\\\\', '/') }.findAll { it.contains('/blueprint/') }.sort()\n"
                        + "            println '<<<' + n + ':' + t.outputs.hasOutput + ':' + names.join(',') + '>>>'\n"
                        + "        }\n"
                        + "    }\n"
                        + "}");

        String output = run("reportInputs").getOutput();

        String files = "app/src/main/resources/blueprint/order/model/entity.yml,"
                + "src/main/resources/blueprint/env.yml,"
                + "src/main/resources/blueprint/shop/env.yaml,"
                + "src/main/resources/blueprint/shop/model/entity.yml";
        for (String task : new String[] {"elcore", "elcore3", "elcore3ts"}) {
            // No outputs: the task still runs every time, as it did.
            assertTrue(output.contains("<<<" + task + ":false:" + files + ">>>"), output);
        }
    }

    @Test
    @DisplayName("the reload trigger is touched when the classes or resources change, and only then")
    public void theReloadTriggerFollowsTheBuild() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore'; id 'java' }", "elasticore { generateBeforeCompile = false }");
        write("src/main/java/demo/A.java", "package demo; public class A {}\n");
        Path trigger = projectDir.resolve("build/elasticore/reload/" + ElastiCorePlugin.RELOAD_TRIGGER);

        BuildResult first = run("classes");
        assertEquals(TaskOutcome.SUCCESS, first.task(":elcoreReloadTrigger").getOutcome());
        assertTrue(Files.exists(trigger));

        BuildResult unchanged = run("classes");
        assertEquals(
                TaskOutcome.UP_TO_DATE, unchanged.task(":elcoreReloadTrigger").getOutcome());

        write("src/main/java/demo/A.java", "package demo; public class A { int x; }\n");
        assertEquals(
                TaskOutcome.SUCCESS, run("classes").task(":elcoreReloadTrigger").getOutcome());

        write("src/main/resources/application.yml", "a: 1\n");
        assertEquals(
                TaskOutcome.SUCCESS, run("classes").task(":elcoreReloadTrigger").getOutcome());
    }

    @Test
    @DisplayName("a guide copied into the blueprint does not touch the reload trigger; a class still does")
    public void theReloadTriggerLeavesTheCopiedGuidesOut() throws IOException {
        writeSettings("single");
        writeBuild("plugins { id 'io.elasticore'; id 'java' }", "elasticore { generateBeforeCompile = false }");
        write("src/main/java/demo/A.java", "package demo; public class A {}\n");
        write("src/main/resources/blueprint/elasticore-rule-guide.md", "# copied by generation\n");
        write("src/main/resources/blueprint/elasticore-guide-index.md", "# index\n");
        write("src/main/resources/blueprint/shop/model/entity.yml", "entity: {}\n");
        assertEquals(
                TaskOutcome.SUCCESS, run("classes").task(":elcoreReloadTrigger").getOutcome());

        // The guides written again, as generation and processResources do on every build.
        write("src/main/resources/blueprint/elasticore-rule-guide.md", "# copied by generation, again\n");
        write("src/main/resources/blueprint/elasticore-guide-index.md", "# index, again\n");
        BuildResult guides = run("classes");
        assertEquals(TaskOutcome.SUCCESS, guides.task(":processResources").getOutcome());
        assertEquals(TaskOutcome.UP_TO_DATE, guides.task(":elcoreReloadTrigger").getOutcome());

        // Everything else still counts: a class, a blueprint model file.
        write("src/main/java/demo/A.java", "package demo; public class A { int x; }\n");
        assertEquals(
                TaskOutcome.SUCCESS, run("classes").task(":elcoreReloadTrigger").getOutcome());
        write("src/main/resources/blueprint/shop/model/entity.yml", "entity: { }\n");
        assertEquals(
                TaskOutcome.SUCCESS, run("classes").task(":elcoreReloadTrigger").getOutcome());
    }

    @Test
    @DisplayName("in a multi-module build every module's trigger follows every module's classes")
    public void theReloadTriggerFollowsEveryModule() throws IOException {
        writeSettings("multi", "core", "app");
        write("core/build.gradle", "plugins { id 'java' }\n");
        write("app/build.gradle", "plugins { id 'java' }\ndependencies { implementation project(':core') }\n");
        writeBuild("plugins { id 'io.elasticore' }", "elasticore { generateBeforeCompile = false }");
        write("core/src/main/java/demo/Core.java", "package demo; public class Core {}\n");
        write("app/src/main/java/demo/App.java", "package demo; public class App { Core core; }\n");
        Path appTrigger = projectDir.resolve("app/build/elasticore/reload/" + ElastiCorePlugin.RELOAD_TRIGGER);

        run("classes");
        String before = new String(Files.readAllBytes(appTrigger), StandardCharsets.UTF_8);

        // A change in core alone - the application module's classes stay as they were.
        write("core/src/main/java/demo/Core.java", "package demo; public class Core { int x; }\n");
        BuildResult changed = run("classes");
        assertEquals(TaskOutcome.SUCCESS, changed.task(":elcoreReloadTrigger").getOutcome());
        assertTrue(!before.equals(new String(Files.readAllBytes(appTrigger), StandardCharsets.UTF_8)));

        // A module that applies the plugin too keeps its own task; the build is not refused.
        write(
                "app/build.gradle",
                "plugins { id 'java'; id 'io.elasticore' }\n"
                        + "elasticore { generateBeforeCompile = false }\n"
                        + "dependencies { implementation project(':core') }\n");
        BuildResult both = run("classes");
        assertEquals(TaskOutcome.SUCCESS, both.task(":app:elcoreReloadTrigger").getOutcome());
    }

    @Test
    @DisplayName("gradle -q asks the generator for warnings and errors only, also with the configuration cache")
    public void aQuietBuildIsAQuietGenerator() throws IOException {
        writeSettings("single");
        writeBuild(
                "plugins { id 'io.elasticore' }",
                "elasticore { generateBeforeCompile = false }",
                "def names = ['elcore', 'elcore3', 'elcore3ts', 'elcoreDdl', 'elcoreMigrationCheck', 'elcoreValidate',"
                        + " 'elcoreGraphQl']",
                "tasks.register('reportQuiet') {\n"
                        + "    def providers = names.collect { tasks.named(it).get().jvmArgumentProviders.toList() }\n"
                        + "    doLast {\n"
                        + "        println '<<<' + providers.collect { of -> of.collectMany { it.asArguments().toList() }"
                        + " }.join(';') + '>>>'\n"
                        + "    }\n"
                        + "}");
        String quiet = "[-Delasticore.quiet=true]";
        assertEquals(
                String.join(";", java.util.Collections.nCopies(7, "[]")),
                reportOf(run("reportQuiet", "--configuration-cache")));
        // From the cache the build above wrote, at another log level.
        assertEquals(
                String.join(";", java.util.Collections.nCopies(7, quiet)),
                reportOf(run("reportQuiet", "--configuration-cache", "-q")));
    }

    // ---- the harness --------------------------------------------------

    /**
     * A task that prints what elcore was configured with.
     *
     * Nothing is executed: the properties are settled while the build is
     * configured, so they can be read without starting a process - which also
     * keeps the framework jar, and a repository to fetch it from, out of a
     * test that is about wiring.
     */
    private static final String REPORTER =
            "tasks.register('reportElcore') {\n"
            + "    doLast {\n"
            + "        def elcore = tasks.getByName('elcore')\n"
            + "        println '<<<' + elcore.systemProperties.collect { k, v -> k + '=' + v }.join(';') + '>>>'\n"
            + "    }\n"
            + "}";

    private String reportOf(BuildResult result) {
        String output = result.getOutput();
        int open = output.indexOf("<<<");
        int close = output.indexOf(">>>", open);
        assertTrue(open >= 0 && close > open, "the reporter printed nothing:\n" + output);
        return output.substring(open + 3, close);
    }

    private BuildResult run(String... arguments) {
        String[] withStacktrace = new String[arguments.length + 1];
        System.arraycopy(arguments, 0, withStacktrace, 0, arguments.length);
        withStacktrace[arguments.length] = "--stacktrace";

        return GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments(withStacktrace)
                .forwardOutput()
                .build();
    }

    private BuildResult runAndFail(String... arguments) {
        return GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments(arguments)
                .forwardOutput()
                .buildAndFail();
    }

    private void writeSettings(String name, String... modules) throws IOException {
        StringBuilder text = new StringBuilder("rootProject.name = '" + name + "'\n");
        for (String module : modules) {
            text.append("include('").append(module).append("')\n");
        }
        write("settings.gradle", text.toString());
    }

    private void writeBuild(String... blocks) throws IOException {
        write("build.gradle", String.join("\n\n", blocks) + "\n");
    }

    private void moduleBuild(String module) throws IOException {
        write(module + "/build.gradle", "// a module of the sample build\n");
    }

    private void blueprintIn(String module) throws IOException {
        Files.createDirectories(projectDir.resolve(module + "/src/main/resources/blueprint/demo"));
    }

    private void write(String path, String content) throws IOException {
        File file = projectDir.resolve(path).toFile();
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs(),
                "could not create " + file.getParent());
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("the framework version it resolves is the version it was built with")
    public void theVersionIsGenerated() {
        // Written by hand this would be a second place to bump, and the one
        // people forget - which is how an install snippet ends up four minors
        // behind, as this project's README did.
        assertEquals(Versions.ELASTICORE.trim(), Versions.ELASTICORE,
                "the generated version carries whitespace");
        assertTrue(Versions.ELASTICORE.startsWith("3."),
                "unexpected generated version: " + Versions.ELASTICORE);
    }
}
