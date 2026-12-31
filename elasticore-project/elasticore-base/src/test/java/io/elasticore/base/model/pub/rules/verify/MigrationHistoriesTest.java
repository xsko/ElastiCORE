package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * Projects of the last release that go on with this generator, one a kind of history: tables shared by several entities,
 * an entity renamed, one domain built before the others, a naming dictionary turned on. What is asked of each is the
 * same (MigrationHistory): the migrations run over rows, a field finds the value it had where the code now reads it, and
 * the tables are those of a new database. RandomHistoriesTest has the edits of one entity's fields.
 */
class MigrationHistoriesTest {

    private static final String ENUMS = String.join(
            "\n",
            "enumeration:",
            "  Role:",
            "    meta: enum @db(code)",
            "    fields:",
            "      code: string(5)",
            "      label: string(20)",
            "    enum:",
            "      ADMIN: AD,admin",
            "      USER: US,user",
            "  Kind:",
            "    meta: enum",
            "    fields:",
            "      label: string(20)",
            "    enum:",
            "      X: x",
            "      Y: y",
            "");

    private static String member(String... fields) {
        return ENUMS + "entity:\n" + entity("Member", "", "memberId: long @id @sequence", fields);
    }

    private static String entity(String name, String meta, String key, String... fields) {
        StringBuilder out = new StringBuilder("  " + name + ":\n    meta: entity @dto @expose(20) " + meta
                + "\n    fields:\n" + (key.isEmpty() ? "" : "      " + key + "\n"));
        for (String f : fields) out.append("      ").append(f).append('\n');
        return out.toString();
    }

    /** One table for a payment by card and one by bank, by the fields of each. */
    private static String payments(String meta, String card, String bank) {
        return ENUMS + "entity:\n" + entity("Payment", meta, "paymentId: long @id @sequence", "amount: int")
                + entity("Card", "@extend(Payment) @rollup(type=CARD)", "", card.split("; "))
                + entity("Bank", "@extend(Payment) @rollup(type=BANK)", "", bank.split("; "));
    }

    private static final String CHAIN =
            member("role: Role @column(rank)", "rank: Role @column(rank_cd)", "amount: int");

    private static final String SWAP = member("role: Role @column(rank)", "rank: Role @column(role)");

    private static final String SHELF = ENUMS.replace("Role:", "Side:").replace("Kind:", "Wood:") + "entity:\n"
            + entity("Shelf", "", "shelfId: long @id @sequence", "side: Side @column(side_cd)");

    interface Told {
        void tell(MigrationHistory life) throws Exception;
    }

    /** A history, in each of the projects that can have it; "mybatis" only where the model is one of MyBatis too. */
    private static void history(List<DynamicTest> into, String name, boolean mybatis, Told told) {
        List<String[]> projects = new ArrayList<String[]>();
        projects.add(new String[] {"layered", "java", "jpa", ""});
        projects.add(new String[] {"hexagonal", "java", "jpa", "    mapping: xml\n"});
        if (mybatis) projects.add(new String[] {"layered", "java", "mybatis", ""});
        for (String[] p : projects) {
            String title = name + " - " + p[2] + " " + p[0] + (p[3].isEmpty() ? "" : ", mapping: xml");
            into.add(dynamicTest(title, () -> {
                BuiltProject project = new BuiltProject(p[0], p[1], p[2]);
                try (MigrationHistory life = new MigrationHistory(project)) {
                    config = p[3];
                    told.tell(life);
                    if (!life.wrong.isEmpty())
                        throw new AssertionError(title + ":\n  " + String.join("\n  ", life.wrong));
                }
            }));
        }
    }

    /** What env.yml's config has more in the project at hand. */
    private static String config = "";

    private static void model(MigrationHistory life, String yaml) throws Exception {
        life.project.domain("shop", config, aggregates(life, yaml));
    }

    /** In ddd and hexagonal an entity that is served is a root. */
    private static String aggregates(MigrationHistory life, String yaml) {
        return life.project.architecture.equals("layered")
                ? yaml
                : yaml.replace("entity @dto", "entity @root @editable @dto");
    }

    private static BuiltProject.Generator released;

    @BeforeAll
    static void theLastRelease() throws Exception {
        released = ReleasedGenerator.get();
    }

    private static final BuiltProject.Generator NOW = CheckedRun::run;

