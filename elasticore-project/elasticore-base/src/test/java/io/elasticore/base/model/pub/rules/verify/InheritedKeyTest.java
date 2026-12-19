package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.extract.ModelExtractor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An exposed @extend child of an entity with a key (issue 475). 2.x writes its repository and serves it by the key
 * it inherits. The 2.x-compatible output wrote no repository, while its helper injected one, and a controller whose
 * by-id endpoints took no key: it did not compile. It now writes what 2.x writes. The 3.0 code still writes no
 * repository, service or controller for such a child.
 */
public class InheritedKeyTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Company:",
            "    meta: entity @expose",
            "    fields:",
            "      companyId: string(15) @id",
            "      name: string(50)",
            "  Supplier:",
            "    meta: entity @expose @extend(Company)",
            "    fields:",
            "      grade: string(10)",
            "");

    private static final List<File> projects = new ArrayList<File>();

    @AfterAll
    static void cleanUp() throws Exception {
        for (File project : projects) delete(project);
    }

    @Test
    public void theCompatibleOutputWritesWhat2xWrites() throws Exception {
        File legacy = project(MODEL);
        extract(legacy);
        File compatible = project(MODEL);
        assertEquals(0, run(compatible, "elasticore.rules.v2"));
        for (String file : new String[] {
            "SupplierRepository.java", "SupplierController.java", "SupplierCoreService.java", "CrmRepositoryHelper.java"
        }) {
            assertEquals(unstamped(found(legacy, file)), unstamped(found(compatible, file)), file);
        }
    }

    @Test
    public void the30CodeStillWritesNothingForIt() throws Exception {
        File v3 = project(MODEL);
        assertEquals(0, run(v3, "elasticore.rules.v3"));
        found(v3, "CompanyRepository.java");
        for (String file :
                new String[] {"SupplierRepository.java", "SupplierCoreService.java", "SupplierController.java"}) {
            assertFalse(exists(v3, file), file);
        }
        String helper = found(v3, "CrmRepositoryHelper.java");
        assertFalse(helper.contains("SupplierRepository"), helper);
    }

    /**
     * Issue 509: a child of a composite-key entity, through @extend or a keyless @rollup(entity=Pair), is
     * identified by its parent's PairIdentity - the id type Hibernate gives it, and the class that is written - as
     * its service is. 2.x names a PairChildIdentity, which nothing writes here.
     */
    @Test
    public void aChildOfACompositeKeyIsIdentifiedByItsParentsKeyClass() throws Exception {
        File compatible = project(String.join(
                "\n",
                "entity:",
                "  Pair:",
                "    meta: entity @expose",
                "    fields:",
                "      leftId: string(10) @id",
                "      rightId: string(10) @id",
                "  PairChild:",
                "    meta: entity @expose @extend(Pair)",
                "    fields:",
                "      note: string(100)",
                "  PairRoll:",
                "    meta: entity @expose @rollup(entity=Pair, type=ROLL)",
                "    fields:",
                "      memo: string(100)",
                ""));
        assertEquals(0, run(compatible, "elasticore.rules.v2"));
        for (String child : new String[] {"PairChild", "PairRoll"}) {
            String repository = found(compatible, child + "Repository.java");
            assertTrue(repository.contains("JpaRepository<" + child + ",PairIdentity>"), repository);
        }
        String own = found(compatible, "PairRepository.java");
        assertTrue(own.contains("JpaRepository<Pair,PairIdentity>"), own);
    }

    // ------------------------------------------------------------------

    private static File project(String model) throws IOException {
        File project = Files.createTempDirectory("elcore-inherited-key").toFile();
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
                                "    mode: jpa",
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    entity: io.acme.crm.entity",
                                "    dto: io.acme.crm.dto",
                                "    repository: io.acme.crm.repository",
                                "    service: io.acme.crm.service",
                                "    control: io.acme.crm.controller",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    private static int run(File project, String output) {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "layered");
            System.setProperty("elasticore.language", "java");
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty(output, "true");
            return RulesGenRunner.run(new String[0]);
        } finally {
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
    }

    /** The 2.x generator, in this JVM: an exception it throws fails the test. */
    private static void extract(File project) throws Exception {
        // The generator writes under the working directory unless told the project: told both ways here.
        String basePath = System.getProperty("elasticore.base.path");
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        Object[] context = saveContext();
        try {
            new ModelExtractor(new File(project, "src/main/resources/blueprint").getAbsolutePath())
                    .extract(new io.elasticore.base.extract.FileBasedSourceFileAccessFactory(
                            new File(project, "src/main/java").getAbsolutePath()));
        } finally {
            restoreContext(context);
            if (basePath == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", basePath);
        }
    }

    private static final String[] CONTEXT = {"STATIC_DOMAIN_MAP", "context", "tmpCtx"};

    /** The generator's model context is static; a run leaves its domains there for the tests after it. */
    private static Object[] saveContext() throws Exception {
        Object[] saved = new Object[CONTEXT.length];
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            Object value = f.get(null);
            saved[i] = value instanceof java.util.Map
                    ? new java.util.HashMap<Object, Object>((java.util.Map<?, ?>) value)
                    : value;
        }
        return saved;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void restoreContext(Object[] saved) throws Exception {
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            if (saved[i] instanceof java.util.Map) {
                java.util.Map map = (java.util.Map) f.get(null);
                map.clear();
                map.putAll((java.util.Map) saved[i]);
            } else {
                f.set(null, saved[i]);
            }
        }
    }

    /** The text without the //ecd: stamp line, which names the generator and the time. */
    private static String unstamped(String text) {
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            if (line.startsWith("//ecd:")) continue;
            out.append(line).append('\n');
        }
        return out.toString();
    }

    private static boolean exists(File project, String fileName) {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        return !hits.isEmpty();
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8);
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
