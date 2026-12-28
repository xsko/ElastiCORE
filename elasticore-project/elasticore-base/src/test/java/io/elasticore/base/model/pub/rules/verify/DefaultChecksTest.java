package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** A default the field cannot hold was written into the class, which did not compile; the build says it at its line. */
public class DefaultChecksTest {

    private static String model(String... fields) {
        return String.join(
                        "\n",
                        "enumeration:",
                        "  Phase:",
                        "    meta: enum",
                        "    fields: { text: string(9) }",
                        "    enum: { ON: on, OFF: off }",
                        "entity:",
                        "  Owner:",
                        "    meta: entity @root @expose(20)",
                        "    fields: { ownerId: long @id @sequence, name: string(20) }",
                        "  Task:",
                        "    meta: entity @root @editable @expose(20)",
                        "    fields:",
                        "      taskId: long @id @sequence")
                + "\n      " + String.join("\n      ", fields) + "\n";
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Phase         | Phase.OF    | Phase has the constants ON, OFF",
                "Phase         | Phas.ON     | Phase has the constants ON, OFF",
                "Phase         | on          | Phase has the constants ON, OFF",
                "List<Phase>   | Phase.ON    | a list starts empty - leave the default out",
                "Owner         | Owner.ON    | Owner is an entity, which has no constants",
                "boolean       | yes         | write true or false",
                "int           | abc         | it is no int",
                "int           | 1.5         | it is no int",
                "int           | 3000000000  | it is no int",
                "long          | 1x          | it is no long",
                "double        | much        | it is no number",
                "int           | few*2       | it is no int",
                "int           | 1,000       | it is no int",
                "long          | (24*60)     | it is no long",
                "decimal(9.2)  | Phase.ON    | it is no number",
                "decimal(9.2)  | null        | it is no number",
                "money(9.2)    | free        | it is no number",
                "date          | 2026-01-31  | write now, or an expression: @default(java.time.LocalDate.of(2026, 1, 31))",
                "datetime      | tomorrow    | write now, or an expression: @default(java.time.LocalDateTime.of(",
                "time          | 09:00       | write now, or an expression: @default(java.time.LocalTime.of(9, 0))",
                "timestamp     | 0           | write now, or an expression: @default(java.time.Instant.EPOCH)"
            })
    @DisplayName("a default the field cannot hold stops the build at its line")
    public void said(String type, String value, String why) throws Exception {
        String model = model("name: string(20)", "it: \"" + type + " @default(" + value + ")\"");
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
            assertNotEquals(0, p.code, p.log);
            assertTrue(p.log.contains("model.yml:15: [crm] Task.it @default(" + value + "): " + why), p.log);
        }
    }

    @Test
    @DisplayName("a default of a DTO's own field is checked as well")
    public void ofADto() throws Exception {
        String model = model("name: string(20)")
                + "dto:\n  TaskNote:\n    meta: dto\n    fields:\n      many: int @default(few)\n";
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
            assertNotEquals(0, p.code, p.log);
            assertTrue(p.log.contains("[crm] TaskNote.many @default(few): it is no int"), p.log);
        }
        // A date or a time was never written into one: it built, and builds.
        model = model("name: string(20)")
                + "dto:\n  TaskNote:\n    meta: dto\n    fields:\n      many: int @default(3)\n"
                + "      day: date @default(2026-01-31)\n      at: time @default(09:00)\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(p.log.contains("[crm] TaskNote.day @default(2026-01-31) is not read"), p.log);
            assertTrue(p.log.contains("[crm] TaskNote.at @default(09:00) is not read"), p.log);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"java", "kotlin"})
    @DisplayName("what the field can hold is written, an expression of the language as it is")
    public void written(String language) throws Exception {
        String model = model(
                "phase: Phase @default(ON)",
                "full: Phase @default(io.acme.crm.domain.model.Phase.OFF)",
                "open: boolean @default(true)",
                "least: int @default(-3)",
                "most: int @default(Integer.MAX_VALUE)",
                "far: long @default(3000000000)",
                "farthest: long @default(Long.MAX_VALUE)",
                "minutes: int @default(60*24)",
                "bits: int @default(-(1 << 4))",
                "seconds: long @default(24*60*60)",
                "none: int @default(null)",
                "never: date @default(null)",
                "much: double @default(1_000.5)",
                "more: double @default(1e3)",
                "count: quantity @default(1_000)",
                "rate: double @default(1.5)",
                "price: money(9.2) @default(0.50)",
                "day: \"date @default(java.time.LocalDate.of(2026, 1, 31))\"",
                "made: datetime @default(now)",
                "epoch: timestamp @default(java.time.Instant.EPOCH)");
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
            String entity = p.file("Task");
            for (String each : new String[] {
                "= Phase.ON",
                "= io.acme.crm.domain.model.Phase.OFF",
                "= true",
                "= -3",
                "= Integer.MAX_VALUE",
                "= 3000000000L",
                "= Long.MAX_VALUE",
                "= 60*24",
                "= 24*60*60L",
                "= 1_000.5",
                "= 1e3",
                "Quantity.of(1_000)",
                "= 1.5",
                "Money.of(\"0.50\")",
                "= java.time.LocalDate.of(2026, 1, 31)",
                "= LocalDateTime.now()",
                "= java.time.Instant.EPOCH"
            }) assertTrue(entity.contains(each), each + "\n" + entity);
        }
    }

    @Test
    @DisplayName("a quote inside a text does not end it, nor is a dollar read in Kotlin")
    public void texts() throws Exception {
        String model = model("said: 'string(20) @default(it is \"so\")'", "cost: string(20) @default(5 $us)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(p.file("Task").contains("said = \"it is \\\"so\\\"\";"), p.file("Task"));
            assertTrue(p.file("Task").contains("cost = \"5 $us\";"), p.file("Task"));
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", "", model)) {
            assertTrue(p.file("Task").contains("= \"it is \\\"so\\\"\""), p.file("Task"));
            assertTrue(p.file("Task").contains("= \"5 \\$us\""), p.file("Task"));
        }
    }

    @Test
    @DisplayName("the code 2.x generates keeps its default as it was")
    public void compatible() throws Exception {
        try (GeneratedProject p = GeneratedProject.compatible(model("many: int @default(few)"))) {
            assertEquals(0, p.code, p.log);
            assertFalse(p.log.contains("it is no int"), p.log);
        }
    }
}
