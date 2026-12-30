package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * One run after another, or beside another, in one project: the version of a migration, a file saved in another charset,
 * an entity renamed by its case alone, two builds at once, a part of the domains, a copy of an address no longer named.
 */
public class RunsOfOneProjectTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.domain",
        "elasticore.ddl.now",
        "elasticore.validate",
        DdlConfig.DATABASES,
        DdlConfig.MIGRATION,
        DdlConfig.ERD
    };

    private final String[] saved = new String[KEYS.length];
    private final Locale locale = Locale.getDefault();
    private final List<File> projects = new ArrayList<File>();

    {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
    }

    @AfterEach
    void clean() throws IOException {
        Locale.setDefault(locale);
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    private static String root(String name, String... fields) {
        String id = Character.toLowerCase(name.charAt(0)) + name.substring(1) + "Id";
        StringBuilder s = new StringBuilder("  " + name
                + ":\n    meta: entity @root @expose(20) @access(*=public)\n    fields:\n      " + id
                + ": long @id @sequence\n");
        for (String f : fields) s.append("      ").append(f).append('\n');
        return s.toString();
    }

    /** Issue 609: a time in whole seconds stands for every change within its second. */
    @Test
    public void aSourceIsKeptOnceEveryChangeOfItShows() {
        assertTrue(RulesGenRunner.everyChangeShows(5123L, 5300L));
        assertFalse(RulesGenRunner.everyChangeShows(5123L, 5200L));
        assertFalse(RulesGenRunner.everyChangeShows(5000L, 5999L));
        assertTrue(RulesGenRunner.everyChangeShows(5000L, 6200L));
    }

    @Test
    public void aMigrationComesAfterTheLastOneWhateverTheClockSays() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        File project = project();
        domain(project, "shop", "jpa", "", "entity:\n" + root("Coupon", "code: string(9)"));
        run(project, 0);
        File history = new File(project, "src/main/resources/db/migration/h2");
        // Written on a machine whose clock is ahead of this one's.
        Files.write(
                new File(history, "V20991231235957__data.sql").toPath(),
                "SELECT 1;\n".getBytes(StandardCharsets.UTF_8));
        domain(project, "shop", "jpa", "", "entity:\n" + root("Coupon", "code: string(9)", "memo: string(9)"));
        // Not through CheckedRun, which gives each run a time of its own: this one asks the clock.
        assertEquals(0, RulesGenRunner.run(new String[0]));
        List<String> after = names(history).stream()
                .filter(n -> n.compareTo("V20991231235957__data.sql") > 0)
                .collect(Collectors.toList());
        assertEquals(1, after.size(), names(history).toString());
        assertTrue(after.get(0).startsWith("V20991231235958__"), after.toString());
    }

    @Test
    public void anEditedFileInAnotherCharsetIsLeftAsItIs() throws Exception {
        Assumptions.assumeTrue(Charset.isSupported("MS949"));
        File project = project();
        domain(project, "shop", "jpa", "", "entity:\n" + root("Coupon", "code: string(9)"));
        run(project, 0);
        Path entity = find(project, "Coupon.java");
        byte[] edited = (read(entity) + "// \ucfe0\ud3f0\n").getBytes("MS949");
        Files.write(entity, edited);
        domain(project, "shop", "jpa", "", "entity:\n" + root("Coupon", "code: string(9)", "memo: string(9)"));
        String log = run(project, null);
        assertArrayEquals(edited, Files.readAllBytes(entity));
        assertTrue(log.contains("Coupon.java is not in UTF-8"), log);
        // Saved in UTF-8, it is merged as any other.
        Files.write(entity, new String(edited, "MS949").getBytes(StandardCharsets.UTF_8));
        run(project, 0);
        assertTrue(read(entity).contains("memo") && read(entity).contains("// \ucfe0\ud3f0"), read(entity));
    }

    @Test
    public void aByteOrderMarkDoesNotHideThePackageLine() throws Exception {
        System.setProperty("elasticore.language", "kotlin");
        File project = project();
        domain(project, "shop", "jpa", "", "entity:\n" + root("Coupon", "code: string(9)"));
        run(project, 0);
        Path entity = find(project, "Coupon.kt");
        Files.write(entity, ("\ufeff" + read(entity) + "// mine\n").getBytes(StandardCharsets.UTF_8));
        domain(
                project,
                "shop",
                "jpa",
                "",
                "entity:\n" + root("Coupon", "code: string(9)", "until: date", "price: decimal(10.2)"));
        run(project, 0);
        String text = read(entity);
        assertTrue(text.contains("until") && text.contains("// mine"), text);
        assertTrue(text.contains("import ") && text.indexOf("package ") < text.indexOf("import "), text);
    }

    @Test
    public void anEntityRenamedByItsCaseAloneKeepsItsClassAndTheEdits() throws Exception {
        File project = project();
        Assumptions.assumeTrue(
                new File(project.getParentFile(), project.getName().toUpperCase(Locale.ROOT)).exists());
        domain(project, "shop", "jpa", "", "entity:\n" + root("Bomitem", "code: string(9)"));
        run(project, 0);
        Path was = find(project, "Bomitem.java");
        Files.write(was, (read(was) + "// mine\n").getBytes(StandardCharsets.UTF_8));
        domain(project, "shop", "jpa", "", "entity:\n" + root("BomItem", "code: string(9)"));
        String log = run(project, 0);
        String text = read(find(project, "BomItem.java"));
        assertTrue(text.contains("class BomItem") && text.contains("// mine"), text + log);
        for (String name : new String[] {"BomItemDTO.java", "BomItemRepository.java", "BomItemService.java"}) {
            assertTrue(read(find(project, name)).contains(name.replace(".java", "")), name);
        }
        assertFalse(run(project, 0).contains("  WROTE"), "built again, nothing changes");
    }

    @Test
    public void twoBuildsAtOnceRunOneAfterTheOther() throws Exception {
        File project = project();
        domain(project, "shop", "jpa", "", "entity:\n" + root("Coupon", "code: string(9)"));
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        Thread other = new Thread(() -> {
            try (RunLock lock = RunLock.of(project)) {
                held.countDown();
                Thread.sleep(700);
                // The other one is still waiting: it has written nothing.
                if (lock != null && !new File(project, "src/main/java").exists()) ended.countDown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        other.start();
        held.await();
        String log = run(project, 0);
        other.join();
        assertEquals(0, ended.getCount(), "the second run did not wait");
        assertTrue(log.contains("another build is generating this project - waiting for it"), log);
        assertNotNull(find(project, "Coupon.java"));
    }

    @Test
    public void aPartOfTheDomainsIsNamedByWholeNames() throws Exception {
        File project = project();
        domain(project, "shop", "jpa", "", "entity:\n" + root("Coupon", "code: string(9)"));
        domain(project, "workshop", "jpa", "", "entity:\n" + root("Lathe", "code: string(9)"));
        System.setProperty("elasticore.domain", "workshop");
        run(project, 0);
        assertNotNull(find(project, "Lathe.java"));
        assertFalse(there(project, "Coupon.java"), "shop is in the name of workshop, and was not asked for");
        System.setProperty("elasticore.domain", "shpo");
        String log = run(project, 1);
        assertTrue(log.contains("-Pdomain=shpo is no domain of this project") && log.contains("shop, workshop"), log);
        System.setProperty("elasticore.domain", "workshop, shop");
        run(project, 0);
        assertNotNull(find(project, "Coupon.java"));
    }

    @Test
    public void theDiagramHasTheOutboxOfAMyBatisDomain() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        System.setProperty(DdlConfig.DATABASES, "postgresql");
        File project = project();
        domain(
                project,
                "shop",
                "mybatis",
                "    outbox: true\n",
                "entity:\n  Coupon:\n"
                        + "    meta: entity @root @expose(20) @access(*=public) @event(CouponUsed)\n    fields:\n"
                        + "      couponId: long @id @sequence\n      code: string(9)\n");
        System.setProperty(DdlConfig.ERD, "true");
        run(project, 0);
        String diagram =
                read(new File(project, "build/elasticore/erd/" + project.getName() + "/postgresql.json").toPath());
        assertTrue(diagram.contains("shop_outbox"), diagram);
    }

    @Test
    public void theCopyOfAnAddressTakenOutIsNotRead() throws Exception {
        File project = project();
        domain(project, "shop", "jpa", "", "entity:\n" + root("Coupon", "code: string(9)"));
        File copies = new File(project, "src/main/resources/blueprint/shop/_resource");
        assertTrue(copies.mkdirs());
        Files.write(
                new File(copies, "model-1.yml").toPath(),
                ("entity:\n" + root("Gone", "code: string(9)")).getBytes(StandardCharsets.UTF_8));
        run(project, 0);
        assertFalse(there(project, "Gone.java"), "resource: names no address");
        // Named, it is read; a check reads the copy, and asks nobody.
        domain(
                project,
                "shop",
                "jpa",
                "    resource:\n      - http://127.0.0.1:1/model.yml\n",
                "entity:\n" + root("Coupon", "code: string(9)"));
        System.setProperty("elasticore.validate", "true");
        String log = run(project, null);
        assertTrue(log.contains("Gone.java") && !log.contains("Failed to load resource"), log);
    }

    @Test
    public void theLanguageOfTheMachineChangesNoName() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        Locale.setDefault(new Locale("tr", "TR"));
        File project = project();
        domain(project, "shop", "jpa", "", "entity:\n" + root("InvoiceItem", "ItemCode: string(9)"));
        run(project, 0);
        String ddl = read(find(project, "schema-h2.sql"));
        assertTrue(ddl.contains("CREATE TABLE invoice_item ("), ddl);
        assertFalse(ddl.contains("\u0131"), ddl);
    }

    @Test
    public void theCheckReadsAFileGivenTheRuntimesNewPackages() {
        MigrationPreview preview = new MigrationPreview();
        PrintStream run = preview.tee(new PrintStream(new ByteArrayOutputStream()));
        run.println(
                "    service      src/main/java/a/B.java  RENAMED(your edits kept; the runtime's packages, runtimePackages)");
        assertEquals(1, preview.withStatus("RENAMED").size());
    }

    // ---- a project ------------------------------------------------------------------------

    private File project() throws IOException {
        File dir = Files.createTempDirectory("elcore-runs").toFile();
        projects.add(dir);
        return dir;
    }

    private static void domain(File project, String name, String mode, String config, String model) throws IOException {
        File blueprint = new File(project, "src/main/resources/blueprint/" + name);
        new File(blueprint, "model").mkdirs();
        String env = "elasticore:\n  enable: true\n  config:\n    domainName: " + name
                + "\n    framework: springboot\n    mode: " + mode + "\n    j2ee: jakarta\n" + config
                + "  namespace:\n    base: io.acme." + name + "\n";
        Files.write(new File(blueprint, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
    }

    /** Runs the generator; expected is its exit code, null for any that is no success. */
    private static String run(File project, Integer expected) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        PrintStream err = System.err;
        PrintStream both = new PrintStream(bytes, true, "UTF-8");
        System.setOut(both);
        System.setErr(both);
        int code;
        try {
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.rules.v3", "true");
            code = CheckedRun.run();
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        if (expected == null) assertNotEquals(0, code, log);
        else assertEquals(expected.intValue(), code, log);
        return log;
    }

    private static List<String> names(File dir) {
        String[] names = dir.list();
        assertNotNull(names, dir + " is not there");
        return Stream.of(names).sorted().collect(Collectors.toList());
    }

    private static boolean there(File project, String name) throws IOException {
        try (Stream<Path> all = Files.walk(new File(project, "src/main").toPath())) {
            return all.anyMatch(x -> x.getFileName().toString().equals(name));
        }
    }

    private static Path find(File project, String name) throws IOException {
        try (Stream<Path> all = Files.walk(new File(project, "src/main").toPath())) {
            Path p = all.filter(x -> x.getFileName().toString().equals(name))
                    .findFirst()
                    .orElse(null);
            assertNotNull(p, name + " was not written");
            return p;
        }
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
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
