package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A label in other languages, generated: the domain's labels as a resource
 * bundle beside the message bundle, and the translations as the Ossie
 * synonyms of the field. A model with no translation writes neither.
 */
public class LabelTranslationGenerationTest {

    private static final String TRANSLATED = String.join(
            "\n",
            "entity:",
            "  Item:",
            "    meta: entity @root @expose(20) @label(en=Pet for sale, ja=販売単位) -- 판매 단위",
            "    fields:",
            "      itemId:   long @id @sequence",
            "      name:     string(30)! @label(en=Name) -- 이름",
            "      unitCost: int! @terms(price, 가격) @label(en=Unit cost, ja=単価, zh-TW=單價) -- 단가",
            "      note:     string(100) -- 메모",
            "");

    private static final String PLAIN = String.join(
            "\n",
            "entity:",
            "  Item:",
            "    meta: entity @root @expose(20) -- 판매 단위",
            "    fields:",
            "      itemId:   long @id @sequence",
            "      unitCost: int! -- 단가",
            "");

    @Test
    public void theLabelsAreABundleWithAFilePerLanguage() throws Exception {
        File project = generate(TRANSLATED);
        try {
            Properties base = bundle(project, "desk-labels.properties");
            assertEquals("판매 단위", base.getProperty("Item"));
            assertEquals("이름", base.getProperty("Item.name"));
            assertEquals("단가", base.getProperty("Item.unitCost"));
            assertEquals("메모", base.getProperty("Item.note"), "every label, translated or not");

            Properties en = bundle(project, "desk-labels_en.properties");
            assertEquals("Pet for sale", en.getProperty("Item"));
            assertEquals("Name", en.getProperty("Item.name"));
            assertEquals("Unit cost", en.getProperty("Item.unitCost"));
            assertNull(en.getProperty("Item.note"), "no translation: the default file answers");

            assertEquals("単価", bundle(project, "desk-labels_ja.properties").getProperty("Item.unitCost"));
            assertEquals("單價", bundle(project, "desk-labels_zh_TW.properties").getProperty("Item.unitCost"));

            // ASCII by construction, as the message bundle: any ResourceBundle encoding reads it.
            byte[] raw = Files.readAllBytes(
                    find(project, "desk-labels_ja.properties").toPath());
            for (byte b : raw) assertTrue(b >= 0, "a non-ASCII byte in the bundle");
        } finally {
            delete(project);
        }
    }

    /** A DTO generated from the entity (ItemDTO, ItemSrchDTO) and one declared with @template (PostDTO). */
    private static final String DTOS = String.join(
            "\n",
            "entity:",
            "  Item:",
            "    meta: entity @root @expose(methods=\"create,search\") -- Item",
            "    fields:",
            "      itemId: long @id @sequence",
            "      name:   string(50)! @label(en=Item name) -- 상품 이름",
            "      status: ItemStatus @label(en=Status) -- 상태",
            "  Post:",
            "    meta: entity @root -- 글",
            "    fields:",
            "      postId: long @id @sequence",
            "      title:  string(100)! @label(en=Title) -- 제목",
            "      body:   text @label(en=Body) -- 본문",
            "      memo:   string(200) @label(en=Memo) -- 메모",
            "dto:",
            "  PostDTO:",
            "    meta: dto @template(Post)",
            "    fields:",
            "      body: text @label(en=Text) -- 내용",
            "      memo: string(100)",
            "enumeration:",
            "  ItemStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(1) @code",
            "    enum:",
            "      ON: O",
            "      OFF: F",
            "");

    /**
     * The runtime says a field of a request by the DTO's key, ItemDTO.name (issue 468): every field a DTO
     * carries has one, with the label of the field it comes from - the entity's for a generated DTO, the
     * template's for a declared one - unless the DTO declares the field itself.
     */
    @Test
    public void everyFieldOfADtoHasTheLabelOfTheFieldItComesFrom() throws Exception {
        File project = generate(DTOS);
        try {
            Properties en = bundle(project, "desk-labels_en.properties");
            assertEquals("Item name", en.getProperty("Item.name"));
            assertEquals("Item name", en.getProperty("ItemDTO.name"));
            assertEquals("Item name", en.getProperty("ItemSrchDTO.name"));
            assertEquals("Title", en.getProperty("PostDTO.title"));
            assertEquals("Text", en.getProperty("PostDTO.body"), "the DTO's own label wins");
            // An enumeration's field had its key in the generated DTOs already; it keeps it.
            assertEquals("Status", en.getProperty("ItemDTO.status"));
            assertEquals("Status", en.getProperty("ItemSrchDTO.status"));
            // A field the DTO declares again without a label has none: its line replaces the template's
            // field, and the TypeScript client and OpenAPI say the property name there too.
            assertNull(en.getProperty("PostDTO.memo"));

            Properties base = bundle(project, "desk-labels.properties");
            assertEquals("상품 이름", base.getProperty("ItemDTO.name"));
            assertEquals("상품 이름", base.getProperty("ItemSrchDTO.name"));
            assertEquals("제목", base.getProperty("PostDTO.title"));
            assertEquals("내용", base.getProperty("PostDTO.body"));
            assertEquals("상태", base.getProperty("ItemDTO.status"));
            assertNull(base.getProperty("PostDTO.memo"));
        } finally {
            delete(project);
        }
    }

