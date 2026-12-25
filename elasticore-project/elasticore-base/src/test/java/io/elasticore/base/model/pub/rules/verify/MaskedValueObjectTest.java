package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.regex.Pattern;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A mask on a field of an {@code @embeddable} is generated on the DTO fields that hold the value object, never on the
 * value class - it is written elsewhere too, where a masked text must not go - and an update keeps the stored part when
 * the masked one is sent back. That the answers show it masked is the samples' and the runtime's tests.
 */
public class MaskedValueObjectTest {

    private static final String CONFIG = String.join(
            "\n",
            "    annotations:",
            "      maskphone: \"@dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.PHONE)\"",
            "      maskmail: \"@dto:io.elasticore.springboot3.mask.Mask(value = io.elasticore.springboot3.mask.MaskType.EMAIL)\"",
            "      masklist: \"@dto:io.elasticore.springboot3.mask.Mask(value = io.elasticore.springboot3.mask.MaskType.DIGITS,"
                    + " tail = 4, scope = io.elasticore.springboot3.mask.MaskScope.LIST)\"",
            "      maskown: \"@dto:io.elasticore.springboot3.mask.Mask(using = com.acme.OwnMask.class)\"",
            "      other: \"@dto:com.fasterxml.jackson.annotation.JsonInclude\"",
            "");

    private static final String PHONE = "@io.elasticore.springboot3.mask.Mask(value ="
            + " io.elasticore.springboot3.mask.MaskType.PHONE, part = \"tel\")";

    private static final String MAIL = "@io.elasticore.springboot3.mask.Mask(value ="
            + " io.elasticore.springboot3.mask.MaskType.EMAIL, part = \"geo.memo\")";

    private static String model(boolean domain, boolean nested, String field, String more) {
        return String.join(
                "\n",
                "entity:",
                nested ? "  Geo:\n    meta: entity @embeddable\n    fields:\n      memo: string(50) @env:maskmail" : "",
                "  Home:",
                "    meta: entity @embeddable" + (domain ? "" : " @dto"),
                "    fields:",
                "      city: string(50) @env:other",
                "      tel:  string(20) @env:maskphone",
                nested ? "      geo:  Geo @Embedded" : "",
                "  Place:",
                "    meta: entity @expose(20)" + (domain ? " @root @editable" : ""),
                "    fields:",
                "      placeId: long @id @sequence",
                "      name:    string(50)",
                "      home:    Home @Embedded" + field,
                more,
                "");
    }

    private static List<String> masks(GeneratedProject p, String dto, String field) throws Exception {
        return p.annotations(dto, field).stream()
                .filter(l -> l.contains(".Mask("))
                .collect(Collectors.toList());
    }

    @ParameterizedTest
    @CsvSource({
        "ddd,java,jpa,true",
        "hexagonal,java,jpa,true",
        "hexagonal,kotlin,jpa,true",
        "layered,java,mybatis,false",
        "layered,kotlin,mybatis,false",
        "ddd,java,mybatis,false",
        "hexagonal,java,mybatis,false",
        "hexagonal,kotlin,mybatis,false",
        "layered,java,mongo,true",
        "layered,kotlin,mongo,true",
        "ddd,java,mongo,true",
        "hexagonal,java,mongo,true",
        "hexagonal,kotlin,mongo,true"
    })
    public void theDtoThatHoldsTheValueMasksItsPartsAndTheUpdateKeepsThem(
            String architecture, String language, String mode, boolean nested) throws Exception {
        boolean domain = !architecture.equals("layered");
        try (GeneratedProject p =
                GeneratedProject.ok(architecture, language, mode, CONFIG, model(domain, nested, "", ""))) {
            assertEquals(nested ? Arrays.asList(PHONE, MAIL) : Arrays.asList(PHONE), masks(p, "PlaceDTO", "home"));
            assertFalse(p.file("Home").contains("Mask"), p.file("Home"));

            String service = p.file("PlaceCoreService");
            String keep = language.equals("java")
                    ? "dto.setHome(io.elasticore.springboot3.mask.MaskedParts.keep(entity.getHome(), dto.getHome(), \"%s\","
                            + " io.elasticore.springboot3.mask.MaskType.%s));"
                    : "dto.home = io.elasticore.springboot3.mask.MaskedParts.keep(entity.home, dto.home, \"%s\","
                            + " io.elasticore.springboot3.mask.MaskType.%s)";
            String phone = String.format(keep, "tel", "PHONE");
            assertTrue(service.contains(phone), service);
            assertEquals(nested, service.contains(String.format(keep, "geo.memo", "EMAIL")), service);
            // Before the mapper writes the DTO onto the row.
            assertTrue(service.indexOf(phone) < service.indexOf("Mapper.mapping(dto, entity"), service);
        }
    }

