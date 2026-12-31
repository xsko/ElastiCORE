package io.elasticore.base.model.pub.ossie;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.pub.rules.verify.BlueprintLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The semantic model file: written only when it changes.
 *
 * Issue 450: semantic_model.yml was written on every generation, and a file
 * written again with the same bytes still gets a new modification time - what
 * a continuous build and an IDE go by. The time is set far back, so the
 * assertion does not hang on how fine the clock or the file system is.
 */
public class OssieSemanticModelFileTest {

    /** A modification time no write of a test can give a file: 2001-01-01. */
    private static final FileTime LONG_AGO = FileTime.fromMillis(978307200000L);

    @TempDir
    Path tempDir;

    @AfterEach
    public void forget() throws Exception {
        // An in-process load leaves the model process-wide; other tests expect none.
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
    }

    @Test
    @DisplayName("the same model exported again leaves the file as it was; a changed one is written")
    public void writtenOnlyWhenItChanges() throws IOException {
        Path blueprint = tempDir.resolve("blueprint");
        Path domain = Files.createDirectories(blueprint.resolve("desk/model"));
        Files.write(domain.resolveSibling("env.yml"), ENV.getBytes(StandardCharsets.UTF_8));
        Path model = domain.resolve("model.yml");
        Path exported = blueprint.resolve(OssieSemanticModelExporter.FILE_NAME);

        Files.write(model, ticket("subject").getBytes(StandardCharsets.UTF_8));
        export(blueprint);
        Files.setLastModifiedTime(exported, LONG_AGO);
        export(blueprint);
        assertEquals(LONG_AGO, Files.getLastModifiedTime(exported), "the same semantic model was written again");

        Files.write(model, ticket("title").getBytes(StandardCharsets.UTF_8));
        export(blueprint);
        assertNotEquals(LONG_AGO, Files.getLastModifiedTime(exported), "a changed semantic model was not written");
        String yaml = new String(Files.readAllBytes(exported), StandardCharsets.UTF_8);
        assertTrue(yaml.contains("- name: title\n"), yaml);
    }

    @Test
    @DisplayName("2.x's code over MongoDB has no Hibernate filter: it is not exported, and the export says so")
    public void aFilterOfTwoXOverMongo() throws IOException {
        Path blueprint = tempDir.resolve("blueprint");
        Path domain = Files.createDirectories(blueprint.resolve("desk/model"));
        Files.write(
                domain.resolveSibling("env.yml"),
                ENV.replace("mode: jpa", "mode: mongo").getBytes(StandardCharsets.UTF_8));
        String model = String.join(
                "\n",
                "entity:",
                "  Note:",
                "    meta: entity @jpa:Where(clause = \"hidden = 0\")",
                "    fields:",
                "      noteId: string(20) @id",
                "      hidden: int",
                "  Kept:",
                "    meta: entity @abstract @jpa:Where(clause = \"gone = 0\")",
                "    fields:",
                "      gone: int",
                "  Card:",
                "    meta: entity @extend(Kept)",
                "    fields:",
                "      cardId: string(20) @id",
                "");
        Files.write(domain.resolve("model.yml"), model.getBytes(StandardCharsets.UTF_8));
        List<String> said = new ArrayList<String>();
        BlueprintLoader loader = BlueprintLoader.load(blueprint.toString());
        String yaml = OssieSemanticModelExporter.preview(
                new ArrayList<ECoreModelContext>(loader.contexts().values()), false, said, said);
        assertTrue(yaml.contains("- name: Card\n") && !yaml.contains("row_filter"), yaml);
        String why = " on its class is Hibernate's, and the code over MongoDB reads every row - it is not exported.";
        assertEquals(
                Arrays.asList(
                        "[ossie] Note: the row filter" + why, "[ossie] Card: the row filter its parent Kept has" + why),
                said);
    }

    /** One generation's export: the blueprint loaded afresh, as each run loads it. */
    private static void export(Path blueprint) {
        BlueprintLoader loader = BlueprintLoader.load(blueprint.toString());
        OssieSemanticModelExporter.export(
                new ArrayList<ECoreModelContext>(loader.contexts().values()), blueprint.toString());
    }

    private static final String ENV = String.join(
            "\n",
            "elasticore:",
            "  enable: true",
            "  config:",
            "    domainName: desk",
            "    framework: springboot",
            "    mode: jpa",
            "    j2ee: jakarta",
            "  namespace:",
            "    base: com.acme.desk",
            "");

    private static String ticket(String field) {
        return String.join(
                "\n",
                "entity:",
                "  Ticket:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      ticketId: long @id @sequence",
                "      " + field + ": string(100)!",
                "");
    }
}
