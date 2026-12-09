package io.elasticore.base.model.loader;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test class for debugging complex length parameter parsing
 */
public class ComplexLengthParameterTest {

    @Test
    public void testComplexLengthParameterParsing() {
        // Create a test loader
        TestModelLoader loader = new TestModelLoader();

        // Test simple length parameter
        String simpleFieldLine = "string @length(23)";
        Field simpleField = loader.parseFieldLine("archiveFilePath", simpleFieldLine);

        System.out.println("=== Simple Length Test ===");
        System.out.println("Field line: " + simpleFieldLine);
        System.out.println("Has length annotation: " + simpleField.hasAnnotation("length"));
        System.out.println("Length annotation value: " + simpleField.getAnnotationValue("length"));
        System.out.println("getMaxLength(): " + simpleField.getMaxLength());

        // Test complex length parameter
        String complexFieldLine = "string @length(min=7,max=23)";
        Field complexField = loader.parseFieldLine("archiveFilePath", complexFieldLine);

        System.out.println("\n=== Complex Length Test ===");
        System.out.println("Field line: " + complexFieldLine);
        System.out.println("Has length annotation: " + complexField.hasAnnotation("length"));
        System.out.println("Length annotation value: " + complexField.getAnnotationValue("length"));
        System.out.println("getMaxLength(): " + complexField.getMaxLength());
        System.out.println("getMinLength(): " + complexField.getMinLength());

        // Check annotation type and properties
        Annotation lengthAnnotation = complexField.getAnnotation("length");
        if (lengthAnnotation != null) {
            System.out.println("Annotation type: " + lengthAnnotation.getType());
            System.out.println("Annotation value: " + lengthAnnotation.getValue());
            Properties props = lengthAnnotation.getProperties();
            if (props != null) {
                System.out.println("Properties: " + props);
                System.out.println("Min property: " + props.getProperty("min"));
                System.out.println("Max property: " + props.getProperty("max"));
            }
        }

        // Test with alternative alias 'len'
        String lenFieldLine = "string @len(min=1,max=100)";
        Field lenField = loader.parseFieldLine("lenTest", lenFieldLine);

        System.out.println("\n=== Alternative Alias Test (@len) ===");
        System.out.println("Field line: " + lenFieldLine);
        System.out.println("Has len annotation: " + lenField.hasAnnotation("len"));
        System.out.println("getMaxLength(): " + lenField.getMaxLength());
        System.out.println("getMinLength(): " + lenField.getMinLength());

        // Assertions
        assertTrue(simpleField.hasAnnotation("length"), "Simple length annotation should exist");
        assertEquals(23, simpleField.getMaxLength(), "Simple max length should be 23");

        assertTrue(complexField.hasAnnotation("length"), "Complex length annotation should exist");
        assertEquals(23, complexField.getMaxLength(), "Max length should be 23");
        assertEquals(7, complexField.getMinLength(), "Min length should be 7");

        assertTrue(lenField.hasAnnotation("len"), "Len annotation should exist");
        assertEquals(100, lenField.getMaxLength(), "Len max length should be 100");
        assertEquals(1, lenField.getMinLength(), "Len min length should be 1");
    }

    /**
     * string(255) puts @length(255) in front of the line, so an explicit
     * @length(min=8, max=255) after it became a second @length that nobody
     * read: the minimum was dropped without a word.
     */
    @Test
    public void aMinimumNextToATypeLengthIsKept() {
        TestModelLoader loader = new TestModelLoader();

        Field password = loader.parseFieldLine("password", "string(255)! @length(min=8, max=255)");
        assertEquals(8, password.getMinLength());
        assertEquals(255, password.getMaxLength());

        Field code = loader.parseFieldLine("code", "string(20) @length(min=3)");
        assertEquals(3, code.getMinLength());
        assertEquals(20, code.getMaxLength());

        // Unchanged: a type length alone has no minimum.
        assertEquals(-1, loader.parseFieldLine("name", "string(30)").getMinLength());
    }

