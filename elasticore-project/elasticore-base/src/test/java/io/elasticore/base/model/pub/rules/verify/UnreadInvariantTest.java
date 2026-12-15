package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * An @invariant the condition grammar cannot read is left out of the listener and said as a DSL warning - once for
 * each declaration - so that a promise nothing checks does not pass for one that is kept.
 */
public class UnreadInvariantTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  UiOrder:",
            "    meta: entity @root @expose(20) @invariant(total >= 0, 'never below zero')"
                    + " @invariant(total >> 0, 'a typo') @invariant(startDate <= endDate, 'two fields')",
            "    fields:",
            "      orderId: long @id @sequence",
            "      total: Long",
            "      startDate: date",
            "      endDate: date",
            "  UiPlain:",
            "    meta: entity @root @expose(20) @invariant(qty >= 1, 'at least one')",
            "    fields:",
            "      plainId: long @id @sequence",
            "      qty: Integer",
            "");

    private static final List<File> projects = new ArrayList<File>();

    @AfterAll
    static void cleanUp() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        for (File project : projects) delete(project);
    }

    @Test
    public void javaSaysEachUnreadConditionOnce() throws Exception {
        String[] run = run("elcore-unread-java", "java");
        String out = run[1];
        assertEquals(1, count(out, "UiOrder: @invariant(total >> 0, 'a typo') cannot be read"), out);
        assertEquals(1, count(out, "UiOrder: @invariant(startDate <= endDate, 'two fields') cannot be read"), out);
        // A readable one is not said, and is still checked.
        assertFalse(out.contains("@invariant(total >= 0"), out);
        assertFalse(out.contains("UiPlain: @invariant"), out);
        String invariants = found(new File(run[0]), "UiOrderInvariants.java");
        assertTrue(invariants.contains("uiOrder.getTotal() == null || uiOrder.getTotal() < 0"), invariants);
        assertFalse(invariants.contains("a typo"), invariants);
    }

    @Test
    public void kotlinSaysItToo() throws Exception {
        String out = run("elcore-unread-kt", "kotlin")[1];
        assertEquals(1, count(out, "UiOrder: @invariant(total >> 0, 'a typo') cannot be read"), out);
        assertEquals(1, count(out, "UiOrder: @invariant(startDate <= endDate, 'two fields') cannot be read"), out);
    }

    @Test
    public void validateStrictFailsOnIt() throws Exception {
        File project = new File(run("elcore-unread-strict", "java")[0]);
        String out = exec(project, "java", 1, true, true);
        assertTrue(out.contains("DSL warning(s) (-Pstrict)"), out);
        assertTrue(out.contains("UiOrder: @invariant(total >> 0, 'a typo') cannot be read"), out);
        // Without -Pstrict a warning fails nothing, as before.
        out = exec(project, "java", 0, true, false);
        assertFalse(out.contains("DSL warning(s) (-Pstrict)"), out);
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    /** {the project, what the run printed}. */
    private static String[] run(String name, String language) throws Exception {
        File project = Files.createTempDirectory(name).toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/sales");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: sales",
                                "    framework: springboot",
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.sales",
                                "    entity: io.acme.sales.entity",
                                "    dto: io.acme.sales.dto",
                                "    repository: io.acme.sales.repository",
                                "    service: io.acme.sales.service",
                                "    control: io.acme.sales.controller",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), MODEL.getBytes(StandardCharsets.UTF_8));
        return new String[] {project.getAbsolutePath(), exec(project, language, 0, false, false)};
    }

    /** One run over the project - elcoreValidate when validating, with -Pstrict when strict - and what it printed. */
    private static String exec(File project, String language, int exit, boolean validating, boolean strict)
            throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts",
            RulesGenRunner.PROP_VALIDATE,
            RulesGenRunner.PROP_VALIDATE_STRICT,
            DdlConfig.DATABASES
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "ddd");
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.v3", "true");
            System.setProperty(DdlConfig.DATABASES, "postgresql");
            if (validating) {
                System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
                System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, String.valueOf(strict));
            }
            assertEquals(exit, RulesGenRunner.run(new String[0]), "the run's exit: " + project);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
            io.elasticore.base.model.pub.rules.ModelCheck.reset();
        }
        String printed = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(printed);
        return printed;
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
