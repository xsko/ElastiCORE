package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * An entity that takes a field over from an {@code @abstract} class is served, checked, stored and described as one that
 * declares the field: for every word a field can have, one entity declares it and another one takes it over, and all that
 * is generated but the class files themselves says the same of both.
 *
 * <p>A word that is new gets a line in {@link #CASES}. {@code OwnFieldsTest} holds the other end: which rules may ask for
 * the declared fields alone.
 */
class DeclaredBesideInheritedTest {

    /** What is asked of one word: the fields that carry it, and what the entity has beside them. */
    private static final class Case {
        final String name;
        final String fields;
        String meta = "";
        String own = "";
        String beside = "";
        String sections = "";
        String only;
        boolean needsCommands;

        Case(String name, String... fields) {
            this.name = name;
            this.fields = String.join("\n", fields);
        }

        /** Words of the entity's own meta line. */
        Case meta(String words) {
            meta = words;
            return this;
        }

        /** Fields the entity declares in both. */
        Case own(String... lines) {
            own = String.join("\n", lines);
            return this;
        }

        /** Another entity of the model. */
        Case beside(String... lines) {
            beside = String.join("\n", lines);
            return this;
        }

        Case sections(String... lines) {
            sections = String.join("\n", lines);
            return this;
        }

        /** The forms that write it: "jpa", "mybatis:hexagonal". */
        Case only(String forms) {
            only = forms;
            return this;
        }

        /**
         * A state is closed where commands move it, and an @editable root of ddd and hexagonal has none. One it declares is
         * closed there all the same; one it takes over goes on being a request's (InheritedReferenceTest).
         */
        Case needsCommands() {
            needsCommands = true;
            return this;
        }

        boolean in(String mode, String architecture) {
            return only == null
                    || Arrays.asList(only.split(" ")).contains(mode)
                    || Arrays.asList(only.split(" ")).contains(mode + ":" + architecture);
        }
    }

    private static final String[] LIFECYCLE = {"states:", "  phase:", "    initial: OPEN", "    close: OPEN -> SHUT"};

    private static final String[] LINE = {
        "Line@N@:",
        "  meta: entity @aggregate(@E@) @dto",
        "  fields:",
        "    lineId: long @id @sequence",
        "    owner: @E@ @ManyToOne",
        "    text: string(9)"
    };

    private static final String GUARDED = "@access(read=user, create=user, update=user, delete=admin)";

    private static final List<Case> CASES = Collections.unmodifiableList(Arrays.asList(
            new Case("text", "note: string(30)"),
            new Case("required", "note: string(30)!"),
            new Case("notblank", "note: string(30)! @notblank"),
            new Case("search like", "note: string(30) @search(like)"),
            new Case("search eq", "note: string(30) @search"),
            new Case("search range", "rank: int @search(between)"),
            new Case("search flag", "note: string(30) @searchFlag(noNote, isNull)"),
            new Case("unique", "note: string(30) @unique"),
            new Case("default", "note: string(30) @default(\"x\")", "rank: int! @default(5)"),
            new Case("readonly", "note: string(30) @readonly", "memo: string(9) @noinput"),
            new Case("updatable", "note: string(30) @updatable(false)"),
            new Case("view", "note: string(30) @view(create,read)", "memo: string(9) @view(read)").meta("@jsonview"),
            new Case("writeonly", "note: string(30) @writeonly", "memo: string(9) @jsonignore"),
            new Case("mask", "tel: string(20) @env:mask"),
            new Case("admin", "note: string(30) @access(admin)").meta(GUARDED),
            new Case("owner", "holder: long")
                    .meta("@owner(holder) @access(read=owner, create=user, update=owner, delete=owner)"),
            new Case("owner readonly", "holder: long @readonly")
                    .meta("@owner(holder) @access(read=owner, create=user, update=owner, delete=owner)"),
            new Case(
                            "signin",
                            "mail: string(80)! @login",
                            "secret: string(200)! @password",
                            "role: Rank @role @access(admin) @default(LOW)")
                    .meta("@signin @owner(@ID@) @access(read=owner, create=public, update=owner, delete=admin)"),
            new Case("encrypt", "tel: string(30) @encrypt", "fax: string(30) @encrypt @search(eq)").only("jpa mybatis"),
            new Case("html", "body: html @safe(basic) @plain(bodyText)", "bodyText: text"),
            new Case("deleted", "goneAt: datetime @deleted"),
            new Case("bounds", "rank: int @min(1) @max(9)", "rate: decimal(10.2) @min(0.5)"),
            new Case("pattern", "code: string(9) @pattern(\"[A-Z]+\")", "mail: string(80) @email"),
            new Case("length", "note: string(30) @length(min=2)"),
            new Case("dates", "born: date @past", "madeAt: datetime", "soldOn: date @search(between)"),
            new Case("money", "cost: money(12.2)"),
            new Case("enum", "rank: Rank", "grade: Rank @search(in)"),
            new Case("json", "extra: json", "note: text"),
            new Case("primitive", "rank: int! @primitive", "done: boolean @searchFlag(isDone, isTrue)"),
            new Case("label", "note: string(30) @label(en=Note) -- The note"),
            new Case("column", "note: string(30) @column(n_ote)"),
            new Case("transient", "note: string(30) @transient"),
            new Case(
                    "native json",
                    "note: string(30) @dto:com.fasterxml.jackson.annotation.JsonIgnore",
                    "rank: int @default(3)"),
            new Case("dtype", "rank: int @dtype(Long)"),
            new Case("version", "rev: long @jpa:Version"),
            new Case(
                    "auditing",
                    "madeAt: datetime @jpa:org.springframework.data.annotation.CreatedDate",
                    "madeBy: string(30) @jpa:org.springframework.data.annotation.CreatedBy"),
            new Case("formula", "up: string(30) @formula(\"upper(name)\")").only("jpa"),
            new Case("sort", "rank: int").meta("@sort(rank-)"),
            new Case("index", "note: string(30)").meta("@index(name=ix_@E@, columnList=\"note\")"),
            new Case("editable", "note: string(30) @editable", "memo: string(9)"),
            new Case("behavior", "note: string(30) @behavior").own("memo: string(9) @editable"),
            new Case("states", "phase: Phase")
                    .own("memo: string(9) @editable")
                    .sections(LIFECYCLE)
                    .needsCommands(),
            new Case("stamp", "phase: Phase", "shutAt: datetime @stamp(SHUT)")
                    .sections(LIFECYCLE)
                    .needsCommands(),
            new Case("compute", "price: int @editable", "count: int @editable", "total: int @compute(price * count)"),
            new Case("compute own", "price: int @editable", "count: int @editable")
                    .own("total: int @compute(price * count)"),
            new Case("snapshot", "buyer: Buyer @ManyToOne @editable", "title: string(9) @snapshot(buyer.title)"),
            new Case("snapshot own", "buyer: Buyer @ManyToOne").own("title: string(9) @snapshot(buyer.title)"),
            new Case("invariant", "low: int @editable", "high: int @editable").meta("@invariant(low <= high)"),
            new Case("event", "note: string(30) @editable").meta("@event(created(note))"),
            new Case("factory", "note: string(30)!").meta("@factory"),
            new Case("value", "home: Spot @embedded(home)"),
            new Case("value editable", "home: Spot @embedded(home) @editable"),
            new Case("values", "homes: List<Spot> @dtype(List<SpotDTO>)").only("jpa mongo"),
            new Case("values editable", "homes: List<Spot> @dtype(List<SpotDTO>) @editable").only("jpa mongo"),
            new Case("list of texts", "words: List<string> @editable", "ranks: List<Rank> @editable").only("jpa mongo"),
            new Case("relation", "buyer: Buyer @ManyToOne"),
            new Case("relation editable", "buyer: Buyer @ManyToOne @editable"),
            new Case("relation behavior", "buyer: Buyer @ManyToOne @behavior").own("memo: string(9) @editable"),
            new Case("relation required", "buyer: Buyer! @ManyToOne"),
            new Case("relation search", "buyer: Buyer @ManyToOne @search"),
            new Case("relation readonly", "buyer: Buyer @ManyToOne @readonly"),
            new Case("relation updatable", "buyer: Buyer @ManyToOne @updatable(false)"),
            new Case("relation admin", "buyer: Buyer @ManyToOne @access(admin)").meta(GUARDED),
            new Case("relation joinBy", "buyerNo: long", "buyer: Buyer @ManyToOne @joinBy(buyerNo)")
                    .only("jpa mybatis"),
            new Case("relation objectref", "buyer: Buyer @ManyToOne @objectref"),
            new Case("relation fetch", "buyer: Buyer @ManyToOne @fetchjoin"),
            new Case("relation transient", "buyer: Buyer @transient"),
            new Case("one to one", "buyer: Buyer @OneToOne"),
            new Case("one member", "sheet: Sheet@N@ @OneToOne @cascade(ALL) @dtype(Sheet@N@DTO) @editable")
                    .beside(
                            "Sheet@N@:",
                            "  meta: entity @aggregate(@E@) @dto",
                            "  fields:",
                            "    sheetId: long @id @sequence",
                            "    text: string(9)")
                    .only("jpa mybatis:hexagonal"),
            new Case(
                            "members",
                            "lines: List<Line@N@> @OneToMany(mappedBy=\"owner\") @dtype(List<Line@N@DTO>) @editable")
                    .beside(LINE),
            new Case(
                            "members counted",
                            "lines: List<Line@N@> @OneToMany(mappedBy=\"owner\") @dtype(List<Line@N@DTO>) @minsize(1) @editable")
                    .beside(LINE),
            new Case("many to many", "tags: List<Buyer> @ManyToMany @dtype(List<BuyerDTO>)").only("jpa")));

    private static final String HEAD = String.join(
            "\n",
            "enumeration:",
            "  Rank:",
            "    meta: enumeration",
            "    fields:",
            "      code: string(1)",
            "    enum:",
            "      LOW: L",
            "      HIGH: H",
            "  Phase:",
            "    meta: enumeration",
            "    fields:",
            "      code: string(1)",
            "    enum:",
            "      OPEN: O",
            "      SHUT: S",
            "entity:",
            "  Spot:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      city: string(30)",
            "      lot: string(9)",
            "  Buyer:",
            "    meta: entity @root @editable @dto @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      title: string(9)",
            "");

    private static final String CONFIG = "    schemaInfo: model\n    annotations:\n      mask:"
            + " \"@dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.PHONE)\"\n";

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,java,mybatis",
        "hexagonal,java,jpa",
        "hexagonal,java,mongo",
        "layered,kotlin,jpa",
        "hexagonal,kotlin,mybatis"
    })
    void theSameIsGenerated(String architecture, String language, String mode) throws Exception {
        try (GeneratedProject declared = GeneratedProject.of(
                        architecture, language, mode, "3", CONFIG, model(architecture, mode, false));
                GeneratedProject inherited = GeneratedProject.of(
                        architecture, language, mode, "3", CONFIG, model(architecture, mode, true))) {
            assertEquals("[]", declared.failures.toString());
            assertEquals("[]", inherited.failures.toString());
            Map<String, List<String>> own = linesOf(declared);
            Map<String, List<String>> taken = linesOf(inherited);
            assertTrue(own.size() > CASES.size(), "generated " + own.size() + " files");
            assertEquals("", differences(own, taken));
        }
    }

    @ParameterizedTest
    @CsvSource({"layered", "hexagonal"})
    void theSameIsInTheClient(String architecture) throws Exception {
        try (GeneratedProject declared =
                        GeneratedProject.typescript(architecture, "jpa", model(architecture, "jpa", false));
                GeneratedProject inherited =
                        GeneratedProject.typescript(architecture, "jpa", model(architecture, "jpa", true))) {
            assertEquals("", differences(linesOf(declared), linesOf(inherited)));
        }
    }

    /**
     * The one place where the two differ: a root of ddd and hexagonal that has an @editable field of its own. What it
     * declares beside that without the word is refused by a PUT; what it takes over was taken in every release, and stays
     * so, with a warning. What a word closes is closed for both.
     */
    @ParameterizedTest
    @CsvSource({"hexagonal,java,jpa", "ddd,java,mybatis", "hexagonal,kotlin,jpa", "hexagonal,java,mongo"})
    void whatAnHeirWithAnEditableFieldGoesOnTaking(String architecture, String language, String mode) throws Exception {
        String head = "  %s:\n    meta: entity @root @expose(20)%s\n    fields:\n      saleId: long @id @sequence\n"
                + "      name: string(9) @editable\n";
        String fields =
                "      note: string(9)\n      buyer: Buyer @ManyToOne\n      once: string(9) @updatable(false)\n"
                        + "      shown: string(9) @readonly\n      hid: string(9) @jsonignore\n      own: string(9) @behavior\n"
                        + "      open: string(9) @editable\n";
        String model = HEAD + "  Base:\n    meta: entity @abstract\n    fields:\n" + fields
                + String.format(head, "Heir", " @extend(Base)") + String.format(head, "Sale", "") + fields
                // Nothing of its own is editable: what the words say, and no more.
                + "  Quiet:\n    meta: entity @root @expose(20) @extend(Base)\n    fields:\n"
                + "      saleId: long @id @sequence\n      name: string(9)\n";
        try (GeneratedProject p = GeneratedProject.of(architecture, language, mode, "3", CONFIG, model)) {
            assertEquals("[]", p.failures.toString());
            // The JSON of the DTO takes no hid.
            assertEquals("buyerId hid name note once open", setByAPut(p, "Heir"));
            assertEquals("name open", setByAPut(p, "Sale"));
            assertEquals("open", setByAPut(p, "Quiet"));
            assertTrue(
                    p.log.contains("Heir: PUT sets note, buyer of the @abstract class above, which say no @editable"),
                    p.log);
            assertEquals(1, p.log.split("of the @abstract class above, which say", -1).length - 1, p.log);
        }
    }

    /** The warning names what a PUT sets, an administrator's where the word says so, and nothing a word closes. */
    @ParameterizedTest
    @CsvSource({"hexagonal,java,jpa", "ddd,java,mybatis", "hexagonal,kotlin,jpa", "hexagonal,java,mongo"})
    void theWarningNamesWhatAPutSets(String architecture, String language, String mode) throws Exception {
        String[] closed = {
            "@readonly",
            "@noinput",
            "@view(read)",
            "@view(create,read)",
            "@updatable(false)",
            "@jsonignore",
            "@behavior",
            "@dto:" + JACKSON + "JsonIgnore",
            "@dto:" + JACKSON + "JsonProperty(access = " + JACKSON + "JsonProperty.Access.READ_ONLY)"
        };
        StringBuilder fields = new StringBuilder();
        for (int i = 0; i < closed.length; i++) {
            fields.append(String.format("      shut%d: string(9) %s\n", i, closed[i]))
                    .append(String.format("      held%d: Buyer @ManyToOne %s\n", i, closed[i]));
        }
        fields.append("      note: string(9) @writeonly\n      buyer: Buyer @ManyToOne @nooutput\n")
                .append("      rank: string(9) @access(admin)\n      boss: Buyer @ManyToOne @access(admin)\n");
        String model = HEAD + "  Base:\n    meta: entity @abstract\n    fields:\n" + fields
                + "  Heir:\n    meta: entity @root @dto @expose(20) @jsonview @extend(Base)\n    fields:\n"
                + "      saleId: long @id @sequence\n      name: string(9) @editable\n";
        try (GeneratedProject p = GeneratedProject.of(architecture, language, mode, "3", CONFIG, model)) {
            assertEquals("[]", p.failures.toString());
            assertTrue(
                    p.log.contains("Heir: PUT sets note, rank, buyer, boss of the @abstract class above, which"),
                    p.log);
        }
    }

    /** The fields a mapping from the DTO writes into the row itself; those of its creation go to its creation writer. */
    private static String setByAPut(GeneratedProject p, String name) throws Exception {
        String text = p.file("CrmMapper");
        Matcher body = Pattern.compile("(?s)mapping\\((?:" + name + "DTO from|from: ?" + name
                        + "DTO)[^)]*\\) ?(?:: Unit ?)?\\{(.*?)\\n    \\}")
                .matcher(text);
        TreeSet<String> set = new TreeSet<String>();
        while (body.find()) {
            Matcher to = Pattern.compile("\\bto(?:::set|\\.)(\\w+)( = v)?").matcher(body.group(1));
            while (to.find()) {
                if (to.group(0).startsWith("to.") && to.group(2) == null) continue;
                set.add(Character.toLowerCase(to.group(1).charAt(0))
                        + to.group(1).substring(1));
            }
        }
        set.remove("saleId");
        return String.join(" ", set);
    }

    // ---- what a word means: two that are wrong alike agree with each other

    private static final String JACKSON = "com.fasterxml.jackson.annotation.";
    private static final String HIDE = CONFIG + "      hide: \"@dto:" + JACKSON + "JsonIgnore\"\n";
    private static final String OUT = "@JsonProperty(access=JsonProperty.Access.READ_ONLY)";
    private static final String IN = "@JsonProperty(access=JsonProperty.Access.WRITE_ONLY)";

    /** The words on a field, and what the JSON of a DTO says then: shown and taken, only the one, or neither. */
    private static final String[][] MEANS = {
        {"", ""},
        {"@readonly", OUT},
        {"@noinput", OUT},
        {"@writeonly", IN},
        {"@nooutput", IN},
        {"@jsonignore", "@JsonIgnore"},
        {"@writeonly @readonly", "@JsonIgnore"},
        {"@view(create,update)", IN},
        {"@view(create,update) @readonly", "@JsonIgnore"},
        {"@view(read)", ""},
        {"@updatable(false)", ""},
        {"@env:hide", "@JsonIgnore"},
        {"@dto:" + JACKSON + "JsonIgnore", "@JsonIgnore"},
        {"@dto:" + JACKSON + "JsonProperty(access = " + JACKSON + "JsonProperty.Access.READ_ONLY)", OUT},
        {"@dto:" + JACKSON + "JsonProperty(access = " + JACKSON + "JsonProperty.Access.WRITE_ONLY)", IN},
        {
            "@readonly @dto:" + JACKSON + "JsonProperty(access = " + JACKSON + "JsonProperty.Access.WRITE_ONLY)",
            "@JsonIgnore"
        }
    };

    /** A DTO that declares the key of a relation, by the name it has or by one of its own, shows what the relation shows. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "hexagonal,java,jpa",
        "layered,java,mybatis",
        "layered,kotlin,jpa",
        "layered,java,mongo"
    })
    void theKeyTheDtoDeclaresItselfStandsForTheRelation(String architecture, String language, String mode)
            throws Exception {
        String model = HEAD + "  Sale:\n    meta: entity @root @editable @expose(20) @jsonview\n    fields:\n"
                + "      saleId: long @id @sequence\n      agent: Buyer @ManyToOne @writeonly\n"
                + "      maker: Buyer @ManyToOne @nooutput\n      owner: Buyer @ManyToOne @view(read)\n"
                + "      giver: Buyer @ManyToOne @jsonignore\n      taker: Buyer @ManyToOne\n"
                + "      seller: Buyer @ManyToOne @readonly\n      broker: Buyer @ManyToOne @noinput\n"
                + "dto:\n  SaleDTO:\n    meta: dto @template(Sale)\n    fields:\n"
                + "      agentBuyerId: long @ref(agent.buyerId)\n      makerNo: long @ref(maker.buyerId)\n"
                + "      ownerNo: long @ref(owner.buyerId)\n      giverNo: long @ref(giver.buyerId)\n"
                + "      takerNo: long @ref(taker.buyerId)\n      agentTitle: string(9) @ref(agent.title)\n"
                + "      sellerNo: long @ref(seller.buyerId)\n      brokerBuyerId: long @ref(broker.buyerId)\n";
        try (GeneratedProject p = GeneratedProject.of(architecture, language, mode, "3", CONFIG, model)) {
            assertEquals("[]", p.failures.toString());
            assertTrue(p.annotations("SaleDTO", "agentBuyerId").contains(IN), p.file("SaleDTO"));
            // Held by its identity, a relation has that in the DTO, whatever the DTO calls the key; the build says so.
            boolean byId = "hexagonal".equals(architecture);
            String key = byId ? "BuyerId" : "No";
            assertTrue(p.annotations("SaleDTO", "maker" + key).contains(IN), p.file("SaleDTO"));
            assertTrue(p.annotations("SaleDTO", "owner" + key).toString().contains("Views.Read"), p.file("SaleDTO"));
            // What no request sets: the documents say so, and no mapper sets the relation from it, as it does from the
            // plain
            // one. What the entity holds itself is read by the same name for the answer.
            String mapper = p.file("CrmMapper");
            int answers = byId ? 1 : 0;
            assertTrue(readsOf(mapper, "taker" + key) > answers, mapper);
            for (String own : new String[] {"seller" + key, "brokerBuyerId"}) {
                assertTrue(
                        p.file("SaleDTO").contains("\"" + own + "\" , accessMode = Schema.AccessMode.READ_ONLY"), own);
                assertTrue(readsOf(mapper, own) <= answers, own + "\n" + mapper);
            }
            if (byId) {
                assertTrue(p.annotations("SaleDTO", "giver" + key).contains("@JsonIgnore"), p.file("SaleDTO"));
                assertFalse(p.log.contains("shows a value giver leaves out"), p.log);
                return;
            }
            // Any value of a row whose relation is not answered is not answered, as its key is.
            assertTrue(p.annotations("SaleDTO", "agentTitle").contains(IN), p.file("SaleDTO"));
            for (String own : new String[] {"giverNo", "takerNo"}) {
                String said = p.annotations("SaleDTO", own).toString();
                assertTrue(
                        !said.contains("JsonProperty") && !said.contains("JsonView") && !said.contains("Ignore"),
                        own + said);
            }
            assertTrue(
                    p.log.contains("SaleDTO.giverNo shows a value giver leaves out of the JSON (@jsonignore)"), p.log);
        }
    }

    /** How often the mapper reads the property of a row or a DTO, a search's apart. */
    private static int readsOf(String mapper, String property) {
        String getter = "get" + Character.toUpperCase(property.charAt(0)) + property.substring(1) + "\\(\\)";
        Matcher m = Pattern.compile("(\\w+)!{0,2}\\.(?:" + getter + "|" + property + "\\b)")
                .matcher(mapper);
        int n = 0;
        while (m.find()) if (!m.group(1).equals("searchDTO") && !m.group(1).equals("to")) n++;
        return n;
    }

    /** A field, or the key of a relation, the DTO declares again is its own: the build says so, whatever leaves it out. */
    @ParameterizedTest
    @CsvSource({"layered,java,jpa", "hexagonal,java,jpa", "layered,kotlin,mybatis"})
    void whatTheEntityLeavesOutAndTheDtoDeclaresAgainIsSaid(String architecture, String language, String mode)
            throws Exception {
        String property = "@dto:" + JACKSON + "JsonProperty(access = " + JACKSON + "JsonProperty.Access.";
        String[][] fields = {
            {"word", "@jsonignore", "@jsonignore"},
            {"ignored", "@dto:" + JACKSON + "JsonIgnore", "@dto:JsonIgnore"},
            {"macro", "@env:hide", "@dto:JsonIgnore"},
            {"written", property + "WRITE_ONLY)", "@dto:JsonProperty(access = WRITE_ONLY)"},
            {"kept", "@dto:" + JACKSON + "JsonIgnore(false)", null},
            {"told", property + "READ_ONLY)", null},
            {"plain", "", null}
        };
        StringBuilder entity = new StringBuilder();
        StringBuilder dto = new StringBuilder();
        for (String[] f : fields) {
            entity.append(
                    String.format("      %s: string(9) %s\n      %sBy: Buyer @ManyToOne %s\n", f[0], f[1], f[0], f[1]));
            dto.append(String.format(
                    "      %s: string(9)\n      %sByBuyerId: long @ref(%sBy.buyerId)\n", f[0], f[0], f[0]));
        }
        String model = HEAD + "  Sale:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      saleId: long @id @sequence\n" + entity
                + "dto:\n  SaleDTO:\n    meta: dto @template(Sale)\n    fields:\n" + dto;
        try (GeneratedProject p = GeneratedProject.of(architecture, language, mode, "3", HIDE, model)) {
            assertEquals("[]", p.failures.toString());
            for (String[] f : fields) {
                for (String[] of : new String[][] {{f[0], "Sale." + f[0]}, {f[0] + "ByBuyerId", f[0] + "By"}}) {
                    String said = "SaleDTO." + of[0] + " shows a value " + of[1] + " leaves out of the JSON (";
                    assertEquals(f[2] != null, p.log.contains(said + f[2] + ")"), said + f[2]);
                    assertEquals(f[2] != null, p.log.contains(said), said);
                    String now = p.annotations("SaleDTO", of[0]).toString();
                    assertFalse(now.contains("Ignore") || now.contains("WRITE_ONLY"), of[0] + now);
                }
            }
        }
    }

    /** What @writeonly hides is searched where the model says @search, the key of a relation as a field. */
    @ParameterizedTest
    @CsvSource({"layered,java,jpa", "hexagonal,java,jpa", "layered,java,mybatis", "layered,kotlin,mongo"})
    void whatIsNeverAnsweredIsSearchedWhereItSaysSo(String architecture, String language, String mode)
            throws Exception {
        String fields =
                "      note: string(9) @writeonly\n      agent: Buyer @ManyToOne @writeonly\n      told: string(9) @nooutput\n"
                        + "      maker: Buyer @ManyToOne @nooutput\n      code: string(9) @writeonly @search(eq)\n"
                        + "      owner: Buyer @ManyToOne @writeonly @search(eq)\n      hid: string(9) @jsonignore\n"
                        + "      giver: Buyer @ManyToOne @jsonignore\n";
        String head =
                "    meta: entity @root @editable @dto @expose(20)%s\n    fields:\n      saleId: long @id @sequence\n";
        String model = HEAD + "  Base:\n    meta: entity @abstract\n    fields:\n" + fields
                + "  Heir:\n" + String.format(head, " @extend(Base)")
                + "  Sale:\n" + String.format(head, "") + fields;
        try (GeneratedProject p = GeneratedProject.of(architecture, language, mode, "3", CONFIG, model)) {
            assertEquals("[]", p.failures.toString());
            for (String dto : new String[] {"SaleSrchDTO", "HeirSrchDTO"}) {
                String text = p.file(dto);
                for (String name : "code ownerBuyerId hid giverBuyerId".split(" "))
                    assertTrue(text.matches("(?s).*\\b" + name + "\\b.*"), dto + " " + name + "\n" + text);
                for (String name : "note agentBuyerId told makerBuyerId".split(" "))
                    assertTrue(!text.matches("(?s).*\\b" + name + "\\b.*"), dto + " " + name + "\n" + text);
            }
        }
    }

    /** On a plain field, on the row a relation shows and on the key it is sent by; declared, and from a class above. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "hexagonal,java,jpa",
        "layered,java,mybatis",
        "hexagonal,java,mongo",
        "layered,kotlin,jpa",
        "hexagonal,kotlin,mybatis"
    })
    void aWordMeansTheSameWhereverItStands(String architecture, String language, String mode) throws Exception {
        StringBuilder fields = new StringBuilder();
        List<String> expected = new ArrayList<String>();
        for (int i = 0; i < MEANS.length; i++) {
            fields.append(String.format("      note%d: string(9) %s\n", i, MEANS[i][0]))
                    .append(String.format("      agent%d: Buyer @ManyToOne %s\n", i, MEANS[i][0]));
            for (String name : new String[] {"note" + i, "agent" + i, "agent" + i + "BuyerId"}) {
                expected.add(name + " " + MEANS[i][0] + ": " + MEANS[i][1]);
            }
        }
        String head =
                "    meta: entity @root @editable @dto @expose(20) @jsonview%s\n    fields:\n      saleId: long @id @sequence\n";
        String model = HEAD + "  Base:\n    meta: entity @abstract\n    fields:\n" + fields
                + "  Heir:\n" + String.format(head, " @extend(Base)")
                + "  Sale:\n" + String.format(head, "") + fields;
        try (GeneratedProject p = GeneratedProject.of(architecture, language, mode, "3", HIDE, model)) {
            assertEquals("[]", p.failures.toString());
            for (String dto : new String[] {"SaleDTO", "HeirDTO"}) {
                List<String> said = new ArrayList<String>();
                for (String line : expected) {
                    List<String> found = p.annotations(dto, line.substring(0, line.indexOf(' ')));
                    found.removeIf(l -> !l.contains("JsonProperty") && !l.contains("JsonIgnore"));
                    said.add(line.substring(0, line.indexOf(": ") + 2) + String.join(" ", found));
                }
                assertEquals(String.join("\n", expected), String.join("\n", said), dto);
            }
        }
    }

    // ---- the two models

    /** One root for each case; under hexagonal a second one, which its own class changes (no @editable). */
    private static String model(String architecture, String mode, boolean inherited) {
        StringBuilder out = new StringBuilder(HEAD);
        for (Case c : CASES) {
            if (!c.in(mode, architecture)) continue;
            for (String kind : "layered".equals(architecture) ? new String[] {"E"} : new String[] {"E", "S"}) {
                if (c.needsCommands && !"layered".equals(architecture) && "E".equals(kind)) continue;
                StringBuilder n = new StringBuilder();
                for (String word : c.name.split(" ")) {
                    n.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
                }
                String name = n + kind;
                if (inherited) {
                    out.append("  B").append(name).append(":\n    meta: entity @abstract\n    fields:\n");
                    indent(out, c.fields, 6, name);
                }
                out.append("  T").append(name).append(":\n    meta: entity @root @expose(20)");
                out.append("E".equals(kind) ? " @editable " : " ").append(fill(c.meta, name));
                if (inherited) out.append(" @extend(B").append(name).append(')');
                out.append("\n    fields:\n      t")
                        .append(name)
                        .append("Id: long @id @sequence\n      name: string(9)\n");
                indent(out, c.own, 6, name);
                if (!inherited) indent(out, c.fields, 6, name);
                indent(out, c.sections, 4, name);
                indent(out, c.beside, 2, name);
            }
        }
        return out.toString();
    }

    private static void indent(StringBuilder out, String lines, int depth, String name) {
        for (String line : fill(lines, name).split("\n")) {
            if (line.isEmpty()) continue;
            for (int i = 0; i < depth; i++) out.append(' ');
            out.append(line).append('\n');
        }
    }

    private static String fill(String text, String name) {
        return text.replace("@N@", name).replace("@E@", "T" + name).replace("@ID@", "t" + name + "Id");
    }

    // ---- what is compared

    private static final Pattern PARENT = Pattern.compile("\\bB(?=[A-Z]\\w*[ES]\\b)");
    private static final Pattern NAMES = Pattern.compile("\\((\"[\\w.]+\",\\s*)+\"[\\w.]+\"\\)");
    private static final Pattern NAME = Pattern.compile("\"[\\w.]+\"");

    /** The mapper says where the fields of a class above begin (isSkip): the entity's own have no such place. */
    private static final Pattern BOUNDARY = Pattern.compile("if ?\\(isSkip\\([^;{]*?\\)\\) return;?");

    private static final Pattern NOISE =
            Pattern.compile("[\\[\\]{}();,*/]*|\\*.*|/\\*\\*.*|//.*|#.*|(import|package) .*");

    /** The lines of each file that is no class of the model, in no order: a class above has its fields first. */
    private static Map<String, List<String>> linesOf(GeneratedProject p) throws Exception {
        Map<String, List<String>> out = new TreeMap<String, List<String>>();
        for (Map.Entry<String, String> file : p.files().entrySet()) {
            String path = file.getKey();
            if (path.contains("/domain/model/")
                    || path.contains("/blueprint/")
                    || path.startsWith(".")
                    || path.endsWith("ts-client.model")) continue;
            String text = PARENT.matcher(file.getValue()).replaceAll("T");
            text = BOUNDARY.matcher(text).replaceAll("");
            if (path.endsWith(".xml")) text = text.replaceAll(", | ?\\(|\\)|(?=</)", "\n");
            List<String> lines = new ArrayList<String>();
            Matcher list = NAMES.matcher(text);
            StringBuffer rest = new StringBuffer();
            while (list.find()) {
                Matcher name = NAME.matcher(list.group());
                while (name.find()) lines.add(name.group());
                list.appendReplacement(rest, "");
            }
            list.appendTail(rest);
            for (String line : rest.toString().split("\n")) {
                String l = line.trim().replaceFirst("^(return|\\|\\||&&) ", "");
                if (NOISE.matcher(l).matches()) continue;
                lines.add(l.replaceAll("^[(]+|[(),;]+$", ""));
            }
            out.put(path, lines);
        }
        return out;
    }

    /**
     * What one has and the other has not, a line each. Left out is what 2.x reads differently too, and what clients send
     * since: over JPA a search DTO compares a value object and a row the entity takes over as a whole, and none of its own.
     */
    private static String differences(Map<String, List<String>> own, Map<String, List<String>> taken) {
        StringBuilder out = new StringBuilder();
        for (String file : new TreeSet<String>(both(own.keySet(), taken.keySet()))) {
            Map<String, Integer> count = new HashMap<String, Integer>();
            for (String l : own.getOrDefault(file, Collections.<String>emptyList())) count.merge(l, -1, Integer::sum);
            for (String l : taken.getOrDefault(file, Collections.<String>emptyList())) count.merge(l, 1, Integer::sum);
            for (Map.Entry<String, Integer> line : new TreeMap<String, Integer>(count).entrySet()) {
                if (line.getValue() == 0) continue;
                if (line.getValue() > 0 && WHOLE_VALUE.matcher(line.getKey()).find()) continue;
                out.append(file.substring(file.lastIndexOf('/') + 1))
                        .append(line.getValue() < 0 ? " - " : " + ")
                        .append(line.getKey())
                        .append('\n');
            }
        }
        return out.toString();
    }

    private static final Pattern WHOLE_VALUE = Pattern.compile(
            "searchDTO\\.(get)?(home|buyer|sheet)\\b"
                    + "|hasValue\\((home|buyer|sheet)\\)|\\(\"(home|buyer|sheet)\"\\)|field:(home|buyer|sheet)\\b"
                    + "|^private (Spot home|Buyer buyer|Sheet\\w+ sheet)$|^(var )?(home|buyer|sheet)\\??: "
                    + "|^\"(home|buyer|sheet)\": \\{|^\"field\": \"(home|buyer|sheet)\"|^\"op\": \"eq\"",
            Pattern.CASE_INSENSITIVE);

    private static List<String> both(java.util.Set<String> a, java.util.Set<String> b) {
        List<String> all = new ArrayList<String>(a);
        all.addAll(b);
        return all;
    }
}
