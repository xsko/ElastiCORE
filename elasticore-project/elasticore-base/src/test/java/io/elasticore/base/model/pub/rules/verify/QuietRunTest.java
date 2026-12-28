package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.plugin.BuildSettings;
import io.elasticore.base.util.ConsoleLog;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a run says when the build is quiet (gradle -q, mvn -q): its warnings and errors, and nothing else. It printed
 * its whole log, a line for each file. And where the guides go in a project of several modules.
 */
public class QuietRunTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Club:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      clubId: long @id @sequence",
            "      name: string(30)",
            "");

    @TempDir
    Path dir;

    private final Map<String, String> properties = new TreeMap<String, String>();

    @BeforeEach
    void quiet() {
        properties.put("elasticore.base.path", dir.toString());
        properties.put("elasticore.architecture", "layered");
        properties.put("elasticore.language", "java");
        properties.put("elasticore.rules.v3", "true");
        properties.put(BuildSettings.QUIET, "true");
        // The build leaves the guides out of the projects of the other tests.
        properties.put("elasticore.guides.deploy", "true");
    }

    @Test
    public void aRunWithNothingToSayIsSilent() throws Exception {
        domain("", "shop", MODEL);
        assertEquals("", run(0));
        assertTrue(Files.isRegularFile(dir.resolve("src/main/java/io/acme/shop/domain/model/Club.java")));
        // Not quiet, the same run has a line for each file.
        properties.remove(BuildSettings.QUIET);
        assertTrue(run(0).contains("=== elcore3: "));
    }

    @Test
    public void warningsAndWhatStopsTheRunAreSaid() throws Exception {
        domain("", "shop", MODEL.replace("string(30)", "string(30) @serch(like)"));
        String log = run(0);
        assertEquals(1, log.trim().split("\n", -1).length, log);
        assertTrue(log.contains("model.yml:6: [shop] Club.name: @serch"), log);

        domain("", "shop", MODEL.replace("string(30)", "30"));
        log = run(1);
        assertTrue(log.contains(" * LOAD ERROR: ") && log.contains("the model check failed (1)"), log);
        assertFalse(log.contains("=== elcore3") || log.contains("Copied"), log);
    }

    /** A check that fails says what of, the files too; one that passes says nothing. */
    @Test
    public void aCheckSaysWhyItFails() throws Exception {
        domain("", "shop", MODEL);
        run(0);
        properties.put("elasticore.validate", "true");
        assertEquals("", run(0));
        domain("", "shop", MODEL.replace("string(30)", "string(40)"));
        String log = run(1);
        assertTrue(log.startsWith("[elcore3] validate (nothing was written): FAILED"), log);
        assertTrue(log.contains("  stale: src/main/java/io/acme/shop/domain/model/Club.java"), log);
        assertTrue(log.contains("[elcore3] the report: "), log);
        assertFalse(log.contains("=== elcore3"), log);
    }

    /** The code 2.x generated is read by a run inside the run, whose warnings are of no one's concern. */
    @Test
    public void aRunInsideTheRunStaysSilent() throws Exception {
        ConsoleLog.mute(true);
        PrintStream out = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        ByteArrayOutputStream inside = new ByteArrayOutputStream();
        String quiet = System.setProperty(BuildSettings.QUIET, "true");
        try {
            System.setOut(new PrintStream(captured, true, "UTF-8"));
            ConsoleLog.quietWhenTheBuildIs();
            System.setOut(new PrintStream(inside, true, "UTF-8"));
            ConsoleLog.printWarn("of the run inside");
            ConsoleLog.mute(false);
            ConsoleLog.printWarn("of the run");
        } finally {
            ConsoleLog.mute(false);
            ConsoleLog.sayAll();
            System.setOut(out);
            if (quiet == null) System.clearProperty(BuildSettings.QUIET);
        }
        assertTrue(inside.toString("UTF-8").contains("of the run inside"));
        assertTrue(captured.toString("UTF-8").contains("of the run" + ConsoleLog.RESET), captured.toString("UTF-8"));
        assertFalse(captured.toString("UTF-8").contains("inside"), captured.toString("UTF-8"));
    }

    // ---- the guides of a project of several modules -------------------------------------

    @Test
    public void theGuidesOfModulesGoToTheFirstBlueprint() throws Exception {
        properties.remove(BuildSettings.QUIET);
        Files.createDirectories(dir.resolve("plain"));
        domain("core/", "shop", MODEL);
        domain("app/", "club", MODEL.replace("Club", "Pub").replace("clubId", "pubId"));
        properties.put(
                "elasticore.modules", dir.resolve("plain") + "," + dir.resolve("core") + "," + dir.resolve("app"));
        String log = run(0);
        assertFalse(log.contains("Failed to copy"), log);
        Path blueprint = dir.resolve("core/src/main/resources/blueprint");
        assertTrue(Files.isRegularFile(blueprint.resolve("elasticore-dsl-guide.md")), log);
        assertTrue(Files.isRegularFile(blueprint.resolve("elasticore-guide-index.md")), log);
        assertFalse(Files.exists(dir.resolve("app/src/main/resources/blueprint/elasticore-dsl-guide.md")), log);
        assertFalse(Files.exists(dir.resolve("src")), "nothing at a root without a blueprint");

        // The project's own blueprint, where it has one, as before.
        Files.createDirectories(dir.resolve("src/main/resources/blueprint"));
        Files.delete(blueprint.resolve("elasticore-dsl-guide.md"));
        run(0);
        assertTrue(Files.isRegularFile(dir.resolve("src/main/resources/blueprint/elasticore-dsl-guide.md")));
        assertFalse(Files.exists(blueprint.resolve("elasticore-dsl-guide.md")));
    }

    /** Nothing to copy them to: the run says there is no domain, and not nine times that a guide has no place. */
    @Test
    public void aProjectWithoutABlueprintHearsThatAlone() throws Exception {
        properties.remove(BuildSettings.QUIET);
        String log = run(1);
        assertTrue(log.contains("[elcore3] no blueprint domain found"), log);
        assertFalse(log.contains("guide"), log);
    }

    // ---- the runs -------------------------------------------------------------------------

    private void domain(String module, String name, String model) throws IOException {
        Path blueprint = dir.resolve(module + "src/main/resources/blueprint/" + name);
        Files.createDirectories(blueprint.resolve("model"));
        Files.write(
                blueprint.resolve("env.yml"),
                ("elasticore:\n  config:\n    domainName: " + name + "\n    mode: jpa\n  namespace:\n    base: io.acme."
                                + name + "\n")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(blueprint.resolve("model/model.yml"), model.getBytes(StandardCharsets.UTF_8));
    }

    /** What the run says, its exit value checked. */
    private String run(int expected) throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.v3",
            "elasticore.modules",
            "elasticore.validate",
            "elasticore.guides.deploy",
            BuildSettings.QUIET
        };
        Map<String, String> saved = new TreeMap<String, String>();
        for (String key : keys) {
            if (System.getProperty(key) != null) saved.put(key, System.getProperty(key));
            System.clearProperty(key);
        }
        PrintStream out = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        int status;
        try {
            System.setOut(new PrintStream(captured, true, "UTF-8"));
            for (Map.Entry<String, String> e : properties.entrySet()) System.setProperty(e.getKey(), e.getValue());
            ConsoleLog.quietWhenTheBuildIs();
            status = CheckedRun.run();
        } finally {
            ConsoleLog.sayAll();
            System.setOut(out);
            for (String key : keys) {
                if (saved.containsKey(key)) System.setProperty(key, saved.get(key));
                else System.clearProperty(key);
            }
        }
        String log = new String(captured.toByteArray(), StandardCharsets.UTF_8);
        assertEquals(expected, status, log);
        return log;
    }

    @AfterEach
    void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        ModelCheck.reset();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
        assertTrue(new File(dir.toString()).isDirectory());
    }
}
