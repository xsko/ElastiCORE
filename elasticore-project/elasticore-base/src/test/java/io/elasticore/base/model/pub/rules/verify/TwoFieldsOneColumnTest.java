package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What is said of two fields in one column (TwoFieldsOneColumn). That the DDL is the same by both orders: RandomColumnsTest. */
class TwoFieldsOneColumnTest {

    private static final String REF = "card: Card @ManyToOne @joinBy(noted)";

    private static String model(String key, String dto, String... lines) {
        return "entity:\n  Card:\n    meta: entity @root" + dto + "\n    fields:\n      cardNo: " + key + " @id\n"
                + "  Loan:\n    meta: entity @root" + dto + "\n    fields:\n      loanId: long @id\n      "
                + String.join("\n      ", lines) + "\n";
    }

    private static final class Said implements AutoCloseable {
        final BuiltProject project;
        final int code;

        Said(String arch, String language, String mode, String yaml) throws Exception {
            project = new BuiltProject(arch, language, mode);
            project.set("elasticore.ddl.databases", "h2").domain("shop", "", yaml);
            code = project.run(CheckedRun::run);
        }

        /** The line of the build that has the text, or "". */
        String line(String text) {
            for (String l : project.said().split("\\r?\\n")) if (l.contains(text)) return l;
            return "";
        }

        @Override
        public void close() throws Exception {
            project.close();
        }
    }

    @ParameterizedTest
    @CsvSource({"layered,java,jpa", "hexagonal,java,jpa", "ddd,java,jpa", "layered,java,mybatis"})
    @DisplayName(
            "a key of another length than the field that holds it: a warning with both lines and the type to write")
    void anotherLength(String arch, String language, String mode) throws Exception {
        try (Said s = new Said(arch, language, mode, model("string(12)", " @dto", "noted: string(20)", REF))) {
            assertEquals(0, s.code, s.project.said());
            String line = s.line("holds the key of card");
            assertTrue(line.contains("model.yml:10: [shop] Loan.noted"), line);
            assertTrue(line.contains("model.yml:11)"), line);
            assertTrue(line.contains("write noted: string(12)"), line);
            assertTrue(line.endsWith("no foreign key between the two for SQL Server 2016 or later"), line);
        }
    }

    @ParameterizedTest
    @CsvSource({"''", "'    mapping: xml\n'"})
    @DisplayName("the DDL has the length of the field that writes the column, whichever line is first")
    void eitherOrder(String config) throws Exception {
        for (String[] lines : new String[][] {{"noted: string(20)", REF}, {REF, "noted: string(20)"}}) {
            try (BuiltProject project = new BuiltProject("hexagonal", "java", "jpa")) {
                project.set("elasticore.ddl.databases", "h2")
                        .domain("shop", config.replace("\\n", "\n"), model("string(12)", " @dto", lines))
                        .build(CheckedRun::run);
                String ddl = project.text("src/main/resources/db/schema-h2.sql");
                assertTrue(ddl.contains("noted VARCHAR(20)"), ddl);
            }
        }
    }

