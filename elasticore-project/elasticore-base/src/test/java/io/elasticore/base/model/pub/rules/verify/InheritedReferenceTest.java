package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** A relation an {@code @abstract} class declares, under the rules that hold another root by its identity. */
class InheritedReferenceTest {

    private static final String BUYER = String.join(
            "\n",
            "entity:",
            "  Buyer:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      title: string(9)",
            "  Base:",
            "    meta: entity @abstract",
            "    fields:",
            "      buyer: Buyer @ManyToOne",
            "  Sale:",
            "    meta: entity @root @editable @expose(20) @extend(Base)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      name: string(9)",
            "");

    /** Code of the application that sets the relation goes on compiling, and what it sets is stored. */
    @Test
    void theSetterStaysAndSetsTheIdentity() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", BUYER)) {
            String base = p.file("Base");
            assertTrue(base.contains("private Long buyerId;"), base);
            assertTrue(base.contains("@Setter(AccessLevel.NONE)\n\tprivate Buyer buyer;"), base);
            assertTrue(
                    base.contains("@Deprecated\n\tpublic void setBuyer(Buyer buyer) {\n\t    this.buyer = buyer;\n"
                            + "\t    this.buyerId = buyer == null ? null : buyer.getBuyerId();\n\t}"),
                    base);
            assertTrue(p.file("SaleDTO").contains("private Long buyerId;"), p.file("SaleDTO"));
            // The row's own name, in its own class.
            assertTrue(p.file("Sale").contains("\"reference.Sale.buyer\""), p.file("Sale"));
            assertFalse(base.contains("requireReferences"), base);
        }
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", "jpa", "", BUYER)) {
            String base = p.file("Base");
            assertTrue(base.contains("    open var buyer: Buyer? = null\n        @Deprecated("), base);
            assertTrue(base.contains("            field = value\n            buyerId = value?.buyerId\n"), base);
        }
    }

    /** What a search takes today it goes on taking, over JPA: the row as a whole, beside its key. */
    @ParameterizedTest
    @ValueSource(strings = {"layered", "hexagonal"})
    void theSearchComparesTheWholeRowToo(String architecture) throws Exception {
        String key = "layered".equals(architecture) ? "buyerBuyerId" : "buyerId";
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", BUYER)) {
            String search = p.file("SaleSrchDTO");
            assertTrue(search.contains("private Buyer buyer;"), search);
            assertTrue(search.contains("private Long " + key + ";"), search);
            assertTrue(p.file("CrmMapper").contains("c.equal(r.get(\"buyer\"),buyer)"), p.file("CrmMapper"));
        }
    }

    /** A value object that extends the class goes by the same rule: its DTO, and what the mapper writes of it. */
    @ParameterizedTest
    @CsvSource({"layered,java,jpa", "layered,kotlin,jpa", "layered,java,mongo", "hexagonal,kotlin,jpa"})
    void aValueObjectHasItToo(String architecture, String language, String mode) throws Exception {
        String[] words = {"", "@readonly", "@noinput", "@jsonignore", "@writeonly", "@nooutput", "@updatable(false)"};
        StringBuilder model = new StringBuilder(BUYER);
        for (int i = 0; i < words.length; i++) {
            model.append(value("Own" + i, "", "      agent: Buyer @ManyToOne " + words[i] + "\n"));
            model.append("  Above" + i + ":\n    meta: entity @abstract\n    fields:\n      agent: Buyer @ManyToOne "
                    + words[i] + "\n");
            model.append(value("Kin" + i, " @extend(Above" + i + ")", ""));
        }
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model.toString())) {
            for (int i = 0; i < words.length; i++) {
                String own = p.file("Own" + i + "DTO");
                assertEquals(own.replace("Own" + i, "Kin" + i), p.file("Kin" + i + "DTO"), words[i]);
                assertTrue(own.contains("agentBuyerId"), own);
                assertEquals("@jsonignore".equals(words[i]) ? 2 : 0, own.split("@JsonIgnore\\s", -1).length - 1, own);
                String mapper = p.file("CrmMapper");
                assertEquals(mapping(mapper, "Own" + i).replace("Own" + i, "Kin" + i), mapping(mapper, "Kin" + i));
            }
        }
    }

    /** Where a value object is made whole from its DTO, neither can be set: the build says so of the one as of the other. */
    @Test
    void aValueObjectOfDddIsRefusedAlike() throws Exception {
        String above = "  Above:\n    meta: entity @abstract\n    fields:\n      agent: Buyer @ManyToOne\n";
        for (String values : new String[] {
            value("Place", "", "      agent: Buyer @ManyToOne\n"), above + value("Place", " @extend(Above)", "")
        }) {
            try (GeneratedProject p = GeneratedProject.of("ddd", "java", "jpa", "3", "", BUYER + values)) {
                assertEquals(1, p.failures.size(), p.log);
                assertTrue(p.failures.get(0).contains("Place.agent: PlaceDTO refers to another entity"), p.log);
            }
        }
    }

    /** Over MyBatis a value object has no column for a reference: one of a class above is said, its own refused. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,true,true",
        "layered,java,false,true",
        "layered,kotlin,true,true",
        "hexagonal,java,false,true",
        "hexagonal,java,true,false",
        "hexagonal,kotlin,true,true"
    })
    void overMyBatisAValueObjectGoesWithoutIt(String architecture, String language, boolean dto, boolean builds)
            throws Exception {
        String above = "  Above:\n    meta: entity @abstract\n    fields:\n      note: string(9)\n"
                + "      agent: Buyer @ManyToOne\n";
        String inherited = above + value("Place", " @extend(Above)", "");
        String own = value("Place", "", "      agent: Buyer @ManyToOne\n");
        if (!dto) {
            inherited = inherited.replace("@embeddable @dto", "@embeddable");
            own = own.replace("@embeddable @dto", "@embeddable");
        }
        try (GeneratedProject p = GeneratedProject.of(architecture, language, "mybatis", "3", "", BUYER + inherited)) {
            assertEquals(builds, p.failures.isEmpty(), p.failures.toString());
            if (builds) {
                assertTrue(p.log.contains("PlaceDesk.home: mode: mybatis does not store agent"), p.log);
                assertTrue(p.log.contains("Put it on the entity that holds the value, PlaceDesk."), p.log);
                String mapper = p.named("PlaceDeskRepository.xml");
                assertTrue(mapper.contains("home_note"), mapper);
                assertFalse(mapper.contains("agent"), mapper);
            } else {
                String said = p.failures.toString();
                assertTrue(said.contains("Place.agent: PlaceDTO refers to another entity"), said);
                assertFalse(said.contains("leave @dto off"), said);
            }
        }
        try (GeneratedProject p = GeneratedProject.of(architecture, language, "mybatis", "3", "", BUYER + own)) {
            assertTrue(p.failures.toString().contains("put the reference on"), p.log);
        }
    }

    /** The same of a collection and of another value, which the build refused of a class above as well. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "layered|true|buyers: List<Buyer> @ManyToMany",
                "layered|false|buyers: List<Buyer> @ManyToMany",
                "layered|false|buyers: List<Buyer> @OneToMany",
                "hexagonal|false|buyers: List<Buyer> @ManyToMany",
                "layered|true|spots: List<Spot> @ElementCollection",
                "layered|true|spot: Spot @embedded(spot)",
                "layered|true|span: java.time.Period"
            })
    void overMyBatisNothingElseWithoutAColumnRefusesIt(String architecture, boolean dto, String line) throws Exception {
        String spot = "  Spot:\n    meta: entity @embeddable @dto\n    fields:\n      mark: string(9)\n";
        String above = "  Above:\n    meta: entity @abstract\n    fields:\n      note: string(9)\n      " + line + "\n";
        String inherited = above + value("Place", " @extend(Above)", "");
        String own = value("Place", "", "      " + line + "\n");
        if (!dto) {
            inherited = inherited.replace("@embeddable @dto", "@embeddable");
            own = own.replace("@embeddable @dto", "@embeddable");
        }
        String name = line.substring(0, line.indexOf(':'));
        try (GeneratedProject p =
                GeneratedProject.of(architecture, "java", "mybatis", "3", "", BUYER + spot + inherited)) {
            assertTrue(p.failures.isEmpty(), p.failures.toString());
            assertTrue(p.log.contains("PlaceDesk.home: mode: mybatis does not store " + name + ","), p.log);
            String mapper = p.named("PlaceDeskRepository.xml");
            assertTrue(mapper.contains("home_note"), mapper);
            assertFalse(mapper.contains("home_" + name), mapper);
        }
        try (GeneratedProject p = GeneratedProject.of(architecture, "java", "mybatis", "3", "", BUYER + spot + own)) {
            assertTrue(p.failures.toString().contains("home." + name + ": "), p.log);
        }
    }

    /** Required, it was asked of every request, and each answer has it empty: a row read could not be sent back. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "layered|true|agent: Buyer! @ManyToOne",
                "layered|false|agent: Buyer! @ManyToOne",
                "hexagonal|false|agent: Buyer! @ManyToOne",
                "layered|true|buyers: List<Buyer>! @ManyToMany",
                "layered|true|buyers: List<Buyer> @ManyToMany @minsize(1)",
                "hexagonal|true|span: java.time.Period!",
                "layered|true|span: java.time.Period!",
                "layered|true|spot: Spot! @embedded(spot)"
            })
    void overMyBatisWhatIsNotStoredIsNotAsked(String architecture, boolean dto, String line) throws Exception {
        String spot = "  Spot:\n    meta: entity @embeddable @dto\n    fields:\n      mark: string(9)\n";
        String model = "  Above:\n    meta: entity @abstract\n    fields:\n      note: string(9)!\n      " + line + "\n"
                + value("Place", " @extend(Above)", "");
        if (!dto) model = model.replace("@embeddable @dto", "@embeddable");
        String getter = " get" + Character.toUpperCase(line.charAt(0)) + line.substring(1, line.indexOf(':')) + "() {";
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "mybatis", "", BUYER + spot + model)) {
            String place = p.file("Place");
            assertTrue(place.contains("@NotNull\n\t@Size(max=9)\n\tpublic String getNote()"), place);
            int at = place.indexOf(getter);
            assertFalse(
                    at >= 0
                            && place.substring(place.lastIndexOf("@Override", at), at)
                                    .contains("NotNull"),
                    place);
            if (dto) {
                String own = p.file("PlaceDTO");
                assertEquals(1, own.split("@NotNull", -1).length - 1, own);
                assertEquals(1, own.split("REQUIRED", -1).length - 1, own);
            }
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", BUYER + spot + model)) {
            String asked = p.file("Place");
            int at = asked.indexOf(getter);
            assertTrue(
                    line.contains("@minsize")
                            || at >= 0
                                    && asked.substring(asked.lastIndexOf("@Override", at), at)
                                            .contains("NotNull"),
                    asked);
        }
    }

    /** The class above is a value itself, and what it asks for on its getters the one that extends it asks for too. */
    @ParameterizedTest
    @CsvSource({"layered, true", "layered, false", "hexagonal, true"})
    void overMyBatisWhatAValueAboveHasIsNotAskedEither(String architecture, boolean dto) throws Exception {
        String above = "  Above:\n    meta: entity @embeddable @dto\n    fields:\n      note: string(9)!\n"
                + "      span: java.time.Period!\n      buyers: List<Buyer>! @ManyToMany\n";
        String model = above + value("Place", " @extend(Above)", "");
        if (!dto) model = model.replace("@embeddable @dto", "@embeddable");
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "mybatis", "", BUYER + model)) {
            for (String type :
                    dto ? new String[] {"Above", "Place", "AboveDTO", "PlaceDTO"} : new String[] {"Above", "Place"}) {
                String code = p.file(type);
                assertFalse(code.matches("(?s).*@NotNull[^;{]*(span|buyers|getSpan|getBuyers).*"), code);
            }
            assertTrue(p.file("Above").matches("(?s).*@NotNull[^;{]* note;.*"), p.file("Above"));
        }
        // One no other value extends asks as it did: over MyBatis no row embeds it, and a request may carry it.
        String alone = above.replace("Above", "Alone");
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "mybatis", "", BUYER + alone)) {
            assertTrue(p.file("AloneDTO").matches("(?s).*@NotNull[^;{]* span;.*"), p.file("AloneDTO"));
        }
    }

    private static String value(String name, String above, String line) {
        return "  " + name + ":\n    meta: entity @embeddable @dto" + above + "\n    fields:\n      street: string(9)\n"
                + line + "  " + name + "Desk:\n    meta: entity @root @editable @dto @expose(20)\n    fields:\n"
                + "      deskId: long @id @sequence\n      home: " + name + " @embedded(home)\n      work: " + name
                + " @embedded(work)\n";
    }

    /** The two mappings of the value object, into its DTO and out of it. */
    private static String mapping(String mapper, String name) {
        StringBuilder out = new StringBuilder();
        boolean of = false;
        for (String line : mapper.split("\n")) {
            if (line.matches(" {4}\\S.*\\{\\s*")) {
                of = line.contains(" mapping(")
                        && line.matches(".*\\b" + name + "\\b.*\\b" + name + "DTO\\b.*|.*\\b" + name + "DTO\\b.*\\b"
                                + name + "\\b.*");
            }
            if (of) out.append(line).append('\n');
        }
        assertTrue(out.indexOf("gent") > 0, out.toString());
        return out.toString();
    }

    /** One the entity declares has no such setter: nothing was ever written through it. */
    @Test
    void aRelationOfItsOwnHasNoSetter() throws Exception {
        String own = BUYER.replace(
                        "    fields:\n      buyer: Buyer @ManyToOne\n", "    fields:\n      memo: string(9)\n")
                .replace("      name: string(9)\n", "      name: string(9)\n      buyer: Buyer @ManyToOne\n");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", own)) {
            assertFalse(p.file("Sale").contains("setBuyer("), p.file("Sale"));
        }
    }

    /** The class is a member's of the buyer too, whose way back to its root the relation is: an object for both. */
    @Test
    void itStaysAnObjectWhereOneOfThemHoldsItOtherwise() throws Exception {
        String shared = BUYER
                + String.join(
                        "\n",
                        "  Card:",
                        "    meta: entity @aggregate(Buyer) @dto @extend(Base)",
                        "    fields:",
                        "      cardId: long @id @sequence",
                        "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", shared)) {
            assertFalse(p.file("Base").contains("buyerId"), p.file("Base"));
            assertTrue(p.file("SaleDTO").contains("private Long buyerBuyerId;"), p.file("SaleDTO"));
        }
    }

    /** And where a DTO of the project's own names the key, as one had to before: what its clients send is still stored. */
    @Test
    void aDtoThatNamesTheKeyGoesOnWorking() throws Exception {
        String named = BUYER
                + String.join(
                        "\n",
                        "dto:",
                        "  SaleDTO:",
                        "    meta: dto @template(Sale)",
                        "    fields:",
                        "      buyerBuyerId: long @ref(buyer.buyerId)",
                        "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", named)) {
            assertFalse(p.file("Base").contains("buyerId"), p.file("Base"));
            assertTrue(p.file("SaleDTO").contains("private Long buyerBuyerId;"), p.file("SaleDTO"));
            assertTrue(p.file("CrmMapper").contains("from.getBuyerBuyerId()"), p.file("CrmMapper"));
        }
    }

    /** The column is the one the rows are in, whatever the setting for new projects says. */
    @ParameterizedTest
    @ValueSource(strings = {"short", "field"})
    void theColumnStays(String setting) throws Exception {
        try (GeneratedProject p =
                GeneratedProject.ok("hexagonal", "java", "jpa", "    referenceColumn: " + setting + "\n", BUYER)) {
            assertTrue(p.file("Base").contains("@Column(name = \"buyer_buyer_id\")"), p.file("Base"));
        }
    }

    /** An @abstract(entity) root has rows and an API of its own, which named the key already. */
    @Test
    void aRootOfAHierarchyKeepsItsApi() throws Exception {
        String root = BUYER.replace(
                        "    meta: entity @abstract\n    fields:\n",
                        "    meta: entity @abstract(entity) @expose(20) @jpa:Inheritance(strategy = InheritanceType.JOINED)\n"
                                + "    fields:\n      baseId: long @id @sequence\n")
                .replace("      saleId: long @id @sequence\n", "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", root)) {
            assertTrue(p.file("BaseDTO").contains("private Long buyerBuyerId;"), p.file("BaseDTO"));
        }
    }

    /**
     * A row the application's code sets may be new: its key is the one it has when this row is stored, so the getter says
     * it and each store reads the getter.
     */
    @Test
    void theKeyOfANewRowIsReadWhenItIsStored() throws Exception {
        String accessor = "@AttributeAccessor(strategy = io.elasticore.springboot3.entity.ReadByGetter.class)";
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", BUYER)) {
            String base = p.file("Base");
            assertTrue(p.annotations("Base", "buyerId").contains(accessor), base);
            assertTrue(base.contains("return buyerId != null || buyer == null ? buyerId : buyer.getBuyerId();"), base);
            assertTrue(
                    base.contains("if (buyer != null && !java.util.Objects.equals(buyerId, buyer.getBuyerId()))"
                            + " this.buyer = null;"),
                    base);
        }
        try (GeneratedProject p = GeneratedProject.ok("ddd", "kotlin", "jpa", "", BUYER)) {
            String base = p.file("Base");
            assertTrue(base.contains("get() = field ?: buyer?.buyerId"), base);
            assertTrue(base.contains("if (buyer != null && buyer?.buyerId != value) buyer = null"), base);
        }
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "mongo", "", BUYER)) {
            assertTrue(
                    p.annotations("Base", "buyerId").contains("@AccessType(value = AccessType.Type.PROPERTY)"),
                    p.file("Base"));
        }
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "mybatis", "", BUYER)) {
            assertEquals(java.util.Collections.emptyList(), p.annotations("Base", "buyerId"));
        }
        // The XML mapping says it in JPA's own words, and the class names no Hibernate.
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "    mapping: xml\n", BUYER)) {
            assertFalse(p.file("Base").contains("hibernate"), p.file("Base"));
            assertTrue(
                    p.files().values().stream()
                            .anyMatch(f -> f.contains("<basic name=\"buyerId\" access=\"PROPERTY\">")),
                    p.files().keySet().toString());
        }
    }

    /** A state of the class above is the lifecycle's where commands move it; without them a request goes on setting it. */
    @ParameterizedTest
    @ValueSource(strings = {" @editable", ""})
    void aStateIsClosedWhereItsCommandsAre(String editable) throws Exception {
        String model = String.join(
                "\n",
                "enumeration:",
                "  Phase:",
                "    meta: enumeration",
                "    fields:",
                "      code: string(5)",
                "    enum:",
                "      OPEN: open",
                "      DONE: done",
                "entity:",
                "  Base:",
                "    meta: entity @abstract",
                "    fields:",
                "      state: Phase",
                "  Job:",
                "    meta: entity @root @expose(20) @extend(Base)" + editable,
                "    fields:",
                "      jobId: long @id @sequence",
                "      name: string(9) @editable",
                "    states:",
                "      state:",
                "        initial: OPEN",
                "        finish: OPEN -> DONE",
                "");
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", model)) {
            boolean commands = editable.isEmpty();
            assertEquals(commands, p.file("JobCoreService").contains("finish("), p.file("JobCoreService"));
            assertEquals(!commands, writtenFromTheDto(p).contains("to::setState"), writtenFromTheDto(p));
            assertEquals(!commands, p.log.contains("PUT goes on setting state of the @abstract class above"), p.log);
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(p.file("JobCoreService").contains("finish("), p.file("JobCoreService"));
            assertFalse(writtenFromTheDto(p).contains("to::setState"), writtenFromTheDto(p));
        }
    }

    private static String writtenFromTheDto(GeneratedProject p) throws Exception {
        String mapper = p.file("CrmMapper");
        int at = mapper.indexOf("mapping(JobDTO from, Job to, boolean isSkipNull, MappingContext c");
        return mapper.substring(at, mapper.indexOf("\n    }", at));
    }
}
