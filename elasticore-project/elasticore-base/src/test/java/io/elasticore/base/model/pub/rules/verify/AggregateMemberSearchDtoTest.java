package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
 * A search DTO declared with the positional @searchable(X) - the one a plain entity @dto gets, or one written so - of
 * an aggregate member, under a DDD bundle (issue 475). Read as X's view, it stood inside X's aggregate, and
 * ddd-search-dto declined it as it declines a member's search DTO: the class the DDD output wrote before was gone. It
 * is written as before, and now with its entity: the mapper has its toSpec.
 */
public class AggregateMemberSearchDtoTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Customer:",
            "    meta: entity @expose",
            "    fields:",
            "      customerId: string(15) @id",
            "      name: string(50)",
            "      profile: Profile @OneToOne @cascade(ALL)",
            // A member through cascade.
            "  Profile:",
            "    meta: entity @dto",
            "    fields:",
            "      profileId: string(15) @id",
            "      nickname: string(30)",
            "  Order:",
            "    meta: entity @expose @root",
            "    fields:",
            "      orderId: string(15) @id",
            "      lines: List<OrderLine> @OneToMany(mappedBy=\"order\")",
            // A member through the @OneToMany of a root.
            "  OrderLine:",
            "    meta: entity @dto",
            "    fields:",
            "      lineId: string(15) @id",
            "      qty: int",
            "      order: Order @ManyToOne",
            "      parts: List<LinePart> @OneToMany(mappedBy=\"line\") @dtype(List<LinePartDTO>)",
            // A member of a member.
            "  LinePart:",
            "    meta: entity @dto @aggregate(Order)",
            "    fields:",
            "      partId: string(15) @id",
            "      line: OrderLine @ManyToOne",
            // A member by @aggregate(X).
            "  Note:",
            "    meta: entity @dto @aggregate(Customer)",
            "    fields:",
            "      noteId: string(15) @id",
            "      text: string(200)",
            // @pageable: its search DTO is @searchable(entity=Visit, pageSize=20), declined as before.
            "  Visit:",
            "    meta: entity @dto @pageable @aggregate(Customer)",
            "    fields:",
            "      visitId: string(15) @id",
            "dto:",
            "  LineQuery:",
            "    meta: dto @searchable(OrderLine)",
            "    fields:",
            "      qty: int @search(eq)",
            "  NoteQuery:",
            "    meta: dto @template(Note) @searchable",
            "    fields:",
            "      text: string(200) @search(like)",
            "");

    private static final List<File> projects = new ArrayList<File>();

    private static File javaRun;
    private static File kotlinRun;

    @BeforeAll
    static void generate() throws Exception {
        javaRun = run("elcore-member-srch-java", "java");
        kotlinRun = run("elcore-member-srch-kt", "kotlin");
    }

    @AfterAll
    static void cleanUp() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        for (File project : projects) delete(project);
    }

    @Test
    public void aMembersPositionalSearchDtoIsWrittenAsBefore() throws Exception {
        for (String name : new String[] {"ProfileSrchDTO", "OrderLineSrchDTO", "NoteSrchDTO", "LineQuery"}) {
            assertTrue(found(javaRun, name + ".java").contains("public  class " + name + "  implements"), name);
            assertTrue(found(kotlinRun, name + ".kt").contains("open class " + name + " : "), name);
        }
    }

    @Test
    public void itIsSearchedByItsEntity() throws Exception {
        String javaMapper = found(javaRun, "CrmMapper.java");
        String kotlinMapper = found(kotlinRun, "CrmMapper.kt");
        for (String[] pair : new String[][] {
            {"Profile", "ProfileSrchDTO"},
            {"OrderLine", "OrderLineSrchDTO"},
            {"Note", "NoteSrchDTO"},
            {"OrderLine", "LineQuery"}
        }) {
            assertTrue(
                    javaMapper.contains(
                            String.format("public static Specification<%s> toSpec(%s searchDTO,", pair[0], pair[1])),
                    pair[1]);
            assertTrue(
                    kotlinMapper.contains(
                            String.format("fun toSpec(searchDTO: %s): Specification<%s> {", pair[1], pair[0])),
                    pair[1]);
        }
    }

    /** Its own list is no property of its search DTO, so its toSpec reads none: it did, and the code did not compile. */
    @Test
    public void aMembersOwnListIsNotSearched() throws Exception {
        assertFalse(found(javaRun, "OrderLineSrchDTO.java").contains("parts"));
        assertFalse(found(kotlinRun, "OrderLineSrchDTO.kt").contains("parts"));
        assertFalse(found(javaRun, "CrmMapper.java").contains("searchDTO.getPartsItem()"));
        assertFalse(found(kotlinRun, "CrmMapper.kt").contains("searchDTO.partsItem"));
    }

    /** What ddd-search-dto declined before still is: a member's search DTO named by @template or entity=X. */
    @Test
    public void aMembersSearchDtoNamedOtherwiseIsStillDeclined() throws Exception {
        for (String name : new String[] {"VisitSrchDTO", "NoteQuery"}) {
            assertFalse(exists(javaRun, name + ".java"), name);
            assertFalse(exists(kotlinRun, name + ".kt"), name);
        }
        found(javaRun, "CustomerSrchDTO.java");
        found(kotlinRun, "CustomerSrchDTO.kt");
    }

    private static File run(String name, String language) throws Exception {
        File project = Files.createTempDirectory(name).toFile();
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
        Files.write(new File(dir, "model/model.yml").toPath(), MODEL.getBytes(StandardCharsets.UTF_8));

        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.kt",
            "elasticore.rules.ts"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "ddd");
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            assertEquals(0, RulesGenRunner.run(new String[0]), "the run failed: " + project);
        } finally {
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
        return project;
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
