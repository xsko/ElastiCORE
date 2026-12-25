package io.elasticore.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.verify.CheckedRun;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The plugin driven by a real {@code mvn}, on the blueprints of the samples: a Maven build generates the files the
 * sample's Gradle build generates, compiles them and passes the sample's tests. Skipped where the machine has no Maven
 * 3.9 or later.
 *
 * <p>The build puts this plugin, elasticore-base and elasticore-springboot3 into a repository folder of its own first,
 * and Maven keeps what it downloads there (build.gradle).
 */
class MavenBuildTest {

    private static final Path SAMPLES = Path.of(System.getProperty("elasticore.it.samples"));
    private static final Path WORK = Path.of(System.getProperty("elasticore.it.work"));

    private static String mvn;

    @BeforeAll
    static void findMaven() throws Exception {
        mvn = maven();
        Assumptions.assumeTrue(mvn != null, "no mvn 3.9 or later on the PATH");
    }

    @Test
    @DisplayName("elasticore-template-mybatis: the files Gradle generates, compiled, and the sample's tests pass")
    void theMyBatisSample() throws Exception {
        Path sample = SAMPLES.resolve("elasticore-template-mybatis");
        Path project = project("mybatis");
        copy(sample, project, "src/main/resources/blueprint/shop", "src/test");

        String output = run(project, 0, "test");

        assertTrue(output.contains("Spring Boot: 3.5.16 (build)"), output);
        assertTrue(output.contains("Tests run:"), output);
        assertSameFiles(sample, project);
        // What a run leaves for the next one is in Maven's build directory.
        assertTrue(Files.isRegularFile(project.resolve("target/elasticore/server.mode")));
        assertFalse(Files.exists(project.resolve("build")));

        // Up to date: the check passes, and says so in its report.
        run(project, 0, "elasticore:validate");
        assertTrue(read(project.resolve("target/elasticore/validate.md")).contains("**Passed.**"));

        // A field more in the DSL, not generated yet: the check fails with its reason and the report.
        Path entity = project.resolve("src/main/resources/blueprint/shop/model/entity.yml");
        String model = read(entity);
        String more = model.replaceFirst("(?m)^( +)(name: string\\(50\\)!.*)$", "$1$2\n$1nickname: string(30)");
        assertFalse(model.equals(more), "no field to add one after");
        write(entity, more);
        String stale = run(project, 1, "elasticore:validate");
        assertTrue(stale.contains("elasticore:validate failed: "), stale);
        assertTrue(stale.contains("generated file(s) not up to date - the report: "), stale);
        assertTrue(stale.contains("mvn elasticore:generate"), stale);

        // The goals of the other tasks, by hand.
        run(project, 0, "elasticore:ts", "-Delasticore.domain=shop");
        assertTrue(Files.isDirectory(project.resolve("src/main/ts")));
        String erd = run(project, 0, "elasticore:generate", "elasticore:ddl", "-Delasticore.erd");
        assertTrue(
                Files.isRegularFile(
                        project.resolve("target/elasticore/erd/elasticore-template-mybatis/postgresql.json")),
                erd);
        run(project, 0, "elasticore:migration-check");
        assertTrue(Files.isRegularFile(project.resolve("target/elasticore/migration-check.md")));
    }

    @Test
    @DisplayName("elasticore-template-ddd: the same, with the GraphQL schema written from the compiled classes")
    void theHexagonalSample() throws Exception {
        Path sample = SAMPLES.resolve("elasticore-template-ddd");
        Path project = project("ddd");
        String main = "src/main/java/io/elasticore/sample/ddd/";
        copy(
                sample,
                project,
                "src/main/resources/blueprint/billing",
                "src/main/resources/blueprint/board",
                "src/main/resources/blueprint/catalog",
                "src/main/resources/blueprint/forum",
                "src/main/resources/blueprint/shop",
                // The sample's own classes (its .gitignore lists them), and its tests.
                main + "billing/application/ReceiptingListener.java",
                main + "board/application/PostService.java",
                main + "shop/application/LoyaltyListener.java",
                main + "shop/domain/model/OrderRules.java",
                main + "shop/domain/service/PricingService.java",
                "src/test/java/ddd",
                "src/test/java/io/elasticore/sample/ddd/forum/ForumContractSupport.java",
                "src/test/java/io/elasticore/sample/ddd/shop/domain/service/WebAwarePricing.java",
                "src/test/resources");

        String output = run(project, 0, "test");

        assertTrue(output.contains("Spring Boot: 3.3.2 (build)"), output);
        assertTrue(output.contains("controller(s), schema checked"), output);
        assertSameFiles(sample, project);
        assertTrue(Files.isRegularFile(project.resolve("target/classes/graphql/shop.graphqls")));
    }

