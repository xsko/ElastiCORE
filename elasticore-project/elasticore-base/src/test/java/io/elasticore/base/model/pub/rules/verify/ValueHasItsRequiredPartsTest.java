package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A value object a request makes, or puts in the place of the one a row has, is stored with each part it has to have or
 * not at all: sent whole, on an update too, or made of the parts a layered DTO holds under names of its own.
 */
public class ValueHasItsRequiredPartsTest {

    private static final String CHECK =
            "io.elasticore.springboot3.validation.BeanValidation.validateHeld(from, \"home\")";
    private static final String REFUSED =
            "io.elasticore.springboot3.validation.BadRequestException(\"value.part-required\", \"{0} is required\", ";

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    /** A value with a required part beside optional ones; {@code meta} and {@code parts} of it, and the sale's DTO. */
    private static String model(String meta, String[] parts, String... dto) {
        String out = lines(
                "entity:", "  Spot:", "    meta: entity @embeddable" + meta, "    fields:", "      city: string(30)");
        for (String part : parts) out += "      " + part + "\n";
        out += lines(
                "  Sale:",
                "    meta: entity @root @editable @dto @expose(20)",
                "    fields:",
                "      saleId: long @id @sequence",
                "      name: string(9)",
                "      home: Spot @embedded(home)");
        if (dto.length == 0) return out;
        out += lines("dto:", "  SaleDTO:", "    meta: dto @template(Sale)", "    fields:");
        for (String field : dto) out += "      " + field + "\n";
        return out;
    }

    private static final String[] LOT = {"lot: string(9)!"};
    private static final String CITY = "homeCity: string(30) @ref(home.city)";
    private static final String NO = "homeLot: string(9) @ref(home.lot)";

