package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Which member an entry of a request's list writes, by the shape of the member's key and by the store. That the code
 * compiles and what it does to the rows is the samples' (MeetupMembersTest, QuoteMembersTest, DomainOnDatabase,
 * ShopApi, OrderMembersTest); here is what they do not hold: the other keys, and what stays as it was.
 */
public class MembersByKeyTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.rules.kt",
        "elasticore.rules.ts"
    };

    private static final String MATCH = "io.elasticore.springboot3.entity.MemberMatch";
    private static final String INSERT = "io.elasticore.springboot3.entity.NewMembers.insert(entityManager, entity);";

    private final String[] saved = new String[KEYS.length];
    private final List<File> projects = new ArrayList<File>();
    private String log;

    {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
    }

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    /** An order that holds one list of Line, whose fields are given; more goes below both. */
    private static String model(String root, String list, String meta, String fields, String more) {
        return "entity:\n"
                + "  Item:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      itemId: long @id @sequence\n      price: int\n"
                + "  Order:\n    meta: entity @root @expose(20) @table(orders)" + root + "\n    fields:\n"
                + "      orderId: long @id @sequence\n"
                + "      lines: List<Line> @OneToMany(mappedBy=\"order\") @dtype(List<LineDTO>)" + list + "\n"
                + "  Line:\n    meta: entity @aggregate(Order) @dto" + meta + "\n    fields:\n" + fields
                + "      order: Order @ManyToOne\n      text: string(20)\n" + more;
    }

    private static String line(String fields) {
        return model("", " @editable", "", fields, "");
    }

    private static final String SEQUENCE = "      lineId: long @id @sequence\n";

    // ---- the key --------------------------------------------------------------------------

    @Test
    public void aKeyTheDatabaseOrTheApplicationMakesIsNotTakenFromTheRequest() throws Exception {
        String memberOf = memberOf(mapper(line(SEQUENCE)), "Line");
        assertTrue(memberOf.contains("held.take(m->m.getLineId(), from.getLineId())"), memberOf);
        assertTrue(memberOf.contains("to.setLineId(null);"), memberOf);
        // A new member is checked whole where the root is a partial update, before it is mapped.
        assertTrue(memberOf.indexOf("if(isSkipNull)") < memberOf.indexOf("Line to = new Line();"), memberOf);
        assertFalse(service().contains("NewMembers"), service());

        memberOf = memberOf(mapper(line("      lineNo: string(20) @id @genid\n")), "Line");
        assertTrue(memberOf.contains("held.take(m->m.getLineNo(), from.getLineNo())"), memberOf);
        assertTrue(memberOf.contains("to.setLineNo(null);"), memberOf);
        assertFalse(service().contains("NewMembers"), service());

        // @primitive is the DTO's: the entity's key is an object, which a new member has none of.
        memberOf = memberOf(mapper(line("      lineId: long @id @sequence @primitive\n")), "Line");
        assertTrue(memberOf.contains("to.setLineId(null);"), memberOf);

        // One the DTO shows as another type is compared as the DTO shows it.
        memberOf = memberOf(mapper(line("      lineId: long @id @sequence @dtype(String)\n")), "Line");
        assertTrue(
                memberOf.contains("java.util.Optional.ofNullable(m.getLineId()).map(e->e.toString()).orElse(null)"),
                memberOf);

        // One an annotation of Hibernate makes is not the request's either.
        memberOf = memberOf(
                mapper(line("      lineNo: string(36) @id @jpa:org.hibernate.annotations.UuidGenerator\n")), "Line");
        assertTrue(memberOf.contains("to.setLineNo(null);"), memberOf);
    }

    @Test
    public void aKeyTheRequestGivesIsSentOnceAndInserted() throws Exception {
        String memberOf = memberOf(mapper(line("      lineNo: string(20) @id\n")), "Line");
        assertTrue(memberOf.contains("held.takeOnce(\"Line\", m->m.getLineNo(), from.getLineNo())"), memberOf);
        assertFalse(memberOf.contains("setLineNo(null)"), memberOf);
        // On the create, the update and the update by condition, after what the project may still change.
        String service = service();
        assertEquals(3, occurrences(service, INSERT), service);
        String update = method(service, "public OrderDTO update(");
        assertTrue(update.indexOf("beforeSave(entity, dto);") < update.indexOf(INSERT), update);
        assertTrue(update.indexOf(INSERT) < update.indexOf("repository.save(entity)"), update);
    }

    @Test
    public void everyPartOfAKeyDecidesAndTheHolderIsSaidByTheList() throws Exception {
        String memberOf = memberOf(mapper(line("      zone: string(10) @id\n      lineNo: int @id\n")), "Line");
        assertTrue(
                memberOf.contains("held.takeOnce(\"Line\", m->java.util.Arrays.asList(m.getZone(), m.getLineNo()),"
                        + " java.util.Arrays.asList(from.getZone(), from.getLineNo()))"),
                memberOf);
        assertTrue(service().contains(INSERT), service());

        String owned =
                model("", " @editable", "", "      lineNo: int @id\n", "").replace("@ManyToOne", "@ManyToOne @id");
        memberOf = memberOf(mapper(owned), "Line");
        assertTrue(memberOf.contains("held.takeOnce(\"Line\", m->m.getLineNo(), from.getLineNo())"), memberOf);

        // Another aggregate's row in the key is there by its id, and an entry says that too.
        memberOf = memberOf(mapper(line("      lineNo: int @id\n      item: Item @ManyToOne @id\n")), "Line");
        assertTrue(
                memberOf.contains("held.takeOnce(\"Line\", m->java.util.Arrays.asList(m.getLineNo(), m.getItemId()),"
                        + " java.util.Arrays.asList(from.getLineNo(), from.getItemId()))"),
                memberOf);
        assertTrue(service().contains(INSERT), service());
    }

    @Test
    public void aDtoWithoutTheKeyIsSaid() throws Exception {
        String bare = "dto:\n  LineDTO:\n    meta: dto @template(Line)\n    fields:\n      lineId: --\n";
        String said = "Order.lines: LineDTO leaves out lineId, the key of Line";
        String memberOf = memberOf(mapper(model("", " @editable", "", SEQUENCE, bare)), "Line");
        assertFalse(memberOf.contains("held.take"), memberOf);
        assertTrue(log.contains(said), log);
        run(model("", " @editable", "", SEQUENCE, bare), "layered", "java", "mybatis");
        assertTrue(log.contains(said), log);
        // Members given when the root is made are written by no update, and a DTO with the key says it all.
        mapper(model("", "", "", SEQUENCE, bare));
        assertFalse(log.contains(said), log);
        mapper(line(SEQUENCE));
        assertFalse(log.contains("leaves out"), log);
    }

    // ---- what stays with a member that stays -------------------------------------------------

    @Test
    public void aSnapshotIsTakenAgainOnlyWhereTheReferenceMayChange() throws Exception {
        String fields = SEQUENCE + "      item: Item @ManyToOne\n      price: int @snapshot(item.price)\n";
        String mapping = method(
                mapper(line(fields)), "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)");
        assertTrue(mapping.contains("Object priceSource = to.getItemId();"), mapping);
        assertTrue(mapping.indexOf("priceSource =") < mapping.indexOf("to::setItemId"), mapping);
        assertTrue(mapping.indexOf("to::setItemId") < mapping.indexOf("to.setPrice(null);"), mapping);
        // A behaviour class refuses the member another item, and the root's own snapshot is no member's.
        assertFalse(mapper(model("", " @editable", " @behavior", fields, "")).contains("priceSource"));
        String root = "entity:\n  Item:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      itemId: long @id @sequence\n      price: int\n"
                + "  Order:\n    meta: entity @root @editable @expose(20) @table(orders)\n    fields:\n"
                + "      orderId: long @id @sequence\n      item: Item @ManyToOne\n      price: int @snapshot(item.price)\n";
        assertFalse(mapper(root).contains("priceSource"));
    }

    @Test
    public void aMemberWithABehaviourClassKeepsTheOrderItIsIn() throws Exception {
        String mapping = method(
                mapper(model("", " @editable", " @behavior", SEQUENCE, "")),
                "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)");
        // The order it names already is no change to refuse: over MyBatis the reference is a stub with a key only.
        assertTrue(
                mapping.contains("if(hasValue(from.getOrderOrderId()) && (to.getOrder() == null"
                        + " || !from.getOrderOrderId().equals(to.getOrder().getOrderId()))){"),
                mapping);
        mapping = method(
                mapper(line(SEQUENCE)), "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)");
        assertTrue(mapping.contains("if(hasValue(from.getOrderOrderId())){"), mapping);

        // Over MyBatis nothing told such a member that it is stored: the adapter does, as JPA does its entities.
        run(model("", " @editable", " @behavior", SEQUENCE, ""), "hexagonal", "java", "mybatis");
        String base = text("LineBase.java");
        assertTrue(base.contains("implements io.elasticore.springboot3.domain.Lifecycle"), base);
        assertTrue(base.matches("(?s).*public void afterLoad\\(\\) \\{\\s+settleOnLoad\\(\\);.*"), base);
        assertTrue(base.matches("(?s).*public void afterInsert\\(\\) \\{\\s+settleOnPersist\\(\\);.*"), base);
        assertFalse(base.contains("beforeInsert"), base);
        String adapter = text("OrderRepositoryAdapter.java");
        assertTrue(adapter.contains("Lifecycle.of(m).afterLoad();"), adapter);
        assertTrue(adapter.contains("Lifecycle.of(m).afterInsert();"), adapter);
        run(line(SEQUENCE), "hexagonal", "java", "mybatis");
        assertFalse(text("Line.java").contains("Lifecycle"));
        assertFalse(text("OrderRepositoryAdapter.java").contains("Lifecycle.of(m)"));

        String member = model("", " @editable", " @behavior", SEQUENCE, "");
        for (String mode : new String[] {"mybatis", "mongo"}) {
            run(member, "hexagonal", "kotlin", mode);
            base = text("LineBase.kt");
            assertTrue(base.contains(", io.elasticore.springboot3.domain.Lifecycle {"), base);
            assertTrue(base.matches("(?s).*override fun afterLoad\\(\\) \\{\\s+settleOnLoad\\(\\).*"), base);
            adapter = text("OrderRepositoryAdapter.kt");
            assertTrue(adapter.contains("Lifecycle.of(m).afterLoad()"), mode + adapter);
            assertTrue(adapter.contains("Lifecycle.of(m).afterInsert()"), mode + adapter);
        }
        run(member, "hexagonal", "java", "mongo");
        assertTrue(text("LineBase.java").contains("implements io.elasticore.springboot3.domain.Lifecycle"));
        adapter = text("OrderRepositoryAdapter.java");
        assertTrue(adapter.contains("Lifecycle.of(m).afterLoad();"), adapter);
        assertTrue(adapter.contains("Lifecycle.of(m).afterInsert();"), adapter);
    }

    // ---- one member, not a list ----------------------------------------------------------------

    /** An order's sheet, a line's detail: the row is the one that is held, whatever key is sent. */
    @Test
    public void aSingleMembersKeyIsNotTheRequests() throws Exception {
        String more =
                "  Sheet:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      sheetId: long @id @sequence\n"
                        + "      text: string(20)\n"
                        + "  Detail:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      detailId: long @id @sequence\n"
                        + "      text: string(20)\n";
        String sheet = " @editable\n      memo: string(20) @editable\n"
                + "      sheet: Sheet @OneToOne @cascade(ALL) @dtype(SheetDTO) @editable";
        String detail = SEQUENCE + "      detail: Detail @OneToOne @cascade(ALL) @dtype(DetailDTO)\n";
        run(model("", sheet, "", SEQUENCE, more), "hexagonal", "java", "mybatis");
        String root = method(
                text("ShopMapper.java"), "void mapping(OrderDTO from, Order to, boolean isSkipNull, MappingContext c)");
        assertTrue(root.contains("Sheet m = to.getSheet();"), root);
        assertFalse(root.contains("from.getSheetSheetId()"), root);

        String mapper = mapper(model("", sheet, "", detail, more));
        root = method(
                mapper,
                "void mapping(OrderDTO from, Order to, boolean isSkipNull, MappingContext c, EntityManager em)");
        assertTrue(root.contains("Sheet m = to.getSheet();"), root);
        assertFalse(root.contains("from.getSheetSheetId()"), root);
        String line = method(
                mapper, "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c, EntityManager em)");
        assertTrue(line.contains("Detail m = to.getDetail();"), line);
        assertTrue(line.contains("d.setDetailId(m != null ? m.getDetailId() : null);"), line);
        assertFalse(line.contains("from.getDetailDetailId()"), line);
    }

    /** The order's best line: one of its lines by the key, and no way to write one. */
    @Test
    public void aSecondReferenceToAMemberIsToOneOfTheRootsOwn() throws Exception {
        String best = " @editable\n      best: Line @ManyToOne @editable";
        String own = "to.setBest(" + MATCH
                + ".own(to.getLines(), m->m.getLineId(), from.getBestLineId(), \"reference.Order.best\", \"Line\"));";
        for (String mode : new String[] {"jpa", "mybatis"}) {
            run(model("", best, "", SEQUENCE, ""), "hexagonal", "java", mode);
            String root = method(
                    text("ShopMapper.java"),
                    "void mapping(OrderDTO from, Order to, boolean isSkipNull, MappingContext c)");
            assertTrue(root.contains(own), mode + root);
            assertTrue(root.indexOf("to.replaceLines(members);") < root.indexOf(own), root);
            assertFalse(root.contains("to.getBest()"), root);
            assertFalse(text("ShopMapper.java").contains("getReference(Line.class"));
            // Over MyBatis the line named before was deleted when another one was named.
            if (mode.equals("mybatis"))
                assertFalse(text("OrderRepositoryAdapter.java").contains("getBest()"));
        }
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            run(model("", best, "", SEQUENCE, ""), "hexagonal", "kotlin", mode);
            assertTrue(
                    text("ShopMapper.kt").contains(MATCH + ".own(to.lines, { m -> m.lineId }"), text("ShopMapper.kt"));
            if (mode.equals("mybatis")) {
                assertFalse(text("OrderRepositoryAdapter.kt").contains(".best"));
            }
        }
        // A reference to another aggregate's row is read and written as it was.
        assertFalse(mapper(line(SEQUENCE + "      item: Item @ManyToOne\n")).contains(".own("));
    }

    /** An order's place, which no list holds: nobody else's, whether or not the model says a cascade. */
    @Test
    public void aMemberNoListHoldsIsTheRootsOwn() throws Exception {
        String place =
                "  Place:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      placeId: long @id @sequence\n"
                        + "      city: string(20)\n";
        String model = model("", " @editable\n      place: Place @editable", "", SEQUENCE, place);
        for (String mode : new String[] {"jpa", "mybatis"}) {
            run(model, "hexagonal", "java", mode);
            String root = method(
                    text("ShopMapper.java"),
                    "void mapping(OrderDTO from, Order to, boolean isSkipNull, MappingContext c)");
            assertTrue(root.contains("Place m = to.getPlace();"), mode + root);
            assertTrue(root.contains("d.setPlaceId(m != null ? m.getPlaceId() : null);"), root);
            assertFalse(root.contains("from.getPlacePlaceId()"), root);
        }
        // Saved with its order: the relation the model wrote says no cascade.
        run(model, "hexagonal", "java", "jpa");
        String entity = text("OrderBase.java");
        assertTrue(
                entity.matches(
                        "(?s).*@ManyToOne\\(cascade\\s*=\\s*\\{CascadeType.PERSIST, CascadeType.MERGE\\}\\)\\s+private Place place;.*"),
                entity);
        run(model, "hexagonal", "kotlin", "jpa");
        assertTrue(text("ShopMapper.kt").contains("var m = to.place"), text("ShopMapper.kt"));
        assertTrue(text("OrderBase.kt").contains("[CascadeType.PERSIST, CascadeType.MERGE]"), text("OrderBase.kt"));
        // A line's own, too. One the model gives a way back to its holder is not held by that.
        String slot =
                "  Slot:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      slotId: long @id @sequence\n";
        String line = method(
                mapper(model("", " @editable", "", SEQUENCE + "      slot: Slot\n", slot)),
                "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)");
        assertTrue(line.contains("Slot m = to.getSlot();"), line);
        assertFalse(line.contains("from.getSlotSlotId()"), line);
    }

    /** What a member refers to inside the aggregate is asked of the root, wherever the member or the other is listed. */
    @Test
    public void whatAMemberRefersToIsTheRootsOwn() throws Exception {
        String part =
                "  Part:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      partId: long @id @sequence\n"
                        + "      line: Line @ManyToOne\n      fits: Line @ManyToOne\n";
        String fields = SEQUENCE + "      bundle: Line @ManyToOne\n      spare: Part @ManyToOne\n"
                + "      parts: List<Part> @OneToMany(mappedBy=\"line\") @dtype(List<PartDTO>)\n";
        String model = model("", " @editable", "", fields, part);
        String root =
                method(mapper(model), "void mapping(OrderDTO from, Order to, boolean isSkipNull, MappingContext c)");
        String asked = "        if(from.getLines() != null)\n            " + MATCH + ".ownEach(";
        String parts = MATCH + ".below(to.getLines(), m->m.getParts())";
        assertTrue(
                root.contains(asked + "to.getLines(), m->m.getBundle(), to.getLines(), m->m.getLineId(),"
                        + " \"reference.Line.bundle\", \"Line\");"),
                root);
        assertTrue(
                root.contains(asked + "to.getLines(), m->m.getSpare(), " + parts + ", m->m.getPartId(),"
                        + " \"reference.Line.spare\", \"Part\");"),
                root);
        assertTrue(
                root.contains(asked + parts + ", m->m.getFits(), to.getLines(), m->m.getLineId(),"
                        + " \"reference.Part.fits\", \"Line\");"),
                root);
        // The way back to the holder is said by the list.
        assertFalse(root.contains("reference.Part.line"), root);
        assertFalse(root.contains("reference.Line.order"), root);
        assertTrue(root.lastIndexOf("replaceLines(members)") < root.indexOf("ownEach"), root);
        assertTrue(text("shop-messages.properties").contains("reference.Line.bundle"));

        String flat = model("", " @editable", "", SEQUENCE + "      bundle: Line @ManyToOne\n", "");
        run(flat, "layered", "java", "mybatis");
        assertTrue(text("ShopMapper.java").contains(asked), text("ShopMapper.java"));
        run(flat, "hexagonal", "kotlin", "jpa");
        assertTrue(
                text("ShopMapper.kt").contains(".ownEach(to.lines, { m -> m.bundle }, to.lines, { m -> m.lineId },"),
                text("ShopMapper.kt"));
        // The root's own reference to a member below another.
        String deep = model("", " @editable\n      first: Part @ManyToOne @editable", "", fields, part);
        root = method(mapper(deep), "void mapping(OrderDTO from, Order to, boolean isSkipNull, MappingContext c)");
        assertTrue(
                root.contains("to.setFirst(" + MATCH + ".own(" + parts + ", m->m.getPartId(), from.getFirstPartId(),"),
                root);
        assertFalse(mapper(line(SEQUENCE + "      item: Item @ManyToOne\n")).contains("ownEach"));
    }

    /** @readonly on a key says no request sets it. Which member an entry is, it has to say. */
    @Test
    public void aMembersKeyIsSentAlsoWhereItIsReadOnly() throws Exception {
        String model = line("      lineId: string(36) @id @genid @readonly\n      note: string(20) @readonly\n");
        for (String[] of : new String[][] {{"hexagonal", "jpa"}, {"layered", "mybatis"}, {"layered", "mongo"}}) {
            run(model, of[0], "java", of[1]);
            String dto = text("LineDTO.java");
            String key = dto.substring(dto.indexOf("{", dto.indexOf("class LineDTO")), dto.indexOf(" lineId;"));
            key = key.substring(key.lastIndexOf(";") + 1);
            assertFalse(key.contains("READ_ONLY"), dto);
            assertTrue(dto.contains("READ_ONLY"), "the note is still the server's: " + dto);
            assertTrue(memberOf(text("ShopMapper.java"), "Line").contains("held.take("));
        }
        run(model, "hexagonal", "kotlin", "jpa");
        String dto = text("LineDTO.kt");
        String key = dto.substring(0, dto.indexOf("var lineId"));
        assertFalse(key.substring(Math.max(0, key.lastIndexOf("= null"))).contains("READ_ONLY"), dto);
        // A root's own key, and one of a member that is written by a service of its own, stay as they were.
        run(
                model.replace("orderId: long @id @sequence", "orderId: string(36) @id @genid @readonly"),
                "layered",
                "java",
                "jpa");
        for (String name : new String[] {"OrderDTO.java", "LineDTO.java"}) {
            assertTrue(text(name).matches("(?s).*READ_ONLY[^;]*(orderId|lineId);.*"), text(name));
        }
    }

    /** A MongoDB document holds one member inside: changed where it stands, its key and its times its own. */
    @Test
    public void theOneMemberInADocumentIsChangedWhereItStands() throws Exception {
        String more =
                "  Bill:\n    meta: entity @dto\n    fields:\n      billId: long @id @sequence\n      no: string(20)\n"
                        + "      madeAt: datetime @jpa:CreatedDate\n";
        String model =
                model("", " @editable\n      bill: Bill @OneToOne @dtype(BillDTO) @editable", "", SEQUENCE, more);
        run(model, "layered", "java", "mongo");
        String root = method(
                text("ShopMapper.java"), "void mapping(OrderDTO from, Order to, boolean isSkipNull, MappingContext c)");
        assertTrue(root.contains("Bill m = to.getBill();"), root);
        assertTrue(root.contains("mapping(d, m, isSkipNull, c);"), root);
        assertFalse(root.contains("to::setBill"), root);
        assertFalse(root.contains("getBillBillId()"), root);
        String prepare = method(service(), "protected void prepareMembers(Order entity)");
        assertTrue(prepare.contains("if (entity.getBill() != null) {"), prepare);
        assertTrue(prepare.contains("if (m.getBillId() == null) m.setBillId("), prepare);
        assertTrue(prepare.contains("m.setMadeAt("), prepare);
        run(model, "layered", "kotlin", "mongo");
        assertTrue(text("ShopMapper.kt").contains("var m = to.bill"), text("ShopMapper.kt"));
        assertTrue(text("OrderCoreService.kt").contains("entity.bill?.let { m ->"), text("OrderCoreService.kt"));
    }

    /** Layered JPA: the row a save cascades to is the one held, or a new one - whatever key is sent with it. */
    @Test
    public void theRowASaveCascadesToIsTheOneHeld() throws Exception {
        String model = "entity:\n  Holder:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      holderId: long @id @sequence\n      card: Card @OneToOne @cascade(ALL) @dtype(CardDTO)\n"
                + "  Card:\n    meta: entity @dto\n    fields:\n      cardId: long @id @sequence\n      text: string(20)\n";
        run(model, "layered", "java", "jpa");
        String root = method(
                text("ShopMapper.java"),
                "void mapping(HolderDTO from, Holder to, boolean isSkipNull, MappingContext c, EntityManager em)");
        assertFalse(root.contains("to::setCard"), root);
        // A relation the request points by its key is pointed, and nothing of the row is written, as before.
        assertTrue(root.contains("if(hasValue(from.getCard()) && !hasValue(from.getCardCardId())){"), root);
        assertTrue(root.contains("Long key0 = held ? row.getCardId() : null;"), root);
        assertTrue(
                root.contains(
                        "if(held) mapping(from.getCard(), row, isSkipNull, c, em); else row = toEntity(from.getCard(), c, em);"),
                root);
        assertTrue(root.contains("            if(row != null) row.setCardId(key0);"), root);
        assertTrue(root.contains("em.getReference(Card.class, from.getCardCardId())"), root);
        assertFalse(text("HolderCoreService.java").contains("NewMembers"));
        run(model, "layered", "kotlin", "jpa");
        assertTrue(text("ShopMapper.kt").contains("row?.cardId = key0"), text("ShopMapper.kt"));

        // A key the request gives is a new row's, inserted and never merged.
        String given = model.replace("cardId: long @id @sequence", "cardId: string(20) @id");
        run(given, "layered", "java", "jpa");
        assertTrue(
                text("ShopMapper.java").contains("            if(held) row.setCardId(key0);"), text("ShopMapper.java"));
        assertEquals(3, occurrences(text("HolderCoreService.java"), ".NewMembers.insert("));
        // Without a cascade, or with one that only removes, nothing is written through the relation: mapped as it was.
        for (String none : new String[] {"", " @cascade(REMOVE)"}) {
            run(model.replace(" @cascade(ALL)", none), "layered", "java", "jpa");
            String as = method(
                    text("ShopMapper.java"),
                    "void mapping(HolderDTO from, Holder to, boolean isSkipNull, MappingContext c, EntityManager em)");
            assertTrue(as.contains("to::setCard"), none + as);
            assertFalse(as.contains("Card row"), none + as);
        }
    }

    private static final String ORDER_MAPPING =
            "void mapping(OrderDTO from, Order to, boolean isSkipNull, MappingContext c)";

    private static String bill(String key) {
        return "  Bill:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      " + key
                + "\n      no: string(20)\n";
    }

    /** A DTO written out over its template takes the field from the entity: its type is Bill then, and not BillDTO. */
    @Test
    public void aMemberHeldAsOneIsTheRootsOwnBehindADeclaredDtoToo() throws Exception {
        String declared = "dto:\n  OrderDTO:\n    meta: dto @template(Order)\n    fields:\n      remark: string(20)\n";
        String one = " @editable\n      bill: Bill @OneToOne @cascade(ALL) @dtype(BillDTO) @editable";
        String[][] all = {{"hexagonal", "jpa"}, {"hexagonal", "mybatis"}, {"layered", "mongo"}};
        for (String[] of : all) {
            String member = "mongo".equals(of[1])
                    ? bill("billId: long @id @sequence").replace(" @aggregate(Order)", "")
                    : bill("billId: long @id @sequence");
            run(model("", one, "", SEQUENCE, member + declared), of[0], "java", of[1]);
            String root = method(text("ShopMapper.java"), ORDER_MAPPING);
            assertTrue(
                    root.contains("            BillDTO d = from.getBill();\n            Bill m = to.getBill();"),
                    of[1] + root);
            assertTrue(root.contains("d.setBillId(m != null ? m.getBillId() : null);"), root);
            // Written once, and not by the mapper's own rule beside it.
            assertEquals(1, occurrences(root, "setBill("), root);
            assertFalse(root.contains("to::setBill"), root);
        }
        run(model("", one, "", SEQUENCE, bill("billId: long @id @sequence") + declared), "hexagonal", "kotlin", "jpa");
        assertEquals(2, occurrences(text("ShopMapper.kt"), "var m = to.bill"), text("ShopMapper.kt"));

        // A relation given when the root is made: through its creation, where the root's setter is its own.
        String sealed = one.replace("@dtype(BillDTO) @editable", "@dtype(BillDTO)");
        run(
                model(" @behavior", sealed, "", SEQUENCE, bill("billId: long @id @sequence") + declared),
                "hexagonal",
                "java",
                "jpa");
        String mapper = text("ShopMapper.java");
        assertTrue(mapper.contains("to.creation().setBill(m);"), mapper);
        assertFalse(mapper.contains("to.setBill("), mapper);
        // A row that is a root itself is the mapper's own to write, and through the creation as much.
        String other =
                "  Card:\n    meta: entity @root @service @dto\n    fields:\n      cardId: long @id @sequence\n      text: string(20)\n";
        run(
                model(
                        " @behavior",
                        " @editable\n      card: Card @OneToOne @cascade(ALL) @dtype(CardDTO)",
                        "",
                        SEQUENCE,
                        other),
                "hexagonal",
                "java",
                "jpa");
        assertTrue(text("ShopMapper.java").contains("to.creation().setCard(row);"), text("ShopMapper.java"));
        assertFalse(text("ShopMapper.java").contains("to.setCard("), text("ShopMapper.java"));
    }

    /** The references are asked of the lists a request changes: a DTO of the root without the list changes none. */
    @Test
    public void aDtoWithoutTheListAsksNothingOfIt() throws Exception {
        String bundle = SEQUENCE + "      bundle: Line @ManyToOne\n";
        String brief =
                "dto:\n  OrderBrief:\n    meta: dto @template(Order[orderId, memo])\n    fields:\n      remark: string(20)\n"
                        + "  OrderPlain:\n    meta: dto @template(Order)\n    fields:\n      lines: --\n";
        String model = model("", " @editable\n      memo: string(20) @editable", "", bundle, brief);
        for (String[] of : new String[][] {{"hexagonal", "jpa"}, {"layered", "mybatis"}, {"layered", "mongo"}}) {
            run(model, of[0], "java", of[1]);
            String mapper = text("ShopMapper.java");
            assertTrue(method(mapper, ORDER_MAPPING).contains(".ownEach("), of[1] + mapper);
            for (String dto : new String[] {"OrderBrief", "OrderPlain"}) {
                String mapping = method(mapper, ORDER_MAPPING.replace("OrderDTO", dto));
                assertFalse(mapping.contains("getLines()"), of[1] + mapping);
            }
        }
        // Nor one that leaves the list out for its @access.
        run(model("", " @editable", " @access(read=admin)", bundle, ""), "hexagonal", "java", "jpa");
        assertFalse(method(text("ShopMapper.java"), ORDER_MAPPING).contains("getLines()"), text("ShopMapper.java"));
        // And a reference no request sets is the server's: the line this one was copied from may be another order's.
        assertFalse(mapper(line(bundle.replace("@ManyToOne", "@ManyToOne @readonly")))
                .contains("ownEach"));
    }

    /** One member with a key the request gives: a new one takes it, and is inserted - never written over a row. */
    @Test
    public void aGivenKeyOfTheOneMemberIsTheNewOnes() throws Exception {
        String one = " @editable\n      bill: Bill @OneToOne @dtype(BillDTO) @editable";
        String member = bill("billNo: string(20) @id");
        run(model("", one, "", SEQUENCE, member), "hexagonal", "java", "jpa");
        String root = method(text("ShopMapper.java"), ORDER_MAPPING);
        assertTrue(root.contains("            if(m != null) d.setBillNo(m.getBillNo());"), root);
        assertFalse(root.contains(": null"), root);
        assertEquals(3, occurrences(service(), INSERT), service());
        run(model("", one, "", SEQUENCE, member), "hexagonal", "kotlin", "jpa");
        assertTrue(text("ShopMapper.kt").contains("if (m != null) d.billNo = m.billNo"), text("ShopMapper.kt"));
        run(model("", one, "", SEQUENCE, member.replace(" @aggregate(Order)", "")), "layered", "java", "mongo");
        assertTrue(
                text("ShopMapper.java").contains("if(m != null) d.setBillNo(m.getBillNo());"), text("ShopMapper.java"));

        // The MyBatis adapter updates the row its root held, and inserts any other: a key that is taken is refused.
        run(model("", one, "", SEQUENCE, member), "hexagonal", "java", "mybatis");
        String adapter = text("OrderRepositoryAdapter.java");
        assertTrue(adapter.contains("writeMemberReferences(Order order, Object[] before)"), adapter);
        assertEquals(2, occurrences(adapter, "writeMemberReferences(order, membersBefore);"), adapter);
        assertTrue(adapter.contains("before != null && m.getBillNo().equals(before[0])"), adapter);
        assertFalse(adapter.contains("getBill().existsById("), adapter);
        // A key the database makes was never the request's.
        run(model("", one, "", SEQUENCE, bill("billId: long @id @sequence")), "hexagonal", "java", "mybatis");
        assertTrue(
                text("OrderRepositoryAdapter.java").contains("getBill().existsById("),
                text("OrderRepositoryAdapter.java"));
    }

    /** Two members held as one: the key one relation held is no reason to write the row the other names. */
    @Test
    public void aKeyHeldByAnotherRelationIsNotThisOnes() throws Exception {
        String two = " @editable\n      bill: Bill @OneToOne @dtype(BillDTO) @editable"
                + "\n      seal: Seal @OneToOne @dtype(SealDTO) @editable";
        String seal =
                "  Seal:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      sealNo: string(20) @id\n      text: string(20)\n";
        String model = model("", two, "", SEQUENCE, bill("billNo: string(20) @id") + seal);
        run(model, "hexagonal", "java", "mybatis");
        String adapter = text("OrderRepositoryAdapter.java");
        assertTrue(adapter.contains("m.getBillNo().equals(before[0])"), adapter);
        assertTrue(adapter.contains("m.getSealNo().equals(before[1])"), adapter);
        run(model, "hexagonal", "kotlin", "mybatis");
        adapter = text("OrderRepositoryAdapter.kt");
        assertEquals(1, occurrences(adapter, "if (key != null && key == before?.get(0)) {"), adapter);
        assertEquals(1, occurrences(adapter, "if (key != null && key == before?.get(1)) {"), adapter);
    }

    /** @readonly says the server sets the reference: its key is written by no request, and so it is not asked about. */
    @Test
    public void aReferenceTheServerSetsIsNotWrittenFromItsKey() throws Exception {
        String copied = line(SEQUENCE + "      copied: Line @ManyToOne @readonly\n      next: Line @ManyToOne\n");
        String mapping = "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)";
        for (String[] each : new String[][] {{"hexagonal", "jpa"}, {"layered", "mybatis"}, {"layered", "mongo"}}) {
            run(copied, each[0], "java", each[1]);
            String line = method(text("ShopMapper.java"), mapping);
            assertTrue(line.contains("from.getNextLineId()"), line);
            assertFalse(line.contains("from.getCopiedLineId()"), line);
            assertTrue(text("ShopMapper.java").contains("m->m.getNext(), "), text("ShopMapper.java"));
            assertFalse(text("ShopMapper.java").contains("m->m.getCopied(), "), text("ShopMapper.java"));
        }
        run(copied, "hexagonal", "kotlin", "jpa");
        assertFalse(text("ShopMapper.kt").contains("from.copiedLineId"), text("ShopMapper.kt"));
        assertTrue(text("ShopMapper.kt").contains("from.nextLineId"), text("ShopMapper.kt"));
    }

    /** Joined on a field of the member's own, that field says which row it is: it is what is asked, and what is marked. */
    @Test
    public void aReferenceSaidByAFieldIsAskedByThatField() throws Exception {
        String joined = SEQUENCE + "      nextId: long\n      next: Line @ManyToOne @joinBy(nextId)\n";
        String asked = MATCH + ".ownKeys(to.getLines(), m->m.getNextId(), to.getLines(), m->m.getLineId(),"
                + " \"reference.Line.next\", \"Line\");";
        for (String[] each : new String[][] {{"hexagonal", "jpa"}, {"hexagonal", "mybatis"}, {"layered", "mybatis"}}) {
            run(line(joined), each[0], "java", each[1]);
            assertTrue(text("ShopMapper.java").contains(asked), text("ShopMapper.java"));
        }
        run(line(joined), "hexagonal", "kotlin", "jpa");
        assertTrue(
                text("ShopMapper.kt").contains(".ownKeys(to.lines, { m -> m.nextId }, to.lines, { m -> m.lineId },"),
                text("ShopMapper.kt"));
        // A cascade beside it changes nothing of that: the relation is read only.
        run(line(joined.replace("@joinBy(nextId)", "@joinBy(nextId) @cascade(ALL)")), "layered", "java", "mybatis");
        assertTrue(text("ShopMapper.java").contains(asked), text("ShopMapper.java"));
        // The relation is read only either way; whether a request says the row is the field's to say.
        assertTrue(mapper(line(joined.replace("@joinBy(nextId)", "@joinBy(nextId) @readonly")))
                .contains(asked));
        String set = mapper(line(joined.replace("nextId: long", "nextId: long @readonly")));
        assertFalse(set.contains("ownKeys"), set);
        assertFalse(
                method(set, "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)")
                        .contains("NextId"),
                set);
    }

    /** The root's own reference to a line of its list, said by a field - and in a layered service, by the relation's key. */
    @Test
    public void theRootNamesOneOfItsOwnByAFieldToo() throws Exception {
        String best = " @editable\n      bestNo: long @editable\n      best: Line @ManyToOne @joinBy(bestNo)";
        String model = model("", best, "", SEQUENCE, "");
        String asked = "        if(from.getBestNo() != null)\n            " + MATCH
                + ".ownKeys(java.util.Collections.singletonList(to), m->m.getBestNo(), to.getLines(), m->m.getLineId(),"
                + " \"reference.Order.best\", \"Line\");";
        for (String[] each : new String[][] {{"hexagonal", "jpa"}, {"hexagonal", "mybatis"}, {"layered", "mybatis"}}) {
            run(model, each[0], "java", each[1]);
            String root = method(text("ShopMapper.java"), ORDER_MAPPING);
            assertTrue(root.contains(asked), each[0] + each[1] + root);
            assertTrue(root.lastIndexOf("members") < root.indexOf(".ownKeys("), root);
        }
        run(model, "hexagonal", "kotlin", "jpa");
        assertTrue(
                text("ShopMapper.kt").contains(".ownKeys(listOf(to), { m -> m.bestNo }, to.lines, { m -> m.lineId },"),
                text("ShopMapper.kt"));
        // Said by the server, the field is written by no request, and not asked.
        String server =
                method(mapper(model.replace("bestNo: long @editable", "bestNo: long @readonly")), ORDER_MAPPING);
        assertFalse(server.contains("ownKeys"), server);
        // A layered document has a copy of the line it names, under a key of its own.
        String last = " @editable\n      last: Line @ManyToOne";
        run(model("", last, "", SEQUENCE, ""), "layered", "java", "mongo");
        assertFalse(text("ShopMapper.java").contains("m->m.getLast()"), text("ShopMapper.java"));
    }

    /** Held as one and joined on a field, that field is the member's key: a request that sent it would write another's. */
    @Test
    public void theFieldAMemberHeldAsOneIsJoinedOnIsNotTheRequests() throws Exception {
        String one =
                " @editable\n      billNo: long @editable\n      bill: Bill @OneToOne @joinBy(billNo) @dtype(BillDTO) @editable";
        String root = method(mapper(model("", one, "", SEQUENCE, bill("billId: long @id @sequence"))), ORDER_MAPPING);
        assertFalse(root.contains("getBillNo()"), root);
        assertFalse(root.contains("getBillBillId()"), root);
        String said = "Order.billNo is not written from a DTO: it says which Bill is Order's";
        assertTrue(log.contains(said) && log.contains("or take @joinBy out"), log);
        // Nor in a layered MyBatis service, which writes no such row, and nor on a member, where no list has it either.
        run(model("", one, "", SEQUENCE, bill("billId: long @id @sequence")), "layered", "java", "mybatis");
        root = method(text("ShopMapper.java"), ORDER_MAPPING);
        assertFalse(root.contains("getBillNo()"), root);
        assertFalse(root.contains("getBillBillId()"), root);
        assertTrue(log.contains(said), log);
        String ofALine = SEQUENCE + "      billNo: long\n      bill: Bill @ManyToOne @joinBy(billNo)\n";
        for (String architecture : new String[] {"layered", "hexagonal"}) {
            run(
                    model("", " @editable", "", ofALine, bill("billId: long @id @sequence")),
                    architecture,
                    "java",
                    "mybatis");
            String mapping = method(
                    text("ShopMapper.java"),
                    "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)");
            assertFalse(mapping.contains("getBillNo()"), mapping);
            assertTrue(log.contains("Line.billNo is not written from a DTO: it says which Bill is Line's"), log);
        }
        // One with an API of its own is read and written under its own @access.
        String open = bill("billId: long @id @sequence").replace(" @dto", " @dto @expose(20)");
        run(model("", one, "", SEQUENCE, open), "layered", "java", "mybatis");
        assertTrue(method(text("ShopMapper.java"), ORDER_MAPPING).contains("getBillNo()"), text("ShopMapper.java"));
        assertFalse(log.contains("is not written from a DTO"), log);
        // The domain rules give a member none, whatever it says.
        root = method(mapper(model("", one, "", SEQUENCE, open)), ORDER_MAPPING);
        assertFalse(root.contains("getBillNo()"), root);
        assertTrue(log.contains(said), log);
    }

    /** The row a root holds as one is a member too: what names it - another member, one of its kind - is asked as well. */
    @Test
    public void whatNamesTheOneMemberIsAskedToo() throws Exception {
        String one = " @editable\n      place: Place @OneToOne @dtype(PlaceDTO) @editable";
        String place =
                "  Place:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      placeId: long @id @sequence\n"
                        + "      near: Line @ManyToOne\n      next: Place @ManyToOne\n";
        String model = model("", one, "", SEQUENCE + "      at: Place @ManyToOne\n", place);
        String held = "java.util.Collections.singletonList(to.getPlace())";
        for (String mode : new String[] {"jpa", "mybatis"}) {
            run(model, "hexagonal", "java", mode);
            String root = method(text("ShopMapper.java"), ORDER_MAPPING);
            assertTrue(
                    root.contains(MATCH + ".ownEach(to.getLines(), m->m.getAt(), " + held
                            + ", m->m.getPlaceId(), \"reference.Line.at\", \"Place\");"),
                    mode + root);
            assertTrue(
                    root.contains(MATCH + ".ownEach(" + held + ", m->m.getNext(), " + held
                            + ", m->m.getPlaceId(), \"reference.Place.next\", \"Place\");"),
                    mode + root);
        }
        run(model, "hexagonal", "kotlin", "jpa");
        assertTrue(
                text("ShopMapper.kt")
                        .contains(".ownEach(to.lines, { m -> m.at }, listOfNotNull(to.place), { m -> m.placeId },"),
                text("ShopMapper.kt"));
        // A place no line's place leads back from is the line's own, written with it: its key is not read.
        run(
                model(
                        "",
                        one,
                        "",
                        SEQUENCE + "      at: Spot\n",
                        place
                                + "  Spot:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      spotId: long @id @sequence\n"),
                "hexagonal",
                "java",
                "jpa");
        assertFalse(text("ShopMapper.java").contains("m->m.getAt()"), text("ShopMapper.java"));
    }

    /** A line that says a row the root holds as one refers to it: the key is taken, and asked - not a row of the line's. */
    @Test
    public void aLineMayNameTheRowItsRootHoldsAsOne() throws Exception {
        String one = " @editable\n      billing: Place @OneToOne @cascade(ALL) @dtype(PlaceDTO) @editable";
        String place =
                "  Place:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      placeId: long @id @sequence\n      city: string(20)\n";
        String model = model("", one, "", SEQUENCE + "      sendTo: Place @ManyToOne\n", place);
        String mapping = "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)";
        for (String mode : new String[] {"jpa", "mybatis"}) {
            run(model, "hexagonal", "java", mode);
            String line = method(text("ShopMapper.java"), mapping);
            assertTrue(line.contains("from.getSendToPlaceId()"), mode + line);
            assertFalse(line.contains("Place m = to.getSendTo();"), mode + line);
            assertTrue(
                    method(text("ShopMapper.java"), ORDER_MAPPING)
                            .contains(MATCH + ".ownEach(to.getLines(), m->m.getSendTo(),"
                                    + " java.util.Collections.singletonList(to.getBilling()), m->m.getPlaceId(),"),
                    mode + text("ShopMapper.java"));
        }
        run(model, "hexagonal", "java", "jpa");
        String entity = text("Line.java");
        assertFalse(entity.contains("cascade"), entity);
        // Said to be the line's own, it is.
        for (String own : new String[] {"@ManyToOne @cascade(ALL)", "@OneToOne"}) {
            run(model.replace("sendTo: Place @ManyToOne", "sendTo: Place " + own), "hexagonal", "java", "jpa");
            assertTrue(
                    method(text("ShopMapper.java"), mapping).contains("Place m = to.getSendTo();"),
                    own + text("ShopMapper.java"));
        }
        // And where the root holds none, it can be nothing else.
        run(
                model("", " @editable", "", SEQUENCE + "      sendTo: Place @ManyToOne\n", place),
                "hexagonal",
                "java",
                "jpa");
        assertTrue(
                method(text("ShopMapper.java"), mapping).contains("Place m = to.getSendTo();"),
                text("ShopMapper.java"));
    }

    /** What the server sets, no request does: the key of a @readonly relation, whatever carries it. */
    @Test
    public void theKeyOfAReadonlyRelationIsNotTheRequests() throws Exception {
        String item = " @editable\n      item: Item! @ManyToOne @readonly\n      first: Line @ManyToOne @readonly";
        String model = model("", item, "", SEQUENCE + "      item: Item @ManyToOne @readonly\n", "");
        for (String[] each : new String[][] {{"layered", "jpa"}, {"hexagonal", "jpa"}, {"hexagonal", "mybatis"}}) {
            run(model, each[0], "java", each[1]);
            String root = method(text("ShopMapper.java"), ORDER_MAPPING);
            assertFalse(root.contains("getItemId()") || root.contains("getItemItemId()"), each[0] + root);
            assertFalse(root.contains("getFirstLineId()"), each[0] + root);
            String line = method(
                    text("ShopMapper.java"),
                    "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)");
            assertFalse(line.contains("getItemId()") || line.contains("getItemItemId()"), each[0] + line);
            // It answers the key all the same, and asks no create for it.
            String dto = text("OrderDTO.java");
            assertTrue(dto.contains("itemId;") || dto.contains("itemItemId;"), dto);
            assertFalse(dto.contains("NotNull"), dto);
        }
        run(model.replace(" @readonly", ""), "hexagonal", "java", "jpa");
        assertTrue(method(text("ShopMapper.java"), ORDER_MAPPING).contains("getItemId()"), text("ShopMapper.java"));
    }

    /** A field that says which row it is has to be able to say none: declared boxed, @primitive or not. */
    @Test
    public void aPrimitiveJoinFieldIsDeclaredBoxed() throws Exception {
        String best = " @editable\n      bestNo: long @primitive @editable\n      best: Line @ManyToOne @joinBy(bestNo)"
                + "\n      count: int @primitive";
        run(model("", best, "", SEQUENCE, ""), "hexagonal", "java", "jpa");
        String dto = text("OrderDTO.java");
        assertTrue(dto.contains("private Long bestNo;"), dto);
        assertTrue(dto.contains("private int count;"), dto);
    }

    /** The one row a root holds is written by a request as a list's members are, so what it refers to is asked as well. */
    @Test
    public void whatTheOneMemberRefersToIsAskedToo() throws Exception {
        String one = " @editable\n      place: Place @OneToOne @dtype(PlaceDTO) @editable";
        String place =
                "  Place:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      placeId: long @id @sequence\n      near: Line @ManyToOne\n";
        String root = method(mapper(model("", one, "", SEQUENCE, place)), ORDER_MAPPING);
        assertTrue(
                root.contains("        if(from.getPlace() != null)\n            " + MATCH
                        + ".ownEach(java.util.Collections.singletonList(to.getPlace()), m->m.getNear(), to.getLines(),"
                        + " m->m.getLineId(), \"reference.Place.near\", \"Line\");"),
                root);
        run(model("", one, "", SEQUENCE, place), "hexagonal", "kotlin", "jpa");
        assertTrue(
                text("ShopMapper.kt").contains(".ownEach(listOfNotNull(to.place), { m -> m.near }, to.lines,"),
                text("ShopMapper.kt"));
        // In a layered document the row it names is a copy inside it, under a key of its own: there is nothing to ask.
        run(model("", one, "", SEQUENCE, place), "layered", "java", "mongo");
        assertFalse(text("ShopMapper.java").contains("m->m.getNear()"), text("ShopMapper.java"));
        // A list below it holds members of the root too.
        String nested = place.replace(
                        "      near: Line @ManyToOne\n",
                        "      near: Line @ManyToOne\n"
                                + "      signs: List<Sign> @OneToMany(mappedBy=\"place\") @dtype(List<SignDTO>)\n")
                + "  Sign:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      signId: long @id @sequence\n"
                + "      place: Place @ManyToOne\n      at: Line @ManyToOne\n";
        root = method(mapper(model("", one, "", SEQUENCE, nested)), ORDER_MAPPING);
        assertTrue(
                root.contains(MATCH + ".below(java.util.Collections.singletonList(to.getPlace()), m->m.getSigns()),"
                        + " m->m.getAt(), to.getLines()"),
                root);
    }

    /** A row no way from the root leads to is nobody's a request could be asked about: its key is not taken either. */
    @Test
    public void theKeyOfAMemberNothingHoldsIsNotTaken() throws Exception {
        String slot =
                "  Slot:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      slotId: long @id @sequence\n";
        String mapping = "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)";
        String said =
                "Line.slot is not written from a DTO: it says which Slot is Line's, and a request could name the one of another Order.";
        // The MyBatis adapter stores of what a line holds as one the key alone, and a layered service no such row.
        for (String[] each : new String[][] {
            {"hexagonal", "slot: Slot"},
            {"hexagonal", "slot: Slot @ManyToOne @dtype(SlotDTO)"},
            {"layered", "slot: Slot @ManyToOne"},
            {"layered", "slot: Slot @ManyToOne @dtype(SlotDTO)"},
            {"layered", "slot: Slot @ManyToOne @cascade(ALL) @dtype(SlotDTO)"}
        }) {
            run(model("", " @editable", "", SEQUENCE + "      " + each[1] + "\n", slot), each[0], "java", "mybatis");
            String line = method(text("ShopMapper.java"), mapping);
            assertFalse(line.contains("getSlot"), each[0] + each[1] + line);
            assertTrue(log.contains(said), each[0] + each[1] + log);
        }
        // Two members that refer to each other, and nothing that holds the second.
        String one = " @editable\n      place: Place @OneToOne @dtype(PlaceDTO) @editable";
        String two =
                "  Place:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      placeId: long @id @sequence\n"
                        + "      desk: Desk @ManyToOne\n"
                        + "  Desk:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      deskId: long @id @sequence\n"
                        + "      place: Place @ManyToOne\n";
        run(model("", one, "", SEQUENCE, two), "hexagonal", "java", "jpa");
        String place = method(
                text("ShopMapper.java"), "void mapping(PlaceDTO from, Place to, boolean isSkipNull, MappingContext c)");
        assertFalse(place.contains("getDeskDeskId()"), place);
        assertTrue(log.contains("Place.desk is not written from a DTO"), log);
        // Held by the line, and written with it: that is JPA's.
        run(model("", " @editable", "", SEQUENCE + "      slot: Slot\n", slot), "hexagonal", "java", "jpa");
        assertTrue(
                method(text("ShopMapper.java"), mapping).contains("Slot m = to.getSlot();"), text("ShopMapper.java"));
        assertFalse(log.contains("is not written from a DTO"), log);
    }

    /** Layered JPA, behind a declared DTO, at the depth where nested rows end, and with a text the answer masked. */
    @Test
    public void theRowASaveCascadesToIsWrittenWhateverStandsBesideIt() throws Exception {
        String model = "entity:\n  Holder:\n    meta: entity @root @editable @expose(20)\n    fields:\n"
                + "      holderId: long @id @sequence\n      card: Card @OneToOne @cascade(ALL) @dtype(CardDTO)\n"
                + "  Card:\n    meta: entity @dto\n    fields:\n      cardId: long @id @sequence\n"
                + "      tel: string(20) @dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.PHONE)\n"
                + "      seal: Seal @OneToOne(mappedBy=\"card\") @cascade(ALL) @dtype(SealDTO)\n"
                + "  Seal:\n    meta: entity @dto\n    fields:\n      sealId: long @id @sequence\n      card: Card @OneToOne\n"
                + "  Other:\n    meta: entity @root @editable @expose(20)\n    fields:\n      otherId: long @id @sequence\n"
                + "      tel: string(20) @dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.PHONE)\n";
        String declared =
                "dto:\n  HolderDTO:\n    meta: dto @template(Holder)\n    fields:\n      cardId: long @ref(card.cardId)\n";
        String mapping = "void mapping(%1$sDTO from, %1$s to, boolean isSkipNull, MappingContext c, EntityManager em)";
        run(model + declared, "layered", "java", "jpa");
        String root = method(text("ShopMapper.java"), String.format(mapping, "Holder"));
        // The key beside it is left alone where the relation cascades, so it points at nothing.
        assertFalse(root.contains("from.getCardId()"), root);
        assertTrue(root.contains("if(hasValue(from.getCard())){"), root);
        assertTrue(root.contains("if(row != null) row.setCardId(key0);"), root);
        String card = method(text("ShopMapper.java"), String.format(mapping, "Card"));
        assertTrue(card.contains("if(row != null) row.setCard(to);"), card);
        assertTrue(card.contains("MaskType.PHONE.apply(to.getTel()).equals(from.getTel())"), card);
        // A root's own service keeps its masked text: its mapping stays as it was.
        String other = method(text("ShopMapper.java"), String.format(mapping, "Other"));
        assertFalse(other.contains("MaskType"), other);
    }

    @Test
    public void aLayeredMembersGuardedFieldsAreNotWrittenFromTheRequest() throws Exception {
        String fields = SEQUENCE + "      secret: string(200) @password\n      grade: string(10) @access(admin)\n";
        for (String mode : new String[] {"mybatis", "mongo"}) {
            run(line(fields), "layered", "java", mode);
            String mapping = method(
                    text("ShopMapper.java"),
                    "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)");
            assertTrue(mapping.contains("to::setText"), mapping);
            assertFalse(mapping.contains("to::setSecret"), mode + mapping);
            assertFalse(mapping.contains("to::setGrade"), mode + mapping);
            assertTrue(log.contains("Line.secret is not written from a DTO"), log);
            assertTrue(log.contains("Line.grade is not written from a DTO"), log);
        }
        // A DTO that declares the field again does not take the mark away.
        String again = "dto:\n  LineDTO:\n    meta: dto @template(Line)\n    fields:\n      secret: string(100)\n";
        String mapping = method(
                mapper(model("", " @editable", "", fields, again)),
                "void mapping(LineDTO from, Line to, boolean isSkipNull, MappingContext c)");
        assertFalse(mapping.contains("to::setSecret"), mapping);
    }

    // ---- the root ----------------------------------------------------------------------------

    @Test
    public void aRootThatLimitsItsMembersAsksTheOneThatArrives() throws Exception {
        String[] limits = {
            " @invariant(lines.size < 5, 'x')",
            " @invariant(lines.size <= 5)",
            " @invariant(lines.size > 0, 'y') @invariant(lines.size == 2, 'x')"
        };
        for (String limit : limits) {
            run(model(limit, " @editable", "", SEQUENCE, ""), "hexagonal", "java", "jpa");
            assertTrue(
                    text("LineRemovalCheck.java").matches("(?s).*@PreRemove\\s+@PrePersist\\s+void leaving.*"), limit);
        }
        run(model("", " @editable @maxsize(5)", "", SEQUENCE, ""), "hexagonal", "java", "jpa");
        assertTrue(text("LineRemovalCheck.java").contains("@PrePersist"));
        run(model(" @invariant(lines.size > 0, 'y')", " @editable", "", SEQUENCE, ""), "hexagonal", "java", "jpa");
        assertFalse(text("LineRemovalCheck.java").contains("PrePersist"));
    }

    @Test
    public void aListTheRootTakesOnlyWhenItIsMadeIsNotMarked() throws Exception {
        String mark = "@MembersByKey";
        run(line(SEQUENCE), "hexagonal", "java", "jpa");
        assertTrue(text("OrderDTO.java").contains(mark));
        run(model("", "", "", SEQUENCE, ""), "hexagonal", "java", "jpa");
        assertFalse(text("OrderDTO.java").contains(mark));
        // Its refusal is the creation writer's, an empty list included - but not one of a root without members.
        String mapper = text("ShopMapper.java");
        assertTrue(mapper.contains("if(" + MATCH + ".says(from.getLines(), to.getLines())){"), mapper);
        assertTrue(mapper.contains("to.creation().replaceLines(members);"), mapper);
    }

    @Test
    public void whatHoldsNoMembersIsWrittenAsItWas() throws Exception {
        // Layered JPA writes no list of entity-backed DTOs, and a member no list holds needs no matching.
        run(line(SEQUENCE + "      secret: string(200) @password\n"), "layered", "java", "jpa");
        String mapper = text("ShopMapper.java");
        assertFalse(mapper.contains("memberOf"), mapper);
        assertTrue(mapper.contains("to::setSecret"), mapper);
        assertFalse(text("OrderDTO.java").contains("MembersByKey"));
        mapper = mapper("entity:\n  Order:\n    meta: entity @root @editable @expose(20) @table(orders)\n    fields:\n"
                + "      orderId: long @id @sequence\n      line: Line @OneToOne @cascade(ALL) @dtype(LineDTO)\n"
                + "  Line:\n    meta: entity @aggregate(Order) @dto\n    fields:\n" + SEQUENCE
                + "      text: string(20)\n");
        assertTrue(mapper.contains("Line m = to.getLine();"), mapper);
        assertFalse(mapper.contains("memberOf"), mapper);
    }

    /** Layered MyBatis: the rows against the ones the entity had, each once - not all deleted and written anew. */
    @Test
    public void aLayeredMyBatisServiceUpdatesTheMembersThatStay() throws Exception {
        run(
                line(SEQUENCE
                        + "      changedAt: datetime @jpa:LastModifiedDate\n      madeAt: datetime @jpa:CreatedDate\n"
                        + "      version: long @jpa:Version\n"),
                "layered",
                "java",
                "mybatis");
        String write = method(service(), "protected void writeMembers(Order entity, Object[] before)");
        int gone = write.indexOf("for (Long key : gone) helper.getLine().deleteById(key);");
        int stays = write.indexOf("if (held.contains(m.getLineId())) {");
        int update = write.indexOf("if (helper.getLine().update(m) == 0)");
        int insert = write.indexOf("helper.getLine().insert(m);");
        assertTrue(gone > 0 && gone < stays && stays < update && update < insert, write);
        String kept = write.substring(stays, write.indexOf("continue;", stays));
        assertTrue(kept.contains("m.setChangedAt("), kept);
        assertFalse(kept.contains("m.setMadeAt("), kept);
        assertFalse(kept.contains("setVersion(null)"), kept);
        assertFalse(write.contains("deleteAllBy"), write);

        run(
                line(SEQUENCE
                        + "      changedAt: datetime @jpa:LastModifiedDate\n      madeAt: datetime @jpa:CreatedDate\n"
                        + "      version: long @jpa:Version\n"),
                "layered",
                "kotlin",
                "mybatis");
        write = method(
                text("OrderCoreService.kt"), "protected open fun writeMembers(entity: Order, before: Array<Any?>?)");
        gone = write.indexOf("for (key in gone) helper.line.deleteById(key)");
        stays = write.indexOf("if (m.lineId in held) {");
        update = write.indexOf("if (helper.line.update(m) == 0)");
        insert = write.indexOf("helper.line.insert(m)");
        assertTrue(gone > 0 && gone < stays && stays < update && update < insert, write);
        kept = write.substring(stays, write.indexOf("continue", stays));
        assertTrue(kept.contains("m.changedAt = "), kept);
        assertFalse(kept.contains("m.madeAt = "), kept);
        assertFalse(kept.contains("m.version = null"), kept);
        assertFalse(write.contains("deleteAllBy"), write);
        String mapper = text("ShopMapper.kt");
        assertTrue(mapper.contains("val m = memberOf(d, held, isSkipNull, c)"), mapper);
    }

    /** Kotlin and MongoDB: a member's own list has its keys drawn and its times stamped with the document too. */
    @Test
    public void aDocumentsNestedMembersGetKeysOfTheirOwn() throws Exception {
        String more =
                "  Part:\n    meta: entity @aggregate(Order) @dto\n    fields:\n      partId: long @id @sequence\n"
                        + "      line: Line @ManyToOne\n      madeBy: string(20) @jpa:CreatedBy\n";
        String fields = SEQUENCE + "      parts: List<Part> @OneToMany(mappedBy=\"line\") @dtype(List<PartDTO>)\n";
        String model = model("", " @editable", "", fields, more);
        run(model, "layered", "java", "mongo");
        String prepare = method(service(), "protected void prepareMembers(Order entity)");
        assertTrue(prepare.contains("for (io.acme.shop.domain.model.Part m2 : m.getParts()) {"), prepare);
        assertTrue(prepare.contains("if (m2.getPartId() == null) m2.setPartId("), prepare);
        assertTrue(prepare.contains("m2.setMadeBy("), prepare);
        assertTrue(service().contains("protected Object currentAuditor()"), service());
        run(model, "layered", "kotlin", "mongo");
        prepare = method(text("OrderCoreService.kt"), "protected open fun prepareMembers(entity: Order)");
        assertTrue(prepare.contains("for (m2 in m.parts ?: emptyList<io.acme.shop.domain.model.Part>()) {"), prepare);
        String mapper = text("ShopMapper.kt");
        assertTrue(mapper.contains("held.take({ m -> m.partId }, from.partId)"), mapper);
        assertTrue(mapper.contains("to.partId = null"), mapper);

        // Behind the ports the adapter does it, and hands each its way back when the document is read.
        run(model, "hexagonal", "java", "mongo");
        String adapter = text("OrderRepositoryAdapter.java");
        prepare = adapter.substring(adapter.indexOf("private void prepareMembers(Order order)"));
        assertTrue(prepare.contains("for (Part m2 : m.getParts()) {"), prepare);
        assertTrue(prepare.contains("if (added2) Rows.set(m2, \"partId\", next(\"part\"));"), prepare);
        assertTrue(prepare.contains("Rows.set(m2, \"madeBy\", (String) currentAuditor())"), prepare);
        assertTrue(prepare.contains("for (Part m2 : m.getParts()) Rows.set(m2, \"line\", m);"), prepare);
        assertTrue(adapter.contains("import io.acme.shop.domain.model.Part;"), adapter);
        run(model, "hexagonal", "kotlin", "mongo");
        adapter = text("OrderRepositoryAdapter.kt");
        assertTrue(adapter.contains("for (m2 in m.parts ?: emptyList()) {"), adapter);
        assertTrue(adapter.contains("if (added2) Rows.set(m2, \"partId\", next(\"part\"))"), adapter);
        assertTrue(adapter.contains("for (m2 in m.parts ?: emptyList()) Rows.set(m2, \"line\", m)"), adapter);
    }

    /** A key the request gives is there before the member is stored: what is stamped once fills an empty field. */
    @Test
    public void aDocumentsMemberWithAGivenKeyIsStampedWhenItIsNew() throws Exception {
        String model = line("      lineNo: string(20) @id\n      madeAt: datetime @jpa:CreatedDate\n");
        run(model, "hexagonal", "java", "mongo");
        String adapter = text("OrderRepositoryAdapter.java");
        assertTrue(adapter.contains("        if (m.getMadeAt() == null) Rows.set(m, \"madeAt\", "), adapter);
        assertFalse(adapter.contains("added"), adapter);
        assertFalse(service().contains("NewMembers"), service());
        run(model, "hexagonal", "kotlin", "mongo");
        assertTrue(
                text("OrderRepositoryAdapter.kt").contains("        if (m.madeAt == null) Rows.set(m, \"madeAt\", "));
        assertFalse(text("OrderRepositoryAdapter.kt").contains("added"));
    }

    // ------------------------------------------------------------------------------------------

    private File project;

    private String mapper(String model) throws Exception {
        run(model, "hexagonal", "java", "jpa");
        return text("ShopMapper.java");
    }

    private String service() throws IOException {
        return text("OrderCoreService.java");
    }

    private static String memberOf(String mapper, String member) {
        return method(mapper, "private static " + member + " memberOf(");
    }

    /** From the signature to the brace that closes the method at the depth of a member of the class. */
    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(start >= 0, signature + " in\n" + source);
        int end = source.indexOf("\n    }", start);
        return source.substring(start, end < 0 ? source.length() : end);
    }

    private static int occurrences(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length())) n++;
        return n;
    }

    private String text(String name) throws IOException {
        try (Stream<Path> all = Files.walk(project.toPath())) {
            Path hit = all.filter(p -> p.getFileName().toString().equals(name))
                    .findFirst()
                    .orElse(null);
            assertNotNull(hit, name);
            return new String(Files.readAllBytes(hit), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    private void run(String model, String architecture, String language, String mode) throws Exception {
        project = Files.createTempDirectory("elcore-members").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/shop");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: shop",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.shop",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        for (String k : KEYS) System.clearProperty(k);
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        System.setProperty("elasticore.architecture", architecture);
        System.setProperty("elasticore.language", language);
        System.setProperty("elasticore.rules.force", "true");
        System.setProperty("elasticore.rules.v3", "true");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        int code;
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
        }
        log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        assertEquals(0, code, log);
    }

    private static void delete(Path root) throws IOException {
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> all = Files.walk(root)) {
            all.forEach(paths::add);
        }
        for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
    }
}
