package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An entity that extends one with a table, with nothing said of the inheritance: its rows lie in that table, which is
 * what JPA does and the DDL has. Hibernate from 6.5 on starts no application where such a class says a table.
 */
public class SubclassTableTest {

    private final String databases = System.getProperty(DdlConfig.DATABASES);

    @AfterEach
    void restore() {
        if (databases == null) System.clearProperty(DdlConfig.DATABASES);
        else System.setProperty(DdlConfig.DATABASES, databases);
    }

    private static String model(String payment, String card) {
        return String.join(
                "\n",
                "entity:",
                "  Payment:",
                "    meta: entity @expose(20) @Index(name=\"ix_amount\", columnList=\"amount\")" + payment,
                "    fields:",
                "      paymentId: long @id @sequence",
                "      amount: int",
                "  Card:",
                "    meta: entity @expose(20) @extend(Payment)" + card,
                "    fields:",
                "      owner: string(20)",
                "  Gold:",
                "    meta: entity @expose(20) @extend(Card)",
                "    fields:",
                "      grade: int",
                "");
    }

    @Test
    @DisplayName("says no table of its own, and its index is on the one its rows lie in")
    public void aPlainSubclassHasNoTable() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        for (String language : new String[] {"java", "kotlin"}) {
            for (String architecture : new String[] {"layered", "hexagonal"}) {
                String where = language + " " + architecture + "\n";
                String more = " @Index(name=\"ix_owner\", columnList=\"owner\")";
                try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", model("", more))) {
                    assertFalse(p.file("Card").contains("@Table"), where + p.file("Card"));
                    assertFalse(p.file("Gold").contains("@Table"), where + p.file("Gold"));
                    assertTrue(p.file("Payment").contains("@Table(name = \"payment\""), where + p.file("Payment"));
                    String ddl = p.named("schema-h2.sql");
                    assertEquals(1, ddl.split("CREATE TABLE ", -1).length - 1, where + ddl);
                    for (String line : new String[] {
                        "    owner VARCHAR(20)",
                        "    grade INTEGER",
                        "CREATE INDEX ix_amount ON payment (amount);",
                        "CREATE INDEX ix_owner ON payment (owner);"
                    }) {
                        assertTrue(ddl.contains(line), where + line + "\n" + ddl);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("has one where the hierarchy says so, and a @rollup is as it was")
    public void aTableForEachClassWhereItIsSaid() throws Exception {
        String joined = " @jpa:Inheritance(strategy=InheritanceType.JOINED)";
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "jpa", "", model(joined, " @table(tb_card)"))) {
            assertTrue(p.file("Card").contains("@Table(name = \"tb_card\")"), p.file("Card"));
            assertTrue(p.file("Gold").contains("@Table(name = \"gold\")"), p.file("Gold"));
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model("", " @rollup(type=CARD)"))) {
            assertFalse(p.file("Card").contains("@Table"), p.file("Card"));
            assertTrue(p.file("Card").contains("@DiscriminatorValue("), p.file("Card"));
        }
    }

    @Test
    @DisplayName("says that a table of its own is not used, and builds")
    public void aTableThereIsNot() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            for (String architecture : new String[] {"layered", "hexagonal"}) {
                try (GeneratedProject p =
                        GeneratedProject.ok(architecture, language, "jpa", "", model("", " @table(tb_card)"))) {
                    assertFalse(p.file("Card").contains("@Table"), p.file("Card"));
                    assertTrue(
                            p.log.contains(
                                    "Card: @table(tb_card) is not used - the rows of an entity that extends Payment lie in"
                                            + " Payment's table. Take it out, or give each a table of its own with"
                                            + " @jpa:Inheritance(strategy=InheritanceType.JOINED) on Payment"),
                            p.log);
                }
            }
        }
    }

    @Test
    @DisplayName("a @discriminator JPA has no type for is refused, with its line; a string and an int are written")
    public void aDiscriminatorOfAnotherType() throws Exception {
        String model =
                "enumeration:\n  Way:\n    meta: enum @db(code)\n    fields:\n      code: string(3)\n    enum:\n      A: AA\n"
                        + "entity:\n  Pay:\n    meta: entity @expose(20)\n    fields:\n      payId: long @id @sequence\n      way: TYPE @discriminator\n";
        for (String type : new String[] {"Way", "long", "string(20)", "int"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                boolean written = type.startsWith("string") || type.equals("int");
                try (GeneratedProject p =
                        GeneratedProject.of("layered", language, "jpa", "3", "", model.replace("TYPE", type))) {
                    assertEquals(written ? 0 : 1, p.code, type + p.log);
                    assertEquals(
                            !written,
                            p.log.contains(
                                    "crm/model/model.yml:13: [Crm] Pay.way: @discriminator is for a string or an int"),
                            type + p.log);
                    if (written)
                        assertTrue(p.file("Pay").contains("@DiscriminatorColumn(name = \"way\""), type + p.file("Pay"));
                }
            }
        }
    }

    @Test
    @DisplayName("the semantic model says an enumeration as it is stored: MyBatis by its name, JPA by its ordinal")
    public void theSemanticModelSaysWhatIsStored() throws Exception {
        String rules = "elasticore.publisher.rules.add";
        String before = System.getProperty(rules);
        String model =
                "enumeration:\n  Kind:\n    meta: enum\n    fields:\n      label: string(20)\n    enum:\n      X: ex\n"
                        + "      Y: why\nentity:\n  Note:\n    meta: entity @expose(20)\n    fields:\n      noteId: long @id @sequence\n"
                        + "      kind: Kind\n";
        System.setProperty(rules, "ossie-export");
        System.setProperty(DdlConfig.DATABASES, "h2");
        try {
            for (String mode : new String[] {"jpa", "mybatis"}) {
                try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", model)) {
                    String said = p.named("semantic_model.yml");
                    String kind = said.substring(said.indexOf("- name: kind"));
                    boolean jpa = mode.equals("jpa");
                    assertTrue(kind.contains("datatype: " + (jpa ? "Integer" : "String")), mode + "\n" + kind);
                    assertTrue(
                            kind.contains(jpa ? "Codes: 0 = X (ex), 1 = Y (why)" : "Codes: X = ex, Y = why"),
                            mode + "\n" + kind);
                    String ddl = p.named("schema-h2.sql");
                    assertTrue(ddl.contains(jpa ? "    kind TINYINT" : "    kind VARCHAR(50)"), mode + "\n" + ddl);
                }
            }
        } finally {
            if (before == null) System.clearProperty(rules);
            else System.setProperty(rules, before);
        }
    }
}