    @Test
    @DisplayName("a root POM's plugin generates for every module once, also when one module is built alone")
    void aBuildOfSeveralModules() throws Exception {
        Path project = project("modules");
        write(project.resolve("core/src/main/resources/blueprint/crm/env.yml"), env("crm"));
        write(
                project.resolve("core/src/main/resources/blueprint/crm/model/entity.yml"),
                "entity:\n  Customer:\n    meta: entity @dto\n    fields:\n      customerId: long @id @sequence\n"
                        + "      name: string(50)!\n");
        write(project.resolve("app/src/main/resources/blueprint/order/env.yml"), env("order"));
        write(
                project.resolve("app/src/main/resources/blueprint/order/model/entity.yml"),
                "entity:\n  Purchase:\n    meta: entity @dto\n    fields:\n      purchaseId: long @id @sequence\n"
                        + "      customer: Customer\n");

        String all = run(project, 0, "generate-sources");
        Path customer = project.resolve("core/src/main/java/com/acme/crm/domain/model/CustomerBase.java");
        Path purchase = project.resolve("app/src/main/java/com/acme/order/domain/model/PurchaseBase.java");
        // Its key by the dictionary's words for it (naming).
        assertTrue(read(customer).contains("@Column(name = \"cust_id\""), read(customer));
        assertTrue(read(purchase).contains("Customer customer"), all);
        assertEquals(1, all.split("\\[elcore3\\] modules", -1).length - 1, all);
        // The project's one schema, in the first module by name: as a Gradle build of the same modules.
        assertTrue(Files.isRegularFile(project.resolve("app/src/main/resources/blueprint/schema.yml")), all);
        // And the guides beside it: the root has no blueprint of its own.
        assertTrue(Files.isRegularFile(project.resolve("app/src/main/resources/blueprint/elasticore-dsl-guide.md")));
        assertFalse(all.contains("Failed to copy"), all);
        assertFalse(all.contains("is generated by itself"), all);

        // Quiet: nothing of a run without a warning, and of one that stops what stops it.
        String quiet = run(project, 0, "-q", "generate-sources");
        assertFalse(quiet.contains("elcore3") || quiet.contains("Generated"), quiet);
        Path entity = project.resolve("app/src/main/resources/blueprint/order/model/entity.yml");
        String model = read(entity);
        write(entity, model.replace("customer: Customer", "customer:"));
        quiet = run(project, 1, "-q", "generate-sources");
        assertTrue(quiet.contains("entity.yml:6: Purchase.customer has no type"), quiet);
        assertFalse(quiet.contains("=== elcore3") || quiet.contains("Generated"), quiet);
        write(entity, model);

        // In one module's folder, the whole project from the root: this module names a type of the other.
        Files.delete(purchase);
        Files.delete(customer);
        run(project.resolve("app"), 0, "generate-sources");
        assertTrue(Files.isRegularFile(purchase));
        assertTrue(read(customer).contains("@Column(name = \"cust_id\""), read(customer));

        // Off for the build, and still there by hand.
        Files.delete(purchase);
        String pom = read(project.resolve("pom.xml"));
        write(
                project.resolve("pom.xml"),
                pom.replace("<configuration>", "<configuration><generateBeforeCompile>false</generateBeforeCompile>"));
        run(project, 0, "generate-sources");
        assertFalse(Files.exists(purchase));
        run(project, 0, "elasticore:generate");
        assertTrue(Files.isRegularFile(purchase));

        // In a profile that is off a module is left as it is. Its own folder is a run with that profile, of the root's.
        Files.delete(purchase);
        write(
                project.resolve("pom.xml"),
                pom.replace("<module>app</module>", "")
                        .replace(
                                "<build>",
                                "<profiles><profile><id>app</id><modules><module>app</module></modules></profile></profiles>\n"
                                        + "  <build>"));
        String off = run(project, 0, "generate-sources");
        assertFalse(off.contains("acme-app"), off);
        assertFalse(Files.exists(purchase), off);
        assertTrue(
                Files.isRegularFile(project.resolve("app/src/main/java/com/acme/order/domain/model/Purchase.java")),
                off);
        assertTrue(off.contains(" - app (order) has a blueprint and is not among this run's modules"), off);
        run(project.resolve("app"), 0, "generate-sources");
        assertTrue(Files.isRegularFile(purchase));
        assertFalse(Files.exists(project.resolve("app/.elasticore")));

        // A root that holds the plugin and lists no module: each is generated by itself, and told so.
        write(
                project.resolve("pom.xml"),
                pom.replaceAll("(?s)<modules>.*</modules>", "").replace("meta/words.yml", "../meta/words.yml"));
        write(
                project.resolve("all/pom.xml"),
                "<project><modelVersion>4.0.0</modelVersion><groupId>com.acme</groupId><artifactId>all</artifactId>"
                        + "<version>1</version><packaging>pom</packaging><modules><module>..</module>"
                        + "<module>../core</module><module>../app</module></modules></project>");
        String apart = run(project.resolve("all"), 0, "generate-sources");
        assertTrue(apart.contains("acme-app is generated by itself: the POM that holds the plugin does not"), apart);
        assertTrue(apart.contains("cannot name the types of acme-core"), apart);
        assertTrue(apart.contains("Purchase.customer: unresolved type 'Customer'"), apart);

        // Refused before anything runs, in the words of a POM.
        write(project.resolve("pom.xml"), pom.replace("<configuration>", "<configuration><output>v2</output>"));
        String refused = run(project, 1, "generate-sources");
        assertTrue(
                refused.contains("<output>v2</output> keeps the code 2.x generates")
                        && refused.contains("<architecture>ddd</architecture>"),
                refused);
        assertFalse(refused.contains("[elcore3]"), refused);
    }

