package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Two fields of one class whose names differ in case only have one getter: Lombok wrote it for the first and nothing for
 * the other, whose value was lost without a word, or the code did not compile. Said now - where a class has both.
 */
public class OneGetterTest {

    private static final String FILE = "src/main/resources/blueprint/crm/model/model.yml:";
    private static final String ONE_GETTER =
            " differ in case only: the generated class has one getter for the two, so a"
                    + " value is lost or the code does not compile; ";
    private static final String RENAME = ONE_GETTER + "rename one";

    /** What a field of the entity can be; whether a DTO has it differs with the kind, the DTO and the mode. */
    private static final String[] KINDS = {
        "string(5)",
        "string(5) @search(eq)",
        "Shelf @ManyToOne",
        "Shelf @OneToOne",
        "List<Shelf> @ManyToMany",
        "Place @embedded(pl)",
        "string(80) @password",
        "string(80) @encrypt",
        "string(9) @writeonly",
        "clob",
        "json",
        "string(9) @transient",
        "int @formula(\"1\")",
        "string(9) @sensitive",
        "string(9) @searchBypass",
        "string(9) @readonly",
        "boolean",
        "List<string>",
        "money(12.2)"
    };

    /** How a DTO comes to the fields of the entity: its name, its meta line and its own line of the entity's field. */
    private static final String[][] WAYS = {
        {"Find", "@searchable(entity=%s)", null},
        {"Card", "@template(%s)", null},
        {"Part", "@template(%s[%sId])", null},
        {"Left", "@template(%s)", "--"},
        {"Off", "@template(%s)", "%s @disable"},
        {"Child", "@extend(%sParent)", null},
        {"Mixed", "@extend(PlainParent) @template(%s)", null}
    };

    /** The classes are asked, so the warning cannot say of one what it does not have, nor leave one out. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa,itemno",
        "layered,java,jpa,ItemNo",
        "ddd,java,jpa,itemno",
        "hexagonal,kotlin,jpa,ItemNo",
        "hexagonal,kotlin,jpa,itemno",
        "layered,java,mybatis,itemno",
        "layered,java,mongo,itemno"
    })
    public void theWarningsAreOfTheClassesThatHaveBoth(String architecture, String language, String mode, String alike)
            throws Exception {
        List<String> model = new ArrayList<String>(Arrays.asList(
                "entity:",
                "  Shelf:",
                "    meta: entity @dto @expose(20)",
                "    fields:",
                "      shelfId: long @id @sequence",
                "  Place:",
                "    meta: entity @embeddable @dto",
                "    fields:",
                "      city: string(9)"));
        List<String> dtos = new ArrayList<String>(
                Arrays.asList("dto:", "  PlainParent:", "    meta: dto", "    fields:", "      more: int"));
        for (int i = 0; i < KINDS.length; i++) {
            if (!isWritten(KINDS[i], mode)) continue;
            String entity = "Kind" + (char) ('A' + i);
            Collections.addAll(
                    model,
                    "  " + entity + ":",
                    "    meta: entity @dto @expose(20) @table(kind_" + i + ")",
                    "    fields:",
                    "      " + entity + "Id: long @id @sequence",
                    "      itemNo: " + KINDS[i]);
            Collections.addAll(
                    dtos, "  " + entity + "Parent:", "    meta: dto @template(" + entity + ")", "    fields:");
            dtos.add("      more: int");
            for (String[] way : WAYS) {
                Collections.addAll(
                        dtos,
                        "  " + entity + way[0] + ":",
                        "    meta: dto " + way[1].replace("%s", entity),
                        "    fields:");
                if (way[2] != null) dtos.add("      itemNo: " + way[2].replace("%s", KINDS[i]));
                dtos.add("      " + alike + ": string(5)" + ("Find".equals(way[0]) ? " @search(eq)" : ""));
            }
        }
        model.addAll(dtos);
        try (GeneratedProject p =
                GeneratedProject.of(architecture, language, mode, "3", "", String.join("\n", model) + "\n")) {
            assertEquals(0, p.code, p.failures + p.log.substring(Math.max(0, p.log.length() - 3000)));
            Set<String> have = new TreeSet<String>();
            Set<String> without = new TreeSet<String>();
            for (String dto : dtos) {
                if (!dto.startsWith("  Kind") || dto.endsWith("Parent:")) continue;
                String name = dto.trim().replace(":", "");
                (hasBoth(p, name, "itemNo", alike) ? have : without).add(name);
            }
            Set<String> said = new TreeSet<String>();
            for (String line : said(p.log)) {
                Matcher m = Pattern.compile(
                                "(\\d+): \\[crm\\] (\\w+)\\." + alike + " here and itemNo( on line \\d+)? differ")
                        .matcher(line);
                assertTrue(m.lookingAt(), line);
                assertTrue(said.add(m.group(2)), "twice: " + line);
                String at = model.get(Integer.parseInt(m.group(1)) - 1);
                assertTrue(at.startsWith("      " + alike + ": "), line + " is at " + at);
            }
            assertEquals(String.join("\n", have), String.join("\n", said));
            // Both answers are in it: a text of a template, and one the DTO leaves out.
            boolean oneInKotlin = "ItemNo".equals(alike);
            assertEquals("java".equals(language) || oneInKotlin, have.contains("KindACard"), have.toString());
            assertTrue(without.contains("KindALeft") && without.contains("KindAPart"), without.toString());
            assertTrue(without.contains("KindCCard"), without.toString());
            // A class and its parent have one getter for name and Name, and two for itemNo and itemno.
            assertEquals(oneInKotlin, have.contains("KindAChild"), have.toString());
        }
    }

    /** What the mode has no column for, or cannot search by, stops its build. */
    private static boolean isWritten(String kind, String mode) {
        if (kind.contains("@ManyToMany") || kind.contains("@transient")) return "jpa".equals(mode);
        if (kind.contains("List<string>")) return !"mybatis".equals(mode);
        return !kind.contains("@encrypt") || !"mongo".equals(mode);
    }

