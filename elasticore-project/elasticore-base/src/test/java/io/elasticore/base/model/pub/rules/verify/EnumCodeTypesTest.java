package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An enumeration's code of every type: a text, a whole number of each width, a decimal and a boolean, named by
 * {@code @db}, by {@code @json}, by both. That the code compiles, and what it stores and answers, is
 * {@code elasticore-behavior}'s EnumCodeTest.
 */
class EnumCodeTypesTest {

    private final String databases = System.getProperty(DdlConfig.DATABASES);

    @BeforeEach
    void ddl() {
        System.setProperty(DdlConfig.DATABASES, "h2");
    }

    @AfterEach
    void restore() {
        if (databases == null) System.clearProperty(DdlConfig.DATABASES);
        else System.setProperty(DdlConfig.DATABASES, databases);
    }

    private static String model(String meta, String type, String one, String two) {
        return "enumeration:\n  Kind:\n    meta: enum " + meta + "\n    fields:\n      code: " + type
                + "\n      label: string(20)\n    enum:\n      ONE: " + one + ",one\n      TWO: " + two + ",two\n"
                + "entity:\n  Item:\n    meta: entity @root @editable @expose(20)\n    fields:\n      itemId: long @id @sequence\n"
                + "      kind: Kind @search(eq)\n"
                + "port:\n  ItemDb:\n    meta: dbms\n    methods:\n"
                + "      findKind:\n        params:\n          kind: Kind\n        return: List<ItemDTO>\n"
                + "        query: SELECT kind FROM item WHERE kind = :kind\n"
                + "      inKinds:\n        params:\n          kinds: list<Kind>\n        return: List<ItemDTO>\n"
                + "        query: SELECT kind FROM item WHERE kind IN (:kinds)\n"
                + "      byInput:\n        params:\n          input: ItemSrchDTO\n        return: List<ItemDTO>\n"
                + "        query: SELECT kind FROM item WHERE kind = :kind\n"
                + "      onDay:\n        params:\n          day: date\n        return: long\n"
                + "        query: SELECT COUNT(*) FROM item WHERE :day = CURRENT_DATE\n";
    }

    private static final String[][] TYPES = {
        // DSL type, two values, the constructor's argument in Java and in Kotlin
        {"int", "100", "200", "100", "100"},
        {"long", "3000000000", "4", "3000000000L", "3000000000L"},
        {"decimal(9,4)", "1.5000", "2.25", "new java.math.BigDecimal(\"1.5000\")", "java.math.BigDecimal(\"1.5000\")"},
        {"boolean", "true", "false", "true", "true"},
    };

    @Test
    @DisplayName(
            "the constant, the JSON and the look-up have the code in its own type, in Java and Kotlin, on Boot 3 and 4")
    void everyTypeIsWrittenAsItself() throws Exception {
        for (String[] t : TYPES) {
            for (String boot : new String[] {"3", "4"}) {
                try (GeneratedProject p = GeneratedProject.of(
                        "layered", "java", "jpa", boot, "", model("@db(code) @json(code)", t[0], t[1], t[2]))) {
                    assertEquals(0, p.code, p.log);
                    String kind = p.file("Kind");
                    assertTrue(kind.contains("ONE(" + t[3] + ",\"one\")"), t[0] + kind);
                    assertFalse(kind.contains("fromCode(txt)") || kind.contains("p.getText()"), t[0] + kind);
                    if ("3".equals(boot)) {
                        assertTrue(kind.contains("serializers.defaultSerializeValue(value.getCode(), gen);"), kind);
                        assertTrue(kind.contains("return Kind.fromCode(ctxt.readValue(p, "), kind);
                    }
                    assertEquals(t[0].startsWith("decimal"), kind.contains("type.code.compareTo(code) == 0"), kind);
                }
                try (GeneratedProject p = GeneratedProject.of(
                        "layered", "kotlin", "jpa", boot, "", model("@db(code) @json(code)", t[0], t[1], t[2]))) {
                    assertEquals(0, p.code, p.log);
                    String kind = p.file("Kind");
                    assertTrue(kind.contains("ONE(" + t[4] + ",\"one\")"), t[0] + kind);
                    assertFalse(kind.contains("fromCode(p.text)") || kind.contains("writeString"), t[0] + kind);
                }
            }
        }
    }

