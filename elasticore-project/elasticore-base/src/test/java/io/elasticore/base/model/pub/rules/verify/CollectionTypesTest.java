package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Set and Map are no types of the DSL: the build says so at the line, and what to write, instead of code that does not compile. */
public class CollectionTypesTest {

    private static String entity(String type) {
        return model(type, "");
    }

    private static String dto(String type) {
        return model(
                null,
                "dto:\n  OrderDTO:\n    meta: dto @template(Order)\n    fields:\n      extra: " + type
                        + "\n  LooseDTO:\n    meta: dto\n    fields:\n      extra: " + type + "\n");
    }

    private static String model(String type, String more) {
        return "enumeration:\n  Kind:\n    meta: enum @db(code)\n    fields:\n      code: string(3)\n      name: string(20)\n"
                + "    enum:\n      A: A,First\nentity:\n  Order:\n    meta: entity @editable @expose @table(orders)\n    fields:\n"
                + "      orderId: long @id @sequence\n"
                + (type == null ? "" : "      extra: " + type + "\n")
                + "  Line:\n    meta: entity\n    fields:\n      lineId: long @id @sequence\n      order: Order @ManyToOne\n"
                + more;
    }

    private static final String ENTRIES = "a list of a value object that has the key and the value (List<Entry>)";

    /** {the type, the name the message says, what to write}. */
    private static final String[][] LACKED = {
        {"Set<String>", "Set", "List<String>"},
        {"Set<string>", "Set", "List<string>"},
        {"Set<Kind>", "Set", "List<Kind>"},
        {"Set<Line> @OneToMany(mappedBy=\"order\")", "Set", "List<Line>"},
        {"Set", "Set", "List<T>"},
        {"Map<String,Object>", "Map", ENTRIES},
        {"Map<String, Object>", "Map", ENTRIES},
        {"Map", "Map", ENTRIES},
        {"HashMap<String,Object>", "HashMap", ENTRIES}
    };

    @Test
    @DisplayName("a map of Java's without its types compiles in no Kotlin DTO, and with them it does")
    public void aMapInAKotlinDto() throws Exception {
        for (String mode : new String[] {"jpa", "mongo"}) {
            for (String type : new String[] {"HashMap", "java.util.Map"}) {
                try (GeneratedProject p = GeneratedProject.of("layered", "kotlin", mode, "3", "", dto(type))) {
                    assertEquals(1, p.code, type);
                    for (String dto : new String[] {"OrderDTO", "LooseDTO"}) {
                        String said = "[crm] " + dto + ".extra: " + type.substring(type.lastIndexOf('.') + 1)
                                + " without its types is Java's alone, and the code would not compile - write its types too:"
                                + " java.util.Map<String,Object>";
                        assertTrue(p.failures.toString().contains(said), said + p.failures);
                    }
                }
            }
            try (GeneratedProject p =
                    GeneratedProject.ok("layered", "kotlin", mode, "", dto("java.util.Map<String,Object>"))) {
                assertTrue(p.file("OrderDTO").contains("extra: java.util.Map<String,Object>"), p.file("OrderDTO"));
            }
        }
    }

    private static void stops(String language, String mode, String type, String why, String write) throws Exception {
        String at = language + " " + mode + " " + type;
        try (GeneratedProject p = GeneratedProject.of("layered", language, mode, "3", "", entity(type))) {
            assertEquals(1, p.code, at);
            String said =
                    "model.yml:14: [crm] Order.extra: " + why + ", and the code would not compile - write " + write;
            assertTrue(p.failures.toString().contains(said), at + ": " + said + "\n" + p.failures);
            assertFalse(p.failures.toString().contains("keep this domain on JPA"), at + p.failures);
        }
    }

