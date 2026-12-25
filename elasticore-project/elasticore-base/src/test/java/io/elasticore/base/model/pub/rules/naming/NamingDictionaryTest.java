package io.elasticore.base.model.pub.rules.naming;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The naming dictionary: how a name is taken apart into words, and what the file says of each. */
public class NamingDictionaryTest {

    @TempDir
    Path dir;

    private NamingDictionary read(String... lines) throws IOException {
        File file = dir.resolve("words.yml").toFile();
        Files.write(file.toPath(), String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
        return NamingDictionary.read(file);
    }

    private static String name(NamingDictionary d, String name) {
        List<String> unknown = new ArrayList<String>();
        String out = String.join("_", d.abbreviate(NamingDictionary.words(name), unknown));
        return unknown.isEmpty() ? out : out + " ?" + unknown;
    }

    @Test
    @DisplayName("camel case, acronyms, digits and underscores")
    public void theWordsOfAName() {
        assertEquals(Arrays.asList("phone", "number"), NamingDictionary.words("phoneNumber"));
        assertEquals(Arrays.asList("policy", "quote"), NamingDictionary.words("PolicyQuote"));
        assertEquals(Arrays.asList("customer", "id"), NamingDictionary.words("customerID"));
        assertEquals(Arrays.asList("url", "link"), NamingDictionary.words("URLLink"));
        assertEquals(Arrays.asList("total", "vat", "amount"), NamingDictionary.words("totalVATAmount"));
        assertEquals(Arrays.asList("address1", "text"), NamingDictionary.words("address1Text"));
        assertEquals(Arrays.asList("bill", "to"), NamingDictionary.words("bill_to"));
        // A letter without a case ends before a capital, as a small one does.
        assertEquals(Arrays.asList("고객", "no"), NamingDictionary.words("고객No"));
    }

    @Test
    @DisplayName("the longest entry first, digits behind the word they follow")
    public void theEntries() throws IOException {
        NamingDictionary d = read(
                "words:",
                "  phone number: PHONE_NO",
                "  phone: PHN",
                "  number: NUM",
                "  homeAddress: home_addr",
                "  address: ADDR",
                "  sha256: SHA",
                "  no: NO",
                "  year: Y");
        assertEquals("PHONE_NO", name(d, "phoneNumber"));
        assertEquals("PHN_ADDR", name(d, "phoneAddress"));
        assertEquals("NUM_PHN", name(d, "numberPhone"));
        assertEquals("PHONE_NO2", name(d, "phoneNumber2"));
        assertEquals("ADDR1", name(d, "address1"));
        assertEquals("SHA", name(d, "sha256"));
        assertEquals("HOME_ADDR", name(d, "homeAddress"));
        // Yes and no to YAML 1.1; a name here.
        assertEquals("NO_Y", name(d, "noYear"));
        assertEquals("ADDR ?[old, line2]", name(d, "oldAddressLine2"));
    }

    @Test
    @DisplayName("a name ends in a class word by its abbreviation; a type has its own")
    public void theClassWords() throws IOException {
        NamingDictionary d = read(
                "area:",
                "  policy: PL",
                "words:",
                "  birthday: BRTH_DT",
                "  node: NODE",
                "classes:",
                "  number: NO(string, long)",
                "  date: DT(date)",
                "  start date: ST_DT(localdate)",
                "  id: ID",
                "defaults:",
                "  date: DT",
                "  enum: ID");
        assertEquals("date", d.classWord(Arrays.asList("BRTH", "DT")).word);
        assertEquals("start date", d.classWord(Arrays.asList("RUN", "ST", "DT")).word);
        assertEquals("number", d.classWord(Collections.singletonList("NO2")).word);
        assertNull(d.classWord(Collections.singletonList("NODE")));
        assertTrue(d.classWord(Collections.singletonList("ID")).types.isEmpty());
        assertEquals(
                "[string, long]",
                d.classWord(Collections.singletonList("NO")).types.toString());
        assertEquals("[date]", d.classWord(Arrays.asList("ST", "DT")).types.toString());
        assertEquals("DT", d.defaultFor("date"));
        assertEquals("ID", d.defaultFor("enum"));
        assertNull(d.defaultFor("money"));
        assertEquals("PL", d.area("policy"));
        assertNull(d.area("billing"));
    }

    @Test
    @DisplayName("everything wrong with the file is said at once")
    public void theProblems() {
        String said = assertThrows(
                        IllegalArgumentException.class,
                        () -> read(
                                "area:",
                                "  policy: P L",
                                "word:",
                                "  a: B",
                                "words:",
                                "  empty:",
                                "  phone number: PHONE_NO",
                                "  phoneNumber: TEL_NO",
                                "classes:",
                                "  date: DT(dates)",
                                "  code: CD(string",
                                "  flag: YN(boolean)",
                                "defaults:",
                                "  money: AMT",
                                "  date: YN",
                                "  enum: ''"))
                .getMessage();
        for (String part : new String[] {
            "words.yml",
            "'word' is no section of it - area, words, classes, defaults",
            "the abbreviation of area policy, P L, is not letters, digits and _",
            "'empty' has no abbreviation",
            "'phoneNumber' has two abbreviations, PHONE_NO and TEL_NO",
            "class word 'date': 'dates' is no type of the DSL, nor enum",
            "class word 'code' is written ABBREVIATION(type, type) - CD(string",
            "defaults: AMT (money) is the abbreviation of no class word",
            "defaults: YN is not for date - classes: gives it boolean"
        }) {
            assertTrue(said.contains(part), part + "\n" + said);
        }
        assertTrue(assertThrows(IllegalArgumentException.class, () -> read("words:", "  a: B", "  a: C"))
                .getMessage()
                .contains("'a' is in words: twice"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> read("words: {a: B"))
                .getMessage()
                .contains("cannot be read"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> read("- a"))
                .getMessage()
                .contains("holds no words"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> read("words: a"))
                .getMessage()
                .contains("'words' holds no entries"));
        assertTrue(assertThrows(
                        IllegalArgumentException.class,
                        () -> NamingDictionary.read(dir.resolve("none.yml").toFile()))
                .getMessage()
                .contains("there is no dictionary at"));
    }
}