    @Test
    @DisplayName("@json without @db has the import it needs, and a text is written as it was")
    void jsonAlone() throws Exception {
        try (GeneratedProject p =
                GeneratedProject.of("layered", "java", "jpa", "3", "", model("@json(code)", "string(3)", "A", "B"))) {
            String kind = p.file("Kind");
            assertTrue(kind.contains("import java.io.IOException;"), kind);
            assertTrue(kind.contains("gen.writeString(value.getCode());"), kind);
            assertTrue(kind.contains("return Kind.fromCode(p.getText());"), kind);
        }
        try (GeneratedProject p = GeneratedProject.of(
                "layered", "java", "jpa", "3", "", model("@db(code) @json(code)", "string(3)", "A", "B"))) {
            String kind = p.file("Kind");
            assertEquals(
                    kind.indexOf("import java.io.IOException;"), kind.lastIndexOf("import java.io.IOException;"), kind);
        }
    }

    @Test
    @DisplayName("MyBatis keeps a code of any type as text, and binds it so in every statement")
    void theColumnIsAText() throws Exception {
        for (String[] t : TYPES) {
            try (GeneratedProject p =
                    GeneratedProject.of("layered", "java", "mybatis", "3", "", model("@db(code)", t[0], t[1], t[2]))) {
                assertEquals(0, p.code, p.log);
                assertTrue(p.named("schema-h2.sql").contains("    kind VARCHAR(50)"), p.named("schema-h2.sql"));
                for (String xml : new String[] {p.named("ItemRepository.xml"), p.named("ItemDbMapper.xml")}) {
                    int handled = xml.split("typeHandler=io[.]elasticore[^,}]*ConvertedEnumTypeHandler", -1).length - 1;
                    int text = xml.split("ConvertedEnumTypeHandler,jdbcType=VARCHAR}", -1).length - 1;
                    assertTrue(handled > 0 && handled == text, xml);
                }
            }
        }
        // By its name, and by a code that is a text, as before.
        for (String meta : new String[] {"", "@db(label)"}) {
            try (GeneratedProject p =
                    GeneratedProject.of("layered", "java", "mybatis", "3", "", model(meta, "int", "1", "2"))) {
                assertTrue(p.named("schema-h2.sql").contains("    kind VARCHAR("), p.named("schema-h2.sql"));
            }
        }
    }

    @Test
    @DisplayName("a decimal code has its digits in the JPA column")
    void theDigitsOfADecimalCode() throws Exception {
        try (GeneratedProject p = GeneratedProject.of(
                "layered", "java", "jpa", "3", "", model("@db(code)", "decimal(9,4)", "1.2345", "2"))) {
            assertTrue(p.annotations("Item", "kind").toString().contains("precision = 9, scale = 4"), p.file("Item"));
            assertTrue(p.named("schema-h2.sql").contains("    kind DECIMAL(9,4)"), p.named("schema-h2.sql"));
        }
    }