    /** Another domain, lib: a Book whose title has an English and a Japanese label. */
    private static final String LIB = String.join(
            "\n",
            "entity:",
            "  Book:",
            "    meta: entity @root @expose(20) -- 책",
            "    fields:",
            "      bookId: long @id @sequence",
            "      title:  string(100) @label(en=Title, ja=題名) -- 제목",
            "");

    /** desk: an English label of its own, no Japanese one, and a DTO of lib's Book. */
    private static final String DESK_WITH_A_BOOK = String.join(
            "\n",
            "entity:",
            "  Item:",
            "    meta: entity @root @expose(20) -- 상품",
            "    fields:",
            "      itemId: long @id @sequence",
            "      name:   string(50) @label(en=Item name) -- 상품 이름",
            "dto:",
            "  BookCardDTO:",
            "    meta: dto @template(lib:Book)",
            "");

    /**
     * A DTO that takes another domain's field gets its key in the files the domain writes for its own labels,
     * never a file of its own: a desk-labels_ja file would make the runtime take Japanese as translated for desk,
     * and say every other field and export column of a ja request by its property name.
     */
    @Test
    public void anotherDomainsLabelAddsLinesNotFiles() throws Exception {
        File project = Files.createTempDirectory("elcore-labels").toFile();
        try {
            domain(project, "lib", LIB, "jpa", "[hexagonal-springboot, ossie-export]");
            generateInto(project, DESK_WITH_A_BOOK, "jpa", "hexagonal", "java", "[hexagonal-springboot, ossie-export]");
            assertEquals("題名", bundle(project, "lib-labels_ja.properties").getProperty("Book.title"));
            assertNull(find(project, "desk-labels_ja.properties"), "lib's Japanese label wrote a file for desk");
            assertEquals("Title", bundle(project, "desk-labels_en.properties").getProperty("BookCardDTO.title"));
            assertEquals("제목", bundle(project, "desk-labels.properties").getProperty("BookCardDTO.title"));
        } finally {
            delete(project);
        }
        // Without a translated label of its own, desk writes no bundle at all, as before.
        project = Files.createTempDirectory("elcore-labels").toFile();
        try {
            domain(project, "lib", LIB, "jpa", "[hexagonal-springboot, ossie-export]");
            generateInto(
                    project,
                    DESK_WITH_A_BOOK.replace(" @label(en=Item name)", ""),
                    "jpa",
                    "hexagonal",
                    "java",
                    "[hexagonal-springboot, ossie-export]");
            assertTrue(find(project, "lib-labels.properties") != null);
            assertNull(find(project, "desk-labels.properties"), "lib's labels wrote a bundle for desk");
            assertNull(find(project, "desk-labels_en.properties"));
        } finally {
            delete(project);
        }
    }

    @Test
    public void theTranslationsAreTheOssieSynonyms() throws Exception {
        File project = generate(TRANSLATED);
        try {
            String yaml = new String(
                    Files.readAllBytes(
                            new File(project, "src/main/resources/blueprint/" + OssieSemanticModelExporter.FILE_NAME)
                                    .toPath()),
                    StandardCharsets.UTF_8);
            // The business's words first, then the label in each language.
            String unitCost = yaml.substring(yaml.indexOf("- name: unit_cost"));
            unitCost = unitCost.substring(0, unitCost.indexOf("\n      - name: ", 5));
            assertTrue(unitCost.contains("synonyms: [\"price\", \"가격\", \"Unit cost\", \"単価\", \"單價\"]"), unitCost);
            assertTrue(unitCost.contains("description: \"단가\""), "the label stays the description:\n" + unitCost);
            assertTrue(yaml.contains("synonyms: [\"Name\"]"), yaml);
            assertTrue(yaml.contains("synonyms: [\"Pet for sale\", \"販売単位\"]"), yaml);
        } finally {
            delete(project);
        }
    }

