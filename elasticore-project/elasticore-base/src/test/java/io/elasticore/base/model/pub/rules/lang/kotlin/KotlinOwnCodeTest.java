package io.elasticore.base.model.pub.rules.lang.kotlin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Whether the file of an entity's class has code of the developer's in it, which the build then does not open. */
class KotlinOwnCodeTest {

    private static final String WRITTEN = String.join(
            "\n",
            "package com.acme.shop",
            "",
            "import jakarta.persistence.Column",
            "import jakarta.persistence.Entity",
            "import java.util.*",
            "",
            "/** A card. */",
            "@Entity",
            "@Table(name = \"card\", indexes = [Index(name = \"ix\", columnList = \"name\")])",
            "class Card : java.io.Serializable {",
            "",
            "    @Id",
            "    @Column(name = \"card_id\", length = 20)",
            "    var cardId: Long? = null",
            "",
            "    fun requireReferences() {",
            "    }",
            "}",
            "");

    @Test
    @DisplayName("another layout, the word open, a comment and a dropped import are none")
    void layout() {
        String[] same = {
            WRITTEN,
            WRITTEN.replace("\n", "\r\n"),
            WRITTEN.replace("    ", "\t"),
            WRITTEN.replaceAll("\n\n+", "\n"),
            WRITTEN.replace("class Card :", "open class Card :").replace("    var", "    open var"),
            WRITTEN.replace("class Card : java.io.Serializable {", "class Card :\n    java.io.Serializable\n{"),
            WRITTEN.replace(
                    "name = \"card_id\", length = 20", "\n        name = \"card_id\",\n        length = 20,\n    "),
            WRITTEN.replace("\"name\")])", "\"name\"),\n    ],\n)"),
            WRITTEN.replace("/** A card. */", "// Of the holder's.").replace("null\n", "null // by the sequence\n"),
            WRITTEN.replace("import java.util.*\n", ""),
            WRITTEN.replace(
                    "import jakarta.persistence.Column\nimport jakarta.persistence.Entity\n",
                    "import jakarta.persistence.Entity\nimport jakarta.persistence.Column\n"),
        };
        for (String each : same) assertFalse(KotlinOwnCode.in(each, WRITTEN), each);
        assertFalse(KotlinOwnCode.in(WRITTEN, same[4]), "nor is it where the build wrote open");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "    fun label() = \"<$cardId>\"\n",
                "    init { require(true) }\n",
                "    companion object\n",
                "    @Transient var mood: String? = null\n",
                "    override fun equals(other: Any?) = other is Card\n",
                "    what is this?\n"
            })
    @DisplayName("a member is some, whatever it does, and so is what is not understood")
    void members(String member) {
        int close = WRITTEN.lastIndexOf('}');
        assertTrue(KotlinOwnCode.in(WRITTEN.substring(0, close) + member + WRITTEN.substring(close), WRITTEN));
    }

    @Test
    @DisplayName("so is a word changed in the class, an import, and code beside the class")
    void others() {
        String[] changed = {
            WRITTEN.replace("class Card :", "class Card(val since: Int = 0) :"),
            WRITTEN.replace("java.io.Serializable {", "java.io.Serializable, Comparable<Card> {"),
            WRITTEN.replace("Serializable {", "Serializable, CardBase() {"),
            WRITTEN.replace("class Card", "final class Card"),
            WRITTEN.replace("@Entity\n", "@Entity\n@BatchSize(size = 20)\n"),
            WRITTEN.replace("\"card_id\"", "\"card_no\""),
            WRITTEN.replace("length = 20", "length = 21"),
            WRITTEN.replace("Long? = null", "Long? = null\n        private set"),
            WRITTEN.replace("import java.util.*", "import com.acme.kit.*"),
            WRITTEN.replace("persistence.Column", "persistence.Column as Kept"),
            WRITTEN.replace("package com.acme.shop", "package com.acme.store"),
            WRITTEN + "\nfun Card.label() = \"<$cardId>\"\n",
        };
        for (String each : changed) assertTrue(KotlinOwnCode.in(each, WRITTEN), each);
    }

    @Test
    @DisplayName("the developer's half of a split class: its head as they write it")
    void splitClass() {
        String bare = "package a\n\n@Entity\nclass Card : CardBase() {\n    // confirm(), cancel()\n}\n";
        assertTrue(KotlinOwnCode.isSplit(bare, "Card") && KotlinOwnCode.isBare(bare, "Card"));
        String[] own = {
            "package a\n\nclass Card(\n    val since: Int = 0,\n) : CardBase()\n",
            "package a\n\nclass Card :\n    Comparable<Card>,\n    a.CardBase()\n{\n}\n",
            "package a\n\nclass Card : CardBase() {\n    fun label() = \"\"\n}\n",
            "package a\n\nclass Card : CardBase()\n\nfun Card.label() = \"\"\n",
        };
        for (String each : own) {
            assertTrue(KotlinOwnCode.isSplit(each, "Card"), each);
            assertFalse(KotlinOwnCode.isBare(each, "Card"), each);
            assertFalse(KotlinOwnCode.saysOpen(each, "Card"), each);
            assertTrue(KotlinOwnCode.saysOpen(each.replace("class Card", "open class Card"), "Card"), each);
        }
        assertFalse(KotlinOwnCode.isSplit("package a\n\nclass Card : java.io.Serializable\n", "Card"));
        assertFalse(KotlinOwnCode.isBare("package a\n\nclass Other : CardBase()\n", "Card"));
    }

    @Test
    @DisplayName("open is read of the class itself, also in a file that is not understood")
    void open() {
        String odd =
                "package a\n\n// open class Card is not said\nWORD class Card : CardBase() {\n}\n\nwhat is this?\n";
        assertFalse(KotlinOwnCode.saysOpen(odd.replace("WORD ", ""), "Card"));
        assertTrue(KotlinOwnCode.saysOpen(odd.replace("WORD", "open"), "Card"));
        assertTrue(KotlinOwnCode.isSplit(odd.replace("WORD ", ""), "Card"));
        assertFalse(KotlinOwnCode.isBare(odd.replace("WORD ", ""), "Card"));
        assertFalse(KotlinOwnCode.saysOpen("class Card { open class Part }", "Card"));

        assertTrue(KotlinOwnCode.hasOpenMember("abstract class CardBase {\n    open var name = \"\"\n}", "CardBase"));
        assertFalse(KotlinOwnCode.hasOpenMember("abstract class CardBase {\n    var name = \"\"\n}", "CardBase"));
        assertFalse(KotlinOwnCode.hasOpenMember("abstract class Other", "CardBase"));
        assertFalse(KotlinOwnCode.hasOpenMember("abstract class CardBase { what is this? }", "CardBase"));
        String mine = "class Card {\n    final var card: Card? = null\n        private set\n    final fun a() = 1\n}";
        assertTrue(KotlinOwnCode.hasFinalProperty(mine, "Card"));
        assertFalse(KotlinOwnCode.hasFinalProperty(mine.replace("final var", "var"), "Card"));
        assertTrue(KotlinOwnCode.hasFinalProperty("class Card { what is this? }", "Card"));
        assertTrue(KotlinOwnCode.hasFinalProperty("class Other", "Card"));
        List<String> entity = Collections.singletonList("Entity");
        assertTrue(KotlinOwnCode.hasAnnotation("@jakarta.persistence.Entity class Card", "Card", entity));
        assertFalse(KotlinOwnCode.hasAnnotation("@Embeddable class Card", "Card", entity));
        assertFalse(KotlinOwnCode.hasAnnotation("@Entity class Card\nwhat is this?", "Card", entity));
    }

    private static final List<String> ENTITIES = Arrays.asList("com.acme.shop.Card", "com.acme.shop.Tag");

    private static String extended(String file, boolean kotlin) {
        return String.join(",", new TreeSet<String>(KotlinOwnCode.extendedIn(file, kotlin, ENTITIES)));
    }

    @Test
    @DisplayName("a class of the developer's that extends an entity, wherever it stands")
    void extended() {
        String in = "package com.acme.shop\n\n";
        String elsewhere = "package com.acme.kit\n\n";
        String card = "com.acme.shop.Card";
        assertEquals(card, extended(in + "class Gold : Card()\n", true));
        assertEquals(card, extended(in + "class Gold(\n    a: Int,\n) :\n    Kind,\n    Card() {\n}\n", true));
        assertEquals(card, extended(in + "class Kit {\n    class Gold : Card()\n    fun a() = 1\n}\n", true));
        assertEquals(card, extended(elsewhere + "class Gold : com.acme.shop.Card()\n", true));
        assertEquals(card, extended("package a\nimport com.acme.shop.Card as C\nclass Gold : C()\n", true));
        assertEquals(card, extended("package a\nimport com.acme.shop.*\nclass Gold : Card()\n", true));
        assertEquals("", extended(elsewhere + "class Gold : Card()\n", true), "another class of that name");
        assertEquals("", extended(in + "class Shelf(val card: Card) : Kit(Card())\n", true));
        assertEquals(card, extended(in + "class Gold : Card() { fun a() = 1 }\nwhat is this?\n", true));
        assertEquals("", extended(in + "class Shelf(val card: Card)\nwhat is this?\n", true));

        assertEquals(card, extended("package com.acme.shop;\nclass Gold\n    extends Card {}\n", false));
        assertEquals(card, extended("package a;\nimport com.acme.shop.Card;\nclass Gold extends Card {}\n", false));
        assertEquals(card, extended("package a;\nimport com.acme.shop.*;\nclass Gold extends Card {}\n", false));
        assertEquals(card, extended("package a;\nclass Gold extends com.acme.shop.Card {}\n", false));
        assertEquals("", extended("package a;\nclass Gold extends Card {}\n", false));
        assertEquals("", extended("package com.acme.shop;\nclass Gold extends Cards {}\n", false));
    }
}
