package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Spring Data MongoDB 5, of Spring Boot 4, has no default for a BigInteger and refuses to store one: the class says
 * that it is a text, as Spring Boot 3 keeps it. That the values come back is KindsTest of elasticore-behavior.
 */
class MongoBigIntegerTest {

    private static final String MODEL =
            "entity:\n  Census:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                    + "      censusNo: biginteger @id\n      total: biginteger\n      kept: biginteger @column(kept_as)\n"
                    + "      small: long\n      ratio: decimal(5.2)\n      part: Part @embedded\n"
                    + "  Part:\n    meta: entity @embeddable @dto\n    fields:\n      inside: biginteger\n";

    @ParameterizedTest
    @CsvSource({
        "layered,java,3",
        "layered,java,4",
        "layered,kotlin,3",
        "layered,kotlin,4",
        "hexagonal,java,4",
        "ddd,java,4",
        "hexagonal,kotlin,4"
    })
    void isKeptAsTheTextItWas(String architecture, String language, String boot) throws Exception {
        try (GeneratedProject p = GeneratedProject.of(architecture, language, "mongo", boot, "", MODEL)) {
            assertEquals(0, p.code, p.log);
            String census = p.file("Census");
            boolean four = "4".equals(boot);
            assertEquals(four, keptAs(census, "STRING", "censusNo"), census);
            assertEquals(four, keptAs(census, "STRING", "total"), census);
            assertEquals(four, keptAs(census, "STRING", "kept"), census);
            assertTrue(census.contains("kept_as"), census);
            assertEquals(four, keptAs(p.file("Part"), "STRING", "inside"), p.file("Part"));
            assertTrue(keptAs(census, "DECIMAL128", "ratio"), census);
            assertFalse(keptAs(census, "STRING", "small"), census);
        }
    }

    /** Whether the annotations right above the field say the type. */
    private static boolean keptAs(String source, String type, String field) {
        Matcher declared =
                Pattern.compile("(private \\S+|va[lr]) " + field + "\\b").matcher(source);
        assertTrue(declared.find(), field + " in " + source);
        String above = source.substring(0, declared.start());
        int before = Math.max(above.lastIndexOf(';'), Math.max(above.lastIndexOf(" var "), above.lastIndexOf(" val ")));
        return above.substring(before + 1).contains("FieldType." + type);
    }
}
