package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
                has(p.file("AloneBase"), "    fun creation(): Creation = Creation()", mode);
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

    @Test
    @DisplayName("JPA: rows told apart by what stood on the mapped superclass are said once, with what changes them")
    public void rowsOfAnIgnoredDiscriminatorAreSaid() {
        EntitySpec e = new EntitySpec("Crane")
                .domain("shop", "Shop")
                .nativeEntityAnnotation("@DiscriminatorColumn(name = \"kind\", length = 40)")
                .nativeEntityAnnotation("@DiscriminatorValue(\"P\")");
        String superclass =
                "@DiscriminatorColumn(name = \"kind\", length = 40)\n@DiscriminatorValue(\"P\")\n@MappedSuperclass\n";
        String said = JpaEntityAnnotationRules.rowsToldApartAnew(e, superclass);
        assertTrue(
                said.endsWith(
                        "ALTER TABLE crane RENAME COLUMN dtype TO kind; UPDATE crane SET kind = 'P' WHERE kind = 'Crane'"),
                said);
        assertTrue(said.startsWith("[elcore3] Shop.Crane: "), said);
        // Moved already, or a new project: nothing to change.
        assertNull(JpaEntityAnnotationRules.rowsToldApartAnew(e, "@MappedSuperclass\n"));
        // What the rows have anyway.
        EntitySpec same = new EntitySpec("Crane").nativeEntityAnnotation("@DiscriminatorColumn(length = 40)");
        assertNull(JpaEntityAnnotationRules.rowsToldApartAnew(same, "@DiscriminatorColumn(length = 40)\n"));
        EntitySpec joined =
                new EntitySpec("Crane").nativeEntityAnnotation("@Inheritance(strategy = InheritanceType.JOINED)");
        assertNull(JpaEntityAnnotationRules.rowsToldApartAnew(
                joined, "@Inheritance(strategy = InheritanceType.JOINED)\n"));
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
