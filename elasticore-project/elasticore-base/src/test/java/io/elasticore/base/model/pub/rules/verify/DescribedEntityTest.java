package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.MetaInfo;
import io.elasticore.base.model.core.Annotation;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * An entity's description - desc:, or the text after " | " on its meta line - reaches the OpenAPI tag and the semantic
 * model, the label stays the label, and an entity with a description alone is named by the build (issue 569).
 */
public class DescribedEntityTest {

    private static final String RULES = "elasticore.publisher.rules.add";

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  DescOnly:",
            "    meta: entity @expose(20)",
            "    desc: Repair order",
            "    fields:",
            "      id: long @id @sequence",
            "  Both:",
            "    meta: entity @expose(20) -- Repair order",
            "    desc: One row for each repair",
            "    fields:",
            "      id: long @id @sequence",
            "  Piped:",
            "    meta: entity @expose(20) -- Repair order | One row for each repair",
            "    fields:",
            "      id: long @id @sequence",
            "  Quoted:",
            "    meta: entity @expose(20) -- Quoted",
            "    desc: |",
            "      Says \"hello\" for $5,",
            "      then \\ and stops",
            "    fields:",
            "      id: long @id @sequence",
            "  Labelled:",
            "    meta: entity @expose(20) -- Repair order",
            "    fields:",
            "      id: long @id @sequence",
            "  Plain:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      id: long @id @sequence",
            "");

    private static void tag(GeneratedProject p, String entity, String description) throws Exception {
        String controller = p.file(entity + "Controller");
        assertTrue(
                controller.contains("@Tag(name = \"" + entity + "\", description = \"" + description + "\")\n"),
                controller);
    }

    private static final String NOTE =
            "[elcore3] crm: DescOnly - a description (desc:) and no label. The label, the title"
                    + " on a screen, goes after -- on the meta line: DescOnly: meta: entity ... -- <label>";

    @Test
    public void theTagSaysWhatTheModelSays() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", MODEL)) {
            tag(p, "DescOnly", "Repair order");
            tag(p, "Both", "One row for each repair");
            tag(p, "Piped", "One row for each repair");
            tag(p, "Quoted", "Says \\\"hello\\\" for $5, then \\\\ and stops");
            // Without a description, as before.
            tag(p, "Labelled", "API for managing Repair order entities.");
            tag(p, "Plain", "API for managing plain entities.");
            assertTrue(p.log.contains(NOTE), p.log);
            assertEquals(1, p.log.split("a description \\(desc:\\) and no label", -1).length - 1, p.log);
        }
    }

    @Test
    public void inKotlinToo() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", "jpa", "", MODEL)) {
            tag(p, "DescOnly", "Repair order");
            tag(p, "Quoted", "Says \\\"hello\\\" for \\$5, then \\\\ and stops");
            tag(p, "Labelled", "API for managing Repair order entities.");
            assertTrue(p.log.contains(NOTE), p.log);
        }
    }

    @Test
    public void theSemanticModelHasTheLabelThenTheDescription() throws Exception {
        String saved = System.getProperty(RULES);
        System.setProperty(RULES, "ossie-export");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", MODEL)) {
            String yaml = p.named("semantic_model.yml");
            assertEquals("\"Repair order\"", description(yaml, "DescOnly"), yaml);
            assertEquals("\"Repair order - One row for each repair\"", description(yaml, "Both"), yaml);
            assertEquals("\"Repair order - One row for each repair\"", description(yaml, "Piped"), yaml);
            assertEquals("\"Repair order\"", description(yaml, "Labelled"), yaml);
            assertNull(description(yaml, "Plain"), yaml);
        } finally {
            if (saved == null) System.clearProperty(RULES);
            else System.setProperty(RULES, saved);
        }
    }

    /** The dataset's own description line, or null when it has none. */
    private static String description(String yaml, String dataset) {
        int from = yaml.indexOf("  - name: " + dataset + "\n");
        assertTrue(from >= 0, dataset + " in\n" + yaml);
        String own = yaml.substring(from, yaml.indexOf("    fields:\n", from));
        int at = own.indexOf("    description: ");
        return at < 0 ? null : own.substring(at + "    description: ".length(), own.indexOf('\n', at));
    }

    @Test
    public void aModelThatDescribesNothingIsToldNothing() throws Exception {
        String model = MODEL.replace("    desc: Repair order\n", "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertFalse(p.log.contains("and no label"), p.log);
        }
    }

    @Test
    public void descWinsOverTheTextOnTheMetaLineAndABlankOneSaysNothing() {
        Map<String, Annotation> piped = Annotation.createAnnotationMap();
        piped.put("desc", Annotation.create("desc", "from the meta line", null));
        assertEquals("from desc:", MetaInfo.creat(null, piped, " from desc: ").describedAs());
        assertEquals("from the meta line", MetaInfo.creat(null, piped, "  ").describedAs());
        assertNull(MetaInfo.creat(null, Annotation.createAnnotationMap(), " ").describedAs());
        assertNull(MetaInfo.createEmpty().describedAs());
    }
}
