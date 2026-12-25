package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The words a field's type is written with, as the result of a port's or a repository's method. */
class ResultWordsTest {

    private static final String[][] WORDS = {
        // the DSL's words, and Java's; the numbers' own words alone stay a repository's primitives
        {"string", "String"},
        {"decimal", "java.math.BigDecimal"},
        {"date", "java.time.LocalDate"},
        {"datetime", "java.time.LocalDateTime"},
        {"List<string>", "List<String>"},
        {"List<long>", "List<Long>"},
        {"List<boolean>", "List<Boolean>"},
        {"List<decimal>", "List<java.math.BigDecimal>"},
        {"List<date>", "List<java.time.LocalDate>"},
        {"Page<string>", "Page<String>"},
        {"Map<string, long>", "Map<String, Long>"},
        {"List<Item>", "List<Item>"},
    };

    private static String model(String section) {
        StringBuilder out =
                new StringBuilder("entity:\n  Item:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                        + "      itemId: long @id @sequence\n      name: string(20)\n");
        out.append(section);
        boolean port = section.startsWith("port:");
        for (int i = 0; i < WORDS.length; i++) {
            out.append(port ? "      m" + i + ":\n" : "      - id: m" + i + "\n")
                    .append("        params:\n          p: string\n        return: ")
                    .append(WORDS[i][0])
                    .append("\n        nativeQuery: true\n        query: SELECT name FROM item WHERE name = :p\n");
        }
        return out.toString();
    }

    @Test
    @DisplayName("each is the type a field of that word has, alone and in a list, a page or a map")
    void eachWordIsItsType() throws Exception {
        String[][] sections = {
            {"port:\n  ItemDb:\n    meta: dbms\n    methods:\n", "ItemDb"},
            {"repository:\n  Item:\n    methods:\n", "ItemRepository"},
        };
        for (String[] section : sections) {
            try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model(section[0]))) {
                assertEquals(0, p.code, p.log);
                String file = p.file(section[1]);
                for (int i = 0; i < WORDS.length; i++)
                    assertTrue(file.contains(WORDS[i][1] + " m" + i + "("), WORDS[i][0] + "\n" + file);
            }
            try (GeneratedProject p = GeneratedProject.of("layered", "kotlin", "jpa", "3", "", model(section[0]))) {
                assertEquals(0, p.code, p.log);
                String file = p.file(section[1]);
                for (int i = 0; i < WORDS.length; i++) {
                    String type =
                            file.substring(file.indexOf("fun m" + i + "(")).split("\n", 2)[0];
                    assertTrue(type.contains(": " + WORDS[i][1]), WORDS[i][0] + "\n" + type);
                }
            }
        }
    }

    @Test
    @DisplayName("long, int and boolean alone are a repository's primitives, and a port's wrappers, as they were")
    void theNumbersAlone() throws Exception {
        String methods = "      %scount:\n        params:\n          p: string\n        return: long\n"
                + "        nativeQuery: true\n        query: SELECT COUNT(*) FROM item WHERE name = :p\n";
        String entity = "entity:\n  Item:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      itemId: long @id @sequence\n      name: string(20)\n";
        try (GeneratedProject p = GeneratedProject.of(
                "layered",
                "java",
                "jpa",
                "3",
                "",
                entity
                        + "port:\n  ItemDb:\n    meta: dbms\n    methods:\n" + String.format(methods, "")
                        + "repository:\n  Item:\n    methods:\n"
                        + String.format(methods, "- id: ").replace("count:\n", "count\n"))) {
            assertEquals(0, p.code, p.log);
            assertTrue(p.file("ItemDb").contains("Long count("), p.file("ItemDb"));
            assertTrue(p.file("ItemRepository").contains("long count("), p.file("ItemRepository"));
        }
    }
}
