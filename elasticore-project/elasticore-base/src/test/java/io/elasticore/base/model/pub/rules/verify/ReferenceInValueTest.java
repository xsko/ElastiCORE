package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What a value object says of the entity it refers to, where an answer holds the value itself. */
public class ReferenceInValueTest {

    private static final String CONFIG = String.join(
            "\n",
            "    annotations:",
            "      maskphone: \"@dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.PHONE)\"",
            "      written: \"@dto:com.fasterxml.jackson.databind.annotation.JsonSerialize(using = com.acme.Own.class)\"",
            "      short: \"@dto:jakarta.validation.constraints.Size(max = 5)\"",
            "");

    /** Each of the marks that leave a field out of the answers, show it otherwise or guard it. */
    private static final List<String> MARKS = Arrays.asList(
            "@writeonly",
            "@nooutput",
            "@password",
            "@jsonignore",
            "@view(cu)",
            "@env:maskphone",
            "@env:written",
            "@encrypt",
            "@access(admin)",
            "@readonly @writeonly",
            "@json(other) @nooutput");

    /** And of those that leave it as it is. */
    private static final List<String> OPEN = Arrays.asList(
            "", "@readonly", "@noinput", "@view(r)", "@json(other)", "@updatable(false)", "@search(eq)", "@env:short");

