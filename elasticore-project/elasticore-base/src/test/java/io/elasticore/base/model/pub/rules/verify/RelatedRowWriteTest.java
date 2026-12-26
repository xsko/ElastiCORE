package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A field of a related row in a DTO, {@code buyerTitle @ref(buyer.title)}, is written back where the row's own DTO takes
 * it. One buyer has a field of each kind that a request does not write, or only when the row is made.
 */
public class RelatedRowWriteTest {

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    /** The fields of a buyer, but for its key, as a DTO of a sale names them: buyerTitle of title. */
    private static final String[] FIELDS = {
        "origin",
        "port",
        "title",
        "grade",
        "joined",
        "version",
        "seen",
        "once",
        "edited",
        "hidden",
        "pin",
        "score",
        "line",
        "level",
        "levelAt",
        "note",
        "noteText"
    };

    private static final String ENTITIES = lines(
            "enumeration:",
            "  Level:",
            "    fields:",
            "      code: string",
            "      label: string",
            "    enum:",
            "      LOW: L, Low",
            "      HIGH: H, High",
            "entity:",
            "  Handed:",
            "    meta: entity @abstract",
            "    fields:",
            "      origin: string(9) @readonly",
            "      port: string(9)",
            "  Buyer:",
            "    meta: entity @editable @dto @expose(20) @extend(Handed) @jsonview",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      title: string(9)",
            "      grade: string(9) @readonly",
            "      joined: string(9) @updatable(false)",
            "      version: long @jpa:Version",
            "      seen: string(9) @view(read)",
            "      once: string(9) @view(create,read)",
            "      edited: string(9) @view(update,read)",
            "      hidden: string(9)",
            "      pin: string(9) @writeonly",
            "      score: string(9) @jsonignore",
            "      line: string(9)",
            "      level: Level @statefield",
            "      levelAt: datetime @stamp(HIGH)",
            "      note: html @plain(noteText)",
            "      noteText: text",
            "    states:",
            "      level:",
            "        initial: LOW",
            "        raise: LOW -> HIGH",
            "  Sale:",
            "    meta: entity @editable @dto @expose(20)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      name: string(9)",
            "      buyer: Buyer @ManyToOne");

    private static String type(String field) {
        switch (field) {
            case "version":
                return "long";
            case "level":
                return "Level";
            case "levelAt":
                return "datetime";
            case "note":
            case "noteText":
                return "text";
            default:
                return "string(9)";
        }
    }

    private static String sale() {
        StringBuilder sb =
                new StringBuilder("dto:\n  BuyerDTO:\n    meta: dto @template(Buyer)\n    fields:\n      hidden: --\n"
                        + "      line: string(9) @jsonignore\n");
        sb.append("  SaleDTO:\n    meta: dto @template(Sale)\n    fields:\n");
        for (String f : FIELDS) {
            String name = "buyer" + Character.toUpperCase(f.charAt(0)) + f.substring(1);
            sb.append(String.format("      %s: %s @ref(buyer.%s)%n", name, type(f), f));
        }
        return sb.toString().replace("\r\n", "\n");
    }

    /** The buyer's fields the mapper writes from what a sale's DTO holds. */
    private static Set<String> written(String mapper, boolean kotlin) {
        Set<String> out = new TreeSet<String>();
        Matcher m = Pattern.compile(
                        kotlin ? "to\\.buyer\\?\\.(\\w+) = from\\." : "to\\.getBuyer\\(\\)\\.set(\\w+)\\(from\\.")
                .matcher(mapper);
        while (m.find())
            out.add(Character.toLowerCase(m.group(1).charAt(0)) + m.group(1).substring(1));
        return out;
    }