    /** string(255) @length(max=64): the 64 is not used, and the build says so. */
    @Test
    public void aMaxThatDisagreesWithTheTypeLengthIsSaid() {
        TestModelLoader loader = new TestModelLoader();
        io.elasticore.base.util.ConsoleLog.clearKey("DSL_WARN");
        java.util.Map<String, String> fields = new java.util.LinkedHashMap<String, String>();
        fields.put("password", "string(255)! @length(min=8, max=64)");
        fields.put("login", "string(30) @length(min=3, max=30)");
        // The 2.x extractor fails on any DSL warning, and this DSL built there: not said.
        loader.fields(fields);
        assertEquals(0, io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN"));

        // The rule engine says it.
        io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes(true);
        try {
            loader.fields(fields);
        } finally {
            io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes(false);
        }
        assertEquals(1, io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN"));
        io.elasticore.base.util.ConsoleLog.clearKey("DSL_WARN");
    }

    // ---- a type that does not read as written (issue 480) ---------------------------------

    /**
     * string(1O0) or string( 100 ): the length is no number, and getLength() threw a NumberFormatException
     * out of whichever publisher asked (issue 480). It is no length now, as getMaxLength() always read it;
     * a length that is a number reads as before, and so does the 2.x reading of string(!00).
     */
    @Test
    public void aLengthThatIsNoNumberIsNoLength() {
        TestModelLoader loader = new TestModelLoader();
        for (String line : new String[] {"string(1O0)", "string( 100 ) -- memo", "string(10.2)", "string(1 00)"}) {
            Field f = loader.parseFieldLine("code", line);
            assertTrue(f.hasAnnotation("length"), line);
            assertEquals(-1, f.getLength(), line);
            assertEquals(-1, f.getMaxLength(), line);
        }
        assertEquals(100, loader.parseFieldLine("code", "string(100)").getLength());
        assertEquals(
                100, loader.parseFieldLine("code", "string(100)! @search(like)").getLength());
        Field typo = loader.parseFieldLine("memo", "string(!00) -- memo");
        assertTrue(typo.hasAnnotation("notnull"), "a ! anywhere in the type is read as required");
        assertEquals(0, typo.getLength(), "and the rest as the length");
    }

    /**
     * string(30)!@id - an annotation against the type, or a tab before it - is read as written: required,
     * length 30, and the key. The type warning (issue 480) says nothing about it.
     */
    @Test
    public void anAnnotationAgainstALengthIsReadAsWritten() {
        TestModelLoader loader = new TestModelLoader();
        for (String line : new String[] {"string(30)!@id", "string(30)!\t@id"}) {
            Field f = loader.parseFieldLine("code", line);
            assertTrue(f.getTypeInfo().isStringType(), line);
            assertTrue(f.hasAnnotation("notnull"), line);
            assertTrue(f.hasAnnotation("id"), line);
            assertEquals(30, f.getLength(), line);
        }
        for (String line : new String[] {
            "string(30)!@id", "string(30)!\t@id", "string(30)\t@search(like)", "string(36)@id @genid", "@id long"
        }) {
            assertNull(TestModelLoader.type(line), line);
        }
        // A decimal keeps it in the type, which is then none - said, and not as a precision.
        assertEquals(
                "[shop] Product.memo: decimal(10.2)!@min(0) is not a type - the type ends at a space, as in"
                        + " decimal(10.2)! @min(0)",
                TestModelLoader.type("decimal(10.2)!@min(0) -- price"));
        assertEquals(
                "[shop] Product.memo: money(14.2)!\t@min(0) is not a type - the type ends at a space, as in"
                        + " money(14.2)! @min(0)",
                TestModelLoader.type("money(14.2)!\t@min(0)"));
    }

    /**
     * The type ends at a space: decimal(10, 2) was the unknown type decimal(10, and the ! of money(14, 2)!
     * was not read - the field was not required.
     */
    @Test
    public void aSpaceInsideTheBracketsIsSaid() {
        String[][] cases = {
            {"decimal(10, 2) -- price", "decimal(10, 2) - a type is written without spaces, as in decimal(10,2)"},
            {
                "money(14, 2)! @min(0)",
                "money(14, 2)! - a type is written without spaces, as in money(14,2)!; the ! after the space is not read"
            },
            {"string( 100 ) -- memo", "string( 100 ) - a type is written without spaces, as in string(100)"},
            {
                "string(1 00)! @search(like)",
                "string(1 00)! - a type is written without spaces, as in string(100)!; the ! after the space is not read"
            },
            // Without its spaces still no length: the example is one.
            {"string(1 O0)", "string(1 O0) - a type is written without spaces, as in string(30)"},
        };
        for (String[] c : cases) {
            assertEquals("[shop] Product.memo: " + c[1], TestModelLoader.type(c[0]), c[0]);
        }
        // The unresolved-type warning leaves these to it under the rule engine; others it says as before.
        assertTrue(AbstractModelLoader.saysType("decimal(10,"));
        assertTrue(AbstractModelLoader.saysType("Money(14.x)"));
        assertFalse(AbstractModelLoader.saysType("biginteger(20)"));
        assertFalse(AbstractModelLoader.saysType("money@min"));
        assertFalse(AbstractModelLoader.saysType("PinnedKind"));
    }

    @Test
    public void aBangInsideTheTypeIsSaidWithWhereItGoes() {
        // The issue's line: shift held on the 1 - a required string of length 0.
        assertEquals(
                "[shop] Product.memo: string(!00) - a ! inside the type is read as \"required\" and taken out;"
                        + " write it last, as in string(30)!",
                TestModelLoader.type("string(!00) -- memo"));
        assertEquals(
                "[shop] Product.memo: string!(100) - a ! inside the type is read as \"required\" and taken out;"
                        + " write it last, as in string(100)!",
                TestModelLoader.type("string!(100) @search(like)"));
        assertEquals(
                "[shop] Product.memo: decimal(!10.2) - a ! inside the type is read as \"required\" and taken out;"
                        + " write it last, as in decimal(10.2)!",
                TestModelLoader.type("decimal(!10.2)"));
    }

    @Test
    public void aLengthThatIsNoWholeNumberAboveZeroIsSaid() {
        String[][] cases = {
            {"string(0)", "string(0)"},
            {"string(00) -- memo", "string(00)"},
            {"string()", "string()"},
            {"string(-5)", "string(-5)"},
            {"string(1O0)", "string(1O0)"},
            {"string(10.2)", "string(10.2)"},
            {"string(99999999999)", "string(99999999999)"},
            {"text(abc) @search(like)", "text(abc)"},
        };
        for (String[] c : cases) {
            String base = c[1].substring(0, c[1].indexOf('('));
            assertEquals(
                    "[shop] Product.memo: " + c[1] + " - a length is a whole number above 0, as in " + base + "(30)",
                    TestModelLoader.type(c[0]),
                    c[0]);
        }
        // A '(' left open is said as the @length( it becomes (issue 449), not twice.
        assertNull(TestModelLoader.type("string(100 -- memo"));
    }

    @Test
    public void aPrecisionThatIsNotPDotSIsSaid() {
        String[][] cases = {
            {"decimal(10.x)", "decimal(10.x)"},
            {"money(14.x)! @min(0)", "money(14.x)"},
            {"bigdecimal(15)", "bigdecimal(15)"},
            {"Money()", "Money()"},
        };
        for (String[] c : cases) {
            String base = c[1].substring(0, c[1].indexOf('('));
            assertEquals(
                    "[shop] Product.memo: " + c[1] + " is not a type - its precision and scale are p.s or p,s,"
                            + " as in " + base + "(10.2)",
                    TestModelLoader.type(c[0]),
                    c[0]);
        }
        // Not closed at all: no type either, and no @length( to say it as.
        assertEquals(
                "[shop] Product.memo: decimal(10.2 is not closed - it is not a type",
                TestModelLoader.type("decimal(10.2 -- price"));
    }

    /** The forms the guides, the samples and the tests write: read as written, never said. */
    @Test
    public void whatTheGuidesAndSamplesWriteIsNotSaid() {
        for (String line : new String[] {
            "string",
            "string!",
            "string(30)",
            "string(30)!",
            "string(36) @id @genid",
            "string(30)! @search(like)",
            "string(255)! @length(min=8, max=255)",
            "string(50)! @length(min=2 -- name",
            "string(30) -- (A or B",
            "string(30)! -- Name!",
            "text",
            "text(2000)",
            "longtext",
            "html",
            "json",
            "clob",
            "blob",
            "string(min=2,max=30)",
            "string(min=2, max=30) -- name",
            "decimal",
            "decimal(10.2)",
            "decimal(10.2)!",
            "decimal(15,2)",
            "DECIMAL(25,5)",
            "bigdecimal(12.2)!",
            "BigDecimal(18,6) @min(0)",
            "money",
            "money!",
            "money(14.2)",
            "money(10.2)! @min(0.01, 'price')",
            "Money(14,2)",
            "decimal(10,\t2)",
            "biginteger",
            "quantity!",
            "int",
            "long!",
            "Long @Column(name = \"log_id\")",
            "LocalDate",
            "timestamp!",
            "Member!",
            "Address! @Embedded",
            "List<OrderItem>",
            "List<OrderItem>!",
            "common:Grade!",
            "OrderStatus! @default(PLACED)",
            "--",
            "-- just a label",
            "",
            "@id long"
        }) {
            assertNull(TestModelLoader.type(line), line);
        }
    }

    /** Every type an entity, DTO or command of the samples writes reads as written. */
    @Test
    @SuppressWarnings("unchecked")
    public void everyTypeTheSamplesWriteIsReadAsWritten() throws java.io.IOException {
        com.fasterxml.jackson.databind.ObjectMapper yaml = new com.fasterxml.jackson.databind.ObjectMapper(
                new com.fasterxml.jackson.dataformat.yaml.YAMLFactory());
        java.util.List<String> said = new java.util.ArrayList<String>();
        int read = 0;
        java.io.File[] modules = new java.io.File("..").listFiles();
        assertTrue(modules != null && modules.length > 5, "the modules beside elasticore-base");
        for (java.io.File module : modules) {
            java.io.File blueprint = new java.io.File(module, "src/main/resources/blueprint");
            if (!blueprint.isDirectory()) continue;
            try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(blueprint.toPath())) {
                for (java.nio.file.Path p : (Iterable<java.nio.file.Path>)
                        files.filter(x -> x.toString().endsWith(".yml"))::iterator) {
                    Object doc = yaml.readValue(p.toFile(), Object.class);
                    if (!(doc instanceof Map)) continue;
                    for (String section : new String[] {"entity", "dto"}) {
                        Object components = ((Map<String, Object>) doc).get(section);
                        if (!(components instanceof Map)) continue;
                        for (Map.Entry<String, Object> c : ((Map<String, Object>) components).entrySet()) {
                            if (!(c.getValue() instanceof Map)) continue;
                            Map<String, Object> body = (Map<String, Object>) c.getValue();
                            java.util.List<Object> lines = new java.util.ArrayList<Object>();
                            if (body.get("fields") instanceof Map)
                                lines.addAll(((Map<String, Object>) body.get("fields")).values());
                            if (body.get("commands") instanceof Map) {
                                for (Object params : ((Map<String, Object>) body.get("commands")).values()) {
                                    if (params instanceof Map) lines.addAll(((Map<String, Object>) params).values());
                                }
                            }
                            for (Object line : lines) {
                                if (!(line instanceof String)) continue;
                                read++;
                                String warning = TestModelLoader.type((String) line);
                                if (warning != null)
                                    said.add(module.getName() + " " + p.getFileName() + ": " + warning);
                            }
                        }
                    }
                }
            }
        }
        assertTrue(read > 1000, "the field lines were found: " + read);
        assertEquals(java.util.Collections.emptyList(), said);
    }

    /** The loader says it under the rule engine only, once; the 2.x generator not at all. */
    @Test
    public void theLoaderSaysATypeForTheRuleEngineOnlyAndOnce() {
        TestModelLoader loader = new TestModelLoader();
        io.elasticore.base.util.ConsoleLog.clearKey("DSL_WARN");
        java.util.Map<String, String> fields = new java.util.LinkedHashMap<String, String>();
        fields.put("memo", "string(!00) -- memo");
        fields.put("name", "string(30)! @search(like)");
        fields.put("note", "string(100 -- note");
        loader.fields(fields);
        assertEquals(0, io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN"), "2.x: as before");

        io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes(true);
        try {
            loader.fields(fields);
            loader.fields(fields);
        } finally {
            io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes(false);
        }
        assertEquals(
                java.util.Arrays.asList(
                        "Customer.memo: string(!00) - a ! inside the type is read as \"required\" and taken out;"
                                + " write it last, as in string(30)!",
                        "Customer.note: @length( is not closed - its arguments are not read"),
                io.elasticore.base.util.ConsoleLog.storedLogs("DSL_WARN"));
        io.elasticore.base.util.ConsoleLog.clearKey("DSL_WARN");
    }

    /**
     * Test model loader that extends AbstractModelLoader
     */
    private static class TestModelLoader extends AbstractModelLoader {
        void fields(java.util.Map<String, String> fields) {
            super.parseField(fields, "Customer", null);
        }

        static String type(String line) {
            return typeWarning("shop", "Product.memo", line);
        }

        // No loader context here, so no configured name pattern to check against.
        @Override
        protected boolean isValidFieldName(String fieldName) {
            return true;
        }

        @Override
        public Field parseFieldLine(String fieldNm, String fieldLine) {
            return super.parseFieldLine(fieldNm, fieldLine, null);
        }

        @Override
        public Map<String, Annotation> loadAnnotationMap(String fieldLine) {
            return super.loadAnnotationMap(fieldLine);
        }

        @Override
        public Annotation parseParameters(String annotationName, String parameters) {
            return super.parseParameters(annotationName, parameters);
        }
    }
}