package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * env.yml {@code config: enumInputByName: true} (issue 482): every enumeration of the domain sent by its code
 * reads a JSON value by the code first, then by the constant's name (query and path parameters are bound by
 * Spring, by the name, whatever the switch says). Off - or in the
 * 2.x-compatible output - the domain generates what it did before.
 */
public class EnumInputByNameTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Request:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      requestId: long @id @sequence",
            "      status:    ApprovalStatus",
            "enumeration:",
            "  ApprovalStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code:  string(10) @code",
            "      label: string(20)",
            "    enum:",
            "      PENDING:  01, pending",
            "      APPROVED: 02, approved",
            "");

    /** APPROVED is the code of PENDING: "APPROVED" would mean both. */
    private static final String COLLIDING = MODEL.replace("PENDING:  01, pending", "PENDING:  APPROVED, pending");

    private static final String FROM_JSON = "fromJson(";

    private static final String EXAMPLE = "01: pending | 02: approved (the constant names are read too)";

    @Test
    public void theJava3CodeReadsTheNameAfterTheCode() throws Exception {
        Run run = generate(MODEL, "true", "hexagonal", "java", null, "jpa");
        try {
            assertEquals(0, run.status, run.log);
            String e = run.read("ApprovalStatus.java");
            assertTrue(e.contains("public static ApprovalStatus fromJson(String value)"), e);
            assertTrue(e.contains("return ApprovalStatus.fromJson(p.getText());"), e);
            assertTrue(e.contains("setValue(ApprovalStatus.fromJson(txt));"), e);
            assertTrue(e.contains("return ApprovalStatus.fromCode(val);"), e);
            assertTrue(run.anyContains(EXAMPLE), "the API documentation says the names are read too");
        } finally {
            run.delete();
        }
    }

    @Test
    public void offTheDomainGeneratesWhatItDid() throws Exception {
        Run on = generate(MODEL, "false", "hexagonal", "java", null, "jpa");
        Run unset = generate(MODEL, null, "hexagonal", "java", null, "jpa");
        try {
            assertEquals(unset.read("ApprovalStatus.java"), on.read("ApprovalStatus.java"));
            assertFalse(on.read("ApprovalStatus.java").contains(FROM_JSON));
            assertFalse(on.anyContains("the constant names are read too"));
            assertFalse(on.log.contains("enumInputByName"), on.log);
        } finally {
            on.delete();
            unset.delete();
        }
    }

    /** The 2.x-compatible output is 2.x's: the switch changes nothing there, and is not said. */
    @Test
    public void theCompatibleOutputIgnoresIt() throws Exception {
        Run on = generate(MODEL, "true", "layered", "java", "v2", "jpa");
        Run off = generate(MODEL, null, "layered", "java", "v2", "jpa");
        try {
            assertEquals(withoutStamp(off.read("ApprovalStatus.java")), withoutStamp(on.read("ApprovalStatus.java")));
            assertFalse(on.anyContains(FROM_JSON));
            assertFalse(on.log.contains("enumInputByName"), on.log);
        } finally {
            on.delete();
            off.delete();
        }
    }

    @Test
    public void kotlinReadsTheNameAfterTheCode() throws Exception {
        Run run = generate(MODEL, "true", "layered", "kotlin", null, "jpa");
        try {
            assertEquals(0, run.status, run.log);
            String e = run.read("ApprovalStatus.kt");
            assertTrue(e.contains("fun fromJson(value: String?): ApprovalStatus?"), e);
            assertTrue(e.contains("return fromJson(p.text)"), e);
            assertTrue(e.contains("return fromCode(dbData)"), e);
        } finally {
            run.delete();
        }
    }

    /** MyBatis and MongoDB read the column through the enum's EntityConverter, which keeps fromCode. */
    @Test
    public void everyPersistenceReadsTheColumnByTheCode() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            Run run = generate(MODEL, "true", "layered", "java", "v3", mode);
            try {
                assertEquals(0, run.status, run.log);
                String e = run.read("ApprovalStatus.java");
                assertTrue(e.contains("return ApprovalStatus.fromJson(p.getText());"), mode + "\n" + e);
                assertTrue(e.contains("return ApprovalStatus.fromCode(val);"), mode + "\n" + e);
            } finally {
                run.delete();
            }
        }
    }

    @Test
    public void aNameThatIsAnotherConstantsCodeIsRefused() throws Exception {
        Run run = generate(COLLIDING, "true", "hexagonal", "java", null, "jpa");
        try {
            assertNotEquals(0, run.status, run.log);
            assertTrue(
                    run.log.contains("[desk] ApprovalStatus: with enumInputByName the constant APPROVED is also"
                            + " read by its name, which is the code of PENDING"),
                    run.log);
        } finally {
            run.delete();
        }
        Run off = generate(COLLIDING, null, "hexagonal", "java", null, "jpa");
        try {
            assertEquals(0, off.status, "without the switch the model is fine\n" + off.log);
        } finally {
            off.delete();
        }
    }

    @Test
    public void aValueThatIsNeitherTrueNorFalseIsSaidAndReadAsFalse() throws Exception {
        Run run = generate(MODEL, "yes please", "hexagonal", "java", null, "jpa");
        try {
            assertEquals(0, run.status, run.log);
            assertTrue(run.log.contains("[desk] enumInputByName: 'yes please' is not a value it takes"), run.log);
            assertFalse(run.read("ApprovalStatus.java").contains(FROM_JSON));
        } finally {
            run.delete();
        }
        // A domain of no enumeration hears it too.
        String noEnum = MODEL.substring(0, MODEL.indexOf("enumeration:")).replace("ApprovalStatus", "string(10)");
        Run plain = generate(noEnum, "yes please", "hexagonal", "java", null, "jpa");
        try {
            assertEquals(0, plain.status, plain.log);
            assertTrue(plain.log.contains("[desk] enumInputByName: 'yes please' is not a value it takes"), plain.log);
        } finally {
            plain.delete();
        }
    }

    /** blueprint/env.yml holds it for every domain of the folder; a domain's own env.yml wins. */
    @Test
    public void theRootEnvYmlHoldsItForEveryDomain() throws Exception {
        Run inherited = generate(MODEL, "true", null, "hexagonal", "java", null, "jpa");
        Run overridden = generate(MODEL, "true", "false", "hexagonal", "java", null, "jpa");
        try {
            assertEquals(0, inherited.status, inherited.log);
            assertTrue(inherited
                    .read("ApprovalStatus.java")
                    .contains("public static ApprovalStatus fromJson(String value)"));
            assertEquals(0, overridden.status, overridden.log);
            assertFalse(overridden.read("ApprovalStatus.java").contains(FROM_JSON));
        } finally {
            inherited.delete();
            overridden.delete();
        }
    }

    // ---- the run ---------------------------------------------------------------

    private static final class Run {
        final File project;
        final int status;
        final String log;

        Run(File project, int status, String log) {
            this.project = project;
            this.status = status;
            this.log = log;
        }

        String read(String name) throws Exception {
            File f = find(project, name);
            assertTrue(f != null, name + " was not written\n" + log);
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }

        boolean anyContains(String text) throws Exception {
            return anyFileContains(project, text);
        }

        void delete() {
            deleteAll(project);
        }
    }

    private static Run generate(
            String model, String setting, String architecture, String language, String output, String mode)
            throws Exception {
        return generate(model, null, setting, architecture, language, output, mode);
    }

    /** @param rootSetting what blueprint/env.yml says for every domain of the folder, or null for no such file */
    private static Run generate(
            String model,
            String rootSetting,
            String setting,
            String architecture,
            String language,
            String output,
            String mode)
            throws Exception {
        File project = Files.createTempDirectory("elcore-enumbyname").toFile();
        if (rootSetting != null) {
            File root = new File(project, "src/main/resources/blueprint");
            assertTrue(root.isDirectory() || root.mkdirs());
            Files.write(
                    new File(root, "env.yml").toPath(),
                    ("elasticore:\n  config:\n    enumInputByName: " + rootSetting + "\n")
                            .getBytes(StandardCharsets.UTF_8));
        }
        File dir = new File(project, "src/main/resources/blueprint/desk");
        assertTrue(new File(dir, "model").isDirectory() || new File(dir, "model").mkdirs());
        String env = String.join(
                "\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: desk",
                "    framework: springboot",
                "    mode: " + mode,
                "    j2ee: jakarta",
                setting == null ? "" : "    enumInputByName: " + setting,
                "  namespace:",
                "    base: com.acme.desk",
                "");
        Files.write(new File(dir, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));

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
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        System.setOut(new PrintStream(bytes, true, "UTF-8"));
        int status;
        try {
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            System.clearProperty("elasticore.rules.v3");
            System.clearProperty("elasticore.rules.v2");
            if (output != null) System.setProperty("elasticore.rules." + output, "true");
            status = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
            java.lang.reflect.Field tmp =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
            tmp.setAccessible(true);
            tmp.set(null, null);
            SpecFactory.valueObjectsInDto(false);
            SpecFactory.rootsSplitByDefault(false);
            SpecFactory.commandOnlyRoots(false);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        return new Run(project, status, log);
    }

    /** The source without its "//ecd:" line, which carries the time it was written. */
    private static String withoutStamp(String src) {
        return src.replaceAll("(?m)^//ecd:.*\n", "");
    }

    private static boolean anyFileContains(File dir, String text) throws Exception {
        File[] children = dir.listFiles();
        if (children == null) return false;
        for (File c : children) {
            if (c.isDirectory()) {
                if (anyFileContains(c, text)) return true;
            } else if ((c.getName().endsWith(".java") || c.getName().endsWith(".kt"))
                    && new String(Files.readAllBytes(c.toPath()), StandardCharsets.UTF_8).contains(text)) {
                return true;
            }
        }
        return false;
    }

    private static File find(File dir, String name) {
        List<File> todo = new ArrayList<File>();
        todo.add(dir);
        while (!todo.isEmpty()) {
            File d = todo.remove(0);
            File[] children = d.listFiles();
            if (children == null) continue;
            for (File c : children) {
                if (c.isDirectory()) todo.add(c);
                else if (c.getName().equals(name)) return c;
            }
        }
        return null;
    }

    private static void deleteAll(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File c : children) deleteAll(c);
        assertTrue(f.delete() || !f.exists(), "could not delete " + f);
    }
}
