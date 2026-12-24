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
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A domain with no {@code @expose}, {@code @service} or {@code @repository} entity that moves from the 2.x-compatible
 * code to the 3.0 code (issue 536). 2.x writes a service, a controller and a repository for an entity with a DTO; the
 * 3.0 code writes none, so it wrote nothing into those packages, never looked at them, and neither the build nor
 * elcoreMigrationCheck said that the 2.x files were still there - until compileJava failed on them.
 */
public class ServicelessDomainMoveTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v2",
        "elasticore.rules.v3",
        "elasticore.rules.ts",
        "elasticore.rules.kt",
        "elasticore.publisher.rules.add",
        "elasticore.rules.list",
        "elasticore.merge",
        RulesGenRunner.PROP_MIGRATION_CHECK,
        RulesGenRunner.PROP_FAILURE_FILE
    };

    private static final String JAVA = "src/main/java/com/acme/note/";
    private static final String CORE = JAVA + "service/MemoCoreService.java";
    private static final String SERVICE = JAVA + "service/MemoService.java";
    private static final String CONTROLLER = JAVA + "control/MemoController.java";
    private static final String REPOSITORY = JAVA + "repository/MemoRepository.java";
    private static final String HELPER = JAVA + "repository/NoteRepositoryHelper.java";

    private final String[] saved = save();
    private File project;

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        if (project != null) delete(project.toPath());
    }

    @Test
    public void theBuildSaysWhichTwoXFilesItKeeps() throws Exception {
        project = project();
        v2();
        for (String f : new String[] {CORE, SERVICE, CONTROLLER, REPOSITORY, HELPER}) assertTrue(exists(f), f);

        String log = v3();
        assertTrue(says(log, CORE), log);
        assertTrue(says(log, REPOSITORY), log);
        assertTrue(says(log, HELPER), log);
        for (String f : new String[] {CORE, SERVICE, CONTROLLER, REPOSITORY, HELPER}) assertTrue(exists(f), f);
    }

    @Test
    public void theCheckSaysItBeforeAnythingIsWritten() throws Exception {
        project = project();
        v2();
        Map<String, String> before = sources();

        String log = check();
        assertTrue(says(log, CORE), log);
        assertEquals(before, sources(), "the check writes nothing");
    }

    @Test
    public void theCheckListsWhatThe22GeneratorWrote() throws Exception {
        // 2.2's own stamp: the 3.0 build leaves such a file on disk whatever uses it, so the report is what names it.
        project = project();
        v2();
        restamp(new File(project, "src/main/java"));
        write(
                "src/main/java/com/acme/app/MemoReport.java",
                "package com.acme.app;\n\nimport com.acme.note.service.MemoService;\n\n"
                        + "public class MemoReport {\n    MemoService memos;\n}\n");

        String log = check();
        String report = read(new File(project, "build/elasticore/migration-check.md").toPath());
        assertTrue(
                report.contains("- `" + SERVICE + "` (left as it is, no longer written) - used by"
                        + " `src/main/java/com/acme/app/MemoReport.java`\n"),
                report);
        for (String f : new String[] {CORE, CONTROLLER, REPOSITORY, HELPER}) {
            assertTrue(report.contains("- `" + f + "` - nothing of yours uses it\n"), f + " in\n" + report);
        }
        assertTrue(log.contains("removed or no longer written and used by your code: 1"), log);
    }

    @Test
    public void whatNothingUsesAnyMoreGoes() throws Exception {
        project = project();
        v2();
        v3();
        Files.delete(new File(project, SERVICE).toPath());
        Files.delete(new File(project, CONTROLLER).toPath());

        String log = v3();
        for (String f : new String[] {CORE, REPOSITORY, HELPER}) {
            assertTrue(log.contains(f + "  REMOVED"), f + " in\n" + log);
            assertFalse(exists(f), f);
        }
    }

    @Test
    public void withMergeOffNothingThatIsUsedIsRemoved() throws Exception {
        // Such a run does not ask what still uses a file it removes, so it does not look into packages it writes
        // nothing to.
        project = project();
        v2();
        System.setProperty("elasticore.merge", "false");

        String log = v3();
        assertFalse(log.contains("MemoCoreService.java  REMOVED"), log);
        for (String f : new String[] {CORE, SERVICE, CONTROLLER, REPOSITORY, HELPER}) assertTrue(exists(f), f);
    }

    @Test
    public void aProjectWithNoTwoXFileInThosePackagesHearsNothing() throws Exception {
        project = project();
        // The developer's own classes, in the packages the domain names for its services and controllers.
        write(JAVA + "service/MemoArchive.java", "package com.acme.note.service;\n\npublic class MemoArchive {\n}\n");
        write(JAVA + "control/MemoPage.java", "package com.acme.note.control;\n\npublic class MemoPage {\n}\n");

        String log = v3();
        Map<String, String> first = sources();
        assertFalse(log.contains("no longer generated") || log.contains("no longer produces"), log);
        assertTrue(
                first.containsKey(JAVA + "service/MemoArchive.java"),
                first.keySet().toString());
        assertTrue(
                first.containsKey(JAVA + "control/MemoPage.java"),
                first.keySet().toString());
        assertFalse(exists(JAVA + "repository"), "a package nothing is written to is not made");

        log = v3();
        assertFalse(log.contains("no longer generated") || log.contains("no longer produces"), log);
        assertEquals(first, sources());
    }

    // ---- helpers ----------------------------------------------------------------------

    /** Whether the run said that the file is kept because something still uses it. */
    private static boolean says(String log, String file) {
        return java.util.regex.Pattern.compile("\\[elcore3] " + java.util.regex.Pattern.quote(file)
                        + " is no longer generated, but src/\\S+ still uses it - kept")
                .matcher(log)
                .find();
    }

    private void v2() throws Exception {
        System.setProperty("elasticore.rules.v2", "true");
        System.setProperty("elasticore.merge", "false");
        run();
        System.clearProperty("elasticore.merge");
    }

    private String v3() throws Exception {
        System.clearProperty("elasticore.rules.v2");
        System.setProperty("elasticore.rules.v3", "true");
        return run();
    }

    /** The check on a project whose build still says output = 'v2'. */
    private String check() throws Exception {
        System.setProperty("elasticore.rules.v2", "true");
        System.setProperty(RulesGenRunner.PROP_MIGRATION_CHECK, "true");
        return run();
    }

    private String run() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        int code;
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        assertEquals(0, code, log);
        return log;
    }

    private File project() throws IOException {
        project = Files.createTempDirectory("elcore-serviceless").toFile();
        write(
                "src/main/resources/blueprint/note/env.yml",
                String.join(
                        "\n",
                        "elasticore:",
                        "  enable: true",
                        "  config:",
                        "    domainName: note",
                        "    framework: springboot",
                        "    mode: jpa",
                        "    j2ee: jakarta",
                        "  namespace:",
                        "    entity: com.acme.note.entity",
                        "    enumeration: com.acme.note.entity",
                        "    dto: com.acme.note.dto",
                        "    repository: com.acme.note.repository",
                        "    service: com.acme.note.service",
                        "    control: com.acme.note.control",
                        ""));
        write(
                "src/main/resources/blueprint/note/model/model.yml",
                String.join(
                        "\n",
                        "entity:",
                        "  Memo:",
                        "    meta: entity @dto",
                        "    fields:",
                        "      memoId: long @id @sequence",
                        "      title: string(50) @search(like)",
                        ""));
        return project;
    }

    private void write(String path, String text) throws IOException {
        Path file = new File(project, path).toPath();
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private boolean exists(String path) {
        return new File(project, path).exists();
    }

    /** The project's Java sources, by path. */
    private Map<String, String> sources() throws IOException {
        Map<String, String> texts = new TreeMap<String, String>();
        Path root = project.toPath();
        try (Stream<Path> all = Files.walk(new File(project, "src/main/java").toPath())) {
            for (Path p : (Iterable<Path>) all.filter(Files::isRegularFile)::iterator) {
                texts.put(root.relativize(p).toString().replace('\\', '/'), read(p));
            }
        }
        return texts;
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    /** Stamped as the 2.2 generator stamps (the hash does not read the version). */
    private static void restamp(File root) throws IOException {
        try (Stream<Path> all = Files.walk(root.toPath())) {
            for (Path p : (Iterable<Path>) all.filter(Files::isRegularFile)::iterator) {
                String text = read(p);
                int eol = text.indexOf('\n');
                if (!text.startsWith("//ecd:") || eol < 0) continue;
                String stamp = text.substring(0, eol).replace("_V" + io.elasticore.base.Version.MAJOR, "_V2.2");
                Files.write(p, (stamp + text.substring(eol)).getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private static String[] save() {
        String[] s = new String[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) s[i] = System.getProperty(KEYS[i]);
        return s;
    }

    private static void delete(Path root) throws IOException {
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> all = Files.walk(root)) {
            all.forEach(paths::add);
        }
        for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
    }
}