    @Test
    @DisplayName("a project without a domain is refused by the build, and asked for one by the goal typed")
    void aNewProject() throws Exception {
        Path project = project("start");
        String refused = run(project, 1, "generate-sources");
        assertTrue(refused.contains("no blueprint domain in "), refused);
        assertTrue(refused.contains("run mvn elasticore:generate to create one"), refused);

        String asked = answer(project, "y\ncrm\ncom.acme\n3\nj\ny\n", 0, "elasticore:generate");
        assertTrue(asked.contains("<architecture>hexagonal</architecture>"), asked);
        assertTrue(asked.contains("Run 'mvn compile'"), asked);
        assertFalse(asked.contains("gradle"), asked);

        run(project, 0, "generate-sources");
        assertTrue(Files.isRegularFile(project.resolve("src/main/java/com/acme/crm/domain/model/User.java")));
    }

    private static String env(String domain) {
        return "elasticore:\n  enable: true\n  config:\n    domainName: " + domain
                + "\n    framework: springboot\n    mode: jpa\n    j2ee: jakarta\n  namespace:\n    base: com.acme."
                + domain + "\n";
    }

    // ---- the harness

    /** An empty project with the POM kept in src/test/projects. */
    private static Path project(String name) throws IOException {
        Path project = WORK.resolve(name);
        delete(project);
        copyTree(Path.of("src/test/projects", name), project);
        return project;
    }