    @ParameterizedTest
    @CsvSource({"java, jpa", "kotlin, jpa", "java, mybatis", "kotlin, mybatis", "java, mongo", "kotlin, mongo"})
    @DisplayName("layered: the sale writes of the buyer what an update of the buyer would")
    public void whatTheRowsOwnUpdateTakes(String language, String mode) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", language, mode, "", ENTITIES + sale())) {
            String mapper = p.file("CrmMapper");
            boolean kotlin = "kotlin".equals(language);
            assertEquals(
                    new TreeSet<String>(Arrays.asList("edited", "pin", "port", "title")),
                    written(mapper, kotlin),
                    mapper);
            // Read as before, but for the one that is never answered.
            for (String f : FIELDS) {
                String name = "uyer" + Character.toUpperCase(f.charAt(0)) + f.substring(1);
                boolean read = mapper.contains(
                        kotlin ? "to.b" + name + " = from.buyer?." : "to.setB" + name + "(from.getBuyer()");
                assertEquals(!"pin".equals(f), read, f + "\n" + mapper);
            }
        }
    }

    private static final String JSON = "@dto:com.fasterxml.jackson.annotation.";

    /** What Jackson is told of a field by an annotation of its own name, by one of env.yml's, and in a value object. */
    private static final String TOLD = lines(
            "entity:",
            "  Desk:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      side: string(9)",
            "      lock: string(9) @jsonignore",
            "  Room:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      city: string(9)",
            "      fee: string(9) @jsonignore",
            "      desk: Desk",
            "  Buyer:",
            "    meta: entity @editable @dto @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      title: string(9)",
            "      left: string(9) " + JSON + "JsonIgnore",
            "      kept: string(9) " + JSON + "JsonIgnore(false)",
            "      shown: string(9) " + JSON
                    + "JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)",
            "      named: string(9) @env:hide",
            "      room: Room @embedded",
            "  Sale:",
            "    meta: entity @editable @dto @expose(20)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      own: Room @embedded(own)",
            "      buyer: Buyer @ManyToOne",
            "dto:",
            "  SaleDTO:",
            "    meta: dto @template(Sale)",
            "    fields:",
            "      own: --",
            "      ownCity: string(9) @ref(own.city)",
            "      ownFee: string(9) @ref(own.fee)",
            "      ownSide: string(9) @ref(own.desk.side)",
            "      ownLock: string(9) @ref(own.desk.lock)",
            "      buyerTitle: string(9) @ref(buyer.title)",
            "      buyerLeft: string(9) @ref(buyer.left)",
            "      buyerKept: string(9) @ref(buyer.kept)",
            "      buyerShown: string(9) @ref(buyer.shown)",
            "      buyerNamed: string(9) @ref(buyer.named)",
            "      buyerCity: string(9) @ref(buyer.room.city)",
            "      buyerFee: string(9) @ref(buyer.room.fee)",
            "      buyerSide: string(9) @ref(buyer.room.desk.side)",
            "      buyerLock: string(9) @ref(buyer.room.desk.lock)");

    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    @DisplayName("what the JSON of the row's own DTO, or of the value, does not take is read alone")
    public void whatTheJsonTakes(String language) throws Exception {
        String config = "    annotations:\n      hide: \"" + JSON + "JsonIgnore\"\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", config, TOLD)) {
            Set<String> written = new TreeSet<String>();
            Matcher m = Pattern.compile("[(= ]from\\.(?:get)?((?:[bB]uyer|[oO]wn)[A-Z]\\w+)")
                    .matcher(p.file("CrmMapper"));
            while (m.find()) written.add(m.group(1).toLowerCase());
            written.removeAll(Arrays.asList("buyerid", "buyerbuyerid"));
            assertEquals(
                    new TreeSet<String>(
                            Arrays.asList("buyertitle", "buyerkept", "buyercity", "buyerside", "owncity", "ownside")),
                    written,
                    p.file("CrmMapper"));
        }
    }

    @ParameterizedTest
    @CsvSource({"ddd, java, jpa", "hexagonal, kotlin, jpa", "hexagonal, java, mybatis"})
    @DisplayName("ddd and hexagonal: a field of another aggregate is read alone, as before")
    public void anotherAggregate(String architecture, String language, String mode) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", ENTITIES + sale())) {
            String mapper = p.file("CrmMapper");
            assertFalse(mapper.contains("from.getBuyerTitle()") || mapper.contains("from.buyerTitle"), mapper);
        }
    }

    private static final String ROWS = lines(
            "entity:",
            "  Rate:",
            "    meta: entity @dto @expose(20) @readonly",
            "    fields:",
            "      rateId: long @id @sequence",
            "      text: string(9)",
            "  Firm:",
            "    meta: entity @dto @expose(pageSize=20, methods=\"create,read,search\")",
            "    fields:",
            "      firmId: long @id @sequence",
            "      text: string(9)",
            "  Desk:",
            "    meta: entity @dto @expose(pageSize=20, methods=\"read,updateBatch\")",
            "    fields:",
            "      deskId: long @id @sequence",
            "      text: string(9)",
            "  Slip:",
            "    meta: entity -- a row without an API or a DTO of its own",
            "    fields:",
            "      slipId: long @id @sequence",
            "      text: string(9)",
            "      mark: string(9) @readonly",
            "  Sale:",
            "    meta: entity @dto @expose(20)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      rate: Rate @ManyToOne",
            "      firm: Firm @ManyToOne",
            "      desk: Desk @ManyToOne",
            "      slip: Slip @ManyToOne",
            "dto:",
            "  SaleDTO:",
            "    meta: dto @template(Sale)",
            "    fields:",
            "      rateText: string(9) @ref(rate.text)",
            "      firmText: string(9) @ref(firm.text)",
            "      deskText: string(9) @ref(desk.text)",
            "      slipText: string(9) @ref(slip.text)",
            "      slipMark: string(9) @ref(slip.mark)");

    @Test
    @DisplayName(
            "a row whose API has no update is read alone; one without an API is written by the marks of its fields")
    public void aRowWithoutAnUpdate() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", ROWS)) {
            String mapper = p.file("CrmMapper");
            assertFalse(mapper.contains("from.getRateText()"), mapper);
            assertFalse(mapper.contains("from.getFirmText()"), mapper);
            assertTrue(mapper.contains("to.getDesk().setText(from.getDeskText());"), mapper);
            assertTrue(mapper.contains("to.getSlip().setText(from.getSlipText());"), mapper);
            assertFalse(mapper.contains("from.getSlipMark()"), mapper);
            assertTrue(mapper.contains("to.setSlipMark(from.getSlip().getMark());"), mapper);
        }
    }

    private static final String PARTS = lines(
            "entity:",
            "  Spot:",
            "    meta: entity @embeddable @dto @jsonview",
            "    fields:",
            "      city: string(30)",
            "      code: string(9) @updatable(false)",
            "      lot: string(9) @view(create,read)",
            "      seen: string(9) @view(read)",
            "  Buyer:",
            "    meta: entity @dto @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      place: Spot @embedded(place)",
            "  Sale:",
            "    meta: entity @dto @expose(20)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      home: Spot @embedded(home)",
            "      buyer: Buyer @ManyToOne",
            "dto:",
            "  SaleDTO:",
            "    meta: dto @template(Sale)",
            "    fields:",
            "      homeCity: string(30) @ref(home.city)",
            "      homeCode: string(9) @ref(home.code)",
            "      homeLot: string(9) @ref(home.lot)",
            "      homeSeen: string(9) @ref(home.seen)",
            "      placeCity: string(30) @ref(buyer.place.city)",
            "      placeCode: string(9) @ref(buyer.place.code)",
            "      placeLot: string(9) @ref(buyer.place.lot)");

    @Test
    @DisplayName("a part of a value object goes as the value sent whole: one the value is made with, where it has none")
    public void aPartOfAValue() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", PARTS)) {
            String mapper = p.file("CrmMapper");
            assertTrue(mapper.contains("\n            to.getHome().setCity(from.getHomeCity());\n"), mapper);
            assertTrue(
                    mapper.contains(
                            "\n            if(to.getHome().getCode() == null) to.getHome().setCode(from.getHomeCode());\n"),
                    mapper);
            assertTrue(
                    mapper.contains(
                            "\n            if(to.getHome().getLot() == null) to.getHome().setLot(from.getHomeLot());\n"),
                    mapper);
            assertFalse(mapper.contains("from.getHomeSeen()"), mapper);
            // The buyer is there already, and so is its place.
            assertTrue(mapper.contains("to.getBuyer().getPlace().setCity(from.getPlaceCity());"), mapper);
            assertFalse(mapper.contains("from.getPlaceCode()") || mapper.contains("from.getPlaceLot()"), mapper);
        }
        // Without a DTO of the value the buyer's own has no place; the sale's says itself how its home is sent.
        String bare = PARTS.replace("@embeddable @dto @jsonview", "@embeddable");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", bare)) {
            String mapper = p.file("CrmMapper");
            assertTrue(mapper.contains("\n            to.getHome().setCity(from.getHomeCity());\n"), mapper);
            assertFalse(mapper.contains("from.getPlaceCity()"), mapper);
        }
        // Where the DTO carries the value as it is, both a create and an update read all of it but what is never
        // stored.
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "mybatis", "", PARTS)) {
            String mapper = p.file("CrmMapper");
            assertTrue(
                    mapper.contains("\n            if(to.home?.code == null) to.home?.code = from.homeCode\n"), mapper);
            assertTrue(mapper.contains("\n            to.home?.lot = from.homeLot\n"), mapper);
        }
    }

    @Test
    @DisplayName("the 2.x-compatible output writes them all, as 2.x")
    public void compatible() throws Exception {
        String model = ROWS.replace("pageSize=20, methods=\"create,read,search\"", "20")
                .replace("pageSize=20, methods=\"read,updateBatch\"", "20");
        try (GeneratedProject p = GeneratedProject.compatible(model)) {
            String mapper = p.file("CrmMapper");
            assertTrue(mapper.contains("to.getRate().setText(from.getRateText());"), mapper);
            assertTrue(mapper.contains("to.getSlip().setMark(from.getSlipMark());"), mapper);
        }
    }

    // ---- the relation and the row's fields in one request

    private static final String POINTING = String.join(
            "\n",
            "entity:",
            "  Buyer:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      title: string(20)",
            "      place: Place @embedded(place)",
            "  Place:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      town: string(20)",
            sale("Bare", "buyer: Buyer @ManyToOne"),
            sale("Keyed", "buyer: Buyer @ManyToOne"),
            sale("Nest", "buyer: Buyer @ManyToOne @dtype(BuyerDTO)"),
            sale("Joined", "buyerNo: long", "buyer: Buyer @ManyToOne @joinBy(buyerNo)"),
            "dto:",
            shown("Bare", ""),
            shown("Keyed", "      buyerNo: long @ref(buyer.buyerId)\n"),
            shown("Nest", ""),
            shown("Joined", ""),
            "");

    private static String sale(String name, String... fields) {
        return "  " + name
                + ":\n    meta: entity @root @editable @expose(20)\n    fields:\n      saleId: long @id @sequence\n      "
                + String.join("\n      ", fields);
    }

    private static String shown(String name, String key) {
        return "  " + name + "DTO:\n    meta: dto @template(" + name + ")\n    fields:\n" + key
                + "      buyerTitle: string(20) @ref(buyer.title)\n      buyerTown: string(20) @ref(buyer.place.town)";
    }

    /** Asked before anything is set: whether the row had the relation, and the request names none or the same row. */
    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    public void aRequestThatPointsElsewhereWritesNothingOfTheRow(String language) throws Exception {
        boolean java = "java".equals(language);
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", POINTING)) {
            String kept = java ? "boolean buyerKept = to.getBuyer() != null" : "val buyerKept = to.buyer != null";
            assertEquals(kept + (java ? ";" : ""), line(p, "Bare", "buyerKept ="));
            assertEquals(
                    kept
                            + (java
                                    ? " && (!hasValue(from.getBuyerNo()) || java.util.Objects.equals(from.getBuyerNo(), to.getBuyer().getBuyerId()));"
                                    : " && (!hasValue(from.buyerNo) || from.buyerNo == to.buyer?.buyerId)"),
                    line(p, "Keyed", "buyerKept ="));
            assertEquals(
                    kept
                            + (java
                                    ? " && (!hasValue(from.getBuyer()) || java.util.Objects.equals(from.getBuyer().getBuyerId(), to.getBuyer().getBuyerId()));"
                                    : " && (!hasValue(from.buyer) || from.buyer?.buyerId == to.buyer?.buyerId)"),
                    line(p, "Nest", "buyerKept ="));
            assertEquals(
                    kept
                            + (java
                                    ? " && (!hasValue(from.getBuyerNo()) || java.util.Objects.equals(from.getBuyerNo(), to.getBuyerNo()));"
                                    : " && (!hasValue(from.buyerNo) || from.buyerNo == to.buyerNo)"),
                    line(p, "Joined", "buyerKept ="));
            for (String name : new String[] {"Bare", "Keyed", "Nest", "Joined"}) {
                String body = written(p, name);
                assertTrue(body.indexOf("buyerKept =") < body.indexOf("setVal("), body);
                for (String l : body.split("\n")) {
                    if (l.contains("if(") && l.matches(".*from\\.(getBuyerT|buyerT).*")) {
                        assertTrue(l.trim().startsWith("if(buyerKept && hasValue(from."), l);
                    }
                }
            }
            // The answer shows the row pointed at, not what was sent of it.
            assertTrue(line(p, "Nest", "em.getReference(").contains(java ? "e.getBuyerId()" : "e.buyerId"));
            assertTrue(
                    written(p, "Joined").contains("if(!buyerKept && em != null && hasValue(to."), written(p, "Joined"));
            assertTrue(line(p, "Joined", "em.find(").startsWith(java ? "to.setBuyer(" : "to.buyer = "));
        }
    }

    /** Kotlin: a field that takes no null gets what hasValue() has asked for; Java's takes any. */
    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    public void aFieldThatTakesNoNullIsWrittenToo(String language) throws Exception {
        String model = POINTING.replace("      title: string(20)\n", "      title: string(20)! @default(\"t\")\n")
                .replace("      town: string(20)\n", "      town: string(20)! @default(\"w\")\n")
                .replace(
                        sale("Bare", "buyer: Buyer @ManyToOne"),
                        sale("Bare", "buyer: Buyer @ManyToOne", "own: Place @embedded(own)"))
                .replace(shown("Bare", ""), shown("Bare", "      own: --\n      ownTown: string(20) @ref(own.town)\n"));
        boolean java = "java".equals(language);
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
            assertEquals(
                    java ? "to.getBuyer().setTitle(from.getBuyerTitle());" : "to.buyer?.title = from.buyerTitle!!",
                    line(p, "Keyed", java ? ".setTitle(" : ".title ="));
            assertEquals(
                    java
                            ? "to.getBuyer().getPlace().setTown(from.getBuyerTown());"
                            : "to.buyer?.place?.town = from.buyerTown!!",
                    line(p, "Keyed", java ? ".setTown(" : ".town ="));
            assertEquals(
                    java ? "to.getOwn().setTown(from.getOwnTown());" : "to.own?.town = from.ownTown!!",
                    line(p, "Bare", java ? "getOwn().setTown(" : "own?.town ="));
        }
        // Any other field takes what is sent as it is.
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", POINTING)) {
            assertFalse(line(p, "Keyed", java ? ".setTitle(" : ".title =").contains("!!"), written(p, "Keyed"));
        }
    }

    /** Where no request writes the row there is nothing to ask: a domain model's mapper, and 2.x's as it is. */
    @Test
    public void nothingIsAskedWhereTheRowIsReadAlone() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(
                "hexagonal", "java", "jpa", "", POINTING.replace("      buyerNo: long @ref(buyer.buyerId)\n", ""))) {
            assertFalse(p.file("CrmMapper").contains("Kept"));
        }
        String v2 = "      buyerTown: string(20) @ref(buyer.place.town)";
        try (GeneratedProject p = GeneratedProject.compatible(POINTING.replace(v2, ""))) {
            assertFalse(p.file("CrmMapper").contains("Kept"));
        }
    }

    /** A key of an enumeration and a number: the fields of the row are compared by each key field, not by an id it has not. */
    @Test
    public void aKeyOfAnEnumerationAndANumber() throws Exception {
        String model = String.join(
                "\n",
                "enumeration:",
                "  Grade:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: string(2)",
                "    enum:",
                "      A: a1",
                "      B: b2",
                "entity:",
                "  Card:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      grade: Grade @id",
                "      no: int @id",
                "      title: string(20)",
                "  Sale:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      saleId: long @id @sequence",
                "      ref: Card @ManyToOne",
                "dto:",
                "  SaleDTO:",
                "    meta: dto @template(Sale)",
                "    fields:",
                "      refGrade: Grade @ref(ref.grade)",
                "      refNo: int @ref(ref.no)",
                "      refTitle: string(20) @ref(ref.title)",
                "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String kept = line(p, "Sale", "refKept =");
            assertTrue(kept.contains("from.getRefGrade()") && kept.contains("to.getRef().getGrade()"), kept);
            assertTrue(kept.contains("from.getRefNo()") && kept.contains("to.getRef().getNo()"), kept);
            assertFalse(kept.contains("getId"), kept);
        }
    }

    /** The mapping of a request with the EntityManager, which the service calls. */
    private static String written(GeneratedProject p, String name) throws Exception {
        String text = p.file("CrmMapper");
        Matcher m = Pattern.compile("(?s)(?:static void|fun) mapping\\((?:" + name + "DTO from|from: ?" + name
                        + "DTO\\??)[^)]*\\bem\\b[^)]*\\) ?(?:: Unit ?)?\\{(.*?)\\n    \\}")
                .matcher(text);
        String longest = "";
        while (m.find()) if (m.group(1).length() > longest.length()) longest = m.group(1);
        assertFalse(longest.isEmpty(), "no mapping of " + name + " in\n" + text);
        return longest;
    }

    private static String line(GeneratedProject p, String name, String part) throws Exception {
        for (String l : written(p, name).split("\n")) if (l.contains(part)) return l.trim();
        throw new AssertionError(part + " is not in " + written(p, name));
    }
}
