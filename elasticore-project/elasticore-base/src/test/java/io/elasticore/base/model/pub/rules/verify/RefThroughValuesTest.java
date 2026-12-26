package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A DTO field that reads a part of a value object: @ref(home.fee), of a value inside it, @ref(box.pin.tel), and of a
 * related row's, @ref(buyer.place.city). The mapper read the second part of any path, so a longer one did not compile.
 */
public class RefThroughValuesTest {

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private static final String VALUES = lines(
            "entity:",
            "  Spot:",
            "    meta: entity @embeddable",
            "    fields:",
            "      city: string(30)",
            "      fee: money(12.2)",
            "  Pin:",
            "    meta: entity @embeddable",
            "    fields:",
            "      tel: string(20)",
            "  Box:",
            "    meta: entity @embeddable",
            "    fields:",
            "      pin: Pin @embedded(pin)",
            "  Firm:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      firmId: long @id @sequence",
            "      name: string(9)",
            "      secret: string(60) @password",
            "  Buyer:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      title: string(9)",
            "      place: Spot @embedded(place)",
            "      firm: Firm @ManyToOne",
            "  Sale:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      home: Spot @embedded(home)",
            "      buyer: Buyer @ManyToOne");

    /** A value inside a value, which MyBatis does not write. */
    private static final String BOXED = VALUES + "      box: Box @embedded(box)\n";

    private static String dto(String meta, String... fields) {
        StringBuilder sb = new StringBuilder("dto:\n  ").append(meta).append("\n    fields:\n");
        for (String f : fields) sb.append("      ").append(f).append('\n');
        return sb.toString();
    }

    private static final String ROW = "SaleRowDTO:\n    meta: dto @searchResult(Sale)";
    private static final String OWN = "SaleDTO:\n    meta: dto @template(Sale)";

    private static final String FEE = "homeFee: money(12.2) @ref(home.fee)";
    private static final String CITY = "buyerCity: string(30) @ref(buyer.place.city)";
    private static final String TEL = "pinTel: string(20) @ref(box.pin.tel)";

    /** The mapper's method that begins with the signature. */
    private static String method(GeneratedProject p, String signature) throws Exception {
        String mapper = p.file("CrmMapper");
        int at = mapper.indexOf(signature);
        assertTrue(at >= 0, signature + "\n" + mapper);
        return mapper.substring(at, mapper.indexOf("\n    }", at));
    }

    private static void has(String source, String line) {
        assertTrue(source.contains(line), line + "\n" + source);
    }