    @ParameterizedTest
    @CsvSource({
        "ddd, java, jpa",
        "hexagonal, java, jpa",
        "hexagonal, kotlin, jpa",
        "layered, java, mybatis",
        "layered, kotlin, mybatis",
        "hexagonal, java, mybatis",
        "layered, java, mongo",
        "hexagonal, kotlin, mongo"
    })
    @DisplayName("a value the DTO carries as it is replaces the row's: it is checked before each write of it")
    public void replacedWhole(String architecture, String language, String mode) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model("", LOT))) {
            String mapper = p.file("CrmMapper");
            boolean kotlin = "kotlin".equals(language);
            String set = kotlin ? "setVal(from.home, " : "setVal(from.getHome(), ";
            String enabled = "        if(c==null || c.fd(\"home\").checkEnable())\n";
            String checked = enabled + "            " + CHECK + (kotlin ? "\n" : ";\n") + enabled + "        " + set;
            // Each write into the row, which JPA has a second one of, with the EntityManager.
            String written =
                    mapper.substring(mapper.indexOf(kotlin ? "fun mapping(from: SaleDTO" : "mapping(SaleDTO from"));
            assertEquals("jpa".equals(mode) ? 2 : 1, count(written, checked), mapper);
            assertEquals(count(written, set), count(written, checked), mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    @DisplayName("layered JPA writes a value into the row's own, and checks it where the row has none")
    public void mergedIntoTheRowsOwn(String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model(" @dto", LOT))) {
            String mapper = p.file("CrmMapper");
            String made = "kotlin".equals(language)
                    ? "                if(to.home == null){\n                    " + CHECK
                            + "\n                    to.home = Spot()\n"
                    : "                if(to.getHome() == null){\n                    " + CHECK
                            + ";\n                    to.setHome(new Spot());\n";
            assertEquals(2, count(mapper, made), mapper);
            assertEquals(2, count(mapper, CHECK), mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({"jpa", "mybatis", "mongo"})
    @DisplayName(
            "a value the parts of the DTO make: whether there was none is kept before the first, and asked after the last")
    public void madeOfParts(String mode) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", model("", LOT, CITY, NO))) {
            String mapper = p.file("CrmMapper");
            int before = mapper.indexOf(
                    "        boolean madeHome = to.getHome() == null;\n        if(hasValue(from.getHomeCity())){\n");
            int last = mapper.indexOf("            to.getHome().setLot(from.getHomeLot());\n", before);
            int after = mapper.indexOf(
                    "        if(madeHome && to.getHome() != null && to.getHome().getLot() == null)\n            throw new "
                            + REFUSED + "\"homeLot\");\n",
                    last);
            assertTrue(before >= 0 && before < last && last < after, mapper);
            assertEquals("jpa".equals(mode) ? 2 : 1, count(mapper, "boolean madeHome ="), mapper);
            assertTrue(p.named("crm-messages.properties").contains("value.part-required={0} is required\n"));
        }
        // The DTO has no name for the part: it is said by its path.
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", mode, "", model("", LOT, CITY))) {
            String mapper = p.file("CrmMapper");
            assertTrue(mapper.contains("        val madeHome = to.home == null\n"), mapper);
            assertTrue(
                    mapper.contains(
                            "        if(madeHome && to.home != null && to.home?.lot == null)\n            throw "
                                    + REFUSED + "\"home.lot\")\n"),
                    mapper);
        }
    }

    @Test
    @DisplayName("a value inside the value is asked for by itself, each getter on the way first")
    public void aValueInsideTheValue() throws Exception {
        String model = model("", new String[] {"pin: Pin @embedded(pin)"}, "homeTel: string(9) @ref(home.pin.tel)")
                .replace(
                        "entity:\n",
                        "entity:\n  Pin:\n    meta: entity @embeddable\n    fields:\n      tel: string(9)\n      ext: string(9)!\n");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String mapper = p.file("CrmMapper");
            assertTrue(
                    mapper.contains(
                            "        boolean madeHomePin = to.getHome() == null || to.getHome().getPin() == null;\n"),
                    mapper);
            assertTrue(
                    mapper.contains("        if(madeHomePin && to.getHome() != null && to.getHome().getPin() != null"
                            + " && to.getHome().getPin().getExt() == null)\n            throw new " + REFUSED
                            + "\"home.pin.ext\");\n"),
                    mapper);
            // The value around it requires nothing of its own.
            assertFalse(mapper.contains("madeHome "), mapper);
        }
        // Sent whole, the part inside counts for the value.
        String sent = model.substring(0, model.indexOf("dto:\n"));
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", sent)) {
            assertEquals(2, count(p.file("CrmMapper"), CHECK), p.file("CrmMapper"));
        }
    }

    @Test
    @DisplayName("a value that requires nothing, or only what no request sends, is written as before")
    public void nothingRequired() throws Exception {
        List<String[]> parts = Arrays.asList(
                new String[] {"lot: string(9)"},
                new String[] {"lot: string(9)! @readonly"},
                new String[] {"lot: int! @primitive"});
        for (String[] part : parts) {
            for (String mode : new String[] {"jpa", "mybatis"}) {
                try (GeneratedProject p =
                        GeneratedProject.ok("layered", "java", mode, "", model(" @dto", part, CITY))) {
                    String mapper = p.file("CrmMapper");
                    assertFalse(
                            mapper.contains("validateHeld") || mapper.contains("madeHome"), part[0] + "\n" + mapper);
                    assertTrue(mapper.contains("to.getHome().setCity(from.getHomeCity());"), mapper);
                }
            }
        }
    }

    @Test
    @DisplayName(
            "a part the server sets is not asked for where the DTO carries the value, nor one a create does not read")
    public void notARequestsToSend() throws Exception {
        String[] parts = {"lot: string(9)! @readonly", "mark: string(9) @notblank @noinput", "no: string(9)!"};
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model("", parts))) {
            assertFalse(p.annotations("Spot", "lot").toString().contains("NotNull"), p.file("Spot"));
            assertFalse(p.annotations("Spot", "mark").toString().contains("NotBlank"), p.file("Spot"));
            assertTrue(p.annotations("Spot", "no").toString().contains("NotNull"), p.file("Spot"));
        }
        String[] viewed = {"lot: string(9)! @view(update,read)", "no: string(9)! @view(create,read)"};
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "jpa", "", model(" @dto @jsonview", viewed, CITY))) {
            String mapper = p.file("CrmMapper");
            assertTrue(mapper.contains("to.getHome().getNo() == null)"), mapper);
            assertFalse(mapper.contains("to.getHome().getLot() == null)"), mapper);
        }
    }

    @Test
    @DisplayName("the 2.x-compatible output asks for nothing more than 2.x")
    public void compatible() throws Exception {
        try (GeneratedProject p = GeneratedProject.compatible(model(" @dto", LOT, CITY, NO))) {
            String mapper = p.file("CrmMapper");
            assertFalse(mapper.contains("validateHeld") || mapper.contains("madeHome"), mapper);
        }
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) n++;
        return n;
    }
}