    @TestFactory
    @DisplayName(
            "children of one table (@rollup) that name a column each their way keep their values through the upgrade")
    Stream<DynamicTest> childrenOfOneTable() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        for (String[] c : new String[][] {
            {"one child names the column, the other keeps it", "", "kind: Kind @column(KIND_CD)", "kind: Kind"},
            {"both name it", "", "kind: Kind @column(KIND_CD)", "kind: Kind @column(BANK_KIND)"},
            {
                "two fields change places in one child",
                "",
                "kind: Kind @column(state); state: Kind @column(kind)",
                "kind: Kind; state: Kind"
            },
            {"a text of the same name in the other", "", "role: Role @column(CARD_ROLE)", "role: string(20)"},
            {"audited", "@audited", "kind: Kind @column(KIND_CD)", "kind: Kind"}
        }) {
            history(tests, c[0], false, life -> {
                model(life, payments(c[1], c[2], c[3]));
                life.build(released).build(NOW).build(NOW);
            });
        }
        history(tests, "the other child names its own later", false, life -> {
            model(life, payments("", "kind: Kind @column(KIND_CD)", "kind: Kind"));
            life.build(released).build(NOW);
            model(life, payments("", "kind: Kind @column(KIND_CD)", "kind: Kind @column(BANK_KIND)"));
            life.build(NOW, field -> !field.equals("Bank.kind")).build(NOW);
        });
        return tests.stream();
    }

    @TestFactory
    @DisplayName("an entity renamed with the upgrade or after it keeps the rows of its table")
    Stream<DynamicTest> anEntityRenamed() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        for (String[] c : new String[][] {{"a chain", CHAIN}, {"two fields that change places", SWAP}}) {
            String renamed =
                    c[1].replace("  Member:\n    meta: entity ", "  Person:\n    meta: entity @table(member) ");
            history(tests, c[0] + ", the entity renamed after the upgrade", true, life -> {
                model(life, words(life, c[1]));
                life.build(released).build(NOW);
                model(life, words(life, renamed));
                life.renamed("Member", "Person").build(NOW).build(NOW);
            });
            history(tests, c[0] + ", the entity renamed with the upgrade", true, life -> {
                model(life, words(life, c[1]));
                life.build(released);
                model(life, words(life, renamed));
                life.renamed("Member", "Person").build(NOW).build(NOW);
            });
        }
        return tests.stream();
    }

    /** Over MyBatis the word an older release did not read on an enumeration is @db. */
    private static String words(MigrationHistory life, String yaml) {
        return life.project.mode.equals("mybatis") ? yaml.replace("@column(", "@db(") : yaml;
    }

    @TestFactory
    @DisplayName("one domain, or the TypeScript client, built before the rest: every table keeps its values")
    Stream<DynamicTest> onePartFirst() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        for (String[] first : new String[][] {{"elasticore.domain", "store"}, {"elasticore.rules.ts", "true"}}) {
            history(tests, first[0] + "=" + first[1] + " first, then all", true, life -> {
                model(life, words(life, CHAIN));
                life.project.domain("store", config, words(life, aggregates(life, SHELF)));
                life.build(released);
                life.project.set(first[0], first[1]);
                life.partly(NOW);
                life.project.set(first[0], null);
                life.build(NOW).build(NOW);
            });
        }
        return tests.stream();
    }

    @TestFactory
    @DisplayName("a code that grows and a field that becomes required, with the upgrade and after it")
    Stream<DynamicTest> aFieldOfAnotherKind() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        String model = member("role: Role @column(role_cd)", "rank: Role");
        for (String[] c : new String[][] {
            {"the code grows", model.replace("code: string(5)", "code: string(10)")},
            {"required", model.replace("role: Role", "role: Role!")}
        }) {
            history(tests, c[0] + " with the upgrade", true, life -> {
                model(life, words(life, model));
                life.build(released);
                model(life, words(life, c[1]));
                life.build(NOW).build(NOW);
            });
            history(tests, c[0] + " after the upgrade", true, life -> {
                model(life, words(life, model));
                life.build(released).build(NOW);
                model(life, words(life, c[1]));
                life.build(NOW).build(NOW);
            });
        }
        return tests.stream();
    }

    @TestFactory
    @DisplayName(
            "a project with a naming dictionary: a field that comes and one that goes leave the others their values")
    Stream<DynamicTest> aNamingDictionary() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        for (String words : new String[] {"amount: AMT", "role: RL\n  rank: RK\n  amount: AMT\n  note: NT"}) {
            history(tests, "a dictionary of " + words.replaceAll("\n +", ", "), true, life -> {
                life.project
                        .write("naming.yml", "words:\n  " + words + "\n")
                        .set("elasticore.naming.dictionary", life.project.dir + "/naming.yml")
                        .set("elasticore.naming.unknownWord", "warn");
                model(life, CHAIN);
                life.build(NOW).build(NOW);
                model(life, CHAIN.replace("amount: int", "note: string(30)"));
                life.build(NOW).build(NOW);
            });
        }
        return tests.stream();
    }

    @Test
    @DisplayName(
            "a column whose NOT NULL came from the relation keeps it through the upgrade: its loss waits for review")
    void notNullIsNotLostUnasked() throws Exception {
        // Up to 3.1.0-rc5 the required relation made its column NOT NULL. A required field leaves the same
        // migration and schema-state.json, byte for byte, so the history starts from one.
        String model = "entity:\n  Card:\n    meta: entity @root @dto\n    fields:\n      cardNo: long @id\n"
                + "  Loan:\n    meta: entity @root @dto\n    fields:\n      loanId: long @id\n"
                + "      card: Card! @ManyToOne @joinBy(noted)\n      noted: long";
        try (BuiltProject project = new BuiltProject("layered", "java", "jpa")) {
            project.set("elasticore.ddl.databases", "h2").set("elasticore.ddl.migration", "flyway");
            project.domain("shop", "", model + "!\n");
            project.set("elasticore.ddl.now", "20260101000000").build();
            project.domain("shop", "", model + "\n");
            project.set("elasticore.ddl.now", "20260102000000").build();
            String second = "";
            for (Map.Entry<String, String> f :
                    project.texts("src/main/resources/db/migration").entrySet())
                if (f.getKey().contains("V20260102")) second = f.getValue();
            assertTrue(second.contains("-- ALTER TABLE loan ALTER COLUMN noted DROP NOT NULL"), second);
            assertFalse(second.matches("(?s).*\\nALTER.*"), second);
        }
    }
}
