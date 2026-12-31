package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The rows of another entity in a DTO, however they get there: a list of them, a row of another domain, a list of
 * those. Each is read as one row of the same domain always was - carried only where the entity's {@code @access} lets
 * the holder's readers read it, else left out with a warning, neither filled nor read by the mapper, and cleared from
 * what a write answers where only a reader may see it. A member without {@code @access} of its own stays, and so does a
 * list of members whose level says no more than the holder's.
 */
public class GuardedRowsInADtoTest {

    /**
     * A key DTO holds the key alone: no row was left out of it, so nothing is said of one (issue 615). The DTO that
     * would carry the row still says so.
     */
    @ParameterizedTest
    @CsvSource({
        "layered, java, jpa", "ddd, java, jpa", "hexagonal, java, jpa", "layered, kotlin, jpa",
        "hexagonal, kotlin, jpa", "layered, java, mybatis", "hexagonal, java, mybatis", "layered, java, mongo"
    })
    void aKeyDtoSaysNothingOfTheRows(String architecture, String language, String mode) throws Exception {
        String entities = "entity:\n  Member:\n    meta: entity @root @expose @owner(memberId) @access(read=owner)\n"
                + "    fields:\n      memberId: long @id @sequence\n      nickname: string(20)!\n"
                + "  Post:\n    meta: entity @root @expose @access(read=public)\n    fields:\n"
                + "      postId: long @id @sequence\n      author: Member @ManyToOne\n      title: string(200)!\n";
        String said = "Post.author is left out";
        String declared = entities + "dto:\n  PostDTO:\n    meta: dto @template(Post)\n";
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", declared)) {
            String key = p.file("PostKeyDTO");
            assertTrue(key.contains("postId") && !key.contains("author"), key);
            assertFalse(p.file("PostDTO").contains("MemberDTO"), p.file("PostDTO"));
            assertFalse(p.log.contains(said), p.log);
        }
        String carried = entities.replace("Post:\n    meta: entity", "Post:\n    meta: entity @dto");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", carried)) {
            if ("layered".equals(architecture)) assertTrue(p.log.contains(said), p.log);
        }
    }

    /** A public product with a manager's reports, anyone's notes and its own parts, some of them guarded. */
    private static String shop(String productRead) {
        return String.join(
                "\n",
                "entity:",
                "  GrProduct:",
                "    meta: entity @root @editable @expose(20) @access(read=" + productRead
                        + ", create=user, update=user)",
                "    fields:",
                "      productId: long @id @sequence",
                "      name:      string(50)",
                "      reports:   List<GrReport> @OneToMany(mappedBy=\"product\") @dtype(List<GrReportDTO>)",
                "      briefs:    List<GrReport> @OneToMany(mappedBy=\"product\") @dtype(List<GrReportBrief>)",
                "      notes:     List<GrNote> @OneToMany(mappedBy=\"product\") @dtype(List<GrNoteDTO>)",
                "      parts:     List<GrPart> @OneToMany(mappedBy=\"product\") @dtype(List<GrPartDTO>)",
                "      costs:     List<GrCost> @OneToMany(mappedBy=\"product\") @dtype(List<GrCostDTO>)",
                "  GrReport:",
                "    meta: entity @root @editable @expose(20) @access(read=MANAGER, create=user)",
                "    fields:",
                "      reportId: long @id @sequence",
                "      text:     string(200)",
                "      product:  GrProduct @ManyToOne",
                "  GrNote:",
                "    meta: entity @root @editable @expose(20) @access(read=public)",
                "    fields:",
                "      noteId:  long @id @sequence",
                "      text:    string(50)",
                "      product: GrProduct @ManyToOne",
                "  GrPart:",
                "    meta: entity @aggregate(GrProduct) @dto",
                "    fields:",
                "      partId:  long @id @sequence",
                "      label:   string(50)",
                "      product: GrProduct @ManyToOne",
                "  GrCost:",
                "    meta: entity @aggregate(GrProduct) @dto @access(read=MANAGER)",
                "    fields:",
                "      costId:  long @id @sequence",
                "      amount:  long",
                "      product: GrProduct @ManyToOne",
                "dto:",
                // A DTO of the same rows by another name, and one no entity stands behind.
                "  GrReportBrief:",
                "    meta: dto @template(GrReport)",
                "    fields:",
                "      product: --",
                "  GrDashboard:",
                "    meta: dto",
                "    fields:",
                "      latest: List<GrReportDTO>",
                // What the search answers with: one list the entity has, one it has not.
                "  GrProductRow:",
                "    meta: dto @searchResult(entity=GrProduct)",
                "    fields:",
                "      reports: List<GrReportDTO>",
                "      picked:  List<GrReportDTO>",
                "");
    }

    private static final String ACCOUNT = String.join(
            "\n",
            "entity:",
            "  GrMember:",
            "    meta: entity @root @editable @expose(20) @owner(memberId) @access(read=owner, create=public, update=owner)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      name:     string(50)",
            "      email:    string(100)",
            "  GrTeam:",
            "    meta: entity @root @editable @expose(20) @access(read=public)",
            "    fields:",
            "      teamId: long @id @sequence",
            "      label:  string(50)",
            "");

    private static final String SUPPORT = String.join(
            "\n",
            "entity:",
            "  GrTicket:",
            "    meta: entity @root @editable @expose(20) @access(read=user, create=user, update=user)",
            "    fields:",
            "      ticketId: long @id @sequence",
            "      subject:  string(50)",
            "      member:   GrMember @ManyToOne",
            "      team:     GrTeam @ManyToOne",
            "");

    private static GuardedModel model(String mode, String productRead, String config) throws Exception {
        return new GuardedModel()
                .domain("grshop", mode, config, shop(productRead))
                .domain("graccount", mode, config, ACCOUNT)
                .domain("grsupport", mode, config, SUPPORT);
    }

    private static Set<String> set(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }

    private static Set<String> without(Set<String> all, Set<String> some) {
        Set<String> out = new LinkedHashSet<String>(all);
        out.removeAll(some);
        return out;
    }

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "ddd,java,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "ddd,java,mybatis",
        "hexagonal,java,mybatis",
        "layered,java,mongo",
        "layered,kotlin,mybatis",
        "hexagonal,kotlin,mybatis",
        "ddd,java,mongo",
        "hexagonal,java,mongo",
        "hexagonal,kotlin,mongo",
        "layered,kotlin,mongo"
    })
    public void whatTheHoldersReadersMayNotReadIsNotInTheDto(String architecture, String language, String mode)
            throws Exception {
        try (GuardedModel m = model(mode, "public", "")) {
            String log = m.generated(architecture, language);
            Set<String> guarded = set("reports", "briefs", "costs");
            Set<String> product = m.names("GrProductDTO");
            assertEquals(Collections.emptySet(), intersection(product, guarded), product.toString());
            assertTrue(product.containsAll(set("name", "notes", "parts")), product.toString());

            // Filled as declared, and nothing the DTO does not have is read on the way in: the mapper compiles.
            Set<String> filled = m.fills("GrshopMapper", "GrProduct", "GrProductDTO");
            assertEquals(Collections.emptySet(), without(filled, product), "filled, not declared");
            assertTrue(filled.contains("notes"), filled.toString());
            assertEquals(
                    Collections.emptySet(),
                    without(m.reads("GrshopMapper", "GrProductDTO", "GrProduct"), product),
                    "read, not declared");

            assertTrue(
                    log.contains("GrProduct.reports is left out: GrReportDTO is read under @access(read=MANAGER)"),
                    log);
            assertTrue(
                    log.contains("GrProduct.briefs is left out: GrReportBrief is read under @access(read=MANAGER)"),
                    log);
            assertTrue(log.contains("GrProduct.costs is left out: GrCostDTO is read under @access(read=MANAGER)"), log);
            assertTrue(
                    log.contains(
                            "GrCost is a member of GrProduct's aggregate and has no API of its own: take its @access out"),
                    log);
            assertFalse(log.contains("GrProduct.notes is left out"), log);
            assertFalse(log.contains("GrProduct.parts is left out"), log);

            // A row of another domain: its key stays, a row anyone may read stays whole.
            Set<String> ticket = m.names("GrTicketDTO");
            assertFalse(ticket.contains("member"), ticket.toString());
            assertTrue(ticket.contains("memberMemberId"), ticket.toString());
            assertTrue(ticket.contains("team"), ticket.toString());
            Set<String> filledTicket = m.fills("GrsupportMapper", "GrTicket", "GrTicketDTO");
            assertEquals(Collections.emptySet(), without(filledTicket, ticket), "filled, not declared");
            assertTrue(filledTicket.containsAll(set("memberMemberId", "team")), filledTicket.toString());
            assertEquals(
                    Collections.emptySet(),
                    without(m.reads("GrsupportMapper", "GrTicketDTO", "GrTicket"), ticket),
                    "read, not declared");
            assertTrue(log.contains("GrTicket.member is left out: GrMemberDTO is read under @access(read=owner)"), log);

            // And what no answer shows is not sorted by.
            assertFalse(m.file("GrTicketSrchDTO").contains("\"member.email\""), m.file("GrTicketSrchDTO"));
        }
    }

    private static Set<String> intersection(Set<String> a, Set<String> b) {
        Set<String> out = new LinkedHashSet<String>(a);
        out.retainAll(b);
        return out;
    }

    /** The default of 3.1 - carried for the manager who reads the product, and not in what a write answers. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "hexagonal,kotlin,mybatis",
        "layered,java,mongo",
        "hexagonal,java,mongo"
    })
    public void aListOnlyItsReadersMaySeeIsClearedFromWhatAWriteAnswers(
            String architecture, String language, String mode) throws Exception {
        try (GuardedModel m = model(mode, "MANAGER", "")) {
            m.generated(architecture, language);
            Set<String> product = m.names("GrProductDTO");
            assertTrue(product.containsAll(set("reports", "briefs", "notes")), product.toString());
            assertTrue(m.fills("GrshopMapper", "GrProduct", "GrProductDTO").contains("reports"));

            String core = m.file("GrProductCoreService");
            boolean kt = "kotlin".equals(language);
            String cleared =
                    core.substring(core.indexOf(kt ? "fun withoutCarriedRows(" : "GrProductDTO withoutCarriedRows("));
            cleared = cleared.substring(0, cleared.indexOf(kt ? "return dto\n" : "return dto;"));
            for (String list : new String[] {"reports", "briefs"}) {
                String set = "set" + Character.toUpperCase(list.charAt(0)) + list.substring(1) + "(null)";
                assertTrue(cleared.contains(kt ? "dto?." + list + " = null" : "dto." + set), cleared);
            }
            assertFalse(cleared.toLowerCase(java.util.Locale.ROOT).contains("notes"), cleared);
            assertTrue(core.contains("return withoutCarriedRows("), core);
            // The rows of anyone's are not a reader's alone.
            assertFalse(m.names("GrTicketDTO").contains("member"));
        }
    }

    /** An owner's order whose members have no level, the order's own, a wider one, a stricter one, and an API. */
    private static final String ORDER = String.join(
            "\n",
            "entity:",
            "  GrOrder:",
            "    meta: entity @root @editable @expose(20) @owner(buyer) @access(read=owner, create=user, update=owner)",
            "    fields:",
            "      orderId: long @id @sequence",
            "      buyer:   string(50)",
            "      plains:  List<GrPlainLine> @OneToMany(mappedBy=\"order\") @dtype(List<GrPlainLineDTO>)",
            "      lines:   List<GrLine> @OneToMany(mappedBy=\"order\") @dtype(List<GrLineDTO>)",
            "      hints:   List<GrHint> @OneToMany(mappedBy=\"order\") @dtype(List<GrHintDTO>)",
            "      audits:  List<GrAudit> @OneToMany(mappedBy=\"order\") @dtype(List<GrAuditDTO>)",
            "      served:  List<GrServed> @OneToMany(mappedBy=\"order\") @dtype(List<GrServedDTO>)",
            member("GrPlainLine", ""),
            member("GrLine", " @access(read=owner)"),
            member("GrHint", " @access(read=user)"),
            member("GrAudit", " @access(read=MANAGER)"),
            member("GrServed", " @expose(20) @access(read=owner)"),
            "dto:",
            // The search answers with it: its spec is named after itself, and the readers are the order's.
            "  GrOrderRow:",
            "    meta: dto @searchResult(entity=GrOrder)",
            "    fields:",
            "      orderId: long",
            "      lines:   List<GrLineDTO>",
            "      audits:  List<GrAuditDTO>",
            "");

    private static String member(String name, String meta) {
        return String.join(
                "\n",
                "  " + name + ":",
                "    meta: entity @aggregate(GrOrder) @dto" + meta,
                "    fields:",
                "      lineId: long @id @sequence",
                "      text:   string(50)",
                "      order:  GrOrder @ManyToOne");
    }

    /** Whoever may read the order may read its lines: a member's level that repeats the order's takes nothing out. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa,public",
        "layered,java,jpa,readers",
        "layered,kotlin,jpa,public",
        "ddd,java,jpa,public",
        "hexagonal,java,jpa,readers",
        "hexagonal,kotlin,jpa,public",
        "layered,java,mybatis,public",
        "ddd,java,mybatis,readers",
        "hexagonal,java,mybatis,public",
        "layered,java,mongo,readers",
        "layered,kotlin,mybatis,readers",
        "hexagonal,kotlin,mybatis,public",
        "ddd,java,mongo,readers",
        "hexagonal,java,mongo,public",
        "hexagonal,kotlin,mongo,readers",
        "layered,kotlin,mongo,public"
    })
    public void aMembersListIsPartOfItsRoot(String architecture, String language, String mode, String rows)
            throws Exception {
        try (GuardedModel m = new GuardedModel().domain("grorder", mode, "    nestedRows: " + rows + "\n", ORDER)) {
            String log = m.generated(architecture, language);
            Set<String> order = m.names("GrOrderDTO");
            assertTrue(order.containsAll(set("plains", "lines", "hints")), order.toString());
            assertEquals(Collections.emptySet(), intersection(order, set("audits", "served")), order.toString());

            Set<String> filled = m.fills("GrorderMapper", "GrOrder", "GrOrderDTO");
            assertTrue(filled.containsAll(set("plains", "lines", "hints")), filled.toString());
            assertEquals(Collections.emptySet(), without(filled, order), "filled, not declared");
            // Written as the list of a member that says nothing is, and in what a write answers.
            Set<String> read = m.reads("GrorderMapper", "GrOrderDTO", "GrOrder");
            boolean written = read.contains("plains");
            assertEquals(written || !"layered".equals(architecture) || !"jpa".equals(mode), written, read.toString());
            assertEquals(written, read.containsAll(set("lines", "hints")), read.toString());
            assertEquals(Collections.emptySet(), without(read, order), "read, not declared");
            assertFalse(m.file("GrOrderCoreService").contains("withoutCarriedRows"), m.file("GrOrderCoreService"));

            assertFalse(log.contains("GrOrder.lines is left out"), log);
            assertFalse(log.contains("GrOrder.hints is left out"), log);
            assertTrue(log.contains("GrOrder.audits is left out: GrAuditDTO is read under @access(read=MANAGER)"), log);
            assertTrue(log.contains("GrOrder.served is left out: GrServedDTO is read under @access(read=owner)"), log);

            // The DTO of the search agrees with the mapper that fills it.
            Set<String> row = m.names("GrOrderRow");
            assertTrue(row.contains("lines") && !row.contains("audits"), row.toString());
            assertTrue(m.fills("GrorderMapper", "GrOrder", "GrOrderRow").contains("lines"));
        }
    }

    /** The contract tests ask for the size of a list the DTO carries, and nothing of one it leaves out. */
    @ParameterizedTest
    @CsvSource({"layered,java,jpa", "hexagonal,java,jpa", "hexagonal,kotlin,jpa", "layered,java,mongo"})
    public void aListLeftOutHasNoContractTest(String architecture, String language, String mode) throws Exception {
        String sized =
                ORDER.replace("LineDTO>)", "LineDTO>) @minsize(1)").replace("AuditDTO>)", "AuditDTO>) @minsize(1)");
        try (GuardedModel m = new GuardedModel().domain("grorder", mode, "    testCode: contract\n", sized)) {
            m.generated(architecture, language);
            String tests = m.file("GrOrderContractTest");
            assertTrue(tests.contains("linesSize("), tests);
            assertFalse(tests.contains("audits"), tests);
        }
    }

    /** The client's type says what the answer holds. */
    @Test
    public void theTypeScriptTypeLeavesTheRowsOut() throws Exception {
        try (GuardedModel m = model("jpa", "public", "")) {
            m.generated("layered", "typescript");
            Set<String> product = m.names("GrProductDTO");
            assertEquals(Collections.emptySet(), intersection(product, set("reports", "briefs", "costs")));
            assertTrue(product.contains("notes"), product.toString());
            assertFalse(m.names("GrTicketDTO").contains("member"));
        }
    }

    /** A name two domains have is each one's own: the level read is that of the holder's domain. */
    @Test
    public void aDomainReadsItsOwnEntityOfAName() throws Exception {
        String twice = String.join(
                "\n",
                "entity:",
                "  GrShelf:",
                "    meta: entity @root @editable @expose(20) @access(read=public)",
                "    fields:",
                "      shelfId: long @id @sequence",
                "      books:   List<GrBook> @OneToMany(mappedBy=\"shelf\") @dtype(List<GrBookDTO>)",
                "  GrBook:",
                "    meta: entity @root @editable @expose(20) @access(read=%s)",
                "    fields:",
                "      bookId: long @id @sequence",
                "      shelf:  GrShelf @ManyToOne",
                "");
        try (GuardedModel m = new GuardedModel()
                .domain("grtwoa", "jpa", "", String.format(twice, "MANAGER"))
                .domain("grtwob", "jpa", "", String.format(twice, "public"))) {
            String log = m.generated("layered", "java");
            assertTrue(log.contains("[Grtwoa] GrShelf.books is left out"), log);
            assertFalse(log.contains("[Grtwob] GrShelf.books is left out"), log);
        }
    }

    /** A list no mapper fills is the application's own to fill: one no entity stands behind, or its entity has not. */
    @Test
    public void aListTheApplicationFillsStays() throws Exception {
        try (GuardedModel m = model("jpa", "public", "")) {
            m.generated("layered", "java");
            assertEquals(set("latest"), m.names("GrDashboard"));
            assertTrue(m.names("GrProductRow").contains("picked"), m.file("GrProductRow"));
            assertFalse(m.names("GrProductRow").contains("reports"), m.file("GrProductRow"));
            assertFalse(m.fills("GrshopMapper", "GrProduct", "GrProductRow").contains("reports"));
        }
    }

    /** An entity without a DTO, a DTO without the relation, one inherited: no row to clear, the setter did not compile. */
    @Test
    public void nothingIsClearedThatTheDtoDoesNotHave() throws Exception {
        String holder = String.join(
                "\n",
                "entity:",
                "  GrPlain:",
                "    meta: entity @access(read=user)",
                "    fields:",
                "      plainId: long @id @sequence",
                "  GrKept:",
                "    meta: entity @root @editable @expose(20) @access(read=user)",
                "    fields:",
                "      keptId: long @id @sequence",
                "  GrAbove:",
                "    meta: entity @abstract",
                "    fields:",
                "      above: GrKept @ManyToOne",
                "  GrHolder:",
                "    meta: entity @root @editable @expose(20) @extend(GrAbove) @access(read=user, create=user, update=user)",
                "    fields:",
                "      holderId: long @id @sequence",
                "      plain:    GrPlain @ManyToOne",
                "      kept:     GrKept @ManyToOne",
                "      named:    GrKept @ManyToOne @dtype(GrKeptDTO)",
                "");
        String readers = "    nestedRows: readers\n";
        try (GuardedModel m = new GuardedModel().domain("grshop", "jpa", readers, holder)) {
            m.generated("layered", "java");
            assertEquals(set("kept", "named", "above"), cleared(m));
            assertTrue(m.names("GrHolderDTO").containsAll(cleared(m)), m.file("GrHolderDTO"));
        }
        String declared =
                holder + "dto:\n  GrHolderDTO:\n    meta: dto @template(GrHolder)\n    fields:\n      holderId: long\n";
        try (GuardedModel m = new GuardedModel().domain("grshop", "jpa", readers, declared)) {
            m.generated("layered", "java");
            assertEquals(set("named"), cleared(m));
            assertTrue(m.names("GrHolderDTO").containsAll(cleared(m)), m.file("GrHolderDTO"));
        }
        // A row the DTO alone declares is no property of it; the row's DTO is.
        String alone = declared + "      other: GrKept\n      third: GrKeptDTO\n";
        try (GuardedModel m = new GuardedModel().domain("grshop", "jpa", readers, alone)) {
            m.generated("layered", "java");
            assertFalse(cleared(m).contains("other"), m.file("GrHolderCoreService"));
            assertTrue(m.names("GrHolderDTO").containsAll(cleared(m)), m.file("GrHolderDTO"));
        }
    }

    /** The rows the holder's service takes out of what a write answers. */
    private static Set<String> cleared(GuardedModel m) throws Exception {
        Set<String> out = new LinkedHashSet<String>();
        java.util.regex.Matcher set =
                java.util.regex.Pattern.compile("dto\\.set(\\w+)\\(null\\);").matcher(m.file("GrHolderCoreService"));
        while (set.find()) {
            out.add(Character.toLowerCase(set.group(1).charAt(0)) + set.group(1).substring(1));
        }
        return out;
    }

    /** The 2.x-compatible output fills what 2.x fills. */
    @Test
    public void theCompatibleOutputIsAsItWas() throws Exception {
        try (GuardedModel m = model("jpa", "public", "")) {
            m.compatible();
            assertTrue(m.names("GrProductDTO").contains("reports"));
            assertTrue(m.fills("GrshopMapper", "GrProduct", "GrProductDTO").contains("reports"));
            assertTrue(m.fills("GrsupportMapper", "GrTicket", "GrTicketDTO").contains("member"));
        }
    }
}
