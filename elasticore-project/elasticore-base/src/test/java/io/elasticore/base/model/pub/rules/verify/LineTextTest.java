package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.LineText;
import io.elasticore.base.model.port.Port;
import io.elasticore.base.runtime.DslLoader;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The text after "--" is a description in the 3.0 code, whatever it holds, and the code 2.x generates reads it as 2.x did. */
public class LineTextTest {

    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  Kind:",
            "    meta: enum @db(code)%3$s",
            "    fields:",
            "      code: string(3)",
            "      name: string(20)",
            "    enum:",
            "      A: A,First",
            "entity:",
            "  Item:",
            "    meta: entity%1$s",
            "    fields:",
            "      itemId: long @id @sequence",
            "      kind: Kind",
            "  Maker:",
            "    meta: entity @editable @expose(20) -- who makes it",
            "    fields:",
            "      makerId: long @id @sequence",
            "      note: string(60)%2$s",
            "dto:",
            "  CardDTO:",
            "    meta: dto @template(Maker)",
            "    fields:",
            "      extra: string(20)%4$s",
            "port:",
            "  Mail:",
            "    meta: http @url(\"http://x\")",
            "    methods:",
            "      send:",
            "        meta: method%5$s",
            "        params:",
            "          text: string",
            "        return: string",
            "");

    private static String model(String item, String note, String kind, String extra, String send) {
        return String.format(MODEL, item, note, kind, extra, send);
    }

    private static final String NAMING = model(
            " -- not @expose",
            " -- @password later, now @readonly",
            " -- no @json(code)",
            " -- no @writeonly",
            " @post(\"/mail\") -- once @url(\"/old\")");

    private static void has(String text, String part) {
        assertTrue(text.contains(part), part + "\n" + text);
    }

    private static int count(String log) {
        return log.split(LineText.SAID, -1).length - 1;
    }

    /** The 2.x reading: each word is in force, the text is no label, and nothing is said. */
    private static void readAsTwoXDoes(GeneratedProject p) throws Exception {
        assertNotNull(p.file("ItemController"), "@expose");
        has(p.file("MakerDTO"), "READ_ONLY");
        assertFalse(p.file("MakerDTO").contains("@password later"), p.file("MakerDTO"));
        assertEquals(0, count(p.log), p.log);
    }

    @Test
    @DisplayName(
            "3.0 code: nothing in the text is read, it is the label as written, and what is gone is said with its line")
    public void theTextIsADescription() throws Exception {
        for (String[] of : new String[][] {
            {"layered", "java", "jpa"},
            {"ddd", "kotlin", "jpa"},
            {"hexagonal", "java", "mybatis"},
            {"layered", "kotlin", "mongo"}
        }) {
            try (GeneratedProject p = GeneratedProject.ok(of[0], of[1], of[2], "", NAMING)) {
                assertNull(p.file("ItemController"), "not @expose");
                assertNull(p.file("ItemDTO"));
                assertFalse(p.file("MakerDTO").contains("READ_ONLY"), p.file("MakerDTO"));
                assertFalse(p.file("MakerCoreService").contains("asswordHasher"), p.file("MakerCoreService"));
                assertFalse(p.file("CardDTO").contains("WRITE_ONLY"), p.file("CardDTO"));
                has(p.file("MakerDTO"), "@password later, now @readonly");

                has(
                        p.log,
                        "model.yml:11: [crm] Item meta: the text after -- is a description: @expose in it is not read (it was"
                                + " until 3.1.0-rc5), so Item has no REST API by it. If it is meant, write it before the --,"
                                + " else without the @");
                has(
                        p.log,
                        "model.yml:19: [crm] Maker.note: the text after -- is a description: @password, @readonly in it are"
                                + " not read (they were until 3.1.0-rc5), so the value is stored and answered as it is sent, a"
                                + " request writes the value. If they are meant, write them before the --, else without the @");
                has(p.log, "[crm] Kind meta: the text after -- is a description: @json(code) in it is not read");
                has(p.log, "[crm] CardDTO.extra: the text after -- is a description: @writeonly in it is not read");
                has(
                        p.log,
                        "[crm] Mail.send meta: the text after -- is a description: @url(\"/old\") in it is not read");
                assertEquals(5, count(p.log), p.log);
            }
        }
    }

    @Test
    @DisplayName("the 2.x generator, and output = 'v2', read the text as 2.x does")
    public void theCodeOfTwoXReadsItAsBefore() throws Exception {
        try (GeneratedProject p = GeneratedProject.twoX("jpa", "", NAMING)) {
            readAsTwoXDoes(p);
        }
    }

    @Test
    @DisplayName("so does a domain that keeps the 2.x code by its env.yml, which is known when the model is loaded")
    public void aDomainThatKeepsTheCodeOfTwoXToo() throws Exception {
        String rules = "    publisher:\n      rules: jpa-springboot\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", rules, model("", "", "", "", ""))) {
            assertNull(p.file("ItemController"));
        }
        try (GeneratedProject p = GeneratedProject.twoX("jpa", rules, NAMING)) {
            GeneratedProject again = p.again("elasticore.rules.v3=", "elasticore.rules.v2=");
            has(again.log, "2.x-compatible");
            readAsTwoXDoes(again);
        }
    }

    @Test
    @DisplayName("the client of a 3.0 server reads what the server reads")
    public void theClientReadsAsItsServer() throws Exception {
        try (GeneratedProject p = GeneratedProject.typescript("layered", "jpa", NAMING)) {
            assertNull(p.file("ItemApi"), "no API to call");
            has(String.join("\n", p.files().values()), "@password later, now @readonly");
        }
    }

    @Test
    @DisplayName("an address, a word nobody reads, one the line has already are text, and nothing is said")
    public void otherTexts() throws Exception {
        String[] texts = {
            "ask admin@acme.com",
            "ask admin@acme, or @2x of the icon",
            "담당자@영업팀 또는 @영업팀",
            "a @ b, x@",
            "no @password.",
            "it is e-mail@home"
        };
        for (String text : texts) {
            try (GeneratedProject p =
                    GeneratedProject.ok("layered", "java", "jpa", "", model("", " -- " + text, "", "", ""))) {
                assertEquals(0, count(p.log), text + p.log);
                has(p.file("MakerDTO"), text);
            }
        }
        // The first of a line counts, before and now; one it may have several of was read each time.
        String item = " @index(columnList=kind) -- @index(columnList=itemId), never @expose.";
        try (GeneratedProject p = GeneratedProject.ok(
                "layered", "java", "jpa", "", model(item, " @readonly -- @readonly since May", "", "", ""))) {
            assertEquals(1, count(p.log), p.log);
            has(
                    p.log,
                    "[crm] Item meta: the text after -- is a description: @index(columnList=itemId), @expose. in it are");
            has(p.file("MakerDTO"), "READ_ONLY");
            assertNull(p.file("ItemDTO"));
        }
    }

    @Test
    @DisplayName("a -- inside the brackets of an annotation is part of its value")
    public void aDashInAValue() throws Exception {
        // {the line, the class that shows the value, how, the label}
        String[][] lines = {
            {" @default(\"a -- b\") @s(eq)", "Maker", "note = \"a -- b\";", "note"},
            {" @default(\"a -- b\")", "Maker", "note = \"a -- b\";", "note"},
            {" @default(\"a -- b\") -- not @readonly", "Maker", "note = \"a -- b\";", "not @readonly"},
            {" @pattern(\"^[a-z --]+$\") -- no @password", "MakerDTO", "regexp = \"^[a-z --]+$\"", "no @password"},
            {" @pattern(\"^[a-z --]+$\")", "MakerDTO", "regexp = \"^[a-z --]+$\"", "note"},
            {" @desc(a -- b) @s(eq)", "MakerDTO", "description = \"a -- b\"", "a -- b"}
        };
        for (String[] line : lines) {
            try (GeneratedProject p =
                    GeneratedProject.ok("layered", "java", "jpa", "", model("", line[0], "", "", ""))) {
                has(p.file(line[1]), line[2]);
                String dto = p.file("MakerDTO");
                has(dto, "description = \"" + line[3] + "\"");
                assertFalse(dto.contains("READ_ONLY") || dto.contains("WRITE_ONLY"), line[0] + dto);
                assertEquals(line[3].contains("@") ? 1 : 0, count(p.log), line[0] + p.log);
            }
        }
    }

    /** What an application reads of the model: whether Item is exposed and Maker.note read-only, and the note's label. */
    private static String loaded(String uri) {
        DslLoader.getInstance().invalidateAll();
        ECoreModel model = DslLoader.getInstance().load(uri);
        Entity item = model.getEntityModels().findByName("Item");
        Field note = (Field)
                model.getEntityModels().findByName("Maker").getAllFieldListMap().get("note");
        return item.getMetaInfo().hasMetaAnnotation("expose") + " " + note.hasAnnotation("readonly") + " "
                + note.getDescription();
    }

    @Test
    @DisplayName("an application that loads the file reads it as the build does, by the env.yml above it")
    public void anApplicationReadsItAsTheBuildDoes() throws Exception {
        String text = "false false @password later, now @readonly";
        String asTwoX = "true true null";
        String rules = "    publisher:\n      rules: jpa-springboot\n";
        String file = "src/main/resources/blueprint/crm/model/model.yml";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", NAMING)) {
            assertNull(p.file("ItemController"), "the build");
            File model = new File(p.project, file);
            assertEquals(text, loaded(model.getPath()));
            // The rules of blueprint/env.yml are the domain's too, where it says none.
            File root = new File(p.project, "src/main/resources/blueprint/env.yml");
            Files.write(root.toPath(), ("elasticore:\n  config:\n" + rules).getBytes(StandardCharsets.UTF_8));
            assertEquals(asTwoX, loaded(model.getPath()));
            assertTrue(root.delete());
            // A file with no env.yml of ElastiCORE's near it.
            File alone = new File(p.project, "build/a/b/c/d/model.yml");
            assertTrue(alone.getParentFile().mkdirs());
            Files.copy(model.toPath(), alone.toPath());
            Files.write(
                    new File(alone.getParentFile(), "env.yml").toPath(), "ports: [80".getBytes(StandardCharsets.UTF_8));
            assertEquals(text, loaded(alone.getPath()));
        }
        try (GeneratedProject p = GeneratedProject.twoX("jpa", rules, NAMING)) {
            assertNotNull(p.file("ItemController"), "the build");
            assertEquals(asTwoX, loaded(new File(p.project, file).getPath()));
            ClassLoader before = Thread.currentThread().getContextClassLoader();
            URL resources = new File(p.project, "src/main/resources").toURI().toURL();
            try (URLClassLoader own = new URLClassLoader(new URL[] {resources}, before)) {
                Thread.currentThread().setContextClassLoader(own);
                assertEquals(asTwoX, loaded("classpath:blueprint/crm/model/model.yml"));
                assertEquals(asTwoX, loaded("classpath:/blueprint/crm/model/model.yml"));
                Files.delete(new File(p.project, "src/main/resources/blueprint/crm/env.yml").toPath());
                assertEquals(text, loaded("classpath:blueprint/crm/model/model.yml"));
            } finally {
                Thread.currentThread().setContextClassLoader(before);
            }
        }
        assertFalse(LineText.description(), "the reading is the load's alone");
    }

    @Test
    @DisplayName(
            "an application loads a file with a port from anywhere, and the port has the resource the build gives it")
    public void aFileWithAPortFromAnywhere() throws Exception {
        String name = "blueprint/crm/model/model.yml";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", NAMING)) {
            File model = new File(p.project, "src/main/resources/" + name);
            assertEquals(name, sqlSource(model.getPath()));
            File alone = new File(p.project, "model.yml");
            Files.copy(model.toPath(), alone.toPath());
            assertNull(sqlSource(alone.getPath()), "it has none");
            ClassLoader before = Thread.currentThread().getContextClassLoader();
            URL resources = new File(p.project, "src/main/resources").toURI().toURL();
            try (URLClassLoader own = new URLClassLoader(new URL[] {resources}, before)) {
                Thread.currentThread().setContextClassLoader(own);
                assertEquals(name, sqlSource("classpath:" + name));
                assertEquals(name, sqlSource("classpath:/" + name));
            } finally {
                Thread.currentThread().setContextClassLoader(before);
            }
        }
    }

    private static String sqlSource(String uri) {
        DslLoader.getInstance().invalidateAll();
        Port mail = DslLoader.getInstance().load(uri).getPortModels().getItems().findByName("Mail");
        assertEquals(1, mail.getItems().size());
        return mail.getMetaInfo().getMetaAnnotationValue("sqlsource");
    }

    @Test
    @DisplayName("elcoreMigrationCheck lists the lines, of a project 3.0 generated and of one 2.x did")
    public void theCheckListsThem() throws Exception {
        String check = RulesGenRunner.PROP_MIGRATION_CHECK + "=true";
        String section =
                "\n### The text after -- is a description\n\nAn annotation named in the text after `--` was read";
        String line = "\n- src/main/resources/blueprint/crm/model/model.yml:11: [crm] Item meta: ";
        String counted = "lines with an annotation in the text after --, which is no longer read: 5";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", NAMING)) {
            String log = p.again(check).log;
            String report = p.named("migration-check.md");
            has(report, section);
            has(report, line);
            has(report, "\n- " + counted + "\n");
            has(log, "\n  " + counted);
        }
        try (GeneratedProject p = GeneratedProject.twoX("jpa", "", NAMING)) {
            p.again(check);
            String report = p.named("migration-check.md");
            has(report, section);
            has(report, line);
            has(report, "\n- " + counted + "\n");
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model("", "", "", "", ""))) {
            p.again(check);
            has(p.named("migration-check.md"), "\n### The text after -- is a description\n\nNone found.\n");
        }
    }
}