    @Test
    @DisplayName(
            "a port of a MyBatis domain binds an enumeration by its code, a list as the values of IN, a date by its name")
    void aPortBindsTheCode() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            for (String[] t : new String[][] {{"string(3)", "A", "B"}, {"int", "1", "2"}}) {
                try (GeneratedProject p = GeneratedProject.of(
                        "layered", language, "mybatis", "3", "", model("@db(code)", t[0], t[1], t[2]))) {
                    assertEquals(0, p.code, p.log);
                    String xml = p.named("ItemDbMapper.xml");
                    String type = ",javaType=io.acme.crm.domain.model.Kind"
                            + ",typeHandler=io.elasticore.springboot3.mybatis.ConvertedEnumTypeHandler,jdbcType=VARCHAR}";
                    assertTrue(xml.contains("WHERE kind = #{kind" + type), xml);
                    assertTrue(xml.contains("WHERE kind = #{p.kind" + type), xml);
                    assertTrue(
                            xml.contains(
                                    "IN (<choose><when test=\"kinds != null and !kinds.isEmpty()\"><foreach collection=\"kinds\""
                                            + " item=\"v\" separator=\",\">#{v" + type
                                            + "</foreach></when><otherwise>NULL</otherwise></choose>)"),
                            xml);
                    assertTrue(xml.contains("WHERE #{day} = CURRENT_DATE"), xml);
                    assertFalse(xml.contains("p.day"), xml);
                }
            }
        }
    }

    @Test
    @DisplayName("the TypeScript client has the value the server sends: a number, true or false")
    void typescript() throws Exception {
        try (GeneratedProject p =
                GeneratedProject.typescript("layered", "jpa", model("@json(code)", "int", "100", "200"))) {
            String kind = p.named("Kind.ts");
            assertTrue(kind.contains("    ONE: 100,\n    TWO: 200\n"), kind);
            assertTrue(
                    kind.contains("export function kindOf(value: number | null | undefined): Kind | undefined"), kind);
            assertTrue(
                    kind.contains("export const KindLabel: Record<Kind, string> = {\n    [Kind.ONE]: \"one\","), kind);
        }
        try (GeneratedProject p =
                GeneratedProject.typescript("layered", "jpa", model("@json(code)", "boolean", "true", "false"))) {
            String kind = p.named("Kind.ts");
            assertTrue(kind.contains("    ONE: true,\n    TWO: false\n"), kind);
            assertTrue(
                    kind.contains("KindLabel: Record<`${Kind}`, string> = {\n    true: \"one\",\n    false: \"two\","),
                    kind);
        }
        try (GeneratedProject p =
                GeneratedProject.typescript("layered", "jpa", model("@json(code)", "string(3)", "A", "B"))) {
            String kind = p.named("Kind.ts");
            assertTrue(kind.contains("    ONE: \"A\",\n"), kind);
            assertTrue(kind.contains("kindOf(value: string | null | undefined)"), kind);
        }
    }

    @Test
    @DisplayName("a value that is none of its column's type stops the build with its line")
    void valuesThatAreNone() throws Exception {
        String[][] refused = {
            {"int", "abc", "Kind.ONE: field 'code' value 'abc' is no number, and the field is an int"},
            {
                "int",
                "1.5",
                "Kind.ONE: field 'code' value '1.5' is no whole number, and the field is an int: make it decimal"
            },
            {"int", "3000000000", "Kind.ONE: field 'code' value '3000000000' is too large for an int: make it long"},
            {"boolean", "Y", "Kind.ONE: field 'code' value 'Y' is no boolean: write true or false."},
            {
                "date",
                "2026-01-02",
                "Kind: 'code' is LocalDate, which is no code - @db and @json take a text, a number or a boolean"
            },
        };
        for (String[] r : refused) {
            for (String language : new String[] {"java", "kotlin"}) {
                try (GeneratedProject p = GeneratedProject.of(
                        "layered", language, "jpa", "3", "", model("@db(code)", r[0], r[1], r[1]))) {
                    assertEquals(1, p.code, p.log);
                    assertTrue(p.log.contains("[crm] enum " + r[2]), r[2] + p.log);
                    assertTrue(
                            p.log.contains("crm/model/model.yml:" + (r[2].startsWith("Kind.") ? 8 : 2) + ": [crm]"),
                            p.log);
                }
            }
        }
    }

    /** A field and its two codes, what is said of the constant that needs most, and the type every code fits. */
    private static final String[][] NARROW = {
        {
            "decimal",
            "0.0125",
            "5",
            "8: [crm] enum Kind.ONE: field 'code' value '0.0125' has 4 digits behind",
            "2",
            "decimal(9,4)"
        },
        {
            "decimal(9,1)",
            "1.5",
            "2.25",
            "9: [crm] enum Kind.TWO: field 'code' value '2.25' has 2 digits behind",
            "1",
            "decimal(10,2)"
        },
        {
            "decimal(5,2)",
            "1.5",
            "123456.00",
            "9: [crm] enum Kind.TWO: field 'code' value '123456.00' has 6 digits before",
            "3",
            "decimal(8,2)"
        },
        {
            "decimal(5,2)",
            "-0.0125",
            "123456",
            "8: [crm] enum Kind.ONE: field 'code' value '-0.0125' has 4 digits behind",
            "2",
            "decimal(10,4)"
        },
        {
            "decimal(38,0)",
            "0.5",
            "5",
            "8: [crm] enum Kind.ONE: field 'code' value '0.5' has 1 digit behind",
            "0",
            "decimal(38,1)"
        },
        {
            "decimal(2,2)",
            "1",
            "0.25",
            "8: [crm] enum Kind.ONE: field 'code' value '1' has 1 digit before",
            "0",
            "decimal(3,2)"
        },
        {
            "decimal(5,3)",
            "1.5",
            "123456",
            "9: [crm] enum Kind.TWO: field 'code' value '123456' has 6 digits before",
            "2",
            "decimal(9,3)"
        }
    };

    @Test
    @DisplayName(
            "a code of more digits than its field is kept whole: the files are those of the type the build says to write")
    void aFieldWithoutRoom() throws Exception {
        String[][] stores = {
            {"layered", "java", "jpa", ""},
            {"hexagonal", "java", "jpa", "    mapping: xml\n"},
            {"layered", "kotlin", "jpa", ""},
            {"layered", "java", "mybatis", ""},
            {"hexagonal", "kotlin", "mybatis", ""},
            {"hexagonal", "java", "mongo", ""}
        };
        for (String[] s : stores) {
            for (String[] n : NARROW) {
                String of = String.join(" ", s) + n[0];
                java.util.Map<String, String> taken;
                try (GeneratedProject p = GeneratedProject.ok(s[0], s[1], s[2], s[3], stored(s[2], n[0], n[1], n[2]))) {
                    String said = "crm/model/model.yml:" + n[3] + " the point, and the field keeps " + n[4]
                            + ". It is taken as " + n[5] + ", which every code fits: write code: " + n[5];
                    assertTrue(p.log.contains(said) && !p.log.contains(said + "."), of + p.log);
                    assertEquals(1, p.log.split("enum Kind", -1).length - 1, of + p.log);
                    // What 3.1.0-rc5 kept is a notice, which -Pstrict does not count: a column of DECIMAL(38,2), a
                    // document.
                    boolean kept = s[2].equals("mongo") || s[2].equals("jpa") && !n[1].contains("0.0125");
                    assertEquals(kept, below(DeprecatedDsl.HEADER, p.log).contains("enum Kind"), of + p.log);
                    String warnings = below("[elcore3] DSL validation warnings:", p.log);
                    assertEquals(!kept, warnings.contains("enum Kind"), of + p.log);
                    taken = written(p);
                }
                try (GeneratedProject p = GeneratedProject.ok(s[0], s[1], s[2], s[3], stored(s[2], n[5], n[1], n[2]))) {
                    assertFalse(p.log.contains("enum Kind"), of + p.log);
                    assertEquals(written(p), taken, of);
                }
            }
        }
    }

    @Test
    @DisplayName(
            "a JPA column of more than 38 digits is said to be too wide for Oracle and SQL Server, and no other is")
    void moreDigitsThanOracleHas() throws Exception {
        String nines = String.join("", java.util.Collections.nCopies(38, "9"));
        String wide = ". Oracle and SQL Server have no column of more than 38 digits: there, shorten the code";
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String code : new String[] {nines + ".5", nines}) {
                try (GeneratedProject p =
                        GeneratedProject.ok("layered", "java", mode, "", stored(mode, "decimal(5,0)", "1", code))) {
                    String type = code.equals(nines) ? "decimal(38,0)" : "decimal(39,1)";
                    assertTrue(p.log.contains("write code: " + type), p.log);
                    assertEquals(mode.equals("jpa") && !code.equals(nines), p.log.contains(type + wide), p.log);
                }
            }
        }
    }

    @Test
    @DisplayName(
            "a code written as Java with a comma in it is one value, and one whose bracket is left open is refused")
    void aCommaInACall() throws Exception {
        String call = "java.math.BigDecimal.valueOf(125, 4)";
        String[][] stores = {
            {"layered", "jpa", ""},
            {"ddd", "jpa", "    mapping: xml\n"},
            {"hexagonal", "jpa", ""},
            {"layered", "mybatis", ""},
            {"hexagonal", "mongo", ""}
        };
        for (String[] s : stores) {
            try (GeneratedProject p =
                    GeneratedProject.ok(s[0], "java", s[1], s[2], stored(s[1], "decimal(9,2)", call, "5"))) {
                String kind = p.file("Kind");
                assertTrue(kind.contains("ONE(" + call + ","), kind);
                // Its digits are counted: 0.0125.
                assertTrue(p.log.contains("value '0.0125' has 4 digits behind the point"), p.log);
            }
        }
        String open = call.replace(")", "");
        try (GeneratedProject p =
                GeneratedProject.of("layered", "java", "jpa", "3", "", model("@db(code)", "decimal(9,4)", open, "5"))) {
            assertEquals(1, p.code, p.log);
            String said = "model.yml:8: [crm] enum Kind.ONE: field 'code' value 'java.math.BigDecimal.valueOf(125' has";
            assertTrue(p.log.contains(said + " a bracket that is not closed"), p.log);
        }
    }

    @Test
    @DisplayName("a code whose digits the build cannot count is said where its column could round it, and only there")
    void aCodeThatIsWorkedOut() throws Exception {
        String code = "java.math.BigDecimal.valueOf(Math.max(1, 125), 4)";
        String said = "model.yml:8: [crm] enum Kind.ONE: field 'code' value '" + code
                + "' is Java, whose digits the build does not count. The column keeps ";
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            for (String[] of : new String[][] {{"5", "2"}, {"2.2525", "4"}}) {
                try (GeneratedProject p =
                        GeneratedProject.ok("layered", "java", mode, "", stored(mode, "decimal(5,2)", code, of[0]))) {
                    String notes = below(DeprecatedDsl.HEADER, p.log);
                    // The column has the digits of the other constant's code where that one has more.
                    assertEquals(mode.equals("jpa"), notes.contains(said + of[1] + " behind the point"), p.log);
                    assertEquals(mode.equals("jpa"), p.log.contains("is Java, whose digits"), p.log);
                }
            }
        }
    }

    /** What a build prints below one of its headings, up to the empty line; nothing where it does not print it. */
    private static String below(String heading, String log) {
        int at = log.indexOf(heading);
        return at < 0 ? "" : log.substring(at).split("\r?\n\r?\n", 2)[0];
    }

    /** The model, without its port over MongoDB, which runs no SQL. */
    private static String stored(String mode, String type, String one, String two) {
        String model = model("@db(code) @json(code)", type, one, two);
        return mode.equals("mongo") ? model.substring(0, model.indexOf("port:")) : model;
    }

    /** What the build wrote: every file but the model and what the generator keeps for itself. */
    private static java.util.Map<String, String> written(GeneratedProject p) throws Exception {
        java.util.Map<String, String> files = new java.util.TreeMap<String, String>(p.files());
        files.keySet().removeIf(name -> name.contains("blueprint/crm/model/") || name.startsWith(".elasticore/"));
        assertTrue(files.size() > 15, files.keySet().toString());
        return files;
    }

    @Test
    @DisplayName("a field with room, and one that is no code, stay as the line has them")
    void aFieldWithRoom() throws Exception {
        // Zeros at the end are no digits.
        for (String type : new String[] {"decimal(5,2)", "decimal"}) {
            try (GeneratedProject p =
                    GeneratedProject.ok("layered", "java", "jpa", "", model("@db(code)", type, "1.50000", "-999.99"))) {
                assertFalse(p.log.contains("enum Kind"), p.log);
                String column = type.equals("decimal") ? "DECIMAL(38,2)" : "DECIMAL(5,2)";
                assertTrue(p.named("schema-h2.sql").contains("    kind " + column), p.named("schema-h2.sql"));
            }
        }
        for (String meta : new String[] {"@json(code)", "@db(label)", ""}) {
            try (GeneratedProject p =
                    GeneratedProject.ok("layered", "java", "jpa", "", model(meta, "decimal", "2.2525", "1"))) {
                assertFalse(p.log.contains("enum Kind"), meta + p.log);
            }
        }
    }

    @Test
    @DisplayName("rows 3.1.0-rc5 rounded are said: over JPA, of a code written out in Java with more than two digits")
    void rowsThatAreRounded() throws Exception {
        String rows =
                "write code: decimal(9,4). Rows JPA stored of such a code are rounded: \"Rows with a rounded decimal code\""
                        + " in elasticore-migration-guide.md has the statements";
        String java = "new java.math.BigDecimal(\"%s\")";
        try (GeneratedProject p = GeneratedProject.ok(
                "layered", "java", "jpa", "", model("@db(code)", "decimal", String.format(java, "2.2525"), "1"))) {
            assertTrue(p.log.contains(rows), p.log);
        }
        String[][] none = {
            {"mybatis", "decimal", String.format(java, "2.2525")},
            {"jpa", "decimal", "2.2525"},
            {"jpa", "decimal(9,1)", String.format(java, "2.25")},
            {"jpa", "decimal(5,2)", String.format(java, "123456.00")}
        };
        for (String[] n : none) {
            try (GeneratedProject p =
                    GeneratedProject.ok("layered", "java", n[0], "", model("@db(code)", n[1], n[2], "1"))) {
                assertTrue(p.log.contains("which every code fits: write code: decimal("), p.log);
                assertFalse(p.log.contains("are rounded"), p.log);
            }
        }
    }

    @Test
    @DisplayName("the client's run says what the model warns of, unless the server's run of the same build has")
    void saidOnceInABuild() throws Exception {
        String property = "elasticore.rules.tsWithBuild";
        String model = model("@db(code)", "decimal", "0.0125", "0.0125");
        for (String same : new String[] {null, "true"}) {
            if (same != null) System.setProperty(property, same);
            try (GeneratedProject p = GeneratedProject.typescript("layered", "jpa", model)) {
                assertEquals(same == null, p.log.contains("which every code fits"), p.log);
                assertEquals(same == null, p.log.contains("read back as ONE"), p.log);
            } finally {
                System.clearProperty(property);
            }
        }
    }

    @Test
    @DisplayName("two constants of one code are said, by their value: 1.5 and 1.50, 16 and 0x10, two texts")
    void twoConstantsOfOneCode() throws Exception {
        String[][] same = {
            {"@db(code) @json(code)", "int", "16", "0x10", "stored and sent"},
            {"@db(code)", "decimal(5,2)", "1.5", "1.50", "stored"},
            {"@json(code)", "string(3)", "AAA", "AAA", "sent"},
        };
        for (String[] s : same) {
            for (String language : new String[] {"java", "kotlin"}) {
                try (GeneratedProject p =
                        GeneratedProject.of("layered", language, "jpa", "3", "", model(s[0], s[1], s[2], s[3]))) {
                    assertEquals(0, p.code, p.log);
                    assertTrue(
                            p.log.contains(
                                    "crm/model/model.yml:9: [crm] enum Kind.TWO: field 'code' has the value of ONE, "
                                            + s[3] + ": TWO is " + s[4]
                                            + " as it, and read back as ONE. Give each constant a code of its own"),
                            p.log);
                }
            }
        }
        // A field that is neither is no code, and two that differ are two.
        for (String[] s : new String[][] {{"@db(label)", "int", "1", "1"}, {"@db(code)", "string(4)", "1.5", "1.50"}}) {
            try (GeneratedProject p =
                    GeneratedProject.of("layered", "java", "jpa", "3", "", model(s[0], s[1], s[2], s[3]))) {
                assertFalse(p.log.contains("read back as"), p.log);
            }
        }
    }

    @Test
    @DisplayName("a constant whose code is null is said, and the look-up passes over it; Kotlin has no such field")
    void aCodeThatIsNull() throws Exception {
        for (String type : new String[] {"int", "decimal(5,2)"}) {
            for (String boot : new String[] {"3", "4"}) {
                try (GeneratedProject p = GeneratedProject.of(
                        "layered", "java", "jpa", boot, "", model("@db(code) @json(code)", type, "null", "2"))) {
                    assertEquals(0, p.code, p.log);
                    assertTrue(
                            p.log.contains(
                                    "crm/model/model.yml:8: [crm] enum Kind.ONE: field 'code' is null, which is no"
                                            + " code: ONE is stored and sent as no value, and read back as none."),
                            p.log);
                    assertTrue(p.file("Kind").contains("if (type.code != null && type.code."), p.file("Kind"));
                }
            }
            try (GeneratedProject p =
                    GeneratedProject.of("layered", "kotlin", "jpa", "3", "", model("@db(code)", type, "null", "2"))) {
                assertEquals(1, p.code, p.log);
                assertTrue(
                        p.log.contains(
                                "Kind.ONE: field 'code' is null, and a field of the Kotlin enumeration takes none"),
                        p.log);
                assertFalse(p.log.contains("which is no code"), p.log);
            }
        }
        // The four letters are a text like any other.
        try (GeneratedProject p =
                GeneratedProject.of("layered", "java", "jpa", "3", "", model("@db(code)", "string(4)", "null", "B"))) {
            assertFalse(p.log.contains("is null"), p.log);
            assertTrue(p.file("Kind").contains("if (type.code.equals(code)) return type;"), p.file("Kind"));
        }
    }

    @Test
    @DisplayName("a line of one bare value is the column's: a number, a boolean, and a text of digits as it is written")
    void oneBareValue() throws Exception {
        String model =
                "enumeration:\n  Kind:\n    meta: enum @db(code)\n    fields:\n      code: TYPE\n    enum:\n      ONE: VALUE\n"
                        + "entity:\n  Item:\n    meta: entity @expose(20)\n    fields:\n      itemId: long @id @sequence\n      kind: Kind\n";
        String[][] read = {
            {"int", "11", "ONE(11)"},
            {"long", "3000000000", "ONE(3000000000L)"},
            {"boolean", "true", "ONE(true)"},
            {"string(3)", "010", "ONE(\"010\")"}
        };
        for (String[] r : read) {
            try (GeneratedProject p = GeneratedProject.of(
                    "layered",
                    "java",
                    "jpa",
                    "3",
                    "",
                    model.replace("TYPE", r[0]).replace("VALUE", r[1]))) {
                assertEquals(0, p.code, p.log);
                assertTrue(p.file("Kind").contains(r[2]), p.file("Kind"));
            }
        }
        // A number that starts with a zero is octal in Java, which Kotlin has no way to write.
        try (GeneratedProject p = GeneratedProject.of(
                "layered",
                "kotlin",
                "jpa",
                "3",
                "",
                model.replace("TYPE", "int").replace("VALUE", "010"))) {
            assertTrue(p.file("Kind").contains("ONE(8)"), p.file("Kind"));
        }
    }
}