    /** The options of a mask and its scope go with the part, and the update compares with the same mask. */
    @Test
    public void theOptionsOfAMaskGoWithThePart() throws Exception {
        String model = model(true, true, "", "")
                .replace("@env:maskphone", "@env:masklist")
                .replace("@env:maskmail", "@env:maskown");
        for (String language : new String[] {"java", "kotlin"}) {
            boolean kotlin = language.equals("kotlin");
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", CONFIG, model)) {
                assertEquals(
                        Arrays.asList(
                                "@io.elasticore.springboot3.mask.Mask(value ="
                                        + " io.elasticore.springboot3.mask.MaskType.DIGITS, tail = 4, scope ="
                                        + " io.elasticore.springboot3.mask.MaskScope.LIST, part = \"tel\")",
                                "@io.elasticore.springboot3.mask.Mask(using = com.acme.OwnMask"
                                        + (kotlin ? "::class" : ".class") + ", part = \"geo.memo\")"),
                        masks(p, "PlaceDTO", "home"));
                String service = p.file("PlaceCoreService");
                String type = kotlin ? "dto.javaClass" : "dto.getClass()";
                for (String part : new String[] {"tel", "geo.memo"}) {
                    String mask = "\"" + part + "\", io.elasticore.springboot3.mask.Masks.of(" + type + ", \"home\", \""
                            + part + "\"))";
                    assertTrue(service.contains(mask), mask + "\n" + service);
                }
                assertFalse(p.log.contains("is not an option of @Mask"), p.log);
            }
        }
    }

    /** Layered JPA holds the value as its DTO, which masks as any other does (issue 484): PlaceDTO says nothing of it. */
    @Test
    public void layeredJpaMasksTheDtoOfTheValueAndKeepsItsPart() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            try (GeneratedProject p =
                    GeneratedProject.ok("layered", language, "jpa", CONFIG, model(false, false, "", ""))) {
                assertEquals(Collections.emptyList(), masks(p, "PlaceDTO", "home"));
                assertEquals(1, masks(p, "HomeDTO", "tel").size());
                String service = p.file("PlaceCoreService");
                assertTrue(service.contains("io.elasticore.springboot3.mask.MaskType.PHONE.apply("), service);
                // Written into the row's own value, whose parts are compared one by one.
                assertFalse(service.contains("MaskedParts.keep(entity.getHome(), dto."), service);
                assertFalse(service.contains("MaskedParts.keep(entity.home, dto."), service);
            }
        }
    }

    private static String deep(String mark, String dto) {
        return String.join(
                "\n",
                "entity:",
                "  Trace:",
                "    meta: entity @abstract",
                "    fields:",
                "      tel:  string(20) @env:maskphone",
                "      auto: string(20) @readonly",
                "  Pin:",
                "    meta: entity @embeddable" + mark + " @extend(Trace)",
                "    fields:",
                "      acct: string(20) @env:masklist",
                "      hush: string(20) @writeonly",
                "      left: string(20) @nooutput",
                "      gone: string(20) @jsonignore",
                "      lat:  string(9)",
                "  Box:",
                "    meta: entity @embeddable" + mark,
                "    fields:",
                "      pin: Pin @embedded(in)" + dto.replace("?", "Pin"),
                "  Crate:",
                "    meta: entity @embeddable" + mark,
                "    fields:",
                "      box: Box @embedded(bx)" + dto.replace("?", "Box"),
                "  Place:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      placeId: long @id @sequence",
                "      home:    Crate @embedded(home)" + dto.replace("?", "Crate"),
                "");
    }

    private static final String KEEP = "io.elasticore.springboot3.mask.MaskedParts.";

    /** Read and sent back, a value keeps at any depth what the answer showed masked: in the layered JPA code too. */
    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    public void layeredJpaKeepsTheMaskedPartsOfAValueInsideAValue(String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", CONFIG, deep(" @dto", ""))) {
            boolean java = language.equals("java");
            String service = p.file("PlaceCoreService");
            String keep = java
                    ? "        dto.setHome(" + KEEP + "keep(entity.getHome(), dto.getHome(), \"box.pin.%s\", %s));"
                    : "        dto.home = " + KEEP + "keep(entity.home, dto.home, \"box.pin.%s\", %s)";
            String options = "io.elasticore.springboot3.mask.Masks.of(dto" + (java ? ".getClass()" : ".javaClass")
                    + ", \"home\", \"box.pin.acct\")";
            for (String line : new String[] {
                String.format(keep, "tel", "io.elasticore.springboot3.mask.MaskType.PHONE"),
                String.format(keep, "acct", options)
            }) {
                assertTrue(service.contains(line), line + "\n" + service);
                assertTrue(service.indexOf(line) < service.indexOf("Mapper.mapping(dto, entity"), service);
            }
            // Written part by part into the row's own value: what a request leaves out stays without a word.
            assertFalse(service.contains("keepUnshown"), service);
        }
    }

    /** A value written whole keeps what a request cannot say of it, or did not see: @writeonly, @nooutput, @readonly. */
    @ParameterizedTest
    @CsvSource({"hexagonal,java,jpa,false", "ddd,java,jpa,true", "layered,kotlin,mongo,false", "layered,java,mongo,true"
    })
    public void whatNoAnswerShowsAndNoRequestSaysIsKeptAtAnyDepth(
            String architecture, String language, String mode, boolean typed) throws Exception {
        String model = deep(typed ? " @dto" : "", typed ? " @dtype(?DTO)" : "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, CONFIG, model)) {
            String service = p.file("PlaceCoreService");
            String unshown = language.equals("java")
                    ? "        dto.setHome(" + KEEP + "keepUnshown(entity.getHome(), dto.getHome(), \"box.pin.%s\"));"
                    : "        dto.home = " + KEEP + "keepUnshown(entity.home, dto.home, \"box.pin.%s\")";
            for (String part : new String[] {"hush", "left", "gone"})
                assertTrue(service.contains(String.format(unshown, part)), part + "\n" + service);
            // What the server sets no mapper takes from a DTO: it keeps it itself (whatNoDtoBringsIsKeptByTheMapper).
            assertEquals(!typed, service.contains(String.format(unshown, "auto")), service);
            assertEquals(typed, p.file("CrmMapper").contains("\"box.pin.auto\""), p.file("CrmMapper"));
            assertFalse(service.contains("\"box.pin.lat\""), service);
        }
    }

    /** A part that is masked and set by the server is both: masked in the answers, and the stored one in an update. */
    @ParameterizedTest
    @CsvSource({"hexagonal,java,jpa", "ddd,kotlin,jpa", "layered,java,mybatis", "layered,kotlin,mongo"})
    public void aPartTheServerSetsIsMaskedInTheAnswersAndKept(String architecture, String language, String mode)
            throws Exception {
        boolean nested = !mode.equals("mybatis");
        String model = String.join(
                "\n",
                "entity:",
                "  Trace:",
                "    meta: entity @abstract",
                "    fields:",
                "      auto: string(20) @env:maskphone @readonly",
                "      kept: string(20) @env:masklist @noinput",
                "      none: string(20) @readonly @writeonly",
                "  Pin:",
                "    meta: entity @embeddable @extend(Trace)",
                "    fields:",
                "      fix: string(20) @env:maskphone @updatable(false)",
                nested
                        ? "      geo: Geo @embedded(geo) @readonly\n  Geo:\n    meta: entity @embeddable\n    fields:"
                        : "",
                nested ? "      memo: string(20) @env:maskphone\n      lat: string(9)" : "",
                "  Place:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      placeId: long @id @sequence",
                "      home:    Pin @embedded(home)",
                "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, CONFIG, model)) {
            List<String> parts =
                    nested ? Arrays.asList("fix", "geo.memo", "auto", "kept") : Arrays.asList("fix", "auto", "kept");
            String said = p.annotations("PlaceDTO", "home").toString();
            for (String part : parts) assertTrue(said.contains("part = \"" + part + "\")"), part + "\n" + said);
            assertFalse(said.contains("\"none\"") || said.contains("\"geo.lat\""), said);
            String service = p.file("PlaceCoreService");
            for (String part : new String[] {"auto", "kept", "none"})
                assertTrue(
                        service.contains("keepUnshown(") && service.contains("\"" + part + "\")"),
                        part + "\n" + service);
            // Sent back as shown is the stored one too: where the two marks meet, both hold.
            assertTrue(service.contains("\"auto\", io.elasticore.springboot3.mask.MaskType.PHONE)"), service);
            // Kept whole, and what is in it with it.
            assertEquals(nested, service.contains("\"geo\")"), service);
            assertFalse(service.contains("\"geo.memo\""), service);
            assertTrue(service.contains("\"fix\", io.elasticore.springboot3.mask.MaskType.PHONE)"), service);
            assertTrue(p.file("Pin").contains("JsonIgnore"), p.file("Pin"));
        }
    }

    /** A list in a value is one part of it: kept whole where a request cannot say it, in a value inside as well. */
    @ParameterizedTest
    @CsvSource({"hexagonal,java,jpa", "ddd,kotlin,jpa", "hexagonal,java,mongo"})
    public void aListNoRequestSaysIsKept(String architecture, String language, String mode) throws Exception {
        String model = String.join(
                "\n",
                "enumeration:",
                "  Mood:",
                "    meta: enum @db(code) @json(code)",
                "    fields:",
                "      code: string(10)",
                "    enum:",
                "      CALM: C",
                "entity:",
                "  Geo:",
                "    meta: entity @embeddable",
                "    fields:",
                "      sent: List<String> @readonly",
                "      free: List<String>",
                "  Home:",
                "    meta: entity @embeddable",
                "    fields:",
                "      city:  string(50)",
                "      notes: List<String> @writeonly",
                "      moods: List<Mood> @noinput",
                "      geo:   Geo @embedded(geo)",
                "  Place:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      placeId: long @id @sequence",
                "      home:    Home @embedded(home)",
                "  Stay:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      stayId: long @id @sequence",
                "      made:   Home @embedded(made) @dtype(HomeDTO)",
                "dto:",
                "  HomeDTO:",
                "    meta: dto @template(Home)",
                "    fields:",
                "      geo: --",
                "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, CONFIG, model)) {
            String service = p.file("PlaceCoreService");
            String mapper = p.file("CrmMapper");
            for (String path : new String[] {"notes", "moods", "geo.sent"}) {
                assertTrue(service.contains("keepUnshown(") && service.contains("\"" + path + "\")"), path + service);
            }
            assertFalse(service.contains("\"geo.free\""), service);
            // What the DTO of the value brings none of, the mapper keeps.
            assertTrue(mapper.contains("\"moods\")") && mapper.contains("\"geo\")"), mapper);
        }
    }

    /** The entries' own values are held as DTOs in the layered JPA code: what no DTO brings is kept there too. */
    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    public void whatTheServerSetsInAValueOfAnEntryIsKept(String language) throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Geo:",
                "    meta: entity @embeddable @dto @jsonview",
                "    fields:",
                "      auto: string(20) @readonly",
                "      seen: string(20) @env:maskphone @view(r)",
                "  Pin:",
                "    meta: entity @embeddable @dto",
                "    fields:",
                "      geo: Geo @embedded(in)",
                "  Place:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      placeId: long @id @sequence",
                "      pins:    List<Pin> @dtype(List<PinDTO>)",
                "      home:    Pin @embedded(home)",
                "");
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", CONFIG, model)) {
            assertTrue(p.file("CrmMapper").contains(KEEP + "unshown(\"geo.auto\")"), p.file("CrmMapper"));
            // Masked, and not read by an update: whoever sends the answer's text back, the stored one stays.
            String service = p.file("PlaceCoreService");
            assertTrue(
                    service.contains("masked(\"geo.seen\", io.elasticore.springboot3.mask.MaskType.PHONE), " + KEEP
                            + "unshown(\"geo.seen\")"),
                    service);
            assertTrue(service.contains("\"geo.seen\", io.elasticore.springboot3.mask.MaskType.PHONE)"), service);
        }
    }

    /** The entries of a list whose parts a create and an update do not read alike are matched for that alone. */
    @Test
    public void aListOfValuesReadByViewsIsMatched() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Pin:",
                "    meta: entity @embeddable @dto @jsonview",
                "    fields:",
                "      lat:  string(9)",
                "      note: string(20) @view(ur)",
                "  Place:",
                "    meta: entity @root @editable @expose(20) @jsonview",
                "    fields:",
                "      placeId: long @id @sequence",
                "      pins:    List<Pin> @dtype(List<PinDTO>)",
                "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model)) {
            assertTrue(
                    p.file("PlaceCoreService")
                            .contains("dto.setPins(" + KEEP + "keepEach(entity.getPins(), dto.getPins()));"),
                    p.file("PlaceCoreService"));
        }
        try (GeneratedProject p =
                GeneratedProject.ok("hexagonal", "java", "jpa", "", model.replace(" @view(ur)", ""))) {
            assertFalse(p.file("PlaceCoreService").contains("keepEach"), p.file("PlaceCoreService"));
        }
    }

    /** An update that changes several rows by a search gives each a DTO of its own: what one keeps is no other's. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa", "layered,kotlin,jpa", "layered,java,mybatis", "layered,kotlin,mybatis",
        "hexagonal,java,mybatis", "hexagonal,kotlin,mybatis", "layered,java,mongo", "layered,kotlin,mongo",
        "hexagonal,java,mongo", "hexagonal,kotlin,mongo", "ddd,java,jpa", "hexagonal,kotlin,jpa"
    })
    public void eachRowOfAnUpdateByASearchKeepsItsOwn(String architecture, String language, String mode)
            throws Exception {
        boolean java = language.equals("java");
        String model = model(!architecture.equals("layered"), false, "", "")
                .replace(
                        "      placeId: long @id @sequence\n",
                        "      placeId: long @id @sequence\n      phone: string(20) @env:maskphone\n");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, CONFIG, model)) {
            String service = p.file("PlaceCoreService").replaceAll("\\s+", " ");
            String copy = java
                    ? "for (Place entity : targets) { PlaceDTO own = " + KEEP + "copyOf(dto);"
                    : "for (entity in targets) { val own = " + KEEP + "copyOf(dto)";
            assertTrue(service.contains(copy), service);
            String row = service.substring(service.indexOf(copy));
            assertTrue(row.contains(java ? "own.setPhone(entity.getPhone());" : "own.phone = it"), row);
            assertTrue(
                    row.contains(KEEP
                            + (java
                                    ? "keep(entity.getHome(), own.getHome(), \"tel\""
                                    : "keep(entity.home, own.home, \"tel\"")),
                    row);
            assertTrue(row.contains("Mapper.mapping(own, entity, true"), row);
        }
        // Nothing to keep: the DTO itself, as before.
        try (GeneratedProject p =
                GeneratedProject.ok(architecture, language, mode, CONFIG, model.replace(" @env:maskphone", ""))) {
            String service = p.file("PlaceCoreService");
            assertTrue(service.contains("Mapper.mapping(dto, entity, true"), service);
            assertFalse(service.contains("copyOf"), service);
        }
    }

    private static String values(String dto, String words) {
        return String.join(
                "\n",
                "entity:",
                "  Pin:",
                "    meta: entity @embeddable @dto",
                "    fields:",
                "      tel:  string(20) @env:maskphone",
                "      hush: string(20) @writeonly",
                "      auto: string(20) @readonly",
                "  Place:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      placeId: long @id @sequence",
                "      spots:   List<Pin>" + dto + words,
                "");
    }

    /** A request writes a list of values, as 2.x did: the row holds them. An entry sent back as shown is the stored one. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "hexagonal,java,jpa",
        "ddd,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mongo",
        "layered,kotlin,mongo",
        "hexagonal,java,mongo"
    })
    public void aListOfValuesIsWrittenAndItsEntriesKeepTheirParts(String architecture, String language, String mode)
            throws Exception {
        boolean java = language.equals("java");
        try (GeneratedProject p =
                GeneratedProject.ok(architecture, language, mode, CONFIG, values(" @dtype(List<PinDTO>)", ""))) {
            String mapper = p.file("CrmMapper");
            // What no DTO brings is taken from the stored entry, behind the list the DTO made.
            String made = java
                    ? "keepEach(to.getSpots(), toPinList(e,c), " + KEEP + "unshown(\"auto\"))"
                    : "keepEach(to.spots, toPinList(e,c)?.toMutableList(), " + KEEP + "unshown(\"auto\"))";
            assertTrue(mapper.contains(KEEP + made), mapper);
            String service = p.file("PlaceCoreService");
            String each = KEEP + "keepEach(" + (java ? "entity.getSpots(), dto.getSpots()" : "entity.spots, dto.spots")
                    + ", " + KEEP + "masked(\"tel\", io.elasticore.springboot3.mask.MaskType.PHONE), " + KEEP
                    + "unshown(\"hush\"))";
            assertTrue(service.contains(each), service);
            assertFalse(p.log.contains("Place.spots:"), p.log);
            // Its entries are checked with the request.
            assertTrue(p.annotations("PlaceDTO", "spots").contains("@Valid"), p.file("PlaceDTO"));
            // Over JPA it is a table of its own, and the class says so once.
            assertEquals(
                    mode.equals("jpa") ? 1 : 0,
                    Collections.frequency(p.annotations("Place", "spots"), "@ElementCollection"));
            assertFalse(p.file("Place").contains("@OneToMany"), p.file("Place"));
        }
        try (GeneratedProject p = GeneratedProject.ok(
                architecture,
                language,
                mode,
                CONFIG,
                values(" @dtype(List<PinDTO>)", " @jpa:ElementCollection(fetch=FetchType.EAGER)"))) {
            assertEquals(
                    mode.equals("jpa") ? 1 : 0,
                    p.annotations("Place", "spots").stream()
                            .filter(l -> l.contains("ElementCollection"))
                            .count());
        }
    }

    /** Without a DTO that holds it the list is in no answer and no request, and the build says what to write. */
    @ParameterizedTest
    @CsvSource({"layered,java,jpa", "hexagonal,kotlin,jpa", "hexagonal,java,mongo"})
    public void aListOfValuesInNoDtoIsSaid(String architecture, String language, String mode) throws Exception {
        String said =
                "[crm] Place.spots: a list of value objects is in no DTO by itself, so no answer shows it and no request"
                        + " writes it - give Pin a @dto and the field @dtype(List<PinDTO>), or take it out of the DTO: PlaceDTO,"
                        + " spots: --";
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, CONFIG, values("", ""))) {
            assertTrue(p.log.contains(said), p.log);
            assertFalse(p.file("PlaceDTO").contains("spots"), p.file("PlaceDTO"));
            assertFalse(p.file("PlaceCoreService").contains("keepEach"), p.file("PlaceCoreService"));
        }
        String out = String.join(
                "\n", "dto:", "  PlaceDTO:", "    meta: dto @template(Place)", "    fields:", "      spots: --", "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, CONFIG, values("", "") + out)) {
            assertFalse(p.log.contains("Place.spots:"), p.log);
        }
    }

    /** A value made anew from its DTO takes what no DTO brings from the stored one: what the server set, a part left out. */
    @ParameterizedTest
    @CsvSource({"hexagonal,java,jpa", "ddd,java,mongo", "layered,kotlin,mongo", "layered,java,mybatis"})
    public void whatNoDtoBringsIsKeptByTheMapper(String architecture, String language, String mode) throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Pin:",
                "    meta: entity @embeddable @dto",
                "    fields:",
                "      lat:  string(9)",
                "      auto: string(20) @readonly",
                "      code: string(20)",
                "      sum:  string(20) @transient",
                "  Place:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      placeId: long @id @sequence",
                "      home:    Pin @embedded(home) @dtype(PinDTO)",
                "      whole:   Pin @embedded(whole)",
                "dto:",
                "  PinDTO:",
                "    meta: dto @template(Pin)",
                "    fields:",
                "      code: --",
                "      sum: --",
                "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, CONFIG, model)) {
            String mapper = p.file("CrmMapper");
            boolean java = language.equals("java");
            String stored = java ? "to.getHome()" : "to.home";
            String kept = KEEP + "keepUnshown(" + stored + ", " + KEEP + "keepUnshown(" + stored + ", toEntity(e,"
                    + (java ? "c!=null?c.forValue():null" : "c?.forValue()") + "), \"auto\"), \"code\")";
            assertTrue(mapper.contains(kept), mapper);
            // The DTO holds the other as the value itself, which the service sees to.
            assertEquals(
                    mode.equals("jpa") ? 4 : 2, mapper.split(Pattern.quote("keepUnshown("), -1).length - 1, mapper);
            assertTrue(p.file("PlaceCoreService").contains("\"auto\")"), p.file("PlaceCoreService"));
        }
    }

    /**
     * Where an update replaces the value whole and the DTO holds it as a DTO of it (@dtype, layered MyBatis and MongoDB):
     * that DTO's masked fields are kept as any DTO's nested ones, and so are the parts below them and the ones no answer
     * shows.
     */
    @Test
    public void aDtoOfTheValueKeepsWhatTheUpdateWouldReplace() throws Exception {
        String model = model(false, true, " @dtype(HomeDTO)", "")
                .replace("@embeddable @dto\n", "@embeddable @dto @jsonview\n")
                .replace("      city: ", "      code: string(10) @view(create,update)\n      city: ");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mongo", CONFIG, model)) {
            assertEquals(Collections.emptyList(), masks(p, "PlaceDTO", "home"));
            assertEquals(1, masks(p, "HomeDTO", "tel").size());
            assertEquals(1, masks(p, "HomeDTO", "geo").size());
            String service = p.file("PlaceCoreService");
            String kept =
                    "dto.setHome(io.elasticore.springboot3.mask.MaskedParts.%s(entity.getHome(), dto.getHome(), %s));";
            assertTrue(
                    service.contains(
                            String.format(kept, "keep", "\"geo.memo\", io.elasticore.springboot3.mask.MaskType.EMAIL")),
                    service);
            assertTrue(service.contains(String.format(kept, "keepUnshown", "\"code\"")), service);
            assertTrue(service.contains("dto.getHome().setTel(entity.getHome().getTel())"), service);
            assertFalse(service.contains("MaskedParts.keep(entity.getHome(), dto.getHome(), \"tel\""), service);
        }
    }

    /** What a port sends says what the value is: a DTO made for a port is not masked, one of the API's answers is. */
    @Test
    public void aDtoMadeForAPortIsNotMasked() throws Exception {
        String more = String.join(
                "\n",
                "dto:",
                "  Shipping:",
                "    meta: dto",
                "    fields:",
                "      to: Home",
                "  ShippingForm:",
                "    meta: dto",
                "    fields:",
                "      shipping: Shipping",
                "  Label:",
                "    meta: dto",
                "    fields:",
                "      to: Home",
                "port:",
                "  CarrierPort:",
                "    meta: http @url(\"http://127.0.0.1:1\")",
                "    methods:",
                "      ship:",
                "        meta: method @post(\"/ship\")",
                "        params:",
                "          form: ShippingForm",
                "      move:",
                "        meta: method @post(\"/move\")",
                "        params:",
                "          place: PlaceDTO");
        String said = "crm.CarrierPort sends PlaceDTO, whose home.tel the answers show masked";
        for (String spring : new String[] {"", "    httpPort: spring\n"}) {
            try (GeneratedProject p = GeneratedProject.of(
                    "hexagonal", "java", "jpa", "4", CONFIG + spring, model(true, false, "", more))) {
                assertEquals(0, p.code, p.log);
                assertEquals(Collections.emptyList(), masks(p, "Shipping", "to"));
                assertEquals(Arrays.asList(PHONE), masks(p, "Label", "to"));
                assertEquals(Arrays.asList(PHONE), masks(p, "PlaceDTO", "home"));
                // Spring's client writes a request with the application's JSON, masks included.
                assertEquals(!spring.isEmpty(), p.log.contains(said), p.log);
            }
        }
    }

    /** A part no answer shows at all (@view, JsonViewsTest) is kept where a request leaves it out: nobody saw it. */
    @Test
    public void aPartOfAValueObjectWithoutTheReadViewIsInNoAnswerAndIsKept() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Address:",
                "    meta: entity @embeddable @jsonview",
                "    fields:",
                "      city: string(50)",
                "      code: string(10) @view(create,update)",
                "      door: string(10) @view(create,read)",
                "  Place:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      placeId: long @id @sequence",
                "      home:    Address @Embedded",
                "");
        String hidden = "@JsonProperty(access=JsonProperty.Access.WRITE_ONLY)";
        for (String language : new String[] {"java", "kotlin"}) {
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", "", model)) {
                assertTrue(p.annotations("Address", "code").contains(hidden));
                assertFalse(p.annotations("Address", "door").contains(hidden));
                // The domain names nothing of the API's: no Views on the value class.
                assertFalse(p.file("Address").contains("Views"), p.file("Address"));
                String service = p.file("PlaceCoreService");
                String get = language.equals("java") ? "entity.getHome(), dto.getHome()" : "entity.home, dto.home";
                assertTrue(service.contains("MaskedParts.keepUnshown(" + get + ", \"code\")"), service);
                assertTrue(
                        p.log.contains("Address.door: @view(create,read) - a value object is sent and stored whole"));
                assertFalse(p.log.contains("Address.code:"), p.log);
            }
        }
    }

    /**
     * Held as a DTO of it, a value follows the DTO's views. Layered JPA writes it into the row's own, so what an update
     * does not read stays; where it is written whole, that is put back first - and none of it that the value class has
     * not, or has as another type. A value the row did not have is read as a create reads it, and gets its defaults.
     */
    @ParameterizedTest
    @CsvSource({"java,jpa", "kotlin,jpa", "java,mybatis", "kotlin,mybatis", "java,mongo"})
    public void whatAnUpdateDoesNotReadOfAValueHeldAsADtoIsKept(String language, String mode) throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Address:",
                "    meta: entity @embeddable @jsonview",
                "    fields:",
                "      city: string(50)",
                "      code: string(10) @view(create,update)",
                "      door: string(10) @view(create,read)",
                "      lift: int @view(read)",
                "      runs: int! @primitive @view(read)",
                "  Place:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      placeId: long @id @sequence",
                "      home:    Address @Embedded @dtype(AddressDTO)",
                "dto:",
                "  AddressDTO:",
                "    meta: dto @template(Address)",
                "    fields:",
                "      lift: string(5) @view(read)",
                "      note: string(5) @view(read)",
                "");
        try (GeneratedProject p = GeneratedProject.ok("layered", language, mode, "", model)) {
            String service = p.file("PlaceCoreService");
            if (mode.equals("jpa")) {
                assertFalse(service.contains("MaskedParts"), service);
                // Sent whole is what a DTO holds as the value itself: not so here.
                assertFalse(p.log.contains("sent and stored whole"), p.log);
                String made = language.equals("java")
                        ? "if(to.getHome() == null){ io.elasticore.springboot3.view.RequestView.asNew(from.getHome());"
                                + " createDefaults(from.getHome()); to.setHome(new Address()); }"
                        : "if(to.home == null){ io.elasticore.springboot3.view.RequestView.asNew(from.home)"
                                + " createDefaults(from.home!!) to.home = Address() }";
                String mapper = p.file("CrmMapper").replaceAll("\\s+", " ");
                assertTrue(mapper.contains(made), mapper);
                // Another domain's mapper makes such a value too, and asks this one for its defaults.
                assertTrue(
                        mapper.contains(
                                language.equals("java")
                                        ? "public static void createDefaults(AddressDTO from){"
                                        : "/ fun createDefaults(from: AddressDTO) {"),
                        mapper);
                return;
            }
            String call = language.equals("java")
                    ? "MaskedParts.keepUnshown(entity.getHome(), dto.getHome(), "
                    : "MaskedParts.keepUnshown(entity.home, dto.home, ";
            assertTrue(service.contains(call + "\"code\")"), service);
            assertTrue(service.contains(call + "\"door\")"), service);
            assertTrue(service.contains(call + "\"runs\")"), service);
            for (String none : new String[] {"city", "lift", "note"})
                assertFalse(service.contains("\"" + none + "\")"), service);
        }
    }

    /** Only a text can be shown with asterisks: a number of a value object stops the build. */
    @Test
    public void aMaskOnANumberOfAValueObjectStopsTheBuild() throws Exception {
        String model = model(true, false, "", "").replace("tel:  string(20)", "tel:  long");
        try (GeneratedProject p = GeneratedProject.of("ddd", "java", "jpa", "3", CONFIG, model)) {
            assertEquals(1, p.code, p.log);
            assertEquals(1, p.failures.size(), p.failures.toString());
            assertTrue(p.failures.get(0).contains("Home.tel:"), p.failures.get(0));
            assertTrue(p.failures.get(0).contains("Declare the field as a string"), p.failures.get(0));
        }
    }

    @Test
    public void aModelWithoutAMaskedPartHasNoLineOfIt() throws Exception {
        String model = model(true, true, "", "").replace(" @env:maskphone", "").replace(" @env:maskmail", "");
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", CONFIG, model)) {
            assertFalse(p.file("PlaceDTO").contains("Mask"));
            assertFalse(p.file("PlaceCoreService").contains("Mask"));
        }
    }
}