    @Test
    @DisplayName("Java in every store, and Kotlin over JPA and MyBatis: the build stops at the line")
    public void theBuildStops() throws Exception {
        for (String[] each : LACKED) {
            for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
                stops("java", mode, each[0], "the DSL has no type " + each[1], each[2]);
                if (!"mongo".equals(mode)) stops("kotlin", mode, each[0], "the DSL has no type " + each[1], each[2]);
            }
        }
    }

    @Test
    @DisplayName("a value object or an enumeration of the project called Set is what the field means")
    public void aTypeOfTheProject() throws Exception {
        String value = model("Set @embedded", "  Set:\n    meta: entity @embeddable\n    fields:\n      size: int\n");
        String code = model("Map", "").replace("  Kind:", "  Map:");
        for (String language : new String[] {"java", "kotlin"}) {
            for (String model : new String[] {value, code}) {
                try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
                    assertFalse(p.failures.toString().contains("the DSL has no type"), p.failures.toString());
                }
            }
        }
    }

    @Test
    @DisplayName("Kotlin over MongoDB compiles one with its types said: it goes on, and the warning says what to write")
    public void kotlinOverMongoDbGoesOn() throws Exception {
        for (String type : new String[] {"Set<String>", "Set<Kind>", "Map<String,Object>", "HashMap<String,Object>"}) {
            try (GeneratedProject p = GeneratedProject.ok("ddd", "kotlin", "mongo", "", entity(type))) {
                assertTrue(p.file("Order").contains("extra: " + type), p.file("Order"));
                assertTrue(
                        p.log.contains("[crm] Order.extra: unresolved type '" + type.replaceAll("<.*", "") + "'"),
                        p.log);
                assertTrue(
                        p.log.contains(
                                type.startsWith("Set")
                                        ? " - write List<T> instead"
                                        : " - write a list of a value object"),
                        p.log);
            }
        }
        for (String type : new String[] {"Set<string>", "Set", "Map", "Map<String, Object>"}) {
            boolean set = type.startsWith("Set");
            stops(
                    "kotlin",
                    "mongo",
                    type,
                    "the DSL has no type " + (set ? "Set" : "Map"),
                    set ? type.contains("<") ? "List<string>" : "List<T>" : ENTRIES);
        }
    }

    @Test
    @DisplayName("HashMap alone is a type of the Java code, and an array is one everywhere the guide says")
    public void whatTheDslHas() throws Exception {
        for (String mode : new String[] {"jpa", "mongo"}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", entity("HashMap"))) {
                assertTrue(p.file("Order").contains("HashMap extra;"), p.file("Order"));
            }
            stops("kotlin", mode, "HashMap", "HashMap without its types is Java's alone", ENTRIES);
            for (String language : new String[] {"java", "kotlin"}) {
                try (GeneratedProject p = GeneratedProject.ok("layered", language, mode, "", entity("string[]"))) {
                    assertTrue(p.file("Order").contains("extra"), p.file("Order"));
                }
            }
        }
    }

    @Test
    @DisplayName("a DTO leaves such a field out and says what to write; a class by its full name it takes")
    public void inADto() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (String type : new String[] {"Set<String>", "Map<String,String>"}) {
                    try (GeneratedProject p = GeneratedProject.ok("layered", language, mode, "", dto(type))) {
                        assertFalse(p.file("OrderDTO").contains(" extra"), p.file("OrderDTO"));
                        assertFalse(p.file("LooseDTO").contains(" extra"), p.file("LooseDTO"));
                        assertTrue(p.log.contains("[crm] OrderDTO.extra: unresolved type"), p.log);
                        assertTrue(
                                p.log.contains(
                                        type.startsWith("Set")
                                                ? " - write List<T> instead"
                                                : " by its full name in a DTO, instead"),
                                p.log);
                    }
                }
            }
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", dto("java.util.Map"))) {
                assertTrue(p.file("OrderDTO").contains("Map extra;"), p.file("OrderDTO"));
                assertTrue(p.file("LooseDTO").contains("Map extra;"), p.file("LooseDTO"));
                assertFalse(p.log.contains("DTO.extra"), p.log);
            }
        }
    }
}