    /** Whether the class has two fields that have one getter between them, itself or with the class it extends. */
    private static boolean hasBoth(GeneratedProject p, String name, String one, String two) throws Exception {
        String source = p.file(name);
        boolean kotlin = !source.contains("lombok");
        List<String> own = fields(source, kotlin);
        assertTrue(own.contains(two), name + " has no " + two + "\n" + source);
        boolean firstLetter = one.substring(1).equals(two.substring(1));
        if (own.contains(one)) return firstLetter || !kotlin;
        Matcher parent = Pattern.compile("class " + name + "\\s*(?:extends|:)\\s*(\\w+Parent)\\b")
                .matcher(source);
        return firstLetter
                && parent.find()
                && fields(p.file(parent.group(1)), kotlin).contains(one);
    }

    private static List<String> fields(String source, boolean kotlin) {
        Matcher m = Pattern.compile(
                        kotlin
                                ? "(?m)^    (?:open |override )*va[rl] (\\w+) *:"
                                : "(?m)^\\s+private (?!static)[\\w.<>?, ]+ (\\w+)\\s*(?:=[^;]*)?;")
                .matcher(source);
        List<String> out = new ArrayList<String>();
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** Each once, at the line of the class's own field, with the place of the other. */
    @Test
    public void eachIsSaidOnceWithBothPlaces() throws Exception {
        String[] model = {
            "entity:",
            "  Base:",
            "    meta: entity @abstract",
            "    fields:",
            "      madeBy: string(5)",
            "      city: string(5)",
            "  Order:",
            "    meta: entity @dto @extend(Base) @table(orders)",
            "    fields:",
            "      orderId: long @id @sequence",
            "      itemNo: string(5)",
            "      itemno: string(5)",
            "      name: string(5)",
            "      Name: string(5)",
            "      madeby: string(5)",
            "    commands:",
            "      ship: { box: string(5), Box: string(5) }",
            // Two classes: Lombok writes a getter in each, and one of city and City overrides the other.
            "  Plain:",
            "    meta: entity @extend(Base)",
            "    fields:",
            "      plainId: long @id @sequence",
            "      madeby: string(5)",
            "      City: string(5)",
            "  Shelf:",
            "    meta: entity @table(shelves)",
            "    fields:",
            "      shelfId: long @id @sequence",
            "      place: string(5)",
            "  Rack:",
            "    meta: entity @table(racks)",
            "    fields:",
            "      rackId: long @id @sequence",
            "      Place: string(5)",
            "dto:",
            "  View:",
            "    meta: dto @template(crm:Order)",
            "    fields:",
            "      ORDERID: long",
            "  Both:",
            "    meta: dto @template(Shelf[place], Rack[Place])",
            "    fields:",
            "      more: string(5)",
            "enumeration:",
            "  Kind:",
            "    fields:",
            "      code: string(5)",
            "      Code: string(5)",
            "    enum:",
            "      OPEN: O, P",
            "      Open: C, D"
        };
        String text = String.join("\n", model) + "\n";
        // Of the first letter: in Kotlin too.
        List<String> first = Arrays.asList(
                "14: [crm] Order.Name here and name on line 13" + RENAME,
                "17: [crm] OrderShipCommand.Box here and box on line 17" + RENAME,
                "23: [crm] Plain.City here and city on line 6" + RENAME,
                "39: [crm] Both.place on line 28 and Place on line 33" + ONE_GETTER + "leave one out (Place: --)",
                "47: [crm] Kind.Code here and code on line 46" + RENAME);
        List<String> java = new ArrayList<String>(first);
        java.add("12: [crm] Order.itemno here and itemNo on line 11" + RENAME);
        java.add("15: [crm] Order.madeby here and madeBy on line 5" + RENAME);
        java.add("38: [crm] View.ORDERID here and orderId on line 10" + RENAME);
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", text)) {
            assertSaid(java, p.log);
        }
        try (GeneratedProject p = GeneratedProject.of("layered", "kotlin", "jpa", "3", "", text)) {
            assertSaid(first, p.log);
        }
        try (GeneratedProject p = GeneratedProject.of("layered", "typescript", "jpa", "3", "", text)) {
            assertSaid(Collections.<String>emptyList(), p.log);
        }
    }

    private static void assertSaid(List<String> expected, String log) {
        List<String> all = new ArrayList<String>(expected);
        List<String> said = said(log);
        Collections.sort(all);
        Collections.sort(said);
        assertEquals(String.join("\n", all), String.join("\n", said), log);
    }

    /** The warnings of two fields in the log, without the file in front. */
    private static List<String> said(String log) {
        List<String> out = new ArrayList<String>();
        for (String line : log.split("\r?\n")) {
            String text = line.replaceAll("\u001B\\[\\d+m", "").trim();
            if (!text.contains(ONE_GETTER.trim())) continue;
            assertTrue(text.startsWith(FILE), text);
            out.add(text.substring(FILE.length()));
        }
        return out;
    }
}
