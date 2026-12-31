package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * What marks and annotations of Jackson's say of a field together, the class says in one annotation: two of a kind do not
 * compile. That the JSON is read and written so is EveryMarkTest's (elasticore-behavior).
 */
class OneJsonAnnotationTest {

    private static final String J = "@dto:com.fasterxml.jackson.annotation.";
    private static final String ACCESS = "com.fasterxml.jackson.annotation.JsonProperty.Access.";
    private static final String CONFIG = "    annotations:\n      hide: \"" + J + "JsonIgnore\"\n";

    /** What is written on the field, and the one annotation it comes to; empty for none. */
    private static final Map<String, String> SAID = new LinkedHashMap<>();

    static {
        String out = "access=JsonProperty.Access.READ_ONLY)";
        String in = "access=JsonProperty.Access.WRITE_ONLY)";
        SAID.put("", "");
        SAID.put("@readonly " + J + "JsonProperty(\"points\")", "@JsonProperty(value=\"points\", " + out);
        SAID.put("@readonly " + J + "JsonProperty(access = " + ACCESS + "READ_ONLY)", "@JsonProperty(" + out);
        SAID.put("@nooutput " + J + "JsonProperty(access = " + ACCESS + "READ_ONLY)", "@JsonIgnore");
        SAID.put("@noinput " + J + "JsonProperty(access = JsonProperty.Access.WRITE_ONLY)", "@JsonIgnore");
        SAID.put(
                "@writeonly " + J + "JsonProperty(value = \"x\", index = 3)",
                "@JsonProperty(value=\"x\", index=3, " + in);
        SAID.put(
                "@json(mine) " + J + "JsonProperty(access = " + ACCESS + "WRITE_ONLY)",
                "@JsonProperty(value=\"mine\", " + in);
        SAID.put("@json(mine) " + J + "JsonProperty(\"theirs\")", "@JsonProperty(\"mine\")");
        SAID.put("@jsonignore " + J + "JsonProperty(\"x\")", "@JsonIgnore");
        SAID.put("@jsonignore @env:hide", "@JsonIgnore");
        SAID.put("@jsonignore " + J + "JsonIgnore(false)", "@JsonIgnore");
        SAID.put("@readonly @env:hide", "@JsonIgnore");
        SAID.put("@env:hide", "@JsonIgnore");
        SAID.put(J + "JsonIgnore(value = false)", "@JsonIgnore(false)");
        SAID.put(J + "JsonProperty", "@JsonProperty");
        SAID.put(J + "JsonProperty(required = true)", "@JsonProperty(required=true)");
        SAID.put(
                J + "JsonProperty(access = " + ACCESS + "READ_WRITE)",
                "@JsonProperty(access=" + ACCESS + "READ_WRITE)");
        // Not Jackson's: as it is written.
        SAID.put("@readonly @dto:com.acme.JsonIgnore", "@JsonProperty(" + out + " @com.acme.JsonIgnore");
    }

    private static String fields(int indent) {
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (String said : SAID.keySet()) {
            for (int i = 0; i < indent; i++) out.append(' ');
            out.append('f').append(n++).append(": string(20) ").append(said).append('\n');
        }
        return out.toString();
    }