    private static void copy(Path sample, Path project, String... paths) throws IOException {
        for (String path : paths) copyTree(sample.resolve(path), project.resolve(path));
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path file : files.filter(Files::isRegularFile).collect(Collectors.toList())) {
                Path target = to.resolve(from.relativize(file).toString());
                Files.createDirectories(target.getParent());
                Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /** What an earlier run left in this test's own folder, empty folders too: one in the blueprint is a name taken. */
    private static void delete(Path project) throws IOException {
        if (!project.startsWith(WORK) || !Files.isDirectory(project)) return;
        List<Path> all;
        try (Stream<Path> found = Files.walk(project)) {
            all = found.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
        }
        for (Path each : all) Files.delete(each);
    }

    private static List<Path> list(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).collect(Collectors.toList());
        }
    }

    /**
     * Every file below src/ is there in both, with the same bytes, but the guides the build copies. Line ends are
     * git's: a committed file of the sample has the platform's.
     */
    private static void assertSameFiles(Path gradle, Path maven) throws IOException {
        Map<String, String> expected = sources(gradle);
        Map<String, String> actual = sources(maven);
        assertTrue(expected.size() > 50, "the Gradle build generated nothing: " + expected.keySet());
        assertEquals(String.join("\n", expected.keySet()), String.join("\n", actual.keySet()));
        List<String> differ = new ArrayList<>();
        for (Map.Entry<String, String> each : expected.entrySet()) {
            if (!each.getValue().equals(actual.get(each.getKey()))) differ.add(each.getKey());
        }
        assertEquals(List.of(), differ, "generated differently by Maven");
    }

    private static Map<String, String> sources(Path project) throws IOException {
        Map<String, String> out = new TreeMap<>();
        for (Path file : list(project.resolve("src"))) {
            String path = project.relativize(file).toString().replace('\\', '/');
            if (path.matches("src/main/resources/blueprint/elasticore-[^/]*\\.md")) continue;
            out.put(path, read(file).replace("\r\n", "\n"));
        }
        return out;
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    /** Runs mvn in the project, and answers what it said, its exit value checked. */
    private static String run(Path project, int expected, String... arguments) throws Exception {
        return answer(project, "", expected, arguments);
    }

    /** The same, with what a developer types while it runs. */
    private static String answer(Path project, String typed, int expected, String... arguments) throws Exception {
        List<String> command = new ArrayList<>(List.of(mvn, "-B", "-ntp"));
        command.add("-Dmaven.repo.local=" + System.getProperty("elasticore.it.repository"));
        command.add("-Delasticore.it.version=" + System.getProperty("elasticore.it.version"));
        command.addAll(List.of(arguments));
        Path log = Files.createDirectories(WORK.resolve("logs"))
                .resolve(project.getFileName() + "-"
                        + String.join("-", arguments).replace(':', '-') + ".log");
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(project.toFile())
                .redirectInput(ProcessBuilder.Redirect.PIPE)
                .redirectErrorStream(true)
                .redirectOutput(log.toFile());
        // The JDK of this test, 17 or later, whatever the machine's is.
        builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
        Process process = builder.start();
        try (var in = process.getOutputStream()) {
            in.write(typed.getBytes(StandardCharsets.UTF_8));
        }
        int exitValue = process.waitFor();
        String output = read(log);
        assertEquals(expected, exitValue, () -> command + " in " + project + ":\n" + output);
        assertEquals(List.of(), CheckedRun.broken(output), () -> command + " in " + project);
        return output;
    }

    /** The mvn on the PATH, when it is 3.9 or later; null when there is none. */
    private static String maven() throws Exception {
        boolean windows = File.separatorChar == '\\';
        for (String dir : String.valueOf(System.getenv("PATH")).split(File.pathSeparator)) {
            File found = new File(dir, windows ? "mvn.cmd" : "mvn");
            if (!found.isFile()) continue;
            Process process = new ProcessBuilder(found.getPath(), "-version")
                    .redirectErrorStream(true)
                    .start();
            String said = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            process.waitFor();
            java.util.regex.Matcher version = java.util.regex.Pattern.compile("Apache Maven (\\d+)\\.(\\d+)")
                    .matcher(said);
            if (!version.find()) return null;
            int major = Integer.parseInt(version.group(1));
            return major > 3 || major == 3 && Integer.parseInt(version.group(2)) >= 9 ? found.getPath() : null;
        }
        return null;
    }
}
