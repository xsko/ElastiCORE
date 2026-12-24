package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * {@code @search(isnull)} is deprecated for {@code @searchFlag} and still generated as before. A project that uses it
 * is told so once per field, under a heading of its own - not the one of the DSL 3.1 no longer reads (RemovedDsl) -
 * and its build is the same as before: the same files, and elcoreValidate -Pstrict still passes, because a notice is
 * not a DSL warning.
 */
public class DeprecatedDslTest {

    private static final String ENV = String.join(
            "\n",
            "elasticore:",
            "  enable: true",
            "  config:",
            "    domainName: shop",
            "    framework: springboot",
            "    mode: jpa",
            "    j2ee: jakarta",
            "  namespace:",
            "    base: io.acme.shop",
            "");

    private static final String ENTITIES = String.join(
            "\n",
            "entity:",
            "  Order:",
            "    meta: entity @root @expose(20) @table(shop_order)",
            "    fields:",
            "      orderId: long @id @sequence",
            "      memo: string(200)",
            "      shippedAt: datetime @search(isnull)",
            "");

    private static final String NOTICE =
            "[Shop] Order.shippedAt: @search(isnull) is deprecated - write" + " @searchFlag(shippedAtEmpty, isNull)";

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
    public void aNoticeIsNotADslWarningNorRemovedDsl() {
        io.elasticore.base.util.ConsoleLog.clear();
        io.elasticore.base.model.pub.rules.SourceCode.resetWarnings();
        try {
            io.elasticore.base.model.pub.rules.SourceCode.dslNoticeOnce("[shop] Order.memo: deprecated");
            io.elasticore.base.model.pub.rules.SourceCode.dslNoticeOnce("[shop] Order.memo: deprecated");
            assertEquals(0, io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN"));
            assertEquals(0, io.elasticore.base.util.ConsoleLog.countStoredLogkey(RemovedDsl.NOTICE));
            assertEquals(1, io.elasticore.base.util.ConsoleLog.countStoredLogkey(DeprecatedDsl.NOTICE));
        } finally {
            io.elasticore.base.util.ConsoleLog.clear();
            io.elasticore.base.model.pub.rules.SourceCode.resetWarnings();
        }
    }

    @Test
    public void aProjectThatUsesSearchIsnullIsToldOnceAndStillPassesStrictValidation() throws Exception {
        File project = project("elcore-deprecated", ENTITIES);
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        String generated = log[0];

        // Once, under the notices' own heading, after the run - neither a DSL warning nor removed DSL.
        assertEquals(1, count(generated, DeprecatedDsl.HEADER), generated);
        assertEquals(1, count(generated, NOTICE), generated);
        assertTrue(generated.indexOf(NOTICE) > generated.indexOf(DeprecatedDsl.HEADER), generated);
        assertFalse(generated.contains(RemovedDsl.HEADER), generated);
        assertFalse(generated.contains("[elcore3] DSL validation warnings:"), generated);

        // Still generated as before: the yes-or-no property.
        String dto = read(find(project, "OrderSrchDTO.java"));
        assertTrue(dto.contains("private Boolean shippedAtEmpty;"), dto);

        // elcoreValidate -Pstrict: up to date, no DSL warning - the notice is listed and does not fail it.
        String[] validated = new String[1];
        assertEquals(0, run(project, true, true, validated), validated[0]);
        String report = report(project);
        assertTrue(report.contains("**Passed.**"), report);
        assertTrue(report.contains("DSL warnings: 0 (fail with -Pstrict)."), report);
        assertTrue(
                report.contains("## Deprecated DSL - still generated (not a failure; -Pstrict does not count it)"),
                report);
        assertTrue(report.contains("- src/main/resources/blueprint/shop/model/entity.yml:7: " + NOTICE), report);
        assertFalse(report.contains("## DSL no longer read since 3.1"), report);
        assertEquals(1, count(validated[0], DeprecatedDsl.HEADER), validated[0]);
        assertTrue(validated[0].contains("[elcore3] validate (nothing was written): PASSED"), validated[0]);

        JsonNode json = new ObjectMapper().readTree(new File(project, "build/elasticore/validate.json"));
        assertEquals("PASSED", json.get("result").asText(), json.toString());
        assertEquals(1, json.get("counts").get("deprecatedDsl").asInt(), json.toString());
        assertEquals(0, json.get("counts").get("removedDsl").asInt(), json.toString());
        boolean found = false;
        for (JsonNode f : json.get("findings")) {
            if (!"deprecatedDsl".equals(f.get("kind").asText())) continue;
            found = true;
            assertTrue(f.get("message").asText().startsWith(NOTICE), f.toString());
            assertFalse(f.get("fails").asBoolean(), f.toString());
            assertFalse(f.get("strictFails").asBoolean(), f.toString());
        }
        assertTrue(found, json.toString());
    }

    @Test
    public void aProjectThatDoesNotUseItIsToldNothing() throws Exception {
        File project = project(
                "elcore-not-deprecated", ENTITIES.replace("@search(isnull)", "@searchFlag(shippedAtEmpty, isNull)"));
        String[] log = new String[1];
        assertEquals(0, run(project, false, false, log), log[0]);
        assertFalse(log[0].contains(DeprecatedDsl.HEADER), log[0]);
        assertFalse(log[0].contains("is deprecated"), log[0]);
        assertFalse(log[0].contains("[elcore3] DSL validation warnings:"), log[0]);
        // The flag says the same, under the same name.
        assertTrue(read(find(project, "OrderSrchDTO.java")).contains("private Boolean shippedAtEmpty;"));
        assertEquals(0, run(project, true, true, log), log[0]);
        assertFalse(report(project).contains("Deprecated DSL"), report(project));
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) n++;
        return n;
    }

    private static File project(String name, String entities) throws IOException {
        File project = Files.createTempDirectory(name).toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/shop");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(new File(dir, "env.yml").toPath(), ENV.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/entity.yml").toPath(), entities.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    private static int run(File project, boolean validate, boolean strict, String[] log) throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts",
            "elasticore.validate",
            "elasticore.validate.strict"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int exit;
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "hexagonal");
            System.setProperty("elasticore.language", "java");
            System.setProperty("elasticore.rules.v3", "true");
            if (validate) System.setProperty("elasticore.validate", "true");
            if (strict) System.setProperty("elasticore.validate.strict", "true");
            exit = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
            io.elasticore.base.model.pub.rules.ModelCheck.reset();
        }
        log[0] = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log[0]);
        return exit;
    }

    private static String report(File project) throws IOException {
        File f = new File(project, "build/elasticore/validate.md");
        assertTrue(f.isFile(), "no report");
        return read(f);
    }

    private static String read(File f) throws IOException {
        assertTrue(f != null && f.isFile(), "not generated: " + f);
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static File find(File dir, String name) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (f.isDirectory()) {
                File hit = find(f, name);
                if (hit != null) return hit;
            } else if (f.getName().equals(name)) {
                return f;
            }
        }
        return null;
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
