package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue 478 beyond the class line of a JPA entity: a @rollup(entity=X) without @extend and without a key of its own
 * extends X wherever the 3.0 code asks for the parent - an @abstract(entity) above X is above the entity too, and
 * MyBatis refuses the table inheritance - but not over MongoDB, whose 2.x generator follows @extend alone, and not
 * with a key of its own. The class lines themselves are EntityFileV3Test's, KotlinEntityFileTest's and
 * SignInAndReferencesTest's. Also the key class a child without a key of its own is found by (issue 509).
 */
public class RollupParentTest {

    /** A parent and a child that names it only in @rollup(entity=...). */
    private static final String PLAIN = String.join(
            "\n",
            "entity:",
            "  RpPayment:",
            "    meta: entity",
            "    fields:",
            "      id: string(30) @id",
            "      amount: long",
            "",
            "  RpCardPayment:",
            "    meta: entity @rollup(entity=RpPayment, type=CARD) @dto",
            "    fields:",
            "      approvalNo: string(15)",
            "");

    private final List<File> projects = new ArrayList<File>();

    /**
     * A rolled-up entity with a key of its own is not made a subclass, in Java and Kotlin: 2.x's reading of it does
     * not start (a key of another name - a subclass of a single-table hierarchy has its root's key) or, in Kotlin,
     * does not compile (a key of the parent's name hides the parent's). The 3.0 code writes it as before issue 478; a
     * rolled-up entity without a key of its own still extends its target.
     */
    @Test
    public void aRolledUpEntityWithAKeyOfItsOwnIsNoSubclass() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  RpPayment:",
                "    meta: entity",
                "    fields:",
                "      type: string(10) @discriminator('BASE')",
                "      id: string(30) @id",
                "      amount: long",
                "",
                "  RpCardPayment:",
                "    meta: entity @rollup(entity=RpPayment, type=CARD)",
                "    fields:",
                "      cardId: long @id",
                "      approvalNo: string(15)",
                "",
                "  RpGiftPayment:",
                "    meta: entity @rollup(entity=RpPayment, type=GIFT)",
                "    fields:",
                "      id: string(30) @id",
                "      code: string(15)",
                "",
                "  RpBankPayment:",
                "    meta: entity @rollup(entity=RpPayment, type=BANK)",
                "    fields:",
                "      account: string(20)",
                "");
        File java = project(model, "jpa");
        run(java, "java", 0);
        File kotlin = project(model, "jpa");
        run(kotlin, "kotlin", 0);
        for (String own : new String[] {"RpCardPayment", "RpGiftPayment"}) {
            String j = found(java, own + ".java");
            assertTrue(j.contains("public class " + own + " implements java.io.Serializable {"), j);
            String k = found(kotlin, own + ".kt");
            assertTrue(k.contains("class " + own + " : java.io.Serializable {"), k);
        }
        String bank = found(java, "RpBankPayment.java");
        assertTrue(
                bank.contains("public class RpBankPayment extends RpPayment implements java.io.Serializable {"), bank);
        String bankKt = found(kotlin, "RpBankPayment.kt");
        assertTrue(bankKt.contains("class RpBankPayment : RpPayment(), java.io.Serializable {"), bankKt);
    }

    /** The target by its simple name, the first of several; nothing for none. */
    @Test
    public void aTargetIsNamedSimplyAndTheFirstOfSeveral() {
        assertEquals("Payment", SpecFactory.rollupParentName("Payment"));
        assertEquals("Payment", SpecFactory.rollupParentName("billing:Payment"));
        assertEquals("Payment", SpecFactory.rollupParentName("billing:Payment,Refund"));
        assertNull(SpecFactory.rollupParentName(""));
        assertNull(SpecFactory.rollupParentName(null));
    }

    /** MyBatis writes no table inheritance: a rolled-up child stops the build, as one with @extend(X) @rollup does. */
    @Test
    public void myBatisRefusesTheInheritance() throws Exception {
        File project = project(PLAIN, "mybatis");
        String log = run(project, "java", 1);
        assertTrue(
                log.contains("RpCardPayment: mode: mybatis does not write extends RpPayment, which is not @abstract"
                        + " (table inheritance)"),
                log);
    }

    /**
     * The @abstract(entity) above the target is above the rolled-up child: an exposed child without a key of its own
     * is served through that root, and said so.
     */
    @Test
    public void anAbstractEntityAboveTheTargetIsAboveTheChild() throws Exception {
        File project = project(
                String.join(
                        "\n",
                        "entity:",
                        "  RpPayment:",
                        "    meta: entity @abstract(entity) @expose(20) @jpa:Inheritance(strategy = InheritanceType.JOINED)",
                        "    fields:",
                        "      id: string(30) @id",
                        "      amount: long",
                        "",
                        "  RpCardPayment:",
                        "    meta: entity @rollup(entity=RpPayment, type=CARD) @expose(20)",
                        "    fields:",
                        "      approvalNo: string(15)",
                        ""),
                "jpa");
        String log = run(project, "java", 0);
        assertTrue(found(project, "RpCardPayment.java")
                .contains("public class RpCardPayment extends RpPayment implements java.io.Serializable {"));
        assertTrue(
                log.contains(
                        "[RpCardPayment] @expose gives a subclass of the @abstract(entity) RpPayment no repository,"
                                + " service or controller"),
                log);
    }

    /** MongoDB keeps 2.x's reading, @extend alone: the document of a rolled-up child extends nothing, in Java and Kotlin. */
    @Test
    public void aMongoDocumentFollowsExtendAlone() throws Exception {
        File java = project(PLAIN, "mongo");
        run(java, "java", 0);
        String document = found(java, "RpCardPayment.java");
        assertTrue(document.contains("public class RpCardPayment implements java.io.Serializable {"), document);

        File kotlin = project(PLAIN, "mongo");
        run(kotlin, "kotlin", 0);
        String kt = found(kotlin, "RpCardPayment.kt");
        assertTrue(kt.contains("class RpCardPayment : java.io.Serializable {"), kt);
    }

    /**
     * Issue 509: a child of a parent with a composite key, through @extend or @rollup, has no key of its own. The
     * 2.x-compatible service wrapped the inherited key in a &lt;Child&gt;Identity nothing writes (2.x writes one
     * without fields, which does not compile either); it is the parent's PairIdentity, the id type Hibernate gives
     * the child.
     */
    @Test
    public void aChildOfACompositeKeyIsFoundByItsParentsKeyClass() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Pair:",
                "    meta: entity @expose",
                "    fields:",
                "      leftId: string(10) @id",
                "      rightId: string(10) @id",
                "      pairNm: string(50)",
                "",
                "  PairChild:",
                "    meta: entity @expose @extend(Pair)",
                "    fields:",
                "      note: string(100)",
                "",
                "  PairRoll:",
                "    meta: entity @expose @rollup(entity=Pair, type=ROLL)",
                "    fields:",
                "      memo: string(100)",
                "");
        File project = project(model, "jpa");
        run(project, "java", 0, "elasticore.rules.v2");
        found(project, "PairIdentity.java");
        for (String child : new String[] {"PairChild", "PairRoll"}) {
            String service = found(project, child + "CoreService.java");
            assertTrue(service.contains("import io.acme.rpdesk.entity.PairIdentity;"), service);
            assertTrue(service.contains("findById(new PairIdentity(leftId ,rightId))"), service);
            assertFalse(service.contains(child + "Identity"), service);
        }
        String parent = found(project, "PairCoreService.java");
        assertTrue(parent.contains("findById(new PairIdentity(leftId ,rightId))"), parent);
    }

    private File project(String model, String mode) throws IOException {
        File project = Files.createTempDirectory("elcore-rollup-parent").toFile();
        projects.add(project);
        String ns = "io.acme.rpdesk";
        File dir = new File(project, "src/main/resources/blueprint/rpdesk");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: rpdesk",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    entity: " + ns + ".entity",
                                "    dto: " + ns + ".dto",
                                "    repository: " + ns + ".repository",
                                "    service: " + ns + ".service",
                                "    control: " + ns + ".controller",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    /** One layered 3.0 run, its exit code checked; what it said, echoed. */
    private static String run(File project, String language, int expected) throws Exception {
        return run(project, language, expected, "elasticore.rules.v3");
    }

    /** The same run, for the output that property names (elasticore.rules.v2: the 2.x-compatible one). */
    private static String run(File project, String language, int expected, String output) throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int status;
        try {
            for (String k : keys) System.clearProperty(k);
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "layered");
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty(output, "true");
            status = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        assertEquals(expected, status, log);
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        return log;
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void collect(File dir, String fileName, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, fileName, hits);
            else if (f.getName().equals(fileName)) hits.add(f);
        }
    }

    @AfterEach
    void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
        for (File project : projects) delete(project);
    }

    private static void delete(File root) throws IOException {
        if (!root.exists()) return;
        Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
