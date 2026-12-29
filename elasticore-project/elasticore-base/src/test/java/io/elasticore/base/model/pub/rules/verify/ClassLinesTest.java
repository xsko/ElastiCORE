package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.ClassLines;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The annotations of JPA and Hibernate the DSL hands to a class stand on the class that has the table, where Hibernate
 * reads them, and an abstract parent's on each entity that extends it. How many rows an application reads with them is in
 * the behavior tests (HiddenRowsTest).
 */
public class ClassLinesTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Note:",
            "    meta: entity @root @dto @expose(20) @jpa:Where(clause = \"hidden = 0\") @jpa:Cache(usage ="
                    + " CacheConcurrencyStrategy.READ_WRITE) @jpa:NamedQuery(name = \"all\", query = \"from Note\")",
            "    fields:",
            "      noteId: long @id @sequence",
            "      hidden: int",
            "  Kept:",
            "    meta: entity @abstract @jpa:SQLRestriction(\"gone = 0\") @jpa:Immutable @jpa:BatchSize(size = 7)",
            "    fields:",
            "      gone: int",
            "  Middle:",
            "    meta: entity @abstract @extend(Kept) @jpa:SQLRestriction(\"off = 0\")",
            "    fields:",
            "      off: int",
            "  Card:",
            "    meta: entity @root @dto @expose(20) @extend(Kept)",
            "    fields:",
            "      cardId: long @id @sequence",
            "  Deep:",
            "    meta: entity @root @dto @expose(20) @extend(Middle)",
            "    fields:",
            "      deepId: long @id @sequence",
            "  Both:",
            "    meta: entity @root @dto @expose(20) @extend(Kept) @jpa:Where(clause = \"shut = 0\")",
            "    fields:",
            "      bothId: long @id @sequence",
            "      shut: int",
            "  Same:",
            "    meta: entity @root @dto @expose(20) @extend(Kept) @jpa:Where(clause = \"gone = 0\")",
            "    fields:",
            "      sameId: long @id @sequence",
            "  Pay:",
            "    meta: entity @root @dto @expose(20) @jpa:SQLRestriction(\"voided = 0\")",
            "    fields:",
            "      payId: long @id @sequence",
            "      voided: int",
            "  Cash:",
            "    meta: entity @extend(Pay) @dto @jpa:SQLRestriction(\"till is not null\")",
            "    fields:",
            "      till: string(20)",
            // A parent that has the key of its entities, and one that tells them apart.
            "  Keyed:",
            "    meta: entity @abstract @jpa:SQLRestriction(\"cut = 0\")",
            "    fields:",
            "      keyedId: long @id @sequence",
            "      cut: int",
            "  Slip:",
            "    meta: entity @root @dto @expose(20) @extend(Keyed)",
            "    fields:",
            "      text: string(9)",
            "  Told:",
            "    meta: entity @abstract @jpa:Where(clause = \"lost = 0\")",
            "    fields:",
            "      toldId: long @id @sequence",
            "      kind: string(10) @discriminator",
            "      lost: int",
            "  Stub:",
            "    meta: entity @root @dto @expose(20) @extend(Told)",
            "    fields:",
            "      stubText: string(9)",
            "");

    /** What stands above the class, a line each. */
    private static String above(String source, String className) {
        String head = source.substring(0, source.indexOf("class " + className + " "));
        return head.substring(head.lastIndexOf("*/") + 1);
    }

    private static void has(GeneratedProject p, String className, String line) throws Exception {
        assertTrue(above(p.file(className), className).contains("\n" + line + "\n"), line + "\n" + p.file(className));
    }

    private static void hasNo(GeneratedProject p, String className, String word) throws Exception {
        assertFalse(above(p.file(className), className).contains(word), word + "\n" + p.file(className));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"ddd,java", "hexagonal,java", "hexagonal,kotlin"})
    @DisplayName("what Hibernate reads off the entity is on the half that has the table, the rest where it was")
    public void aSplitEntity(String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", MODEL)) {
            has(p, "Note", "@Where(clause = \"hidden = 0\")");
            has(p, "Note", "@Cache(usage = CacheConcurrencyStrategy.READ_WRITE)");
            hasNo(p, "Note", "@NamedQuery");
            // A row filter on both, whatever becomes of the developer's half: Hibernate 7 reads the superclass's too.
            has(p, "NoteBase", "@Where(clause = \"hidden = 0\")");
            hasNo(p, "NoteBase", "@Cache");
            // Its parent's is on the parent, which has always had it.
            hasNo(p, "CardBase", "@SQLRestriction");
            has(p, "Kept", "@SQLRestriction(\"gone = 0\")");
            has(p, "NoteBase", "@NamedQuery(name = \"all\", query = \"from Note\")");
            String end = language.equals("java") ? ";\n" : "\n";
            for (String type : new String[] {"Where", "Cache", "CacheConcurrencyStrategy"}) {
                assertTrue(p.file("Note").contains("import org.hibernate.annotations." + type + end), p.file("Note"));
            }
            assertFalse(p.file("Note").contains(".*"), p.file("Note"));
            assertTrue(p.file("NoteBase").contains("import jakarta.persistence.NamedQuery" + end), p.file("NoteBase"));
            handedDown(p);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"java", "kotlin"})
    @DisplayName("layered: one class has them all, and those of its abstract parents")
    public void aLayeredEntity(String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", MODEL)) {
            has(p, "Note", "@Where(clause = \"hidden = 0\")");
            has(p, "Note", "@NamedQuery(name = \"all\", query = \"from Note\")");
            // Both packages are imported on demand and have one: the class compiles with the import of the one meant.
            String end = language.equals("java") ? ";\n" : "\n";
            for (String type : new String[] {"org.hibernate.annotations.Cache", "jakarta.persistence.NamedQuery"}) {
                assertEquals(2, p.file("Note").split("import " + type + end, -1).length, p.file("Note"));
            }
            assertFalse(p.file("Card").contains("import org.hibernate.annotations.Cache" + end), p.file("Card"));
            handedDown(p);
        }
    }

    private static void handedDown(GeneratedProject p) throws Exception {
        has(p, "Card", "@SQLRestriction(\"gone = 0\")");
        has(p, "Card", "@Immutable");
        // Not one an entity keeps to itself, as 2.x's class of the parent did.
        hasNo(p, "Card", "@BatchSize");
        // The nearest parent's, and what only the farther one says.
        has(p, "Deep", "@SQLRestriction(\"off = 0\")");
        has(p, "Deep", "@Immutable");
        hasNo(p, "Deep", "gone = 0");
        has(p, "Both", "@Where(clause = \"shut = 0\")");
        hasNo(p, "Both", "@SQLRestriction");
        has(p, "Pay", "@SQLRestriction(\"voided = 0\")");
        has(p, "Slip", "@SQLRestriction(\"cut = 0\")");
        // An entity's own, or the one of the table it stands in with the others.
        assertTrue(
                above(p.file("Stub"), "Stub").contains("@Where(clause = \"lost = 0\")")
                        || above(p.file("Told"), "Told").contains("@Where(clause = \"lost = 0\")"),
                p.file("Stub") + p.file("Told"));
        // Hibernate 7 does not start with a filter on an entity that extends another, and 6 reads none.
        hasNo(p, "Cash", "@SQLRestriction");

        assertTrue(
                p.log.contains(
                        "model.yml:24: [Crm] Both @jpa:Where(clause = \"shut = 0\"): the row filter of its abstract"
                                + " parent Kept, @jpa:SQLRestriction(\"gone = 0\"), does not hold for it, as Hibernate takes one"
                                + " filter for a class and this one is nearer. Write one that has both:"
                                + " @jpa:SQLRestriction(\"(shut = 0) and (gone = 0)\") on Both."),
                p.log);
        assertTrue(
                p.log.contains(
                        "[Crm] Deep @jpa:SQLRestriction(\"off = 0\"): the row filter of its abstract parent Kept,"),
                p.log);
        assertFalse(p.log.contains("[Crm] Same "), "the parent's is its own: " + p.log);
        assertTrue(
                p.log.contains(
                        "model.yml:38: [Crm] Cash @jpa:SQLRestriction(\"till is not null\"): the row filter is not"
                                + " written, as Hibernate takes the filter of a hierarchy from the entity it starts with, for"
                                + " each entity of it, and that is Pay. Put it on Pay, or narrow the searches of Cash"),
                p.log);
    }

    private static final String TWICE = String.join(
            "\n",
            "entity:",
            "  Note:",
            "    meta: entity @root @dto @jpa:DynamicUpdate(false) @jpa:Table(name = \"notes\", schema = \"s\")",
            "    fields:",
            "      noteId: long @id @sequence",
            "  Kept:",
            "    meta: entity @root @dto @jpa:SQLDelete(sql = \"delete from x\")",
            "    fields:",
            "      keptId: long @id @sequence",
            "      gone: datetime @deleted",
            "");

    @ParameterizedTest
    @ValueSource(strings = {"layered", "hexagonal"})
    @DisplayName(
            "a line of the DSL stands for the one a rule writes of that annotation, and @deleted keeps its statement")
    public void noneStandsTwice(String architecture) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", TWICE)) {
            String note = above(p.file("Note"), "Note");
            assertEquals(2, note.split("@DynamicUpdate", -1).length, note);
            assertEquals(2, note.split("@Table\\(", -1).length, note);
            has(p, "Note", "@DynamicUpdate(false)");
            has(p, "Note", "@Table(name = \"notes\", schema = \"s\")");
            String kept = above(p.file("Kept"), "Kept");
            assertEquals(2, kept.split("@SQLDelete\\(", -1).length, kept);
            assertFalse(kept.contains("delete from x"), kept);
            assertTrue(p.log.contains("[Crm] Kept @jpa:SQLDelete: @deleted has the statement a delete runs"), p.log);
        }
    }

    // ---- the developer's half ---------------------------------------------------------

    private static final String ONE = String.join(
            "\n",
            "entity:",
            "  Note:",
            "    meta: entity @root @dto @expose(20) FILTER",
            "    fields:",
            "      noteId: long @id @sequence",
            "      hidden: int",
            "");
    private static final String PLAIN = ONE.replace(" FILTER", "");
    private static final String FILTERED = ONE.replace("FILTER", "@jpa:Where(clause = \"hidden = 0\")");

    private static String withMethod(String source) {
        return source.replaceFirst("(?s)(class Note extends NoteBase \\{)", "$1\n\n    public void hide() {}\n");
    }

    private static String withLine(String source, String line) {
        return source.replaceFirst("(?m)^@Entity$", "@Entity\n" + java.util.regex.Matcher.quoteReplacement(line));
    }

    private static final String MISSING = "[Crm] Note @jpa:Where(clause = \"hidden = 0\"):";

    @Test
    @DisplayName("a line new to the developer's class is merged into it; one they take out is said by every build")
    public void theLineReachesTheDevelopersClass() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", PLAIN)) {
            p.edit("Note", ClassLinesTest::withMethod);
            GeneratedProject filtered = p.from(FILTERED);
            has(filtered, "Note", "@Where(clause = \"hidden = 0\")");
            assertTrue(filtered.file("Note").contains("void hide()"), filtered.file("Note"));
            assertFalse(filtered.log.contains(MISSING), filtered.log);

            p.edit("Note", s -> s.replace("@Where(clause = \"hidden = 0\")\n", ""));
            for (int build = 0; build < 2; build++) {
                GeneratedProject without = p.from(FILTERED);
                hasNo(without, "Note", "@Where");
                assertTrue(
                        without.log.contains("model.yml:3: " + MISSING
                                + " src/main/java/io/acme/crm/domain/model/Note.java is yours and has no such line, and"
                                + " Hibernate reads it on this class alone - the rows it hides are read. Put it above the"
                                + " class: @org.hibernate.annotations.Where(clause = \"hidden = 0\")"),
                        without.log);
            }
            // As said, and written over two lines.
            p.edit("Note", s -> withLine(s, "@org.hibernate.annotations.Where(\n    clause = \"hidden = 0\")"));
            assertFalse(p.from(FILTERED).log.contains(MISSING));
        }
    }

    @Test
    @DisplayName("Spring Boot 4: the filter on the generated half holds for a class of the developer's that lacks it")
    public void theBaseHoldsIt() throws Exception {
        String model = ONE.replace("FILTER", "@jpa:SQLRestriction(\"hidden = 0\") @jpa:Immutable");
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "4", "", model)) {
            has(p, "NoteBase", "@SQLRestriction(\"hidden = 0\")");
            p.edit("Note", s -> withMethod(s)
                    .replace("@SQLRestriction(\"hidden = 0\")\n", "")
                    .replace("@Immutable\n", ""));
            GeneratedProject later = p.again("elasticore.rules.force=false", "elasticore.springBoot=4");
            has(later, "NoteBase", "@SQLRestriction(\"hidden = 0\")");
            assertFalse(later.log.contains("Note @jpa:SQLRestriction"), later.log);
            assertTrue(later.log.contains("[Crm] Note @jpa:Immutable:"), later.log);
            // One of theirs stands before it there.
            p.edit("Note", s -> withLine(s, "@org.hibernate.annotations.SQLRestriction(\"hidden < 2\")"));
            later = p.again("elasticore.rules.force=false", "elasticore.springBoot=4");
            assertTrue(later.log.contains("is yours and has another @SQLRestriction than this"), later.log);
        }
    }

    @Test
    @DisplayName("a class whose developer has written the annotation does not get a second one")
    public void theirsStays() throws Exception {
        for (String theirs : new String[] {"hidden = 0", "hidden <> 1"}) {
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", PLAIN)) {
                p.edit("Note", s -> withLine(s, "@org.hibernate.annotations.Where(clause = \"" + theirs + "\")"));
                GeneratedProject filtered = p.from(FILTERED);
                assertEquals(
                        2, above(filtered.file("Note"), "Note").split("Where\\(", -1).length, filtered.file("Note"));
                assertEquals(theirs.equals("hidden <> 1"), filtered.log.contains(MISSING), filtered.log);
                assertEquals(
                        theirs.equals("hidden <> 1"),
                        filtered.log.contains("is yours and has another @Where than this"),
                        filtered.log);
            }
        }
    }

    @Test
    @DisplayName("a file no base is known of is not touched, and said; any other annotation of the class too")
    public void aFileOfTheirsAlone() throws Exception {
        String cached = ONE.replace("FILTER", "@jpa:OptimisticLocking(type = OptimisticLockType.DIRTY)");
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", PLAIN)) {
            p.edit("Note", s -> s.replace("Initially generated by ElastiCORE", "Mine"));
            p.delete(".elasticore");
            GeneratedProject again = p.from(cached);
            hasNo(again, "Note", "@OptimisticLocking");
            assertTrue(
                    again.log.contains("Note.java is yours and has no such line, and Hibernate reads it on this class"
                            + " alone. Put it above the class: @org.hibernate.annotations.OptimisticLocking(type ="
                            + " org.hibernate.annotations.OptimisticLockType.DIRTY)"),
                    again.log);
        }
    }

    // ---- without JPA -------------------------------------------------------------------

    private static final String STORES = String.join(
            "\n",
            "entity:",
            "  Kept:",
            "    meta: entity @abstract @jpa:SQLRestriction(\"gone = 0\")",
            "    fields:",
            "      gone: int",
            "  Card:",
            "    meta: entity @root @dto @expose(20) @table(cards) @extend(Kept) @jpa:SQLDelete(sql = \"update cards\")"
                    + " @jpa:Immutable @jpa:OptimisticLocking(type = OptimisticLockType.ALL) @jpa:Filter(name = \"f\")"
                    + " @jpa:Cache(usage = CacheConcurrencyStrategy.READ_ONLY)",
            "    fields:",
            "      cardId: string(20) @id",
            "");

    @ParameterizedTest
    @CsvSource({
        "mybatis,layered,java",
        "mybatis,hexagonal,kotlin",
        "mybatis,layered,kotlin",
        "mongo,layered,java",
        "mongo,ddd,kotlin"
    })
    @DisplayName("over MyBatis and MongoDB nothing has them: each that changes a statement is said, with what to write")
    public void withoutJpa(String mode, String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", STORES)) {
            boolean myBatis = mode.equals("mybatis");
            String at = "): it is Hibernate's and does nothing over mode: " + mode + " - ";
            for (String said : new String[] {
                "[Crm] Card @jpa:SQLRestriction(\"gone = 0\"" + at + "the rows it hides are read. "
                        + (myBatis
                                ? "Write it in <sql id=\"from\"> of CardRepository.xml: (SELECT * FROM cards WHERE gone = 0) t, and in the"
                                        + " join of each other mapper that reads cards with a row that refers to it."
                                : "Narrow the searches (searchCondition, elasticore-dev-guide.md)."),
                "[Crm] Card @jpa:SQLDelete(sql = \"update cards\"" + at
                        + "a delete removes the row. @deleted on a time",
                "[Crm] Card @jpa:Immutable" + at.substring(1) + "the rows are updated and deleted. @readonly",
                "[Crm] Card @jpa:OptimisticLocking(type = OptimisticLockType.ALL" + at + "two updates of one row",
                "[Crm] Card @jpa:Filter(name = \"f\"" + at + "no statement has it. "
                        + (myBatis ? "Write it in CardRepository.xml." : "Write it in your service."),
            }) {
                assertTrue(p.log.contains(said), said + "\n" + p.log);
            }
            // Each once: the word is not said again as one the store does not read.
            for (String word :
                    new String[] {"SQLRestriction", "SQLDelete", "Immutable", "OptimisticLocking", "Filter"}) {
                assertFalse(p.log.contains("@jpa:" + word + " is written on a JPA entity alone"), word + "\n" + p.log);
            }
            // @jpa:Cache changes no statement and has no advice of its own: the word unread over the store is all.
            assertFalse(
                    p.log.contains("@jpa:Cache(usage = CacheConcurrencyStrategy.READ_ONLY): it is Hibernate's"), p.log);
            assertTrue(
                    p.log.contains("Card: @jpa:Cache is written on a JPA entity alone, not over "
                            + (myBatis ? "MyBatis" : "MongoDB")),
                    p.log);
            for (String type : new String[] {"Card", "Kept"}) {
                assertFalse(
                        p.file(type).contains("import org.hibernate")
                                || p.file(type).contains("import jakarta.persistence"),
                        p.file(type));
            }
            assertFalse(
                    p.file("Card").contains("@SQLRestriction") || p.file("Card").contains("@SQLDelete"),
                    p.file("Card"));
        }
    }

    // ---- a line ------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "@Where(clause = \"a = 1\") | @org.hibernate.annotations.Where(clause = \"a = 1\")",
                "@Check(constraints = \"kind = 'Index.x'\") | @org.hibernate.annotations.Check(constraints = \"kind ="
                        + " 'Index.x'\")",
                "@Where(clause = Filters.LIVE) | @org.hibernate.annotations.Where(clause = Filters.LIVE)",
                "@NamedEntityGraph(name = \"g\", attributeNodes = @NamedAttributeNode(\"a\")) |"
                        + " @jakarta.persistence.NamedEntityGraph(name = \"g\", attributeNodes ="
                        + " @jakarta.persistence.NamedAttributeNode(\"a\"))",
                "@Cacheable | @jakarta.persistence.Cacheable",
                "@org.hibernate.annotations.Where(clause = \"a\") | @org.hibernate.annotations.Where(clause = \"a\")",
                "@org.hibernate.annotations.Cache(usage = CacheConcurrencyStrategy.READ_ONLY) |"
                        + " @org.hibernate.annotations.Cache(usage ="
                        + " org.hibernate.annotations.CacheConcurrencyStrategy.READ_ONLY)",
                "@io.acme.Mine(Index.x) | @io.acme.Mine(Index.x)",
                "@io.acme.Cache(Index.x) | @io.acme.Cache(Index.x)",
            })
    public void aLineToPasteHasItsNamesInFull(String line, String full) {
        assertEquals(full, ClassLines.inFull(line));
    }

    @Test
    public void whatALineImports() {
        assertEquals(
                Arrays.asList("org.hibernate.annotations.Cache", "org.hibernate.annotations.CacheConcurrencyStrategy"),
                ClassLines.imports("@Cache(usage = CacheConcurrencyStrategy.READ_WRITE, region = \"Check.x\")"));
        assertTrue(ClassLines.imports("@org.hibernate.annotations.Where(clause = \"a\")")
                .isEmpty());
        assertEquals(
                Arrays.asList("org.hibernate.annotations.OptimisticLockType"),
                ClassLines.imports("@org.hibernate.annotations.OptimisticLocking(type = OptimisticLockType.ALL)"));
        assertEquals(
                Arrays.asList("jakarta.persistence.NamedQueries", "jakarta.persistence.NamedQuery"),
                ClassLines.importsBesideThePackages(
                        "@NamedQueries({@NamedQuery(name = \"Cache\", query = \"from A\")})"));
        assertTrue(ClassLines.importsBesideThePackages("@org.hibernate.annotations.Cache(usage = X.Table)")
                .isEmpty());
    }

    @Test
    public void aLineOnAClassOfTheDevelopers() {
        String source = "package a;\n/* @Where(clause = \"a\") */\n// @Where(clause = \"b\")\n@Entity\n"
                + "@Where(\n        clause = \"c\")\npublic class Note extends NoteBase {\n    @Where(clause = \"d\")\n"
                + "    List<Line> lines;\n}\n";
        assertTrue(ClassLines.has(source, "Note", "@Where(clause = \"c\")"));
        assertTrue(ClassLines.has(source, "Note", "@org.hibernate.annotations.Where(clause = \"c\")"));
        for (String other : new String[] {"a", "b", "d"}) {
            assertFalse(ClassLines.has(source, "Note", "@Where(clause = \"" + other + "\")"), other);
        }
        assertTrue(ClassLines.hasSameName(source, "Note", "@Where(clause = \"z\")"));
        assertFalse(ClassLines.hasSameName(source, "Note", "@Cache"));
        assertFalse(ClassLines.has(source, "Other", "@Where(clause = \"c\")"));
        assertTrue(ClassLines.has("@Cache\ninternal open class Note : NoteBase() {", "Note", "@Cache"));
    }
}
