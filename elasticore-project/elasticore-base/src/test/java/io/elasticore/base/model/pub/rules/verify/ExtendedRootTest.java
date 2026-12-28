package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.base.JpaEntityAnnotationRules;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An entity that extends one with rows of its own, under ddd and hexagonal, where both have a behaviour class: what the
 * parent keeps, the child writes through the parent's creation writer. Behavior tests: ExtendedRootTest there.
 */
public class ExtendedRootTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Crane:",
            "    meta: entity @root @dto @jpa:Inheritance(strategy = InheritanceType.JOINED) @invariant(lift > 0, 'lifts')",
            "    fields:",
            "      craneId: long @id @sequence",
            "      lift: int",
            "      note: string(20) @behavior",
            "  Tower:",
            "    meta: entity @extend(Crane) @dto @invariant(height > 0, 'stands')",
            "    fields:",
            "      height: int",
            "  Plain:",
            "    meta: entity @extend(Crane) @dto @editable",
            "    fields:",
            "      colour: string(20)",
            "  Alone:",
            "    meta: entity @root @dto",
            "    fields:",
            "      aloneId: long @id @sequence",
            "      size: int",
            "");

    private static void has(String text, String line, String at) {
        assertTrue(text.contains(line), at + ": " + line + "\n" + text);
    }

    /** The mapper's methods that write a request into a row, not those that write a row into an answer. */
    private static List<String> intoRows(String mapper) {
        List<String> found = new ArrayList<String>();
        for (String method : mapper.split("(?=(?:static void|fun) mapping\\()")) {
            if (method.matches("(?s)(static void mapping\\(\\w+DTO from|fun mapping\\(from: \\w+DTO).*"))
                found.add(method);
        }
        assertTrue(found.size() > 4, mapper);
        return found;
    }

    @Test
    @DisplayName("Java: the child's creation writer extends its parent's, and the mapper writes both through it")
    public void java() throws Exception {
        for (String mode : new String[] {"jpa", "mongo"}) {
            for (String architecture : new String[] {"ddd", "hexagonal"}) {
                try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", MODEL)) {
                    String at = mode + " " + architecture;
                    String parent = p.file("CraneBase");
                    has(parent, "protected transient boolean settled;", at);
                    has(parent, "public class Creation {", at);
                    has(parent, "protected Creation() {", at);
                    String child = p.file("TowerBase");
                    has(child, "@Override\n\tpublic Creation creation() {", at);
                    has(child, "public final class Creation extends Crane.Creation {", at);
                    assertFalse(child.contains("boolean settled") || child.contains("settleOn"), at + "\n" + child);

                    String mapper = p.file("CrmMapper");
                    has(mapper, "setVal(from.getLift(), to.creation()::setLift, isSkipNull);", at);
                    has(mapper, "setVal(from.getHeight(), to.creation()::setHeight, isSkipNull);", at);
                    has(mapper, "setVal(from.getColour(), to::setColour, isSkipNull);", at);
                    // Closed in the parent, whichever class the row is of.
                    for (String written : intoRows(mapper)) {
                        assertFalse(
                                written.contains("to::setLift") || written.contains("::setNote"), at + "\n" + written);
                    }

                    // One that nothing extends stays as it was.
                    String alone = p.file("AloneBase");
                    has(alone, "private transient boolean settled;", at);
                    has(alone, "public final class Creation {", at);
                    has(alone, "private Creation() {", at);
                }
            }
        }
    }

    @Test
    @DisplayName("Kotlin: the same, the parent's writer named by the class it is written in")
    public void kotlin() throws Exception {
        for (String mode : new String[] {"jpa", "mongo"}) {
            try (GeneratedProject p = GeneratedProject.ok("ddd", "kotlin", mode, "", MODEL)) {
                String parent = p.file("CraneBase");
                has(parent, "protected var settled: Boolean = false", mode);
                has(parent, "open fun creation(): Creation = Creation()", mode);
                has(parent, "open inner class Creation internal constructor() {", mode);
                String child = p.file("TowerBase");
                has(child, "override fun creation(): Creation = Creation()", mode);
                has(child, "inner class Creation internal constructor() : CraneBase.Creation() {", mode);
                assertFalse(child.contains("var settled") || child.contains("settleOn"), mode + "\n" + child);
                has(p.file("CrmMapper"), "to.creation().lift = ", mode);
                for (String written : intoRows(p.file("CrmMapper"))) {
                    assertFalse(
                            written.contains("to.lift = ") || written.contains("to.note = "), mode + "\n" + written);
                }
                // What a JPA entity has is open for the proxy of a lazy reference.
                String open = "jpa".equals(mode) ? "    open fun " : "    fun ";
                has(p.file("AloneBase"), open + "creation(): Creation = Creation()", mode);
                has(p.file("AloneBase"), "    inner class Creation internal constructor() {", mode);
            }
        }
    }

    @Test
    @DisplayName("JPA: @Inheritance is on the class with the table, not on the mapped superclass")
    public void inheritanceIsOnTheEntity() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            try (GeneratedProject p = GeneratedProject.ok("ddd", language, "jpa", "", MODEL)) {
                assertFalse(p.file("CraneBase").contains("@Inheritance"), p.file("CraneBase"));
                String entity = p.file("Crane");
                has(entity, "@Inheritance(strategy = InheritanceType.JOINED)", language);
                has(entity, "import jakarta.persistence.Inheritance", language);
                has(entity, "import jakarta.persistence.InheritanceType", language);
            }
        }
    }

    private static final String KINDS = String.join(
            "\n",
            "entity:",
            "  Crane:",
            "    meta: entity @root @dto @expose(20)%s @jpa:DiscriminatorColumn(name = \"kind\", length = 40)"
                    + " @jpa:DiscriminatorValue(\"P\")",
            "    fields:",
            "      craneId: long @id @sequence",
            "      lift: int @editable",
            "  Tower:",
            "    meta: entity @extend(Crane) @rollup(value=T) @dto",
            "    fields:",
            "      height: int",
            "");

    private static final String SINGLE = " @jpa:Inheritance(strategy = InheritanceType.SINGLE_TABLE)";

    @Test
    @DisplayName(
            "JPA: a discriminator without @Inheritance stays where no one reads it, and that is said with what to do")
    public void aDiscriminatorAloneIsNotRead() throws Exception {
        for (String[] run : new String[][] {{"ddd", "java"}, {"hexagonal", "kotlin"}}) {
            try (GeneratedProject p = GeneratedProject.ok(run[0], run[1], "jpa", "", String.format(KINDS, ""))) {
                assertFalse(p.file("Crane").contains("Discriminator"), p.file("Crane"));
                has(p.file("CraneBase"), "@DiscriminatorColumn(name = \"kind\", length = 40)", run[0]);
                has(
                        p.log,
                        "[Crm] Crane: @jpa:DiscriminatorColumn and @jpa:DiscriminatorValue are not read where the code has"
                                + " them, on CraneBase, which has no table: the rows are told apart by the column dtype",
                        run[0]);
                has(
                        p.log,
                        "write @jpa:Inheritance(strategy = InheritanceType.SINGLE_TABLE) beside them, and change the rows"
                                + " before the application starts: ALTER TABLE crane RENAME COLUMN dtype TO kind;"
                                + " UPDATE crane SET kind = 'P' WHERE kind = 'Crane'",
                        run[0]);
            }
            // Beside @Inheritance they count, and a new project has no rows to change.
            try (GeneratedProject p = GeneratedProject.ok(run[0], run[1], "jpa", "", String.format(KINDS, SINGLE))) {
                has(p.file("Crane"), "@DiscriminatorColumn(name = \"kind\", length = 40)", run[0]);
                has(p.file("Crane"), "@DiscriminatorValue(\"P\")", run[0]);
                assertFalse(p.file("CraneBase").contains("Discriminator"), p.file("CraneBase"));
                assertFalse(p.log.contains("RENAME COLUMN") || p.log.contains("are not read"), p.log);
            }
            // One that nothing extends is not touched, whatever it says, and has nothing to be told.
            String alone = String.format(KINDS, "").replaceAll("(?s)  Tower:.*", "");
            try (GeneratedProject p = GeneratedProject.ok(run[0], run[1], "jpa", "", alone)) {
                assertFalse(p.file("Crane").contains("Discriminator"), p.file("Crane"));
                has(p.file("CraneBase"), "@DiscriminatorValue(\"P\")", run[0]);
                assertFalse(p.log.contains("RENAME COLUMN") || p.log.contains("are not read"), p.log);
            }
        }
    }

    private static final class Fields extends AbstractModelLoader {
        Field parse(String name, String line) {
            Field field = parseFieldLine(name, line, null);
            // Read once, as the loaders do: the column's name asks the type.
            field.getTypeInfo();
            return field;
        }
    }

    private static EntitySpec entity(String name, String above, String... lines) {
        EntitySpec e = new EntitySpec(name)
                .domain("shop", "Shop")
                .addField(new Fields().parse(name.toLowerCase(java.util.Locale.ROOT) + "Id", "long @id"))
                .entityExtends("Tower", "Crane")
                .entityExtends("Tall", "Tower")
                .entityInHierarchyWithInheritance(name)
                .entitySplitForBehavior(name);
        for (String line : lines) e.nativeEntityAnnotation(line);
        return e;
    }

    @Test
    @DisplayName("JPA: where the discriminator goes to the entity, what the rows made before need is said")
    public void rowsMadeBeforeAreSaid() {
        String kind = "@DiscriminatorColumn(name = \"kind\", length = 40)";
        String value = "@DiscriminatorValue(\"P\")";
        String single = "@Inheritance(strategy = InheritanceType.SINGLE_TABLE)";
        String joined = "@Inheritance(strategy = InheritanceType.JOINED)";
        EntitySpec tower = entity("Tower", "Crane", "@DiscriminatorValue(\"T\")");
        List<EntitySpec> below = java.util.Arrays.asList(tower, entity("Tall", "Tower"));

        String said = JpaEntityAnnotationRules.rowsToldApartAnew(
                entity("Crane", null, single, kind, value), kind + "\n" + value + "\n@MappedSuperclass\n", below);
        assertTrue(said.startsWith("[elcore3] Shop.Crane: "), said);
        assertTrue(
                said.endsWith("ALTER TABLE crane RENAME COLUMN dtype TO kind; UPDATE crane SET kind = CASE kind"
                        + " WHEN 'Crane' THEN 'P' WHEN 'Tower' THEN 'T' END WHERE kind IN ('Crane', 'Tower')"),
                said);
        // A table for each had no column to rename (Hibernate 6.4 alone started with it).
        said = JpaEntityAnnotationRules.rowsToldApartAnew(
                entity("Crane", null, joined, kind, value), joined + "\n" + kind + "\n", below);
        assertTrue(
                said.endsWith("ALTER TABLE crane ADD kind VARCHAR(255); UPDATE crane SET kind = 'P';"
                        + " UPDATE crane SET kind = 'T' WHERE crane_id IN (SELECT crane_id FROM tower);"
                        + " UPDATE crane SET kind = 'Tall' WHERE crane_id IN (SELECT crane_id FROM tall)"),
                said);
        // Another strategy than before, or none said: nothing a rename would do.
        assertNull(JpaEntityAnnotationRules.rowsToldApartAnew(entity("Crane", null, joined, kind), kind + "\n", below));
        assertNull(JpaEntityAnnotationRules.rowsToldApartAnew(
                entity("Crane", null, single, "@DiscriminatorColumn(length = 40)"),
                "@DiscriminatorColumn",
                below.subList(1, 2)));
    }

    @Test
    @DisplayName("Kotlin over MongoDB: a parent with no collection of its own says open, as no plugin opens it")
    public void aParentThatIsNoDocument() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Card:",
                "    meta: entity",
                "    fields:",
                "      cardId: long @id @sequence",
                "  Gift:",
                "    meta: entity @extend(Card) @dto",
                "    fields:",
                "      note: string(20)",
                "  Shop:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      shopId: long @id @sequence",
                "  Kiosk:",
                "    meta: entity @extend(Shop)",
                "    fields:",
                "      street: string(20)",
                "");
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, "kotlin", "mongo", "", model)) {
                boolean layered = "layered".equals(architecture);
                has(
                        p.file("Card"),
                        "\nopen class Card : " + (layered ? "java.io.Serializable" : "CardBase()") + " {",
                        architecture);
                // The all-open plugin opens the documents, and what extends one (env guide): they are as they were.
                has(p.file("Shop"), "\nclass Shop : ", architecture);
                has(p.file(layered ? "Shop" : "ShopBase"), "@Document(", architecture);
            }
        }
    }

    @Test
    @DisplayName("Kotlin: a @jpa: line leaves nothing of itself in the class of another store")
    public void aJpaLineInAnotherStore() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Card:",
                "    meta: entity @expose(20) @jpa:DynamicUpdate",
                "    fields:",
                "      cardId: long @id @sequence",
                "");
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", mode, "", model)) {
                String card = p.file("Card");
                for (String of : new String[] {"@DynamicUpdate", "org.hibernate", "jakarta.persistence.*"}) {
                    assertEquals("jpa".equals(mode), card.contains(of), mode + ": " + of + "\n" + card);
                }
            }
        }
    }

    @Test
    @DisplayName("MongoDB: a moment of the child is its parent's first")
    public void aMomentIsTheParentsToo() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "mongo", "", MODEL)) {
            has(
                    p.file("TowerBase"),
                    "public void beforeInsert() {\n\t    super.beforeInsert();\n\t    new TowerInvariants().check((Tower) this);",
                    "java");
            assertFalse(p.file("CraneBase").contains("super.beforeInsert"), p.file("CraneBase"));
        }
        try (GeneratedProject p = GeneratedProject.ok("ddd", "kotlin", "mongo", "", MODEL)) {
            has(p.file("TowerBase"), "super<Crane>.beforeInsert()", "kotlin");
        }
    }
}