    private static final String MODEL = "entity:\n"
            + "  Base:\n    meta: entity @abstract\n    fields:\n"
            + fields(6).replaceAll("(?m)^( +)f", "$1up")
            + "  Buyer:\n    meta: entity @root @editable @extend(Base) @expose(20)\n    fields:\n"
            + "      buyerId: long @id @sequence\n"
            + fields(6)
            + "      place: Place @embedded(place)\n"
            + "  Place:\n    meta: entity @embeddable @dto\n    fields:\n"
            + fields(6)
            + "      kept: string(9) @readonly @entity:com.fasterxml.jackson.annotation.JsonProperty(\"k\")\n";

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "layered,java,mybatis",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,mybatis",
        "hexagonal,java,mongo"
    })
    void aFieldHasOneAnnotationForBoth(String architecture, String language, String mode) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, CONFIG, MODEL)) {
            // The DTO holds a value object as its DTO in layered JPA alone, and as itself elsewhere.
            String value = "layered".equals(architecture) && "jpa".equals(mode) ? "PlaceDTO" : "Place";
            assertEquals(expected("f"), said(p, "BuyerDTO", "f"));
            assertEquals(expected("up"), said(p, "BuyerDTO", "up"));
            // Of the lines for the DTO a value's own class has Jackson's alone.
            String here = "Place".equals(value) ? expected("f").replace(" @com.acme.JsonIgnore", "") : expected("f");
            assertEquals(here, said(p, value, "f"));
            if ("Place".equals(value)) {
                assertEquals(
                        "@JsonProperty(value=\"k\", access=JsonProperty.Access.READ_ONLY)", json(p, "Place", "kept"));
            }
        }
    }

    /** Jackson 2 calls such a field by its accessor: the field gives that name. */
    @ParameterizedTest
    @CsvSource({"layered,java,3", "hexagonal,java,3", "layered,kotlin,3", "layered,java,4", "layered,kotlin,4"})
    void aFieldGivesTheNameOfItsAccessor(String architecture, String language, String boot) throws Exception {
        String model = "entity:\n  Buyer:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      buyerId: long @id @sequence\n      xPlain: string(9)\n      URL: string(9) @readonly\n"
                + "      URLOf: string(9)\n      aB: string(9) @jsonignore\n      cD: string(9) @json(named)\n"
                + "      x: string(9)\n      xy: string(9)\n";
        try (GeneratedProject p = GeneratedProject.of(architecture, language, "jpa", boot, "", model)) {
            assertEquals(0, p.code, p.log);
            boolean two = "3".equals(boot);
            boolean accessors = two && "kotlin".equals(language);
            String shown = "access=JsonProperty.Access.READ_ONLY";
            assertEquals(told(two ? "JsonProperty(\"xplain\")" : "", accessors), json(p, "BuyerDTO", "xPlain"));
            assertEquals(
                    told("JsonProperty(" + (two ? "value=\"url\", " : "") + shown + ")", accessors),
                    json(p, "BuyerDTO", "URL"));
            assertEquals(told(two ? "JsonProperty(\"urlof\")" : "", accessors), json(p, "BuyerDTO", "URLOf"));
            assertEquals(told("JsonIgnore", accessors), json(p, "BuyerDTO", "aB"));
            assertEquals(told("JsonProperty(\"named\")", "kotlin".equals(language)), json(p, "BuyerDTO", "cD"));
            assertEquals("", json(p, "BuyerDTO", "x") + json(p, "BuyerDTO", "xy"));
        }
    }

    /** On the field, and on the getter and the setter where each is told. */
    private static String told(String said, boolean accessors) {
        if (said.isEmpty()) return "";
        return "@" + said + (accessors ? " @get:" + said + " @set:" + said : "");
    }

    /** A value object has no setter for Lombok to copy the annotation to: its getter is written out with it. */
    @ParameterizedTest
    @CsvSource({"java,3", "java,4", "kotlin,3"})
    void theGetterOfAValueSaysItToo(String language, String boot) throws Exception {
        String model = "entity:\n  Frame:\n    meta: entity @abstract\n    fields:\n      zC: string(9) @writeonly\n"
                + "  Buyer:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      buyerId: long @id @sequence\n      place: Place @embedded\n"
                + "  Place:\n    meta: entity @embeddable @dto @extend(Frame)\n    fields:\n"
                + "      xC: string(9) @writeonly\n      yC: string(9) @jsonignore\n      plain: string(9) @writeonly\n"
                + "      wC: string(9) @json(named)\n      other: string(9) @json(given)\n";
        try (GeneratedProject p = GeneratedProject.of("hexagonal", language, "jpa", boot, "", model)) {
            assertEquals(0, p.code, p.log);
            String place = p.file("Place");
            String access = "access=JsonProperty.Access.WRITE_ONLY)";
            assertFalse(place.contains("get:get:") || place.contains("get:set:"), place);
            assertFalse(place.contains("String getPlain()") || place.contains("String getOther()"), place);
            if ("kotlin".equals(language)) {
                assertTrue(place.contains("@get:JsonProperty(value=\"xc\", " + access), place);
                assertTrue(place.contains("@get:JsonIgnore"), place);
                assertTrue(place.contains("@get:JsonProperty(value=\"zc\", " + access), place);
                return;
            }
            boolean two = "3".equals(boot);
            assertEquals(
                    two,
                    place.matches(
                            "(?s).*@JsonProperty\\(value=\"xc\", access=JsonProperty.Access.WRITE_ONLY\\)\\s+public String getXC\\(\\) \\{\\s+return xC;.*"),
                    place);
            assertEquals(two, place.matches("(?s).*@JsonIgnore\\s+public String getYC\\(\\) \\{.*"), place);
            assertTrue(place.contains("public String getZC()"), place);
            // A name of its own: Jackson 3 does not put the getter with the field either.
            assertTrue(
                    place.matches(
                            "(?s).*@JsonProperty\\(\"named\"\\)\\s+public String getWC\\(\\) \\{\\s+return wC;.*"),
                    place);
        }
    }

    private static String expected(String prefix) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> one : SAID.entrySet()) {
            out.add(prefix + out.size() + " " + one.getKey() + ": " + one.getValue());
        }
        return String.join("\n", out);
    }

    private static String said(GeneratedProject p, String className, String prefix) throws Exception {
        List<String> out = new ArrayList<>();
        for (String mark : SAID.keySet()) {
            String field = prefix + out.size();
            out.add(field + " " + mark + ": " + json(p, className, field));
        }
        return String.join("\n", out);
    }

    private static String json(GeneratedProject p, String className, String field) throws Exception {
        List<String> out = p.annotations(className, field);
        out.removeIf(line -> !line.contains("JsonProperty") && !line.contains("JsonIgnore"));
        return String.join(" ", out);
    }

    /** What the domain writes a request does not set, by whatever name the JSON has it. */
    @ParameterizedTest
    @CsvSource({"layered", "hexagonal"})
    void aFieldTheDomainWritesKeepsItsName(String architecture) throws Exception {
        String model =
                "enumeration:\n  Phase:\n    meta: enumeration\n    fields:\n      code: string(5)\n    enum:\n      OPEN: open\n      SHUT: shut\n"
                        + "entity:\n  Deal:\n    meta: entity @root @expose(20)\n    fields:\n"
                        + "      dealId: long @id @sequence\n"
                        + "      phase: Phase @json(st)\n"
                        + "      shutAt: datetime @stamp(SHUT) " + J + "JsonProperty(\"at\")\n"
                        + "      other: string(9) @json(ot) @behavior\n"
                        + "      name: string(9) @editable\n"
                        + "    states:\n      phase:\n        initial: OPEN\n        close: OPEN -> SHUT\n";
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", model)) {
            // A state that is sent moves nothing in layered, and is refused by the root elsewhere; there @behavior is
            // said.
            String[] one = "layered".equals(architecture) ? new String[] {"phase", "st"} : new String[] {"other", "ot"};
            String said = "@JsonProperty(value=\"" + one[1] + "\", access=JsonProperty.Access.READ_ONLY)";
            assertEquals(said, json(p, "DealDTO", one[0]));
            assertEquals(
                    "@JsonProperty(value=\"at\", access=JsonProperty.Access.READ_ONLY)", json(p, "DealDTO", "shutAt"));
        }
    }

    /** An entity's own class is in no answer: what the model hands to it stands there as written. */
    @Test
    void anEntityHasWhatIsWritten() throws Exception {
        String model =
                "entity:\n  Buyer:\n    meta: entity @expose(20)\n    fields:\n      buyerId: long @id @sequence\n"
                        + "      note: string(9) @readonly @entity:com.fasterxml.jackson.annotation.JsonIgnore\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertEquals("@com.fasterxml.jackson.annotation.JsonIgnore", json(p, "Buyer", "note"));
            assertEquals("@JsonProperty(access=JsonProperty.Access.READ_ONLY)", json(p, "BuyerDTO", "note"));
            assertTrue(p.file("BuyerDTO").contains("import com.fasterxml.jackson.annotation.JsonProperty;"));
        }
    }
}