    @Test
    public void aModelWithoutATranslationWritesNoLabelBundle() throws Exception {
        File project = generate(PLAIN);
        try {
            assertNull(find(project, "desk-labels.properties"));
            assertTrue(find(project, "desk-messages.properties") != null, "the message bundle is written as before");
            String yaml = new String(
                    Files.readAllBytes(
                            new File(project, "src/main/resources/blueprint/" + OssieSemanticModelExporter.FILE_NAME)
                                    .toPath()),
                    StandardCharsets.UTF_8);
            assertFalse(yaml.contains("synonyms"), yaml);
        } finally {
            delete(project);
        }
    }

    private static Properties bundle(File project, String name) throws Exception {
        File f = find(project, name);
        assertTrue(f != null, name + " was not written");
        Properties p = new Properties();
        InputStream in = new FileInputStream(f);
        try {
            p.load(in);
        } finally {
            in.close();
        }
        return p;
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

    private static File generate(String model) throws Exception {
        return generate(model, "jpa", "hexagonal", "java", "[hexagonal-springboot, ossie-export]");
    }

    /** Model information: every mode, both languages, every architecture write the same bundle. */
    @Test
    public void everyModeAndLanguageWritesTheBundle() throws Exception {
        String[][] runs = {
            {"mybatis", "layered", "java"},
            {"mongo", "layered", "java"},
            {"jpa", "ddd", "kotlin"},
            {"mongo", "layered", "kotlin"},
        };
        for (String[] run : runs) {
            String model = run[0].equals("mongo") ? TRANSLATED.replace("long @id @sequence", "string @id") : TRANSLATED;
            File project = generate(model, run[0], run[1], run[2], null);
            try {
                String what = String.join("/", run);
                assertEquals(
                        "Unit cost",
                        bundle(project, "desk-labels_en.properties").getProperty("Item.unitCost"),
                        what);
                assertEquals("단가", bundle(project, "desk-labels.properties").getProperty("Item.unitCost"), what);
            } finally {
                delete(project);
            }
        }
    }

    /** A language taken out of the DSL: the next run removes its file, which nobody edited. */
    @Test
    public void aLanguageTakenOutLosesItsFile() throws Exception {
        File project = generate(TRANSLATED);
        try {
            assertTrue(find(project, "desk-labels_ja.properties") != null);
            generateInto(
                    project,
                    TRANSLATED.replace(", ja=販売単位", "").replace(", ja=単価", ""),
                    "jpa",
                    "hexagonal",
                    "java",
                    "[hexagonal-springboot, ossie-export]");
            assertNull(find(project, "desk-labels_ja.properties"), "the Japanese file is left");
            assertTrue(find(project, "desk-labels_zh_TW.properties") != null);
        } finally {
            delete(project);
        }
    }

    private static File generate(String model, String mode, String architecture, String language, String rules)
            throws Exception {
        File project = Files.createTempDirectory("elcore-labels").toFile();
        generateInto(project, model, mode, architecture, language, rules);
        return project;
    }

    private static void generateInto(
            File project, String model, String mode, String architecture, String language, String rules)
            throws Exception {
        domain(project, "desk", model, mode, rules);

        String[] keys = {
            "elasticore.base.path", "elasticore.architecture", "elasticore.language", "elasticore.rules.force"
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
            status = CheckedRun.run();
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
        assertEquals(0, status, log);
    }

    /** A domain's env.yml and model, in the project's blueprint folder. */
    private static void domain(File project, String name, String model, String mode, String rules) throws Exception {
        File dir = new File(project, "src/main/resources/blueprint/" + name);
        assertTrue(new File(dir, "model").isDirectory() || new File(dir, "model").mkdirs());
        String env = String.join(
                "\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: " + name,
                "    framework: springboot",
                "    mode: " + mode,
                "    j2ee: jakarta",
                rules == null ? "" : "    publisher:\n      rules: " + rules,
                "  namespace:",
                "    base: com.acme." + name,
                "");
        Files.write(new File(dir, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
    }

    private static void delete(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File c : children) delete(c);
        assertTrue(f.delete() || !f.exists(), "could not delete " + f);
    }
}
