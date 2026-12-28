package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.javaparser.ParseProblemException;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.TypeDeclaration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A Java source of the developer's is read for its declarations, whatever its methods do. */
class JavaSourceTest {

    /** A record pattern of Java 21, which the parser refuses. */
    private static final String NEW_JAVA = String.join(
            "\n",
            "package a;",
            "",
            "@Table(name = \"card\", indexes = {@Index(name = \"ix\", columnList = \"n\")})",
            "public class Card extends CardBase {",
            "    private static final int[][] SIZES = {{1, 2}, {3}};",
            "    private String text = \"} class Not { \";",
            "    enum Mood { GOOD { int a() { return 1; } }, BAD }",
            "    record Point(int x, int y) {}",
            "    Card(Clock clock) {",
            "        super(clock, new int[] {1});",
            "        run(() -> { });",
            "    }",
            "    static { SIZES[0][0] = '}'; }",
            "    /** { */",
            "    String show(Object o) { // }",
            "        return switch (o) {",
            "            case Point(int x, int y) when x > 0 -> \"p\";",
            "            default -> \"\"\"",
            "                    } \\\"\"\" {",
            "                    \"\"\";",
            "        };",
            "    }",
            "    class View { String name = Card.class.getName(); }",
            "}",
            "");

    @Test
    @DisplayName("a file with a Java the parser does not know is read without the bodies of its methods")
    void newJava() {
        CompilationUnit file = JavaSource.parse(NEW_JAVA);
        TypeDeclaration<?> card = JavaSource.type(file, "Card");
        assertNotNull(card);
        assertEquals(
                "@Table(name = \"card\", indexes = { @Index(name = \"ix\", columnList = \"n\") })",
                card.getAnnotation(0).toString());
        assertEquals(2, card.getFields().size());
        assertEquals(1, card.getConstructors().size());
        assertTrue(card.getConstructors().get(0).getBody().toString().contains("super(clock, new int[] { 1 });"));
        assertEquals("show", card.getMethods().get(0).getNameAsString());
        assertEquals(
                3, card.getMembers().stream().filter(m -> m.isTypeDeclaration()).count(), "Mood, Point and View");
        assertNull(JavaSource.type(file, "View"), "a class in another is not the file's");
    }

    @Test
    @DisplayName("a word that is one by its place alone may name a field, with a body the parser knows and without")
    void wordsByTheirPlace() {
        String fields = "    private Boolean sealed;\n    private Integer permits;\n    private String record;\n";
        for (String body : new String[] {"return 1;", "return switch (o) { case Point(int x) -> x; default -> 0; };"}) {
            TypeDeclaration<?> card = JavaSource.type(
                    JavaSource.parse("package a;\npublic class Card {\n" + fields + "    int is(Object o) { " + body
                            + " }\n}\n"),
                    "Card");
            assertNotNull(card, body);
            assertEquals(3, card.getFields().size(), body);
        }
    }

    @Test
    @DisplayName("what is left stands where it stood")
    void places() {
        String without = JavaSource.withoutBodies(NEW_JAVA);
        assertEquals(NEW_JAVA.length(), without.length());
        String[] was = NEW_JAVA.split("\n", -1);
        String[] now = without.split("\n", -1);
        assertEquals(was.length, now.length);
        for (int i = 0; i < 9; i++) assertEquals(was[i].contains("int a()") ? now[i] : was[i], now[i]);
        assertFalse(without.contains("switch"), without);
        assertTrue(without.contains("super(clock, new int[] {1});"), without);
        assertFalse(without.contains("run("), without);
    }

    @Test
    @DisplayName("one that is no Java at all is refused, with what is wrong in it")
    void refused() {
        assertThrows(ParseProblemException.class, () -> JavaSource.parse("public class Card extends { }"));
        assertThrows(ParseProblemException.class, () -> JavaSource.parse("public class Card { void a() { "));
    }
}