    private static String fields(String prefix, List<String> marks) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < marks.size(); i++)
            out.append(String.format("      %s%d: string(200) %s%n", prefix, i, marks.get(i)));
        return out.toString().replace("\r\n", "\n");
    }

    private static String names(String prefix, List<String> marks) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < marks.size(); i++) out.append(" ").append(prefix).append(i);
        return out.toString();
    }

    private static String model(String clerkLine, String clerkKey, String more) {
        return String.join(
                "\n",
                "entity:",
                "  Person:",
                "    meta: entity @abstract",
                "    fields:",
                fields("hiddenAbove", MARKS) + fields("openAbove", OPEN),
                "  Badge:",
                "    meta: entity @embeddable",
                "    fields:",
                fields("part", OPEN),
                "  Desk:",
                "    meta: entity @embeddable",
                "    fields:",
                "      floor: string(9)",
                "      drawer: string(9) @writeonly",
                "  Clerk:",
                "    meta: entity @root @editable @dto @jsonview @extend(Person) @expose(20)" + clerkLine,
                "    fields:",
                "      clerkId: long @id @sequence" + clerkKey,
                fields("hidden", MARKS) + fields("open", OPEN) + "      tags: List<String>",
                "      aName: string(20)",
                "      badge: Badge @embedded(badge)",
                "      desk: Desk @embedded(desk)",
                "      boss: Clerk @ManyToOne",
                "      chief: Clerk @ManyToOne @writeonly",
                "  Frame:",
                "    meta: entity @abstract",
                "    fields:",
                "      owner: Clerk @ManyToOne",
                "  Place:",
                "    meta: entity @embeddable @extend(Frame)",
                "    fields:",
                "      city: string(20)",
                "      clerk: Clerk @ManyToOne",
                "      kept: Clerk @ManyToOne @jsonignore",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      home: Place @embedded(home)",
                more,
                "");
    }

    private static TreeSet<String> words(String text) {
        return new TreeSet<String>(
                Arrays.asList(text.replaceAll("[ ,\"]+", " ").trim().split(" ")));
    }

    private static TreeSet<String> included(String line) {
        assertTrue(line.contains("JsonIncludeProperties("), line);
        return words(line.replaceAll("^.*JsonIncludeProperties\\(\\{?|\\}?\\)$", ""));
    }

    private static String above(String file, String declaration) {
        String[] lines = file.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].trim().startsWith(declaration)) continue;
            for (int j = i - 1; j >= 0 && !lines[j].trim().isEmpty(); j--)
                if (lines[j].contains("JsonIncludeProperties")) return lines[j].trim();
        }
        return "";
    }

    @ParameterizedTest
    @CsvSource({"hexagonal,java,jpa", "ddd,kotlin,jpa", "layered,java,mongo", "hexagonal,kotlin,mongo"})
    @DisplayName("it names the entity's key and its plain fields, its own and those it inherits, and no other")
    public void theKeyAndThePlainFields(String architecture, String language, String mode) throws Exception {
        // MongoDB has no @encrypt column; it stops the build by itself.
        String model = model("", "", "");
        if ("mongo".equals(mode)) model = model.replace("@encrypt", "@writeonly");
        TreeSet<String> expected = words("clerkId aName aname badge" + names("open", OPEN) + names("openAbove", OPEN));
        // The id a domain model has beside a relation, which the entity's own API answers too.
        if (!"layered".equals(architecture)) expected.add("bossClerkId");
        boolean kotlin = "kotlin".equals(language);
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, CONFIG, model)) {
            String place = p.file("Place");
            assertEquals(expected, included(above(place, kotlin ? "var clerk" : "private Clerk clerk")), place);
            // One the value takes over from an @abstract class says so on what it overrides.
            assertEquals(
                    expected, included(above(place, kotlin ? "override var owner" : "public Clerk getOwner()")), place);
            assertEquals(2, place.split("JsonIncludeProperties\\(", -1).length - 1, place);
            assertTrue(place.contains("import com.fasterxml.jackson.annotation.JsonIncludeProperties"), place);
            // The entity itself says nothing: its DTO is what its own API answers.
            assertFalse(p.file("Clerk").contains("JsonIncludeProperties"), p.file("Clerk"));
        }
    }

    @Test
    @DisplayName("what the entity's own DTO leaves out or marks is out too")
    public void asTheEntitysDtoShowsIt() throws Exception {
        String dto = String.join(
                "\n",
                "dto:",
                "  ClerkDTO:",
                "    meta: dto @template(Clerk)",
                "    fields:",
                "      open0: --",
                "      open1: string(200) @writeonly",
                "      open2: string(200) @env:maskphone",
                "      open3: string(200)");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", CONFIG, model("", "", dto))) {
            TreeSet<String> names = included(above(p.file("Place"), "private Clerk clerk"));
            for (String out : new String[] {"open0", "open1", "open2"}) assertFalse(names.contains(out), names + out);
            assertTrue(names.contains("open3") && names.contains("open4"), names.toString());
        }
    }

    @ParameterizedTest
    @CsvSource({"@access(read=user)", "@owner(open0)"})
    @DisplayName("of an entity with a guard on its line, the key alone")
    public void theKeyOfAGuardedEntity(String guard) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", CONFIG, model(" " + guard, "", ""))) {
            assertEquals(words("clerkId"), included(above(p.file("Place"), "private Clerk clerk")));
        }
    }

    @ParameterizedTest
    @CsvSource({"@writeonly", "@jsonignore", "@view(cu)"})
    @DisplayName("a key no answer shows stops the build: the reference would say nothing")
    public void aHiddenKeyStopsTheBuild(String mark) throws Exception {
        try (GuardedModel m = new GuardedModel().domain("shop", "jpa", CONFIG, model("", " " + mark, ""))) {
            String log = m.refused("hexagonal", "java");
            assertTrue(
                    log.contains("[shop] Place.clerk: a DTO carries a value object whole, and says which Clerk"), log);
            assertTrue(log.contains("no answer shows Clerk.clerkId as it is"), log);
            assertFalse(log.contains("Place.kept"), log);
        }
    }

    /** The row a key names by an enumeration has no id beside it in a domain model: no mark keeps it back. */
    @Test
    public void aKeyThatIsARelationIsSaid() throws Exception {
        String model = "entity:\n" + KeyKindsTest.KEYED_BY
                + String.join(
                        "\n",
                        "  Line:",
                        "    meta: entity @root",
                        "    fields:",
                        "      grade: Grade @id @ManyToOne",
                        "      seq: int @id",
                        "  Place:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      line: Line @ManyToOne",
                        "  Loan:",
                        "    meta: entity @root @editable @expose(20)",
                        "    fields:",
                        "      loanId: long @id @sequence",
                        "      place: Place @embedded",
                        "")
                + KeyKindsTest.LEVELS.substring(KeyKindsTest.LEVELS.indexOf("enumeration:"));
        for (String architecture : new String[] {"ddd", "hexagonal"}) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", model)) {
                assertTrue(p.log.contains("no answer shows Line.grade as it is"), p.log);
            }
        }
    }

    /** A port's type is what was written: an entity there is sent with all it has, which is said and nothing more. */
    @Test
    public void anEntityInAPortIsSaid() throws Exception {
        String port = String.join(
                "\n",
                "  Shelf:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      shelfId: long @id @sequence",
                "      badge: Badge @embedded(badge)",
                "      clerk: Clerk @ManyToOne",
                "port:",
                "  Mail:",
                "    meta: http @url(\"http://127.0.0.1:1\")",
                "    methods:",
                "      send:",
                "        meta: method @post(\"/mail\")",
                "        params:",
                "          body: Clerk @body",
                "        return: List<Clerk>",
                "      open:",
                "        meta: method @post(\"/open\")",
                "        params:",
                "          body: Shelf @body",
                "        return: Place");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", CONFIG, model("", "", port))) {
            String kept = names("hidden", MARKS).trim().replace(" ", ", ");
            assertTrue(p.log.contains("[elcore3] crm.Mail.send sends Clerk, the entity itself, with "), p.log);
            assertTrue(p.log.contains("crm.Mail.send reads its answer into Clerk, the entity itself, with "), p.log);
            assertTrue(p.log.contains(kept) && p.log.contains("desk"), p.log);
            assertFalse(p.log.contains("crm.Mail.open"), p.log);
        }
    }
}