    @ParameterizedTest
    @CsvSource({
        "layered, jpa",
        "ddd, jpa",
        "hexagonal, jpa",
        "hexagonal, mongo",
        "layered, mybatis",
        "hexagonal, mybatis"
    })
    @DisplayName("Java: the value is read through each part of the path, where each is there")
    public void readInJava(String architecture, String mode) throws Exception {
        boolean boxed = !"mybatis".equals(mode);
        String model = boxed ? BOXED + dto(ROW, FEE, CITY, TEL) : VALUES + dto(ROW, FEE, CITY);
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", model)) {
            String read = method(
                    p, "public static void mapping(Sale from, SaleRowDTO to, boolean isSkipNull, MappingContext c)");
            has(read, "        if(hasValue(from.getHome()))\n            to.setHomeFee(from.getHome().getFee());\n");
            has(
                    read,
                    "        if(hasValue(from.getBuyer()) && hasValue(from.getBuyer().getPlace()))\n"
                            + "            to.setBuyerCity(from.getBuyer().getPlace().getCity());\n");
            if (boxed) {
                has(
                        read,
                        "        if(hasValue(from.getBox()) && hasValue(from.getBox().getPin()))\n"
                                + "            to.setPinTel(from.getBox().getPin().getTel());\n");
            }
        }
    }

    @Test
    @DisplayName("Kotlin: the same")
    public void readInKotlin() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", "", BOXED + dto(ROW, CITY, TEL))) {
            String mapper = p.file("CrmMapper");
            has(mapper, "to.pinTel = from.box?.pin?.tel");
            has(mapper, "to.buyerCity = from.buyer?.place?.city");
        }
    }

    @ParameterizedTest
    @CsvSource({"jpa", "mybatis", "mongo"})
    @DisplayName("layered: a part a request sends is written, into a new value where the row has none")
    public void written(String mode) throws Exception {
        boolean boxed = !"mybatis".equals(mode);
        String model = boxed ? BOXED + dto(OWN, FEE, CITY, TEL) : VALUES + dto(OWN, FEE, CITY);
        // The buyer's own DTO has the place where a Spot has one.
        model = model.replace(
                "  Spot:\n    meta: entity @embeddable\n", "  Spot:\n    meta: entity @embeddable @dto\n");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", model)) {
            String write = method(
                    p, "public static void mapping(SaleDTO from, Sale to, boolean isSkipNull, MappingContext c)");
            has(
                    write,
                    "        if(hasValue(from.getHomeFee())){\n"
                            + "            if(to.getHome() == null) to.setHome(new Spot());\n"
                            + "            to.getHome().setFee(from.getHomeFee());\n"
                            + "        }");
            if ("jpa".equals(mode)) {
                // A related row there is none of is not made up.
                has(
                        write,
                        "        if(buyerKept && hasValue(from.getBuyerCity()) && hasValue(to.getBuyer())){\n"
                                + "            if(to.getBuyer().getPlace() == null) to.getBuyer().setPlace(new Spot());\n"
                                + "            to.getBuyer().getPlace().setCity(from.getBuyerCity());\n"
                                + "        }\n");
            } else {
                // The update of a sale writes no buyer there.
                assertFalse(write.contains("from.getBuyerCity()"), write);
            }
            if (boxed) {
                has(
                        write,
                        "            if(to.getBox() == null) to.setBox(new Box());\n"
                                + "            if(to.getBox().getPin() == null) to.getBox().setPin(new Pin());\n"
                                + "            to.getBox().getPin().setTel(from.getPinTel());\n");
            }
        }
    }

    @Test
    @DisplayName("what the server sets is read alone: a part of the value, and the value")
    public void whatTheServerSets() throws Exception {
        String[] models = {
            BOXED.replace("      tel: string(20)\n", "      tel: string(20) @readonly\n"),
            BOXED.replace("      pin: Pin @embedded(pin)\n", "      pin: Pin @embedded(pin) @readonly\n"),
            BOXED.replace("      box: Box @embedded(box)\n", "      box: Box @embedded(box) @readonly\n")
        };
        for (String model : models) {
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model + dto(OWN, FEE, TEL))) {
                String mapper = p.file("CrmMapper");
                has(mapper, "to.setPinTel(from.getBox().getPin().getTel());");
                assertFalse(mapper.contains("from.getPinTel()"), mapper);
                has(mapper, "to.getHome().setFee(from.getHomeFee());");
            }
        }
    }

    @Test
    @DisplayName("layered Kotlin: the same, and a masked part sent back as it was shown is kept")
    public void writtenInKotlin() throws Exception {
        String masked = "pinTel: string(20) @ref(box.pin.tel) @dto:io.elasticore.springboot3.mask.Mask(MaskType.PHONE)";
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", "", BOXED + dto(OWN, FEE, TEL))) {
            String mapper = p.file("CrmMapper");
            has(mapper, "if(to.home == null) to.home = Spot()");
            has(mapper, "to.home?.fee = from.homeFee");
            has(mapper, "if(to.box?.pin == null) to.box?.pin = Pin()");
            has(mapper, "to.box?.pin?.tel = from.pinTel");
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", BOXED + dto(OWN, masked))) {
            String mapper = p.file("CrmMapper");
            has(mapper, "            if(!(to.getBox().getPin().getTel() != null && ");
            has(mapper, ".equals(from.getPinTel()))) to.getBox().getPin().setTel(from.getPinTel());\n");
        }
    }

    @ParameterizedTest
    @CsvSource({"ddd, java, jpa", "hexagonal, java, mybatis", "hexagonal, kotlin, jpa"})
    @DisplayName("ddd and hexagonal: a value object is replaced whole, so its part in the DTO is read alone")
    public void readOnlyInADomainModel(String architecture, String language, String mode) throws Exception {
        String model = "mybatis".equals(mode) ? VALUES + dto(OWN, FEE, CITY) : BOXED + dto(OWN, FEE, CITY, TEL);
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model)) {
            String mapper = p.file("CrmMapper");
            assertFalse(mapper.contains("from.getHomeFee()") || mapper.contains("from.homeFee"), mapper);
            assertFalse(mapper.contains("from.getBuyerCity()") || mapper.contains("from.buyerCity"), mapper);
            assertFalse(mapper.contains("from.getPinTel()") || mapper.contains("from.pinTel"), mapper);
        }
    }

    @Test
    @DisplayName("through a second row: read over JPA, never written, refused under MyBatis, which reads its key alone")
    public void aSecondRow() throws Exception {
        String firm = "firmName: string(9) @ref(buyer.firm.name)";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", VALUES + dto(OWN, firm))) {
            String mapper = p.file("CrmMapper");
            has(mapper, "to.setFirmName(from.getBuyer().getFirm().getName());");
            assertFalse(mapper.contains("from.getFirmName()"), mapper);
        }
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "mybatis", "3", "", VALUES + dto(ROW, firm))) {
            assertEquals(1, p.code, p.log);
            assertTrue(
                    p.failures
                            .toString()
                            .contains(
                                    "SaleRowDTO.firmName @ref(buyer.firm.name): mode: mybatis reads a joined row with its"
                                            + " own values and value objects, and the rows it points at by their keys alone - read"
                                            + " Firm of a row Sale points at itself"),
                    p.failures.toString());
        }
        // Its key comes with the joined row.
        try (GeneratedProject p = GeneratedProject.ok(
                "layered", "java", "mybatis", "", VALUES + dto(ROW, "firm: long @ref(buyer.firm.firmId)"))) {
            has(p.file("CrmMapper"), "to.setFirm(from.getBuyer().getFirm().getFirmId());");
        }
        // A password is left out however far the path goes.
        try (GeneratedProject p = GeneratedProject.ok(
                "layered", "java", "jpa", "", VALUES + dto(OWN, "secret: string(60) @ref(buyer.firm.secret)"))) {
            assertFalse(p.file("SaleDTO").contains(" secret;"), p.file("SaleDTO"));
            assertFalse(p.file("CrmMapper").contains("getFirm().getSecret()"), p.file("CrmMapper"));
            assertTrue(p.log.contains("@ref(buyer.firm.secret) reads a @password"), p.log);
        }
    }

    @Test
    @DisplayName("the guide's own example: what a constant of a related row's enumeration says")
    public void aFieldOfAnEnumeration() throws Exception {
        String model = lines(
                        "enumeration:",
                        "  Grade:",
                        "    meta: enumeration",
                        "    fields:",
                        "      code: string(1)",
                        "      label: string(20)",
                        "    enum:",
                        "      GOLD: G, Gold card",
                        "      PLAIN: P, No card")
                + VALUES.replace("      title: string(9)\n", "      title: string(9)\n      grade: Grade\n")
                + dto(OWN, "gradeLabel: string(20) @ref(buyer.grade.label)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", model)) {
            String mapper = p.file("CrmMapper");
            has(
                    mapper,
                    "        if(hasValue(from.getBuyer()) && hasValue(from.getBuyer().getGrade()))\n"
                            + "            to.setGradeLabel(from.getBuyer().getGrade().getLabel());\n");
            assertFalse(mapper.contains("from.getGradeLabel()"), mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, jpa, true", "layered, mybatis, false", "hexagonal, jpa, false"})
    @DisplayName("a whole value object at the end goes through its own DTO where the DTOs carry that")
    public void wholeValue(String architecture, String mode, boolean itsDto) throws Exception {
        String model =
                VALUES.replace("  Spot:\n    meta: entity @embeddable", "  Spot:\n    meta: entity @embeddable @dto")
                        + dto(OWN, "where: Spot @ref(buyer.place)", "here: Spot @ref(home)");
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", mode, "", model)) {
            has(p.file("SaleDTO"), itsDto ? "private SpotDTO where;" : "private Spot where;");
            String through = itsDto ? "toDTO(%s,c!=null?c.forValue():null)" : "%s";
            has(
                    method(
                            p,
                            "public static void mapping(Sale from, SaleDTO to, boolean isSkipNull, MappingContext c)"),
                    "to.setWhere(" + String.format(through, "from.getBuyer().getPlace()") + ");");
            // Over MyBatis the DTO has the value itself, and nothing sent of it is in the statement of this row.
            if ("mybatis".equals(mode)) return;
            String back = method(
                    p, "public static void mapping(SaleDTO from, Sale to, boolean isSkipNull, MappingContext c)");
            assertFalse(back.contains("getWhere"), back);
        }
    }

    @Test
    @DisplayName("the 2.x-compatible output is what 2.x writes")
    public void compatible() throws Exception {
        try (GeneratedProject p = GeneratedProject.compatible(BOXED + dto(OWN, FEE, TEL))) {
            String mapper = p.file("CrmMapper");
            has(mapper, "to.setPinTel(from.getBox().getPin());");
            has(
                    mapper,
                    "        if(hasValue(from.getHomeFee()) && hasValue(to.getHome()))\n"
                            + "            to.getHome().setFee(from.getHomeFee());\n");
        }
    }
}
