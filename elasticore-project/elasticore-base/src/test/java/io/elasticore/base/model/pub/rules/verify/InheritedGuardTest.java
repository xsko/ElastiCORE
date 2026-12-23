package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A service guards the fields its entity inherits as it guards the ones the entity declares: a password is hashed,
 * a field of @access(admin) keeps what the row had, and @owner finds the field that holds the owner. The same
 * fields are written once on the entity and once on its @abstract parent, and the two services have to be the same.
 */
public class InheritedGuardTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.rules.kt",
        "elasticore.rules.ts"
    };

    private static final String FIELDS = String.join(
            "\n",
            "      email:    string(100) @email",
            "      password: string(255)! @password",
            "      role:     string(10) @access(admin) @default('USER')",
            "      grade:    string(10) @readonly",
            "      ownerId:  string(20)",
            "");

    private static final String GUARDED = " @owner(ownerId) @access(read=owner, create=user, update=owner)";

    private final String[] saved = new String[KEYS.length];
    private final List<File> projects = new ArrayList<File>();

    {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
    }

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    /** Plain declares the fields, Child has them from Base; what the meta line of both says. */
    private static String model(String meta) {
        return "entity:\n"
                + "  Plain:\n    meta: entity @root @editable @expose(20)" + meta + "\n    fields:\n"
                + "      plainId: long @id @sequence\n" + FIELDS + "      nick: string(20)\n"
                + "  Base:\n    meta: entity @abstract\n    fields:\n" + FIELDS
                + "  Middle:\n    meta: entity @abstract @extend(Base)\n    fields:\n      nick: string(20)\n"
                + "  Child:\n    meta: entity @root @editable @extend(Middle) @expose(20)" + meta + "\n    fields:\n"
                + "      childId: long @id @sequence\n";
    }

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "ddd,java,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "hexagonal,java,mybatis",
        "layered,java,mongo",
        "layered,kotlin,mybatis",
        "hexagonal,kotlin,mybatis",
        "hexagonal,java,mongo",
        "layered,kotlin,mongo"
    })
    public void theServiceOfInheritedFieldsIsTheOneOfDeclaredFields(String architecture, String language, String mode)
            throws Exception {
        for (String meta : new String[] {"", GUARDED}) {
            File project = project(model(meta), mode);
            String log = run(project, architecture, language);
            String ext = language.equals("kotlin") ? ".kt" : ".java";
            List<String> plain = lines(project, "PlainCoreService" + ext, "Plain");
            List<String> child = lines(project, "ChildCoreService" + ext, "Child");
            assertEquals(String.join("\n", plain), String.join("\n", child));

            String service = String.join("\n", child);
            assertTrue(service.contains("passwordHasher.hash("), service);
            assertTrue(service.contains("ACCESS.isAdmin(currentUser) || dto."), service);
            boolean owned = service.contains("entity.getOwnerId()") || service.contains("entity.ownerId");
            assertEquals(!meta.isEmpty(), owned, service);
            assertFalse(log.contains("no @owner field resolves"), log);
        }
    }

    @Test
    public void anUnguardedChildOfAGuardedParentIsSaid() throws Exception {
        String guarded = "entity:\n"
                + "  Base:\n    meta: entity @abstract @access(read=user)\n    fields:\n      note: string(20)\n"
                + "  Middle:\n    meta: entity @abstract @extend(Base)\n    fields:\n      memo: string(20)\n"
                + "  Child:\n    meta: entity @extend(Middle) @expose(20)%s\n    fields:\n"
                + "      childId: long @id @sequence\n";
        String said = "Child has no @access, and its parent Base's is not inherited";
        String log = run(project(String.format(guarded, ""), "jpa"), "layered", "java");
        assertTrue(log.contains(said), log);
        // Said for itself, or meant: nothing.
        for (String own : new String[] {" @access(read=admin)", " @access(*=public)"}) {
            log = run(project(String.format(guarded, own), "jpa"), "layered", "java");
            assertFalse(log.contains(said), log);
        }
        // A parent that guards nothing: nothing.
        log = run(project(String.format(guarded.replace(" @access(read=user)", ""), ""), "jpa"), "layered", "java");
        assertFalse(log.contains("is not inherited"), log);
    }

    // ------------------------------------------------------------------

    /** The code of a file, the entity's name taken out and its imports in one order. */
    private static List<String> lines(File project, String fileName, String entity) throws IOException {
        File file = find(project, fileName);
        assertNotNull(file, fileName);
        List<String> imports = new ArrayList<String>();
        List<String> out = new ArrayList<String>();
        for (String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
            if (line.startsWith("//ecd:")) continue;
            String l = line.replace(entity, "X").replace(entity.toLowerCase(Locale.ROOT), "x");
            if (l.startsWith("import ")) imports.add(l);
            else out.add(l);
        }
        Collections.sort(imports);
        imports.addAll(out);
        return imports;
    }

    private static File find(File root, String name) throws IOException {
        try (Stream<Path> all = Files.walk(root.toPath())) {
            Path hit = all.filter(p -> p.getFileName().toString().equals(name))
                    .findFirst()
                    .orElse(null);
            return hit == null ? null : hit.toFile();
        }
    }

    private File project(String model, String mode) throws IOException {
        File project = Files.createTempDirectory("elcore-inherited-guard").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/crm");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: crm",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.crm",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    private static String run(File project, String architecture, String language) throws Exception {
        for (String k : KEYS) System.clearProperty(k);
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        System.setProperty("elasticore.architecture", architecture);
        System.setProperty("elasticore.language", language);
        System.setProperty("elasticore.rules.force", "true");
        System.setProperty("elasticore.rules.v3", "true");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        int code;
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        assertEquals(0, code, log);
        return log;
    }

    private static void delete(Path root) throws IOException {
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> all = Files.walk(root)) {
            all.forEach(paths::add);
        }
        for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
    }
}
