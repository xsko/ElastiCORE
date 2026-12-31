package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.RulesConfig;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A row that names a row the filter of its entity hides ({@code @jpa:SQLRestriction}) is answered without it and keeps
 * its key. What an application answers and stores is in the behavior tests (HiddenRowsTest), and what the runtime does in
 * its own.
 */
public class HiddenReferenceTest {

    private static final String ROWS = "io.elasticore.springboot3.entity.HiddenRows.";

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Kept:",
            "    meta: entity @abstract @jpa:SQLRestriction(\"gone = 0\")",
            "    fields:",
            "      gone: int",
            "  Card:",
            "    meta: entity @root @expose(20) @extend(Kept)",
            "    fields:",
            "      cardId: long @id",
            "      name: string(20)",
            "  Pen:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      penId: long @id",
            "      name: string(20)",
            "  Loan:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      loanId: long @id",
            "      card: Card @ManyToOne",
            "      pen: Pen @ManyToOne",
            "      label: string(20) @snapshot(card.name)",
            "  Tray:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      trayId: long @id",
            "      slots: List<Slot> @OneToMany(mappedBy=\"tray\") @dtype(List<SlotDTO>)",
            "  Slot:",
            "    meta: entity @aggregate(Tray) @dto",
            "    fields:",
            "      slotId: long @id",
            "      tray: Tray @ManyToOne",
            "      card: Card @ManyToOne",
            "  Cup:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      cupId: long @id",
            "      pen: Pen @ManyToOne",
            "  Memo:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      memoId: long @id",
            "      card: Card @ManyToOne @fetch(EAGER)",
            "      other: Card! @ManyToOne @fetchjoin",
            "      pen: Pen @ManyToOne @fetchjoin",
            "      fast: Pen @ManyToOne @fetch(EAGER)",
            "dto:",
            "  MemoDTO:",
            "    meta: dto @template(Memo)",
            "    fields:",
            "      card: --",
            "      cardName: string @ref(card.name)",
            "");

    private static void has(String text, String... parts) {
        for (String part : parts) assertTrue(text.contains(part), part + "\n" + text);
    }

    /** Each statement; their order with orm.xml is another where the class has a line of its own. */
    private static java.util.Set<String> tables(String ddl) {
        return new java.util.TreeSet<String>(java.util.Arrays.asList(ddl.split("\n\n")));
    }

    /** What stands from the first to the next "}" in the first column but one: a method of the mapper. */
    private static String method(String text, String head) {
        int at = text.indexOf(head);
        assertTrue(at >= 0, head + "\n" + text);
        return text.substring(at, text.indexOf("\n    }\n", at));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ddd", "hexagonal"})
    @DisplayName("ddd, hexagonal: answered without it, and refused only where the row does not name it already")
    public void byItsKey(String architecture) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", MODEL)) {
            has(
                    p.file("Loan"),
                    "if (this.cardId != null && lookup.find(Card.class, this.cardId) == null"
                            + " && !lookup.stored(this, \"cardId\", this.cardId))",
                    "if (this.penId != null && lookup.find(Pen.class, this.penId) == null)",
                    "    if (source == null && !lookup.stored(this, \"cardId\", this.cardId))",
                    "    if (source != null) this.label = source.getName();");
            String service = p.file("LoanCoreService");
            has(service, "entity.requireReferences(" + ROWS + "lookup(entityManager));");
            has(service, "entity.derive(" + ROWS + "lookup(entityManager));");
            assertFalse(service.contains("entityManager::find"), service);
            // Through a member; and one that names no such row asks as before.
            has(p.file("TrayCoreService"), "entity.requireReferences(" + ROWS + "lookup(entityManager));");
            has(p.file("CupCoreService"), "entity.requireReferences(entityManager::find);");

            String mapper = p.file("CrmMapper");
            String loan = method(mapper, "mapping(Loan from, LoanDTO to, boolean isSkipNull, MappingContext c)");
            has(
                    loan,
                    "setVal(from.getCard(), to::setCard, isSkipNull, e->" + ROWS + "ifShown(e, r->toDTO(r,c)));",
                    "setVal(from.getPen(), to::setPen, isSkipNull, e->toDTO(e,c));");
            has(
                    method(mapper, "mapping(Memo from, MemoDTO to, boolean isSkipNull, MappingContext c)"),
                    "to.setCardName(" + ROWS + "ifShown(from.getCard(), r->r.getName()));");
            required(p.file("Memo"), "private Card other;", "private Long otherCardId;");
        }
    }

    /** A required reference beside the field of its key: that field alone says NOT NULL, the reference none of its own. */
    private static void required(String entity, String reference, String key) {
        String text = entity.replace("\r\n", "\n");
        String before = text.substring(
                text.lastIndexOf("/** Another aggregate", text.indexOf(reference)), text.indexOf(reference));
        has(before, "@ManyToOne(fetch = FetchType.LAZY)", "insertable = false, updatable = false)");
        assertFalse(before.contains("nullable"), before);
        String column = text.substring(text.lastIndexOf("@Column", text.indexOf(key)), text.indexOf(key));
        has(column, "@Column(name = \"other_card_id\", nullable = false)");
    }

    @Test
    @DisplayName("in Kotlin the same")
    public void inKotlin() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("ddd", "kotlin", "jpa", "", MODEL)) {
            has(
                    p.file("Loan"),
                    "if (this.cardId != null && lookup.find(Card::class.java, this.cardId) == null"
                            + " && !lookup.stored(this, \"cardId\", this.cardId))",
                    "        ?: if (lookup.stored(this, \"cardId\", this.cardId)) null else throw",
                    "    this.label = source?.name");
            has(
                    p.file("LoanCoreService"),
                    "entity.requireReferences(" + ROWS + "lookup(entityManager))",
                    "entity.derive(" + ROWS + "lookup(entityManager))");
            has(
                    p.file("CrmMapper"),
                    "{ e -> " + ROWS + "ifShown(e, { r -> toDTO(r,c) }) }",
                    "to.cardName = " + ROWS + "ifShown(from.card, { r -> r?.name })");
            required(p.file("Memo"), "open var other: Card?", "var otherCardId: Long?");
        }
    }

    /** Beside the references of MODEL: every form a column of one is said in, and what has no key of its own to keep. */
    private static final String LAYERED = String.join(
                    "\n",
                    "enumeration:",
                    "  Grade:",
                    "    meta: enum @db(code) @json(code)",
                    "    fields:",
                    "      code: string(3) @code",
                    "      label: string(20)",
                    "    enum:",
                    "      GOLD: GLD, Gold",
                    "")
            + MODEL.substring(0, MODEL.indexOf("  Card:"))
            + String.join(
                    "\n",
                    "  Level:",
                    "    meta: entity @root @expose(20) @extend(Kept)",
                    "    fields:",
                    "      grade: Grade @id",
                    "  Card:",
                    "    meta: entity @root @editable @expose(20) @extend(Kept)",
                    "    fields:",
                    "      cardId: long @id",
                    "      name: string(20)",
                    "  Seat:",
                    "    meta: entity @root @expose(20) @extend(Kept)",
                    "    fields:",
                    "      hall: string(10) @id",
                    "      no: int @id @column(seat_no)",
                    "  Pen:",
                    "    meta: entity @root @expose(20)",
                    "    fields:",
                    "      penId: long @id",
                    "  Visit:",
                    "    meta: entity @root @editable @expose(20) AUDITED",
                    "    fields:",
                    "      visitId: long @id",
                    "      cardNo: long",
                    "      card: Card @ManyToOne @fetch(EAGER)",
                    "      mainCard: Card! @ManyToOne @fetchjoin",
                    "      named: Card! @ManyToOne @column(other_card)",
                    "      once: Card @OneToOne",
                    "      slow: Card @ManyToOne @fetch(LAZY)",
                    "      joined: Card! @ManyToOne @joinBy(cardNo)",
                    "      level: Level! @ManyToOne",
                    "      homeSeat: Seat @ManyToOne",
                    "      pen: Pen! @ManyToOne",
                    "");

    @ParameterizedTest
    @ValueSource(strings = {"java", "kotlin"})
    @DisplayName(
            "layered: a reference is fetched as before, and beside it stands its key, read-only, for a row that is hidden")
    public void theKeyBesideTheReference(String language) throws Exception {
        boolean java = language.equals("java");
        try (GeneratedProject p =
                GeneratedProject.ok("layered", language, "jpa", "", LAYERED.replace(" AUDITED", ""))) {
            String visit = p.file("Visit").replaceAll("\\n\\s*", "|");
            has(
                    visit,
                    "|@ManyToOne(fetch = FetchType.EAGER)|" + (java ? "private Card card;" : "open var card: Card?"),
                    "|@Column(name = \"card_card_id\", insertable = false, updatable = false)|"
                            + (java
                                    ? "@Getter(AccessLevel.NONE)|@Setter(AccessLevel.NONE)|private Long card$cardId;"
                                    : "private var `card$cardId`: Long? = null"),
                    // NOT NULL is the key's to say, and a name the naming strategy changes is said on both.
                    "|@ManyToOne|@JoinColumn(name = \"mainCard_card_id\")|"
                            + (java ? "private Card mainCard;" : "open var mainCard: Card?"),
                    "|@Column(name = \"mainCard_card_id\", nullable = false, insertable = false, updatable = false)|",
                    "|@JoinColumn(name = \"other_card\")|",
                    "|@Column(name = \"other_card\", nullable = false, insertable = false, updatable = false)|",
                    "|@OneToOne|" + (java ? "private Card once;" : "open var once: Card?"),
                    java ? "private Long once$cardId;" : "private var `once$cardId`: Long? = null",
                    // A key of several fields is said field by field.
                    (java ? "@" : "") + "JoinColumn(name = \"homeSeat_hall\", referencedColumnName = \"hall\")",
                    (java ? "@" : "") + "JoinColumn(name = \"homeSeat_seat_no\", referencedColumnName = \"seat_no\")",
                    "|@Column(name = \"homeSeat_hall\", length = 10, insertable = false, updatable = false)|",
                    "|@Column(name = \"homeSeat_seat_no\", insertable = false, updatable = false)|",
                    java ? "private Integer homeSeat$no;" : "private var `homeSeat$no`: Int? = null",
                    // Another field has the key of this one, and the reference does not take the row away.
                    "|@ManyToOne|@JoinColumn(name = \"card_no\", insertable = false, updatable = false)|"
                            + (java ? "private Card joined;" : "open var joined: Card?"),
                    "|@Column(name = \"level_grade\", nullable = false, length = 3, insertable = false, updatable = false)|"
                            + "@Convert(converter = Grade.EntityConverter" + (java ? ".class" : "::class") + ")|",
                    // To an entity without a filter everything is as it was.
                    "|@ManyToOne|@JoinColumn(nullable = false)|" + (java ? "private Pen pen;" : "open var pen: Pen?"));
            // A lazy one too: a search may fetch it with the row.
            has(
                    visit,
                    "|@ManyToOne(fetch = FetchType.LAZY)|" + (java ? "private Card slow;" : "open var slow: Card?"),
                    "|@Column(name = \"slow_card_id\", insertable = false, updatable = false)|",
                    java ? "private Long slow$cardId;" : "private var `slow$cardId`: Long? = null");
            for (String none : new String[] {"joined$", "pen$", "cardNo$"}) assertFalse(visit.contains(none), visit);
            assertFalse(visit.contains("NotAudited"), visit);

            assertFalse(p.log.contains("is not applied"), p.log);
            has(p.file("VisitCoreService"), "\"mainCard\", jakarta.persistence.criteria.JoinType.LEFT");

            String mapper = p.file("CrmMapper");
            String keyOf =
                    ROWS + "keyOf(from, \"%s\", \"%s\", from.%s, " + (java ? "r->r.%s()" : "{ r -> r?.%s }") + ")";
            has(
                    mapper,
                    java
                            ? "to.setCardCardId(" + String.format(keyOf, "card", "cardId", "getCard()", "getCardId")
                                    + ");"
                            : "to.cardCardId = " + String.format(keyOf, "card", "cardId", "card", "cardId"),
                    java
                            ? "to.setHomeSeatNo(" + String.format(keyOf, "homeSeat", "no", "getHomeSeat()", "getNo")
                                    + ");"
                            : "to.homeSeatNo = " + String.format(keyOf, "homeSeat", "no", "homeSeat", "no"),
                    // Another field has it.
                    java ? "to.setJoinedCardId(from.getCardNo());" : "to.joinedCardId = from.cardNo",
                    // A lazy one knows its key itself, but for a hidden row a search has fetched with it.
                    java
                            ? "to.setSlowCardId(" + String.format(keyOf, "slow", "cardId", "getSlow()", "getCardId")
                                    + ");"
                            : "to.slowCardId = " + String.format(keyOf, "slow", "cardId", "slow", "cardId"),
                    java
                            ? "to.setCard(" + ROWS + "named(em, Card.class, from.getCardCardId(), to, \"card.cardId\","
                                    + " \"reference.Visit.card\"));"
                            : "to.card = " + ROWS + "named(em, Card::class.java, from.cardCardId, to, \"card.cardId\","
                                    + " \"reference.Visit.card\")",
                    java
                            ? "em.getReference(Pen.class, from.getPenPenId())"
                            : "em.getReference(Pen::class.java, from.penPenId)");
            assertFalse(mapper.contains(ROWS + "none("), mapper);
            // A key of several fields: the row it names already is not looked up again.
            has(
                    mapper,
                    " && !" + ROWS + "names(em, to, \"homeSeat\", \"hall\", "
                            + (java
                                    ? "from.getHomeSeatHall(), \"no\", from.getHomeSeatNo())){"
                                    : "from.homeSeatHall, \"no\", from.homeSeatNo)){"));
        }
        try (GeneratedProject p =
                GeneratedProject.ok("layered", language, "jpa", "", LAYERED.replace("AUDITED", "@audited"))) {
            String visit = p.file("Visit").replaceAll("\\n\\s*", "|");
            // Envers takes a column once.
            has(visit, "|@Column(name = \"card_card_id\", insertable = false, updatable = false)|@NotAudited|");
        }
    }

    @Test
    @DisplayName(
            "layered: a request without the key takes a hidden row away too where the model says so (@forceupdate)")
    public void takenAway() throws Exception {
        String model = LAYERED.replace(" AUDITED", "")
                + String.join(
                        "\n",
                        "dto:",
                        "  VisitDTO:",
                        "    meta: dto @template(Visit)",
                        "    fields:",
                        "      cardCardId: long @ref(card.cardId) @forceupdate",
                        "      onceCardId: long @ref(once.cardId)",
                        "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String mapper = p.file("CrmMapper");
            // In the one of the two methods that has an EntityManager.
            assertEquals(2, mapper.split("HiddenRows\\.none\\(em, to, \"card\"\\);", -1).length, mapper);
            assertEquals(2, mapper.split("HiddenRows\\.none\\(", -1).length, mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({"java,''", "kotlin,''", "java,'    mapping: xml|'", "kotlin,'    mapping: xml|'"})
    @DisplayName(
            "the key beside a reference is the entity's: no table, document, query class or client has it, a search reads it")
    public void nothingElseNamesIt(String language, String config) throws Exception {
        String model = LAYERED.replace(" AUDITED", "");
        String saved = System.getProperty(RulesConfig.PROP_RULES_ADD);
        System.setProperty(RulesConfig.PROP_RULES_ADD, "ossie-export");
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", config.replace("|", "\n"), model);
                GeneratedProject client = GeneratedProject.typescript("layered", "jpa", model)) {
            GeneratedProject ddl = p.again("elasticore.ddl.databases=h2,postgresql,oracle,sqlserver");
            String entity = "/Visit." + (language.equals("java") ? "java" : "kt");
            for (GeneratedProject written : new GeneratedProject[] {ddl, client}) {
                written.files().forEach((name, text) -> {
                    // Not the merge base, a zip of what is compared here, nor the guides, which explain it.
                    if (name.matches(".*\\.(?:zip|md)")
                            || !text.replace("r.get(\"card$cardId\")", "").contains("card$cardId")) return;
                    assertTrue(written == ddl && (name.endsWith(entity) || name.endsWith("/orm.xml")), name);
                });
            }
            assertTrue(ddl.named("semantic_model.yml").contains("card_card_id"), ddl.named("semantic_model.yml"));
            String h2 = ddl.named("schema-h2.sql");
            String visit = h2.substring(h2.indexOf("CREATE TABLE visit"));
            visit = visit.substring(0, visit.indexOf(");"));
            // Each column once, required where the model says so.
            for (String column : new String[] {
                "card_card_id BIGINT,",
                "main_card_card_id BIGINT NOT NULL,",
                "other_card BIGINT NOT NULL,",
                "once_card_id BIGINT,",
                "card_no BIGINT,",
                "level_grade VARCHAR(3) NOT NULL,",
                "slow_card_id BIGINT,",
                "home_seat_hall VARCHAR(10),",
                "home_seat_seat_no INTEGER,",
                "pen_pen_id BIGINT NOT NULL,"
            })
                assertEquals(
                        2, visit.split(" " + java.util.regex.Pattern.quote(column), -1).length, column + "\n" + visit);
            if (config.isEmpty()) return;
            String source = ddl.file("Visit");
            assertFalse(source.contains("jakarta.persistence"), source);
            has(
                    ddl.named("orm.xml").replaceAll("\\s+", " "),
                    "<basic name=\"mainCard$cardId\"> <column name=\"mainCard_card_id\" nullable=\"false\" insertable=\"false\" updatable=\"false\"/>",
                    "<many-to-one name=\"mainCard\"> <join-column name=\"mainCard_card_id\"/>");
        } finally {
            if (saved == null) System.clearProperty(RulesConfig.PROP_RULES_ADD);
            else System.setProperty(RulesConfig.PROP_RULES_ADD, saved);
        }
    }

    /** Such references in a value object, one of them taken over from the class above, in each place a value can be. */
    private static final String VALUES = LAYERED.substring(0, LAYERED.indexOf("  Pen:"))
            + String.join(
                    "\n",
                    "  Watched:",
                    "    meta: entity @abstract",
                    "    fields:",
                    "      watcher: Card! @ManyToOne",
                    "  Place:",
                    "    meta: entity @embeddable @dto @extend(Watched)",
                    "    fields:",
                    "      street: string(20)",
                    "      keeper: Card @ManyToOne",
                    "      guard: Card! @ManyToOne @column(guarded_by)",
                    "      seat: Seat @ManyToOne",
                    "      level: Level @ManyToOne",
                    "      slow: Card @ManyToOne @fetch(LAZY)",
                    "  Trip:",
                    "    meta: entity @embeddable @dto",
                    "    fields:",
                    "      title: string(20)",
                    "      goal: Place @embedded(goal)",
                    "  Stand:",
                    "    meta: entity @embeddable @dto",
                    "    fields:",
                    "      owner: Card! @ManyToOne",
                    "  Visit:",
                    "    meta: entity @root @editable @expose(20) AUDITED",
                    "    fields:",
                    "      visitId: long @id",
                    "      place: Place @embedded",
                    "      home: Place @embedded(home)",
                    "      trip: Trip @embedded",
                    "      stand: Stand! @embedded",
                    "      stops: List<Place> @dtype(List<PlaceDTO>)",
                    "");

    @ParameterizedTest
    @ValueSource(strings = {"java", "kotlin"})
    @DisplayName(
            "layered: a value object has the key beside the reference too, renamed with it wherever the value has a prefix")
    public void inAValueObject(String language) throws Exception {
        boolean java = language.equals("java");
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", VALUES.replace(" AUDITED", ""))) {
            String place = p.file("Place").replaceAll("\\n\\s*", "|");
            has(
                    place,
                    "|@ManyToOne|@JsonIncludeProperties(",
                    "|@Column(name = \"keeper_card_id\", insertable = false, updatable = false)|",
                    java ? "private Long keeper$cardId;" : "private var `keeper$cardId`: Long? = null",
                    // The value is optional, and so is what it requires.
                    "|@Column(name = \"guarded_by\", insertable = false, updatable = false)|",
                    "|@Column(name = \"seat_seat_no\", insertable = false, updatable = false)|",
                    "|@Column(name = \"level_grade\", length = 3, insertable = false, updatable = false)|@Convert(");
            has(place, java ? "private Long slow$cardId;" : "private var `slow$cardId`: Long? = null");
            assertFalse(place.contains("nullable") || place.contains("NotAudited"), place);
            has(
                    p.file("Stand").replaceAll("\\n\\s*", "|"),
                    "|@Column(name = \"owner_card_id\", nullable = false, insertable = false, updatable = false)|");
            assertFalse(p.file("Stand").contains("@JoinColumn"), p.file("Stand"));

            String at = java ? "@" : "";
            String mark = java ? "$" : "\\$";
            String readOnly = ", insertable = false, updatable = false))";
            for (String[] held : new String[][] {{"Visit", "home"}, {"Trip", "goal"}}) {
                has(
                        p.file(held[0]),
                        at + "AttributeOverride(name = \"keeper" + mark + "cardId\", column = " + at
                                + "Column(name = \"" + held[1] + "_keeper\"" + readOnly,
                        at + "AssociationOverride(name = \"keeper\", joinColumns = " + (java ? "{@" : "[")
                                + "JoinColumn(name = \"" + held[1] + "_keeper\")",
                        at + "AttributeOverride(name = \"seat" + mark + "no\", column = " + at + "Column(name = \""
                                + held[1] + "_seat_seat_no\"" + readOnly,
                        at + "AttributeOverride(name = \"level" + mark + "grade\", column = " + at + "Column(name = \""
                                + held[1] + "_level\", length = 3" + readOnly,
                        at + "AttributeOverride(name = \"watcher" + mark + "cardId\", column = " + at
                                + "Column(name = \"" + held[1] + "_watcher\"" + readOnly);
            }
            // Without a prefix the class says it, but for what an optional value takes over from the class above.
            String visit = p.file("Visit");
            String plain = visit.substring(0, visit.indexOf(java ? "private Place place;" : "open var place: Place"));
            has(plain, "\"watcher" + mark + "cardId\"", "\"watcher_card_id\"");
            assertFalse(plain.contains("\"keeper"), plain);

            has(
                    p.file("CrmMapper"),
                    ROWS + "keyOf(from, \"keeper\", \"cardId\", from." + (java ? "getKeeper()" : "keeper") + ", ",
                    ROWS + "named(em, "
                            + (java ? "Card.class, from.getKeeperCardId()" : "Card::class.java, from.keeperCardId")
                            + ", to, \"keeper.cardId\", \"reference.Place.keeper\")");
            assertFalse(p.log.contains("keeper: Card has a row filter"), p.log);
        }
    }

    @Test
    @DisplayName(
            "Envers keeps every field of a value an @audited entity holds: the key beside the reference is not one of them")
    void inAHistory() throws Exception {
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", "jpa", "", VALUES.replace("AUDITED", "@audited"))) {
            for (String type : new String[] {"Place", "Watched", "Stand"}) {
                String text = p.file(type);
                assertEquals(text.split("\\$").length, text.split("@NotAudited").length, text);
                has(text, "updatable = false)\n\t@NotAudited\n");
            }
        }
    }

    /** Every way a class names the column of a required reference: with @joinBy the reference before its key, and after. */
    private static final String REQUIRED = String.join(
            "\n",
            "entity:",
            "  Card:",
            "    meta: entity @root @editable @expose(20) @jpa:SQLRestriction(\"gone = 0\")",
            "    fields:",
            "      cardId: long @id",
            "      gone: int @column(gone) @default(0)",
            "  Seat:",
            "    meta: entity @root @editable @expose(20) @jpa:SQLRestriction(\"gone = 0\")",
            "    fields:",
            "      hall: string(10) @id",
            "      no: int @id @column(seat_no)",
            "      gone: int @column(gone) @default(0)",
            "  Kept:",
            "    meta: entity @abstract",
            "    fields:",
            "      above: Card! @ManyToOne",
            "  Place:",
            "    meta: entity @embeddable",
            "    fields:",
            "      inside: Card! @ManyToOne",
            "  Loan:",
            "    meta: entity @root @editable @expose(20) @extend(Kept)",
            "    fields:",
            "      loanId: long @id",
            "      own: Card! @ManyToOne",
            "      may: Card @ManyToOne",
            "      named: Card! @ManyToOne @column(other_card)",
            "      slow: Card! @ManyToOne @fetch(LAZY)",
            "      once: Card! @OneToOne",
            "      seat: Seat! @ManyToOne",
            "      place: Place!",
            "      before: Card! @ManyToOne @joinBy(beforeKey)",
            "      beforeKey: long!",
            "      loose: Card! @ManyToOne @joinBy(looseKey)",
            "      looseKey: long",
            "      free: Card @ManyToOne @joinBy(freeKey)",
            "      freeKey: long!",
            "      afterKey: long!",
            "      after: Card! @ManyToOne @joinBy(afterKey)",
            "");

    @ParameterizedTest
    @CsvSource({
        "layered,java,true,''",
        "layered,kotlin,true,''",
        "layered,java,true,'    mapping: xml|'",
        "ddd,java,true,''",
        "ddd,java,false,''",
        "hexagonal,java,false,'    mapping: xml|'",
        "hexagonal,kotlin,true,''",
        "hexagonal,kotlin,false,''"
    })
    @DisplayName("a required reference has the same tables whichever field says NOT NULL")
    public void notNullAsBefore(String architecture, String language, boolean editable, String config)
            throws Exception {
        String env = config.replace("|", "\n");
        // A root is split under ddd and hexagonal unless it is @editable: LoanBase has the fields then.
        String filtered = editable ? REQUIRED : REQUIRED.replace(" @editable", "");
        String unfiltered = filtered.replace(" @jpa:SQLRestriction(\"gone = 0\")", "");
        try (GeneratedProject with = GeneratedProject.ok(architecture, language, "jpa", env, filtered);
                GeneratedProject without = GeneratedProject.ok(architecture, language, "jpa", env, unfiltered)) {
            String databases = "elasticore.ddl.databases=h2,postgresql,oracle,sqlserver";
            GeneratedProject ddl = with.again(databases);
            GeneratedProject plain = without.again(databases);
            for (String db : new String[] {"h2", "postgresql", "oracle", "sqlserver"}) {
                String file = "schema-" + db + ".sql";
                assertEquals(tables(plain.named(file)), tables(ddl.named(file)));
            }
            has(ddl.named("schema-h2.sql"), "own_card_id BIGINT NOT NULL", "before_key BIGINT NOT NULL");

            // The reference beside the field of its key leaves NOT NULL to it: Hibernate finds no row otherwise.
            String type = editable || architecture.equals("layered") ? "Loan" : "LoanBase";
            Matcher columns = Pattern.compile("@JoinColumn\\([^)]*\\)|<join-column [^>]*>")
                    .matcher(config.isEmpty() ? with.file(type) : with.named("orm.xml"));
            int beside = 0;
            while (columns.find()) {
                // In layered the entity has the key once more of each of the others.
                if (!architecture.equals("layered") && !columns.group().contains("insertable")) continue;
                beside++;
                assertFalse(columns.group().contains("nullable"), columns.group());
            }
            assertTrue(beside >= 4, () -> "read-only references seen: " + type);
        }
    }

    /** A required reference to a hidden row in a value object, in each way a row can have it. */
    private static final String IN_VALUES = String.join(
            "\n",
            "entity:",
            "  Card:",
            "    meta: entity @root @editable @expose(20) @jpa:SQLRestriction(\"gone = 0\")",
            "    fields:",
            "      cardId: long @id",
            "      gone: int @column(gone) @default(0)",
            "  Kept:",
            "    meta: entity @abstract",
            "    fields:",
            "      above: Card! @ManyToOne",
            "  Whole:",
            "    meta: entity @embeddable @extend(Kept)",
            "    fields:",
            "      inside: Card! @ManyToOne",
            "      slow: Card! @ManyToOne @fetch(LAZY)",
            "      may: Card @ManyToOne",
            "      beside: Card! @ManyToOne @joinBy(besideNo)",
            "      besideNo: long!",
            "      deep: Deep!",
            "  Deep:",
            "    meta: entity @embeddable",
            "    fields:",
            "      nested: Card! @ManyToOne",
            "  Loose:",
            "    meta: entity @embeddable",
            "    fields:",
            "      loose: Card! @ManyToOne",
            "  Named:",
            "    meta: entity @embeddable",
            "    fields:",
            "      named: Card! @ManyToOne",
            "  Listed:",
            "    meta: entity @embeddable",
            "    fields:",
            "      listed: Card! @ManyToOne",
            "  Loan:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      loanId: long @id",
            "      whole: Whole!",
            "      loose: Loose",
            "      named: Named! @embedded(home)",
            "      listed: List<Listed>",
            "  Lent:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      lentId: long @id",
            "      whole: Whole!",
            "");

    @ParameterizedTest
    @CsvSource({"ddd,java", "ddd,kotlin", "hexagonal,java", "hexagonal,kotlin", "layered,java", "layered,kotlin"})
    @DisplayName("a value object has the key of each reference it requires, so none takes its row away")
    public void noValueTakesTheRowAway(String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", IN_VALUES)) {
            assertFalse(p.log.contains("has a row filter"), p.log);
            has(p.file("Whole"), "inside$cardId", "slow$cardId", "may$cardId");
            has(p.file("Deep"), "nested$cardId");
            has(p.file("Loose"), "loose$cardId");
        }
    }

    @ParameterizedTest
    @CsvSource({"java,''", "kotlin,''", "java,'    mapping: xml|'", "kotlin,'    mapping: xml|'"})
    @DisplayName("with a value object too the tables are those of the model without the row filter")
    public void theSameTables(String language, String config) throws Exception {
        String model = VALUES.replace(" AUDITED", "");
        String env = config.replace("|", "\n");
        try (GeneratedProject with = GeneratedProject.ok("layered", language, "jpa", env, model);
                GeneratedProject without = GeneratedProject.ok(
                        "layered", language, "jpa", env, model.replace(" @jpa:SQLRestriction(\"gone = 0\")", ""))) {
            String databases = "elasticore.ddl.databases=h2,postgresql,oracle,sqlserver";
            GeneratedProject ddl = with.again(databases);
            GeneratedProject plain = without.again(databases);
            for (String db : new String[] {"h2", "postgresql", "oracle", "sqlserver"}) {
                String file = "schema-" + db + ".sql";
                assertEquals(tables(plain.named(file)), tables(ddl.named(file)));
            }
            has(
                    ddl.named("schema-h2.sql"),
                    "  guarded_by BIGINT",
                    "home_guard BIGINT",
                    "goal_keeper BIGINT",
                    "owner_card_id BIGINT");
            assertTrue(ddl.file("Place").contains("keeper$cardId"), ddl.file("Place"));
            if (config.isEmpty()) return;
            has(
                    ddl.named("orm.xml").replaceAll("\\s+", " "),
                    "<attribute-override name=\"keeper$cardId\"> <column name=\"home_keeper\" insertable=\"false\" updatable=\"false\"/>",
                    "<basic name=\"owner$cardId\"> <column name=\"owner_card_id\" nullable=\"false\" insertable=\"false\" updatable=\"false\"/>");
        }
    }

    @ParameterizedTest
    @CsvSource({"ddd", "hexagonal"})
    @DisplayName("ddd, hexagonal: a value object has the key beside the reference, but not in its constructor")
    public void aValueMadeWholeKeepsTheKey(String architecture) throws Exception {
        String model = VALUES.replace(" AUDITED", "")
                .replace(" @embeddable @dto", " @embeddable")
                .replace(" @dtype(List<PlaceDTO>)", "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", model)) {
            String place = p.file("Place").replaceAll("\\n\\s*", "|");
            has(
                    place,
                    "|@Column(name = \"keeper_card_id\", insertable = false, updatable = false)|@Getter(AccessLevel.NONE)|",
                    "|private Long keeper$cardId;",
                    "|private Long slow$cardId;",
                    "|public Place(String street, Card keeper, Card guard, Seat seat, Level level, Card slow) {",
                    "|return " + ROWS
                            + "replaced(this, new Place(street, this.keeper, this.guard, this.seat, this.level, this.slow, this.getWatcher()), \"street\");");
            assertFalse(place.contains("AllArgsConstructor") || place.contains("nullable"), place);
            has(p.file("Watched"), "private Long watcher$cardId;");
            // A value whose own fields are no reference is as it was.
            has(p.file("Trip"), "@AllArgsConstructor", "return new Trip(title, this.goal);", "goal_keeper");
            has(
                    p.file("CrmMapper"),
                    ROWS + "carried(to.getPlace(), io.elasticore.springboot3.mapper.Copies.of(e))",
                    ROWS + "carried(to.getTrip(), io.elasticore.springboot3.mapper.Copies.of(e, \"goal\"))",
                    ROWS + "shown(io.elasticore.springboot3.mapper.Copies.of(e))",
                    ROWS + "shown(io.elasticore.springboot3.mapper.Copies.of(e, \"goal\"), \"goal\")");
            assertFalse(p.log.contains("Card has a row filter"), p.log);
        }
    }

    @ParameterizedTest
    @CsvSource({"ddd", "hexagonal"})
    @DisplayName("ddd, hexagonal in Kotlin: the same, and the mapper carries the key")
    public void aValueOfKotlinKeepsTheKey(String architecture) throws Exception {
        String model = VALUES.replace(" AUDITED", "")
                .replace(" @embeddable @dto", " @embeddable")
                .replace(" @dtype(List<PlaceDTO>)", "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, "kotlin", "jpa", "", model)) {
            has(
                    p.file("Place"),
                    "private var `keeper$cardId`: Long? = null",
                    "private var `slow$cardId`: Long? = null");
            has(p.file("Watched"), "private var `watcher$cardId`: Long? = null");
            String equal = p.file("Place");
            assertFalse(equal.substring(equal.indexOf("override fun equals")).contains("$cardId"), equal);
            has(p.file("CrmMapper"), ROWS + "carried(", ROWS + "shown(");
        }
    }

    @Test
    @DisplayName(
            "ddd: a reference that was lazy is as before, and one in its aggregate, read with its row, has the key beside it")
    public void inAnAggregate() throws Exception {
        String model = MODEL.substring(0, MODEL.indexOf("  Card:"))
                + String.join(
                        "\n",
                        "  Tray:",
                        "    meta: entity @root @editable @expose(20)",
                        "    fields:",
                        "      trayId: long @id",
                        "      slots: List<Slot> @OneToMany(mappedBy=\"tray\") @dtype(List<SlotDTO>)",
                        "  Slot:",
                        "    meta: entity @aggregate(Tray) @dto @extend(Kept)",
                        "    fields:",
                        "      slotId: long @id",
                        "      tray: Tray @ManyToOne",
                        "      beside: Slot @ManyToOne",
                        "      cup: Cup @ManyToOne",
                        "      far: Card @ManyToOne",
                        "  Cup:",
                        "    meta: entity @aggregate(Tray) @dto @extend(Kept)",
                        "    fields:",
                        "      cupId: long @id",
                        "      tray: Tray @ManyToOne",
                        "  Card:",
                        "    meta: entity @root @expose(20) @extend(Kept)",
                        "    fields:",
                        "      cardId: long @id",
                        "");
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", model)) {
            String slot = p.file("Slot");
            assertFalse(slot.contains("far$") || slot.contains("beside$"), slot);
            has(
                    slot.replaceAll("\\n\\s*", "|"),
                    "|private Long farCardId;",
                    "|@ManyToOne(fetch = FetchType.LAZY)|private Slot beside;",
                    "|@ManyToOne(cascade = {CascadeType.PERSIST, CascadeType.MERGE})|private Cup cup;",
                    "|private Long cup$cupId;");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"java", "kotlin"})
    @DisplayName("MyBatis: a reference it is stored with passes where the mapper of that row does not find it")
    public void overMyBatis(String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "mybatis", "", MODEL)) {
            String asked = "entity.requireReferences(io.elasticore.springboot3.mybatis.StoredReferences.over(lookup, "
                    + (language.equals("java")
                            ? "entity.getCupId(), repository::findById, Cup::requireReferences));"
                            : "entity.cupId, { key -> repository.findById(key!!) },"
                                    + " { stored, named -> stored.requireReferences(named) }))");
            has(p.file("CupCoreService"), asked);
        }
    }

    @ParameterizedTest
    @CsvSource({"mybatis,hexagonal,java", "mybatis,layered,kotlin", "mongo,ddd,java"})
    @DisplayName("over MyBatis and MongoDB no filter is read, and nothing of Hibernate's is written")
    public void withoutJpa(String mode, String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", MODEL)) {
            for (String type : new String[] {"Loan", "LoanCoreService", "CrmMapper"}) {
                String text = p.file(type);
                assertFalse(text.contains("HiddenRows") || text.contains("lookup.stored"), text);
            }
        }
    }

    /** Keys in fields of the model's own (@joinBy): on the entity, taken over, by its own key, and in a value object. */
    private static final String BY_A_FIELD = MODEL.replace(
            "dto:\n",
            String.join(
                    "\n",
                    "  Named:",
                    "    meta: entity @abstract",
                    "    fields:",
                    "      above: Card @ManyToOne @joinBy(aboveNo)",
                    "      aboveNo: long",
                    "  Spot:",
                    "    meta: entity @embeddable",
                    "    fields:",
                    "      host: Card @ManyToOne @joinBy(hostNo)",
                    "      hostNo: long",
                    "      guest: Card @ManyToOne",
                    "      lamp: Pen @ManyToOne",
                    "  Rental:",
                    "    meta: entity @root @editable @expose(20) @extend(Named)",
                    "    fields:",
                    "      rentalId: long @id",
                    "      card: Card! @ManyToOne @joinBy(cardNo)",
                    "      cardNo: long!",
                    "      pen: Pen @ManyToOne @joinBy(penNo)",
                    "      penNo: long",
                    "      same: Pen @OneToOne @joinBy(rentalId)",
                    "      spot: Spot @embedded(sp)",
                    "      spots: List<Spot>",
                    "dto:",
                    ""));

    /** What the class asks for, each by its code: the method and what it is given besides. */
    private static java.util.Map<String, String> asked(String file) {
        java.util.Map<String, String> out = new java.util.TreeMap<String, String>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                        "ReferencedRows\\.(\\w+)\\((lookup(?:, this)?), \"reference\\.([\\w.]+)\", ([^;]*)\\);")
                .matcher(file.replaceAll("\\s+", " "));
        while (m.find())
            out.put(m.group(3), m.group(1) + " " + m.group(2) + " " + m.group(4).replaceAll("io\\.[a-z.]+\\.", ""));
        return out;
    }

    @ParameterizedTest
    @ValueSource(strings = {"ddd", "hexagonal"})
    @DisplayName("ddd, hexagonal: a key in a field of the model's own is looked up as a reference is")
    public void byAFieldOfItsOwn(String architecture) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", BY_A_FIELD)) {
            java.util.Map<String, String> asked = asked(p.file("Rental"));
            assertEquals(
                    "requireKey lookup, this Card.class, this.getCardNo(), \"cardNo\"",
                    asked.get("Rental.card"),
                    asked.toString());
            assertEquals("requireKey lookup, this Pen.class, this.getPenNo(), \"penNo\"", asked.get("Rental.pen"));
            assertEquals(
                    "requireKey lookup, this Card.class, this.getSpot().getHostNo(), \"spot.hostNo\"",
                    asked.get("Rental.spot.host").replace("this.spot.", "this.getSpot()."));
            // One it is stored with may be hidden by now; one without a filter is there or not.
            assertTrue(
                    asked.get("Rental.spot.guest").startsWith("requireOrStored lookup, this Card.class, "), asked + "");
            assertTrue(asked.get("Rental.spot.lamp").startsWith("require lookup Pen.class, "), asked + "");
            assertTrue(
                    asked.get("Rental.spots.guest").startsWith("requireOrStored lookup, this Card.class, "),
                    asked + "");
            assertEquals(
                    "requireKey lookup, this Card.class, one.getHostNo(), \"spots.hostNo\"",
                    asked.get("Rental.spots.host"));
            // Not by its own key, whose row may come later.
            for (String none : new String[] {"Rental.same"}) assertFalse(asked.containsKey(none), asked.toString());
            String above = asked(p.file("Rental") + p.file("Named")).get("Named.above") + asked.get("Rental.above");
            assertTrue(above.contains("Card.class, this.getAboveNo(), \"aboveNo\""), above);
            has(p.file("RentalCoreService"), "entity.requireReferences(" + ROWS + "lookup(entityManager));");
        }
    }

    @Test
    @DisplayName("layered: a key in a field of the model's own names a row that is read, or the one it has")
    public void byAFieldOfItsOwnInLayered() throws Exception {
        String model = BY_A_FIELD.replace("entity @embeddable", "entity @embeddable @dto");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String mapper = p.file("CrmMapper").replaceAll("\\s+", " ");
            for (String[] one : new String[][] {
                {"to.setCardNo", "cardNo", "Rental.card"},
                {"to.setAboveNo", "aboveNo", "Rental.above"},
                {"to.setHostNo", "hostNo", "Spot.host"}
            }) {
                has(
                        mapper,
                        ", e->" + ROWS + "existing(em, Card.class, e, to, \"" + one[1] + "\", \"reference." + one[2]
                                + "\"");
            }
            assertFalse(mapper.contains("existing(em, Pen.class"), mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({"mybatis,true", "mongo,false"})
    @DisplayName("over MyBatis such a key is looked up in ddd and hexagonal; over MongoDB it is a value")
    public void byAFieldWithoutJpa(String mode, boolean looked) throws Exception {
        String model = BY_A_FIELD
                .replace("@editable @expose(20) @extend(Named)", "@editable")
                .replace("      spots: List<Spot>\n", "")
                .replace("      spot: Spot @embedded(sp)\n", "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", mode, "", model)) {
            String asked = asked(p.file("Rental")).toString();
            assertEquals(looked, asked.contains("this.getCardNo(), \"cardNo\""), asked);
            assertEquals(looked, asked.contains("this.getPenNo(), \"penNo\""), asked);
        }
    }

    @ParameterizedTest
    @CsvSource({"3,true", "4,false"})
    @DisplayName(
            "mapping: xml on Spring Boot 4: the place that holds a value names the column of its reference, not the value")
    public void theHolderSaysTheColumn(String springBoot, boolean byTheValue) throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Card:",
                "    meta: entity @dto @jpa:SQLRestriction(\"gone = 0\")",
                "    fields:",
                "      cardNo: long @id @column(cardNo)",
                "      gone: int",
                "  Place:",
                "    meta: entity @embeddable @dto",
                "    fields:",
                "      street: string(20)",
                "      card: Card @ManyToOne",
                "  Loan:",
                "    meta: entity @dto @expose(20)",
                "    fields:",
                "      loanId: long @id",
                "      own: Place @embedded",
                "      home: Place @embedded(home)",
                "");
        try (GeneratedProject p =
                GeneratedProject.of("layered", "java", "jpa", springBoot, "    mapping: xml\n", model)) {
            assertEquals(0, p.code, p.log);
            String xml = p.named("orm.xml").replaceAll("\\s+", " ");
            String value = xml.substring(xml.indexOf("<embeddable class="));
            value = value.substring(0, value.indexOf("</embeddable>"));
            assertEquals(byTheValue, value.contains("<join-column name=\"card_cardNo\"/>"), value);
            assertEquals(
                    !byTheValue,
                    xml.contains("<association-override name=\"card\"> <join-column name=\"card_cardNo\"/>"),
                    xml);
            has(xml, "<association-override name=\"card\"> <join-column name=\"home_card\"/>");
        }
    }

    /** What the build says of a reference it reads lazily. */
    private static final String LATE = "it is read lazily";

    @ParameterizedTest
    @CsvSource({
        "layered,''",
        "ddd,''",
        "hexagonal,''",
        "layered,'    mapping: xml|'",
        "ddd,'    mapping: xml|'",
        "hexagonal,'    mapping: xml|'"
    })
    @DisplayName(
            "a key that is a relation, or holds one: layered reads the reference lazily where the row may be hidden, and the build says so once")
    public void aRelationInTheKey(String architecture, String config) throws Exception {
        String hidden = "entity @dto @jpa:SQLRestriction(\"gone = 0\")";
        String model = String.join(
                "\n",
                "entity:",
                "  Seat:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      seatId: long @id",
                "  Card:",
                "    meta: " + hidden,
                "    fields:",
                "      seat: Seat @id @OneToOne",
                "      gone: int",
                "  Pass:",
                "    meta: " + hidden,
                "    fields:",
                "      seat: Seat @id @ManyToOne",
                "      no: int @id",
                "      gone: int",
                "  Shown:",
                "    meta: entity @dto",
                "    fields:",
                "      seat: Seat @id @OneToOne",
                "  Plain:",
                "    meta: " + hidden,
                "    fields:",
                "      plainId: long @id",
                "      gone: int",
                "  Place:",
                "    meta: entity @embeddable" + ("layered".equals(architecture) ? " @dto" : ""),
                "    fields:",
                "      inCard: Card @ManyToOne",
                "      inPass: Pass! @ManyToOne",
                "      inShown: Shown @ManyToOne",
                "      inPlain: Plain @ManyToOne",
                "  Loan:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      loanId: long @id",
                "      place: Place @embedded",
                "      card: Card @ManyToOne @fetchjoin",
                "      pass: Pass! @OneToOne @cascade(ALL)",
                "      said: Card @ManyToOne @fetch(LAZY)",
                "      shown: Shown @ManyToOne @fetchjoin",
                "      plain: Plain @ManyToOne @fetch(EAGER)",
                "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", config.replace('|', '\n'), model)) {
            String mapped = config.isEmpty() ? p.file("Loan") + p.file("Place") : p.named("orm.xml");
            for (String late : new String[] {"card", "said"}) assertTrue(isLazy(mapped, late), late + mapped);
            // There the key holds the id of the other aggregate, a plain value, and is kept beside the reference.
            boolean plain = !"layered".equals(architecture);
            for (String late : new String[] {"inCard", "inPass", "pass"})
                assertEquals(!plain, isLazy(mapped, late), late + mapped);
            if (plain) {
                has(p.file("Place"), "inCard$seatId;", "inPass$seatId;", "inPass$no;");
                has(p.file("Loan"), "pass$seatId;", "pass$no;");
                assertFalse(p.log.contains(LATE), p.log);
                return;
            }
            for (String eager : new String[] {"inShown", "inPlain"}) assertFalse(isLazy(mapped, eager), eager + mapped);
            for (String said : new String[] {"Place.inCard", "Place.inPass", "Loan.card", "Loan.pass"}) {
                assertEquals(
                        2,
                        p.log.split(java.util.regex.Pattern.quote("] " + said + ": " + LATE), -1).length,
                        said + p.log);
            }
            has(
                    p.log,
                    "Loan.card: " + LATE + ", and not fetched with a page (@fetchjoin)",
                    "Write @fetch(LAZY) in the place of @fetchjoin");
            assertEquals(5, p.log.split(LATE, -1).length, p.log);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ddd", "hexagonal"})
    @DisplayName(
            "a relation whose key is an enumeration: the other aggregate's id is its plain field, and the value keeps it")
    public void aRelationKeyToAnEnumeration(String architecture) throws Exception {
        String model = String.join(
                "\n",
                "enumeration:",
                "  Grade:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: string(3) @code",
                "    enum:",
                "      GOLD: GLD",
                "entity:",
                "  Seat:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      grade: Grade @id",
                "  Card:",
                "    meta: entity @dto @jpa:SQLRestriction(\"gone = 0\")",
                "    fields:",
                "      seat: Seat @id @OneToOne",
                "      gone: int",
                "  Place:",
                "    meta: entity @embeddable",
                "    fields:",
                "      card: Card @ManyToOne",
                "  Loan:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      loanId: long @id",
                "      home: Place @embedded",
                "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", model)) {
            has(p.file("CardBase"), "@OneToOne", "private Seat seat;");
            has(
                    p.file("Place"),
                    "private Grade card$seat$grade;",
                    "@Column(name = \"card_seat_grade\"",
                    "@Convert(converter = Grade.EntityConverter.class)");
            assertTrue(p.log.contains("no answer shows Card.seat as it is"), p.log);
        }
    }

    @ParameterizedTest
    @CsvSource({"layered,java", "layered,kotlin", "ddd,java", "ddd,kotlin", "hexagonal,java", "hexagonal,kotlin"})
    @DisplayName("a search by the key of a row that may be hidden reads the column of the row that names it")
    public void aSearchByTheKey(String architecture, String language) throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Card:",
                "    meta: entity @root @expose(20) @jpa:SQLRestriction(\"gone = 0\")",
                "    fields:",
                "      cardId: long @id",
                "      gone: int",
                "  Pen:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      penId: long @id",
                "  Place:",
                "    meta: entity @embeddable",
                "    fields:",
                "      keeper: Card @ManyToOne",
                "  Loan:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      loanId: long @id",
                "      card: Card @ManyToOne",
                "      pen: Pen @ManyToOne",
                "      labelNo: long",
                "      label: Card @ManyToOne @joinBy(labelNo)",
                "      home: Place @embedded",
                "dto:",
                "  LoanSrchDTO:",
                "    meta: dto @searchable(entity=Loan)",
                "    fields:",
                "      byCard: long @ref(card.cardId) @search(eq) @searchFlag(noCard, isNull)",
                "      byPen: long @ref(pen.penId) @search(eq)",
                "      byLabel: long @ref(label.cardId) @search(eq)",
                "      byKeeper: long @ref(home.keeper.cardId) @search(eq)",
                "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", model)) {
            String mapper = p.file("CrmMapper");
            int from = mapper.indexOf("searchDTO.");
            String asked =
                    mapper.substring(from, mapper.indexOf("return sp", from)).replaceAll("get<\\w+\\??>", "get");
            boolean layered = "layered".equals(architecture);
            String mark = "kotlin".equals(language) ? "\\$" : "$";
            has(asked, "r.get(\"" + (layered ? "card" + mark + "cardId" : "cardId") + "\")", "r.get(\"labelNo\")");
            // Of a value the attribute is there in every architecture.
            has(asked, "r.get(\"home\").get(\"keeper" + mark + "cardId\")");
            assertFalse(asked.contains(".get(\"cardId\")") && layered, asked);
            if (layered) has(asked, "r.get(\"pen\").get(\"penId\")");
        }
    }

    /** The mapping of one field: the lines above it, or its element in orm.xml. */
    private static boolean isLazy(String mapped, String field) {
        java.util.regex.Matcher xml = java.util.regex.Pattern.compile(
                        "<(?:many|one)-to-one name=\"" + field + "\"[^>]*")
                .matcher(mapped);
        if (mapped.contains("<entity-mappings")) {
            assertTrue(xml.find(), field + mapped);
            return xml.group().contains("fetch=\"LAZY\"");
        }
        java.util.regex.Matcher line =
                java.util.regex.Pattern.compile("private \\w+ " + field + ";").matcher(mapped);
        assertTrue(line.find(), field + mapped);
        String above = mapped.substring(0, line.start());
        return above.substring(above.lastIndexOf("ToOne")).contains("LAZY");
    }
}
