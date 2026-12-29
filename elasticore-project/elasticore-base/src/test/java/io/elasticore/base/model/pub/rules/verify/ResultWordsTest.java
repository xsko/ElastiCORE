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
    @DisplayName(
            "a repository's native query reads what Spring Data makes no list of as it is, and answers the declared type")
    void valuesADriverAnswersAsOthers() throws Exception {
        String entity = "entity:\n  Item:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      itemId: long @id @sequence\n      name: string(20)\nrepository:\n  Item:\n    methods:\n";
        // The result declared, the one Spring Data is asked for, how the first is made of the second.
        String[][] results = {
            {
                "List<date>",
                "java.util.List<Object>",
                "io.elasticore.springboot3.bean.PortRows.values(m0Values(p), java.time.LocalDate.class)"
            },
            {
                "Page<datetime>",
                "Page<Object>",
                "m1Values(p, pageable).map(value -> io.elasticore.springboot3.bean.PortRows.value(value, java.time.LocalDateTime.class))"
            },
            {
                "List<blob>",
                "java.util.List<Object>",
                "io.elasticore.springboot3.bean.PortRows.values(m2Values(p), byte[].class)"
            },
            {"text", "Object", "io.elasticore.springboot3.bean.PortRows.value(m3Values(p), String.class)"},
            {
                "List<text>",
                "java.util.List<Object>",
                "io.elasticore.springboot3.bean.PortRows.values(m4Values(p), String.class)"
            },
            {
                "timestamp",
                "Object",
                "io.elasticore.springboot3.bean.PortRows.value(m5Values(p), java.time.Instant.class)"
            },
            // Written as Java has it.
            {
                "List<byte[]>",
                "java.util.List<Object>",
                "io.elasticore.springboot3.bean.PortRows.values(m6Values(p), byte[].class)"
            },
            {
                "Optional<date>",
                "Object",
                "java.util.Optional.ofNullable(io.elasticore.springboot3.bean.PortRows.value(m7Values(p), java.time.LocalDate.class))"
            },
            // These Spring Data answers itself, and they stay as they were.
            {"date", null, null},
            {"List<string>", null, null},
            {"List<int>", null, null},
            // A class of the project's own.
            {"List<com.acme.Money>", null, null},
        };
        StringBuilder model = new StringBuilder(entity);
        for (int i = 0; i < results.length; i++) {
            model.append("      - id: m").append(i).append("\n        params:\n          p: string\n        return: ");
            model.append(results[i][0]).append("\n        nativeQuery: true\n");
            model.append("        query: SELECT a FROM item WHERE name = :p\n");
        }
        // A name of the project's own is not taken.
        model.append("      - id: m0Values\n        params:\n          p: string\n        return: List<string>\n")
                .append("        nativeQuery: true\n        query: SELECT b FROM item WHERE name = :p\n");
        // JPQL answers the types of the fields.
        model.append("      - id: jpql\n        params:\n          p: string\n        return: List<date>\n")
                .append("        query: SELECT e.name FROM Item e WHERE e.name = :p\n");
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model.toString())) {
            assertEquals(0, p.code, p.log);
            String file = p.file("ItemRepository");
            for (int i = 0; i < results.length; i++) {
                String values = i == 0 ? "m0Values_" : "m" + i + "Values";
                if (results[i][1] == null) {
                    assertTrue(!file.contains(" " + values + "("), values + "\n" + file);
                    continue;
                }
                assertTrue(
                        file.contains(results[i][1] + " " + values + "(@Param(\"p\") String p"), values + "\n" + file);
                assertTrue(
                        file.contains("return " + results[i][2].replace("m0Values", "m0Values_") + ";"),
                        values + "\n" + file);
            }
            assertTrue(file.contains("List<java.time.LocalDate> jpql(@Param"), file);
        }
        // Kotlin has them in a fragment of the repository, with the names and the types of the language.
        try (GeneratedProject p = GeneratedProject.of("layered", "kotlin", "jpa", "3", "", model.toString())) {
            assertEquals(0, p.code, p.log);
            String file = p.file("ItemRepository");
            assertTrue(file.contains("JpaSpecificationExecutor<Item>, ItemRepositoryValues {"), file);
            assertTrue(file.contains("class ItemRepositoryValuesImpl("), file);
            String repository = file.substring(0, file.indexOf("interface ItemRepositoryValues {"));
            String rows = "io.elasticore.springboot3.bean.PortRows.value";
            String[][] kotlin = {
                {
                    "m0Values_",
                    ": List<Any>",
                    rows + "s(repository.getObject().m0Values_(p), java.time.LocalDate::class.java)"
                },
                {
                    "m1Values",
                    ": Page<Any>",
                    "repository.getObject().m1Values(p, pageable).map { value -> " + rows
                            + "(value, java.time.LocalDateTime::class.java) }"
                },
                {"m2Values", ": List<Any>", rows + "s(repository.getObject().m2Values(p), ByteArray::class.java)"},
                {"m3Values", ": Any", rows + "(repository.getObject().m3Values(p), String::class.java)"},
                {
                    "m7Values",
                    ": Any?",
                    "java.util.Optional.ofNullable(" + rows
                            + "(repository.getObject().m7Values(p), java.time.LocalDate::class.java))"
                },
            };
            for (String[] one : kotlin) {
                String line = repository
                        .substring(repository.indexOf("fun " + one[0] + "("))
                        .split("\n", 2)[0]
                        .trim();
                assertTrue(line.endsWith(")" + one[1]), line);
                assertTrue(file.contains("        " + one[2] + "\n"), one[2] + "\n" + file);
            }
            // The declared method is the fragment's: Spring Data takes one of the repository's own for a query.
            assertTrue(!repository.contains("fun m0("), repository);
            assertTrue(repository.contains("fun m0Values(") && repository.contains("fun jpql("), repository);
        }
        // A repository that needs none has none.
        try (GeneratedProject p = GeneratedProject.of(
                "layered",
                "kotlin",
                "jpa",
                "3",
                "",
                entity
                        + "      - id: a\n        return: List<string>\n        nativeQuery: true\n        query: SELECT a FROM item\n")) {
            assertEquals(0, p.code, p.log);
            String file = p.file("ItemRepository");
            assertTrue(!file.contains("Values") && file.contains("JpaSpecificationExecutor<Item> {"), file);
        }
        try (GeneratedProject p = GeneratedProject.of(
                "layered",
                "kotlin",
                "mybatis",
                "3",
                "",
                entity
                        + "      - id: a\n        return: blob\n        nativeQuery: true\n        query: SELECT a FROM item\n")) {
            assertEquals(0, p.code, p.log);
            String file = p.file("ItemRepository");
            assertTrue(file.contains("fun aRows(): List<ByteArray>"), file);
            assertTrue(file.contains("fun ItemRepository.a(): ByteArray? =\n"), file);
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
