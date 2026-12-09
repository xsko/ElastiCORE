package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue 477: a domain whose env.yml names no namespace.control - and no namespace.base to lay one out
 * from - got the controller of an @expose entity at the root of src/main/java, in the default package,
 * where component scanning never finds it. 2.x writes none (ControlSrcPublisher), and neither does any
 * output now: the 3.0 code says so once per domain, the 2.x-compatible output says nothing, as 2.x.
 * The TypeScript client, which calls that controller, gets no API for the entity either.
 */
public class NoControlNamespaceTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v2",
        "elasticore.rules.v3",
        "elasticore.rules.ts"
    };

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Product:",
            "    meta: entity @expose -- product",
            "    fields:",
            "      productId: string(36) @id",
            "      name: string(100)! @search(like) -- name",
            "",
            "  Maker:",
            "    meta: entity @expose -- maker",
            "    fields:",
            "      makerId: string(36) @id",
            "      name: string(100)! -- name",
            "");

    private static final String SAID =
            "[nocshop] Product, Maker are @expose but namespace.control is not set - no controller is generated";

    private final List<File> projects = new ArrayList<File>();
    private final String[] saved = save();

    @AfterEach
    void clean() throws Exception {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
        for (File p : projects) delete(p.toPath());
    }

    @Test
    public void theJavaCodeWritesNoControllerAndSaysWhyOnce() throws Exception {
        File project = project("jpa", false);
        String log = run(project, "java", "elasticore.rules.v3");
        assertNoController(project, "ProductController.java", "MakerController.java");
        assertEquals(1, count(log, SAID), log);
        // The rest of the entity is written: the controller alone has no package to go to.
        assertTrue(written(project, "ProductService.java"), log);
    }

    @Test
    public void kotlinWritesNoControllerAndSaysWhy() throws Exception {
        File project = project("jpa", false);
        String log = run(project, "kotlin", "elasticore.rules.v3");
        assertNoController(project, "ProductController.kt", "MakerController.kt");
        assertEquals(1, count(log, SAID), log);
        assertTrue(written(project, "ProductService.kt"), log);
    }

    @Test
    public void myBatisWritesNoControllerAndSaysWhy() throws Exception {
        File project = project("mybatis", false);
        String log = run(project, "java", "elasticore.rules.v3");
        assertNoController(project, "ProductController.java", "MakerController.java");
        assertEquals(1, count(log, SAID), log);
        assertTrue(written(project, "ProductService.java"), log);
    }

    @Test
    public void mongoWritesNoControllerAndSaysWhy() throws Exception {
        File project = project("mongo", false);
        String log = run(project, "java", "elasticore.rules.v3");
        assertNoController(project, "ProductController.java", "MakerController.java");
        assertEquals(1, count(log, SAID), log);
        assertTrue(written(project, "ProductService.java"), log);
    }

    /** output = 'v2': no controller, as 2.x - and no word, as 2.x says none. */
    @Test
    public void theCompatibleOutputWritesNoControllerAndSaysNothing() throws Exception {
        File project = project("jpa", false);
        String log = run(project, "java", "elasticore.rules.v2");
        assertNoController(project, "ProductController.java", "MakerController.java");
        assertFalse(log.contains("namespace.control"), log);
        assertTrue(written(project, "ProductService.java"), log);
    }

    /** The client calls the controller: with none written, it gets no API for the entity. */
    @Test
    public void theTypeScriptClientGetsNoApi() throws Exception {
        File project = project("jpa", false);
        run(project, "java", "elasticore.rules.v3");
        System.setProperty("elasticore.rules.ts", "true");
        String log = run(project, "java", null);
        assertFalse(written(project, "ProductApi.ts"), log);
        assertFalse(written(project, "MakerApi.ts"), log);
        // Said once, by the server's run.
        assertFalse(log.contains("namespace.control"), log);
    }

    /** With namespace.control the controllers are written where it says, and nothing is said. */
    @Test
    public void withTheKeyTheControllerIsWrittenInItsPackage() throws Exception {
        File project = project("jpa", true);
        String log = run(project, "java", "elasticore.rules.v3");
        assertTrue(new File(project, "src/main/java/io/acme/nocshop/controller/ProductController.java").isFile(), log);
        assertFalse(log.contains("namespace.control"), log);
        System.setProperty("elasticore.rules.ts", "true");
        run(project, "java", null);
        assertTrue(written(project, "ProductApi.ts"));
    }

    /**
     * An aggregate's member gets no controller of its own anyway (ddd-controller): the warning names only
     * the entities that would have got one.
     */
    @Test
    public void theWarningNamesOnlyWhatWouldHaveHadAController() throws Exception {
        File project = project(
                "jpa",
                false,
                String.join(
                        "\n",
                        "entity:",
                        "  NcOrder:",
                        "    meta: entity @root @expose(20)",
                        "    fields:",
                        "      orderId: long @id @sequence",
                        "      lines: List<NcLine> @OneToMany(mappedBy=\"order\") @cascade(ALL)",
                        "",
                        "  NcLine:",
                        "    meta: entity @aggregate(NcOrder) @expose(20)",
                        "    fields:",
                        "      lineId: long @id @sequence",
                        "      order: NcOrder @ManyToOne",
                        ""));
        String log = run(project, "hexagonal", "java", null);
        assertNoController(project, "NcOrderController.java", "NcLineController.java");
        assertEquals(
                1,
                count(
                        log,
                        "[nocshop] NcOrder is @expose but namespace.control is not set - no controller is generated"),
                log);
        assertFalse(log.contains("NcLine is @expose") || log.contains("NcLine are @expose"), log);
    }

    /**
     * testCode: contract: a row of an entity of another domain is made through that domain's API - which a
     * domain without namespace.control does not have. The test that needs one is not written, and is said.
     */
    @Test
    public void aContractTestMakesNoRowThroughADomainWithoutAController() throws Exception {
        File project = project("jpa", false);
        addDomain(
                project,
                "nocbuy",
                String.join(
                        "\n",
                        "entity:",
                        "  NcPurchase:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      purchaseId: long @id @sequence",
                        "      maker: Maker! @ManyToOne",
                        ""),
                "testCode: \"contract\"");
        String log = run(project, "java", "elasticore.rules.v3");
        assertTrue(log.contains("NcPurchase: maker: it needs a Maker, which the API does not create"), log);
        assertFalse(written(project, "NcPurchaseContractTest.java"), log);
    }

    /**
     * schemaInfo: model: a relation to an entity of another domain names that entity's POST /search - which a
     * domain without namespace.control does not serve.
     */
    @Test
    public void theSchemaNamesNoSearchOfADomainWithoutAController() throws Exception {
        File project = project("jpa", false);
        addDomain(
                project,
                "nocbuy",
                String.join(
                        "\n",
                        "entity:",
                        "  NcPurchase:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      purchaseId: long @id @sequence",
                        "      maker: Maker @ManyToOne",
                        ""),
                "schemaInfo: model");
        String log = run(project, "java", "elasticore.rules.v3");
        String schema = found(project, "nocbuy-schema.json");
        assertTrue(schema.contains("\"Maker\""), schema);
        assertFalse(schema.contains("nocshop/maker/search"), schema + "\n" + log);
    }

    // ---- helpers ----------------------------------------------------------------------

    private static String found(File project, String name) throws IOException {
        try (Stream<Path> all = Files.walk(project.toPath())) {
            for (Path p : (Iterable<Path>) all::iterator) {
                if (p.getFileName().toString().equals(name)) {
                    return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                }
            }
        }
        assertTrue(false, name + " was not written in " + project);
        return null;
    }

    private static void assertNoController(File project, String... names) throws IOException {
        for (String name : names) {
            assertFalse(written(project, name), name + " in " + project);
        }
        File[] atRoot = new File(project, "src/main/java").listFiles(File::isFile);
        assertEquals(0, atRoot == null ? 0 : atRoot.length, "a class in the default package: " + project);
        File[] ktRoot = new File(project, "src/main/kotlin").listFiles(File::isFile);
        assertEquals(0, ktRoot == null ? 0 : ktRoot.length, "a class in the default package: " + project);
    }

    private static boolean written(File project, String name) throws IOException {
        try (Stream<Path> all = Files.walk(project.toPath())) {
            return all.anyMatch(p -> p.getFileName().toString().equals(name));
        }
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    private String run(File project, String language, String output) throws Exception {
        return run(project, "layered", language, output);
    }

    private String run(File project, String architecture, String language, String output) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        int code;
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            System.clearProperty("elasticore.rules.v2");
            System.clearProperty("elasticore.rules.v3");
            if (output != null) System.setProperty(output, "true");
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        assertEquals(0, code, log);
        return log;
    }

    /** A domain naming every namespace but control - and control too when asked. */
    private File project(String mode, boolean withControl) throws IOException {
        return project(mode, withControl, MODEL);
    }

    private File project(String mode, boolean withControl, String model) throws IOException {
        File dir = Files.createTempDirectory("elcore-nocontrol").toFile();
        projects.add(dir);
        File blueprint = new File(dir, "src/main/resources/blueprint/nocshop");
        assertTrue(new File(blueprint, "model").mkdirs());
        String env = String.join(
                "\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: nocshop",
                "    framework: springboot",
                "    mode: " + mode,
                "    j2ee: jakarta",
                "  namespace:",
                "    entity: io.acme.nocshop.entity",
                "    dto: io.acme.nocshop.dto",
                "    enumeration: io.acme.nocshop.enums",
                "    repository: io.acme.nocshop.repository",
                "    service: io.acme.nocshop.service",
                withControl ? "    control: io.acme.nocshop.controller" : "",
                "");
        Files.write(new File(blueprint, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    /** A second domain of the project, laid out under namespace.base, its env.yml's config holding these lines too. */
    private static void addDomain(File project, String domain, String model, String... config) throws IOException {
        File blueprint = new File(project, "src/main/resources/blueprint/" + domain);
        assertTrue(new File(blueprint, "model").mkdirs());
        List<String> env = new ArrayList<String>();
        env.add("elasticore:");
        env.add("  enable: true");
        env.add("  config:");
        env.add("    domainName: " + domain);
        env.add("    framework: springboot");
        env.add("    mode: jpa");
        env.add("    j2ee: jakarta");
        for (String line : config) env.add("    " + line);
        env.add("  namespace:");
        env.add("    base: io.acme." + domain);
        env.add("");
        Files.write(
                new File(blueprint, "env.yml").toPath(), String.join("\n", env).getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
    }

    private static String[] save() {
        String[] s = new String[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) s[i] = System.getProperty(KEYS[i]);
        return s;
    }

    private static void delete(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> all = Files.walk(root)) {
            List<Path> paths = new ArrayList<Path>();
            all.forEach(paths::add);
            for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
        }
    }
}