    @Test
    @DisplayName("a required relation over a field that may be empty: a warning; the other way round is none")
    void requiredRelation() throws Exception {
        String required = REF.replace("Card ", "Card! ");
        try (Said s = new Said("layered", "java", "jpa", model("long", " @dto", "noted: long", required))) {
            assertEquals(0, s.code, s.project.said());
            assertTrue(s.line("which is required while noted may be empty").contains("write noted: long!"));
        }
        try (Said s = new Said("layered", "java", "jpa", model("long", " @dto", "noted: long!", REF))) {
            assertEquals("", s.line("holds the key of card"));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa,int,long",
        "hexagonal,java,jpa,string(12),long",
        "layered,java,mybatis,long,string(12)",
        "layered,kotlin,jpa,int,long",
        "layered,kotlin,mybatis,long,string(12)",
        "layered,java,mongo,int,long"
    })
    @DisplayName(
            "a key of another kind with a DTO, whose mapper would not compile, is refused; without a DTO it is said")
    void anotherKind(String arch, String language, String mode, String field, String key) throws Exception {
        String[] lines = {"noted: " + field, REF};
        try (Said s = new Said(arch, language, mode, model(key, " @dto", lines))) {
            assertNotEquals(0, s.code);
            String line = s.line("write noted with the type of that key");
            assertTrue(line.contains("model.yml:10: ") && line.contains("model.yml:11)"), s.project.said());
        }
        if (mode.equals("mongo")) return;
        try (Said s = new Said(arch, language, mode, model(key, "", lines))) {
            assertEquals(0, s.code, s.project.said());
            assertTrue(s.line("holds the key of card").contains("write noted: " + key), s.project.said());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "noted: string(20),other: string(12) @column(noted)",
        "ref: Card @ManyToOne @column(noted),noted: long",
        "ref: Card @ManyToOne @column(noted),off: Card @ManyToOne @column(noted)"
    })
    @DisplayName("two fields that write one column: refused over JPA, a warning over MyBatis")
    void twoWriters(String one, String two) throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            try (Said s = new Said("layered", language, "jpa", model("long", " @dto", one, two))) {
                assertNotEquals(0, s.code);
                String line = s.line("does not start on two fields that write one column");
                assertTrue(line.contains("model.yml:11: ") && line.contains("model.yml:10)"), s.project.said());
            }
            try (Said s = new Said("layered", language, "mybatis", model("long", " @dto", one, two))) {
                assertEquals(0, s.code, s.project.said());
                assertFalse(s.line("Duplicate column name").isEmpty(), s.project.said());
            }
        }
    }

    @Test
    @DisplayName("a value object that has the column of a field beside it is not told to join by it")
    void aValueObjectBeside() throws Exception {
        String yaml = "entity:\n  Slot:\n    meta: entity @embeddable @dto\n    fields: { noted: string(20) }\n"
                + "  Loan:\n    meta: entity @root @dto\n    fields:\n      loanId: long @id\n      noted: string(20)\n"
                + "      slot: Slot @embedded\n";
        try (Said s = new Said("layered", "java", "jpa", yaml)) {
            assertNotEquals(0, s.code);
            String line = s.line("does not start on two fields that write one column");
            assertTrue(line.contains("Loan.slot is stored in the column noted"), s.project.said());
            assertTrue(line.contains("name another column with @column"), line);
        }
    }

    @ParameterizedTest
    @CsvSource({"!", "' @nn'", "' @required'"})
    @DisplayName("a reference held by its id: each word that requires it makes the column of the key NOT NULL")
    void aRequiredReference(String required) throws Exception {
        String yaml = "entity:\n  Card:\n    meta: entity @root @dto\n    fields: { cardNo: long @id }\n"
                + "  Loan:\n    meta: entity @root @dto\n    fields:\n      loanId: long @id\n"
                + "      card: Card" + required + "\n      other: Card\n";
        for (String arch : new String[] {"ddd", "hexagonal"}) {
            try (Said s = new Said(arch, "java", "jpa", yaml)) {
                assertEquals(0, s.code, s.project.said());
                String ddl = s.project.text("src/main/resources/db/schema-h2.sql");
                assertTrue(ddl.contains("card_card_no BIGINT NOT NULL"), ddl);
                assertFalse(ddl.contains("other_card_no BIGINT NOT NULL"), ddl);
                assertTrue(s.line("holds the key of").isEmpty(), s.project.said());
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"jpa,20", "jpa,8", "mybatis,20"})
    @DisplayName("SQL Server's schema says that it has no foreign key between two lengths, and the others have it")
    void noForeignKeyOnSqlServer(String mode, int length) throws Exception {
        try (BuiltProject project = new BuiltProject("layered", "java", mode)) {
            project.set("elasticore.ddl.databases", "h2,postgresql,oracle,sqlserver")
                    .domain("shop", "", model("string(12)", " @dto", "noted: string(" + length + ")", REF))
                    .build(CheckedRun::run);
            for (String db : new String[] {"h2", "postgresql", "oracle"}) {
                String ddl = project.text("src/main/resources/db/schema-" + db + ".sql");
                assertTrue(ddl.contains("FOREIGN KEY (noted) REFERENCES card (card_no);"), ddl);
            }
            String ddl = project.text("src/main/resources/db/schema-sqlserver.sql");
            assertFalse(ddl.contains("FOREIGN KEY"), ddl);
            assertTrue(ddl.contains("makes none from loan (noted) to card (card_no), whose types differ\n"), ddl);
        }
    }
}
