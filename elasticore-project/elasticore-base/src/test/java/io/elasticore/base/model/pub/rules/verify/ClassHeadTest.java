package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The head of a class of the developer's, however they write it. */
class ClassHeadTest {

    private static List<String> says(ClassHead head) {
        return head.annotations.stream().map(a -> a.says).collect(Collectors.toList());
    }

    @Test
    @DisplayName("a Kotlin class is below its generated base however its head is written")
    void kotlinBelowItsBase() {
        String[] heads = {
            "class Card : CardBase()",
            "class Card :\n    CardBase()",
            "class Card\n    : CardBase() {\n}",
            "class Card(\n    val since: Int = 0,\n) : CardBase() {\n}",
            "class Card : Comparable<Card>, a.b.CardBase() {\n}",
            "open class Card<T : Any> private constructor() :\n    Kind by made({ kind() }),\n    CardBase()\n{\n}",
            "class Card : CardBase {\n    constructor() : super()\n}",
            "@Entity @Table(name = \"class Other : OtherBase()\") internal class Card : CardBase()",
        };
        for (String each : heads) {
            ClassHead head = ClassHead.of("package a.b\n\n" + each + "\n", "Card", true);
            assertNotNull(head, each);
            assertTrue(head.isBelow("CardBase"), each);
        }
        ClassHead another = ClassHead.of("// class Card : CardBase()\nclass Card(val base: CardBase)\n", "Card", true);
        assertNotNull(another);
        assertFalse(another.isBelow("CardBase"), "a parameter's type and a comment are no superclass");
        assertNull(ClassHead.of("class Other : CardBase()", "Card", true));
        assertNull(ClassHead.of("class Card : CardBase()\nwhat is this?", "Card", true));
        // Kotlin takes the brace for the class's own, and the rest for no declaration.
        assertNull(ClassHead.of("class Card : Kind by lazy { kind() }, CardBase()", "Card", true));
    }

    @Test
    @DisplayName("so is a Java class")
    void javaBelowItsBase() {
        String[] heads = {
            "public class Card extends CardBase { }",
            "public class Card\n        extends CardBase\n        implements Comparable<Card>\n{\n}",
            "class Card<T extends Number> extends a.b.CardBase { }",
            "@Table(name = \"card\") final class Card /* mine */ extends CardBase { }",
        };
        for (String each : heads) {
            ClassHead head = ClassHead.of("package a.b;\n\n" + each + "\n", "Card", false);
            assertNotNull(head, each);
            assertTrue(head.isBelow("CardBase"), each);
        }
        ClassHead another = ClassHead.of("class Card<T extends CardBase> { }", "Card", false);
        assertNotNull(another);
        assertFalse(another.isBelow("CardBase"));
        assertNull(
                ClassHead.of("class Shelf { class Card extends CardBase { } }", "Card", false), "a class in another");
        assertNull(ClassHead.of("class Card extends { }", "Card", false));
    }

    @Test
    @DisplayName("an annotation says the same on one line, on five and beside the class")
    void annotations() {
        List<String> expected =
                Arrays.asList("@Entity", "@Table(name=\"a, b\",indexes=@Index(name=\"ix\",columnList=\"n\"))");
        String[] java = {
            "@Entity\n@Table(name = \"a, b\", indexes = @Index(name = \"ix\", columnList = \"n\"))\nclass Card { }",
            "@Entity @Table(\n    name = \"a, b\",\n    indexes = @Index(name = \"ix\",\n        columnList = \"n\")\n)\n"
                    + "public class Card { }",
            "@Entity\n// of the ERP\n@Table(name=\"a, b\",indexes=@Index(name=\"ix\",columnList=\"n\")) class Card { }",
            "@Entity @Table(name = \"a, b\", // of the ERP\n    indexes = @Index(/* one */ name = \"ix\", columnList = \"n\")) class Card { }",
        };
        for (String each : java) assertEquals(expected, says(ClassHead.of(each, "Card", false)), each);
        String[] kotlin = {
            "@Entity\n@Table(name = \"a, b\", indexes = @Index(name = \"ix\", columnList = \"n\"))\nclass Card",
            "@Entity @Table(\n    name = \"a, b\",\n    indexes = @Index(\n        name = \"ix\",\n        columnList = \"n\",\n    ),\n)"
                    + " class Card",
            "@Entity\n// of the ERP\n@Table(name = \"a, b\", // of the ERP\n    indexes = @Index(/* one */ name = \"ix\", columnList = \"n\"))\nclass Card",
        };
        for (String each : kotlin) assertEquals(expected, says(ClassHead.of(each, "Card", true)), each);
        String grouped = "@[Entity DynamicUpdate]\nclass Card";
        ClassHead head = ClassHead.of(grouped, "Card", true);
        assertEquals(2, head.annotations.size());
        for (ClassHead.Annotation a : head.annotations) assertTrue(a.grouped, a.text);
        assertEquals("@Entity", head.annotations.get(0).text);
        String two = "package a\n\n@Entity\nclass Card\n";
        head = ClassHead.of(two, "Card", true);
        assertEquals("@Entity", two.substring(head.annotations.get(0).at, head.annotations.get(0).to));
        assertEquals(two.indexOf("@Entity"), head.at);
    }

    @Test
    @DisplayName("what it hands to the core service is compared without its layout")
    void handed() {
        List<String> three = Collections.singletonList("repository,query,entityManager");
        assertEquals(
                three,
                ClassHead.of(
                                "class S extends OrderCoreService {\n    S(A repository, B query, EntityManager entityManager) {\n"
                                        + "        super(repository,\n            query, entityManager);\n    }\n}",
                                "S",
                                false)
                        .handed);
        for (String each : new String[] {
            "class S(\n    repository: A\n) : OrderCoreService(repository, query, entityManager), io.x.OrderUseCase",
            "class S(repository: A) :\n    OrderCoreService(\n        repository,\n        query,\n        entityManager,\n    ),\n"
                    + "    OrderUseCase {\n    fun a() = super.findAll()\n}",
            "class S : OrderCoreService {\n    constructor(repository: A) : super(repository, query, entityManager)\n}",
        }) assertEquals(three, ClassHead.of(each, "S", true).handed, each);
        ClassHead none = ClassHead.of(
                "class S extends C {\n    S() { this(1); }\n    Object a() { return super.findAll(); }\n}", "S", false);
        assertEquals(Collections.emptyList(), none.handed);
    }

    @Test
    @DisplayName("its parameters, and the places of its wiring in the file")
    void wiring() {
        String java =
                "class S extends C {\n    S(A repository, final B query) {\n        super(repository, query);\n    }\n}";
        ClassHead head = ClassHead.of(java, "S", false);
        assertEquals(Arrays.asList("repository", "query"), head.parameters);
        assertEquals("A repository, final B query", at(java, head.wiring.get(0)));
        assertEquals("repository, query", at(java, head.wiring.get(1)));
        String kotlin =
                "class S(\n    repository: A,\n    private val clock: Clock = Clock.systemUTC(),\n) : C(repository)";
        head = ClassHead.of(kotlin, "S", true);
        assertEquals(Arrays.asList("repository", "clock"), head.parameters);
        assertTrue(at(kotlin, head.wiring.get(0)).trim().startsWith("repository: A"), kotlin);
        assertEquals("repository", at(kotlin, head.wiring.get(1)));
        assertEquals(1, ClassHead.of("class S { S() { } }", "S", false).wiring.size());
    }

    private static String at(String source, int[] place) {
        return source.substring(place[0], place[1]);
    }
}
