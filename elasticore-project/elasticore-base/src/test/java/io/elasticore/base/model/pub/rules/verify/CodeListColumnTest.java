package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The table of a list of an enumeration (List&lt;Mark&gt;): its value column is what Hibernate stores there. An enumeration
 * with a code has a converter that is applied by itself, and the list says nothing of it.
 */
public class CodeListColumnTest {

    private static final String[] DATABASES = {"h2", "postgresql", "oracle", "sqlserver"};

    private final String databases = System.getProperty(DdlConfig.DATABASES);

    @AfterEach
    void restore() {
        if (databases == null) System.clearProperty(DdlConfig.DATABASES);
        else System.setProperty(DdlConfig.DATABASES, databases);
    }

    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  Mark:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(5)",
            "      label: string(20)",
            "    enum:",
            "      FRAGILE: FRG,fragile",
            "      COLD: CLD,cold",
            "  Step:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: int",
            "      label: string(20)",
            "    enum:",
            "      PACKED: 100,packed",
            "      SEALED: 200,sealed",
            "  Plain:",
            "    meta: enum",
            "    fields:",
            "      label: string(20)",
            "    enum:",
            "      LOW: low",
            "      HIGH: high",
            "entity:",
            "  Lid:",
            "    meta: entity @embeddable",
            "    fields:",
            "      note: string(10)",
            "      seals: List<Mark>",
            "  Crate:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      crateId: long @id @sequence",
            "      mark: Mark",
            "      marks: List<Mark>",
            "      steps: List<Step>",
            "      plains: List<Plain>",
            "      byName: List<Plain> @jpa:Enumerated(STRING)",
            "      codeByName: List<Mark> @jpa:Enumerated(STRING)",
            "      lid: Lid @Embedded",
            "");

    private static GeneratedProject generated(String architecture, String language, String config) throws Exception {
        System.setProperty(DdlConfig.DATABASES, String.join(",", DATABASES));
        return GeneratedProject.ok(architecture, language, "jpa", config, MODEL);
    }

    /** The type of the value column of a list's table. */
    private static String code(String ddl, String table) {
        Matcher m = Pattern.compile(
                        "CREATE TABLE " + table + " \\(\\n[^;]*?\\n    code ([^\\n]*?),?\\n", Pattern.DOTALL)
                .matcher(ddl);
        assertTrue(m.find(), table + "\n" + ddl);
        return m.group(1);
    }

    private static void assertStoredAsHibernateDoes(GeneratedProject p, String where) throws Exception {
        String[][] types = {
            // The code, as long as it is; a whole number; the ordinal; and the name, where the list asks for it.
            {"crate_marks", "VARCHAR(5)", "VARCHAR(5)", "VARCHAR2(5 CHAR)", "NVARCHAR(5)"},
            {"lid_seals", "VARCHAR(5)", "VARCHAR(5)", "VARCHAR2(5 CHAR)", "NVARCHAR(5)"},
            {"crate_steps", "INTEGER", "INTEGER", "NUMBER(10)", "INT"},
            {"crate_plains", "TINYINT", "SMALLINT", "NUMBER(3)", "SMALLINT"},
            {"crate_by_name", "VARCHAR(255)", "VARCHAR(255)", "VARCHAR2(255 CHAR)", "VARCHAR(255)"},
            {"crate_code_by_name", "VARCHAR(255)", "VARCHAR(255)", "VARCHAR2(255 CHAR)", "VARCHAR(255)"},
        };
        for (int i = 0; i < DATABASES.length; i++) {
            String ddl = p.named("schema-" + DATABASES[i] + ".sql");
            for (String[] type : types) {
                assertEquals(type[i + 1], code(ddl, type[0]), where + DATABASES[i] + " " + type[0]);
            }
            // The list of a value object belongs to the row that holds the value.
            assertTrue(
                    ddl.contains("ALTER TABLE lid_seals ADD CONSTRAINT fk_lid_seals_crate FOREIGN KEY"), where + ddl);
        }
        assertFalse(p.log.contains("was not read"), p.log);
    }

    @Test
    @DisplayName("in Java and Kotlin, layered and hexagonal, on the four databases")
    public void theColumnIsWhatTheConverterStores() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            for (String architecture : new String[] {"layered", "hexagonal"}) {
                try (GeneratedProject p = generated(architecture, language, "")) {
                    assertStoredAsHibernateDoes(p, architecture + " " + language + " ");
                }
            }
        }
    }

    @Test
    @DisplayName("and with mapping: xml, whose converter is a class of its own")
    public void ormXml() throws Exception {
        try (GeneratedProject p = generated("hexagonal", "java", "    mapping: xml\n")) {
            assertStoredAsHibernateDoes(p, "orm.xml ");
            // A list has no form in orm.xml: its annotations stay on the field.
            assertTrue(
                    p.annotations("Crate", "marks").contains("@Column(name = \"code\", length = 5)"), p.file("Crate"));
        }
    }

    @Test
    @DisplayName("the entity says the length of the code, and none of a number or a name")
    public void theEntitySaysTheLength() throws Exception {
        try (GeneratedProject p = generated("layered", "java", "")) {
            assertTrue(
                    p.annotations("Crate", "marks").contains("@Column(name = \"code\", length = 5)"), p.file("Crate"));
            for (String field : new String[] {"steps", "plains", "byName", "codeByName"}) {
                assertTrue(p.annotations("Crate", field).contains("@Column(name = \"code\")"), p.file("Crate"));
            }
        }
    }
}
