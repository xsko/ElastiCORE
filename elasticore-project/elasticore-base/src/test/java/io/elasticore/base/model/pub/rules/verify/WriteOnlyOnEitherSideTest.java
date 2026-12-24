package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@code @password}, {@code @writeonly} and {@code @nooutput} of an entity's field hold for the DTO field that stands
 * for it, whichever way the DTO names it: copied, declared again for a check of its own, declared in the DTO a search
 * answers with, or read through a relation ({@code @ref}). The value is not read into the DTO, is write-only in JSON,
 * and is not searched or sorted by - and still comes in.
 */
public class WriteOnlyOnEitherSideTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Member:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      name:     string(50)!",
            "      password: string(255)! @password",
            "      cardNo:   string(30) @writeonly",
            "      pinNo:    string(30) @nooutput",
            "      grade:    string(10) @default('BASIC') @access(admin)",
            "      note:     string(30)",
            "  Ticket:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      ticketId: long @id @sequence",
            "      member:   Member @ManyToOne",
            "      agent:    Member @ManyToOne @writeonly",
            "      card:     string(30) @ref(member.cardNo)",
            "      who:      string(50) @ref(member.name)",
            "dto:",
            "  MemberDTO:",
            "    meta: dto @template(Member)",
            "    fields:",
            "      password: string(100)! @length(min=8)",
            "      cardNo:   string(30)! @length(min=4)",
            "      pinNo:    string(30)",
            "      grade:    string(10) @default('BASIC')",
            // The other side alone counts too.
            "      note:     string(30) @writeonly",
            "  MemberRowDTO:",
            "    meta: dto @searchResult(entity=Member)",
            "    fields:",
            "      memberId: long",
            "      cardNo:   string(30)",
            "      password: string(255)",
            "  TicketCardDTO:",
            "    meta: dto @template(Ticket)",
            "    fields:",
            "      number: string(30) @ref(Member.cardNo)",
            "");

    private static Set<String> set(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }

    private static void assertNone(Set<String> all, String... names) {
        for (String name : names) assertFalse(all.contains(name), name + " in " + all);
    }

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "ddd,java,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "hexagonal,java,mybatis",
        "layered,java,mongo",
        "layered,kotlin,mybatis",
        "hexagonal,kotlin,mybatis",
        "ddd,java,mongo",
        "hexagonal,java,mongo",
        "hexagonal,kotlin,mongo",
        "layered,kotlin,mongo"
    })
    public void aFieldTheDtoDeclaresAgainIsStillNeverAnswered(String architecture, String language, String mode)
            throws Exception {
        // A single value of another document is not read by MongoDB's search: the ticket has no @ref there.
        String model = MODEL;
        if ("mongo".equals(mode)) {
            model = model.replaceAll("(?m)^      (card|who): .*\n", "").replaceAll("(?s)  TicketCardDTO:.*", "");
        }
        try (GuardedModel m = new GuardedModel().domain("shop", mode, "", model)) {
            m.generated(architecture, language);

            assertTrue(
                    m.writeOnly("MemberDTO").containsAll(set("password", "cardNo", "pinNo", "note")),
                    m.file("MemberDTO"));
            assertFalse(m.writeOnly("MemberDTO").contains("name"));
            Set<String> answered = m.fills("ShopMapper", "Member", "MemberDTO");
            assertNone(answered, "password", "cardNo", "pinNo", "note");
            assertTrue(answered.containsAll(set("memberId", "name", "grade")), answered.toString());
            // The way in is as it was.
            Set<String> stored = m.fills("ShopMapper", "MemberDTO", "Member");
            assertTrue(stored.containsAll(set("name", "password", "cardNo", "pinNo", "note")), stored.toString());

            // What the search answers with, and what it takes.
            assertTrue(m.writeOnly("MemberRowDTO").containsAll(set("password", "cardNo")), m.file("MemberRowDTO"));
            assertNone(m.fills("ShopMapper", "Member", "MemberRowDTO"), "password", "cardNo");
            String search = m.file("MemberSrchDTO");
            assertNone(m.names("MemberSrchDTO"), "password", "cardNo", "pinNo");
            assertFalse(search.contains("\"password\""), search);
            assertFalse(search.contains("\"cardNo\""), search);

            // A grade only the administrator writes: the DTO's own default would come back on every update.
            assertFalse(m.file("MemberDTO").contains("BASIC"), m.file("MemberDTO"));

            // The relation itself is write-only: neither its row nor its key is answered; the key comes in.
            Set<String> ticket = m.fills("ShopMapper", "Ticket", "TicketDTO");
            assertNone(ticket, "agent", "agentMemberId");
            assertTrue(m.writeOnly("TicketDTO").contains("agentMemberId"), m.file("TicketDTO"));
            assertTrue(
                    m.reads("ShopMapper", "TicketDTO", "Ticket").contains("agentMemberId"),
                    m.mapping("ShopMapper", "TicketDTO", "Ticket"));
            assertFalse(m.writeOnly("TicketDTO").contains("member"));
            if ("mongo".equals(mode)) return;

            // Read through the relation, under another name.
            assertTrue(m.writeOnly("TicketDTO").contains("card"), m.file("TicketDTO"));
            assertNone(ticket, "card");
            assertTrue(ticket.contains("who"), ticket.toString());
            assertNone(m.names("TicketSrchDTO"), "card");
            assertTrue(m.writeOnly("TicketCardDTO").contains("number"), m.file("TicketCardDTO"));
            assertNone(m.fills("ShopMapper", "Ticket", "TicketCardDTO"), "number", "card");
        }
    }

    /** A member's field that only its root's service could guard is not written through a DTO that declares it again. */
    @Test
    public void aMembersGuardedFieldDeclaredAgainIsNotWritten() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Customer:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      customerId: long @id @sequence",
                "      accounts:   List<Account> @OneToMany(mappedBy=\"customer\") @dtype(List<AccountDTO>)",
                "  Account:",
                "    meta: entity @aggregate(Customer)",
                "    fields:",
                "      accountId: long @id @sequence",
                "      customer:  Customer @ManyToOne",
                "      tier:      string(10) @access(admin)",
                "      secret:    string(255) @password",
                "      label:     string(20)",
                "dto:",
                "  AccountDTO:",
                "    meta: dto @template(Account)",
                "    fields:",
                "      tier:   string(10)",
                "      secret: string(255)",
                "");
        try (GuardedModel m = new GuardedModel().domain("shop", "jpa", "", model)) {
            m.generated("hexagonal", "java");
            Set<String> stored = m.fills("ShopMapper", "AccountDTO", "Account");
            assertNone(stored, "tier", "secret");
            assertTrue(stored.contains("label"), stored.toString());
        }
    }

    /** One interface is the request and the answer: what is never in an answer is optional. */
    @Test
    public void theTypeScriptTypePromisesNoWriteOnlyValue() throws Exception {
        try (GuardedModel m = new GuardedModel().domain("shop", "jpa", "", MODEL)) {
            m.generated("layered", "typescript");
            String dto = m.file("MemberDTO");
            assertTrue(dto.contains("password?: string"), dto);
            assertTrue(dto.contains("cardNo?: string"), dto);
            assertTrue(dto.contains("name: string"), dto);
        }
    }

    /** An entity that says @dto beside @expose has a search condition from the loader on every field: not on these. */
    @Test
    public void theLoadersConditionDoesNotSearchThem() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Member:",
                "    meta: entity @root @editable @expose(20) @dto",
                "    fields:",
                "      memberId: long @id @sequence",
                "      name:     string(50)",
                "      password: string(255) @password",
                "      cardNo:   string(30) @writeonly",
                // Asked for by name: the developer's own.
                "      code:     string(30) @writeonly @search(eq)",
                "");
        try (GuardedModel m = new GuardedModel().domain("shop", "jpa", "", model)) {
            m.generated("layered", "java");
            assertNone(m.names("MemberSrchDTO"), "password", "cardNo");
            assertTrue(m.names("MemberSrchDTO").containsAll(set("name", "code")), m.file("MemberSrchDTO"));
            String mapper = m.file("ShopMapper");
            assertFalse(mapper.contains("searchDTO.getPassword()"), mapper);
            assertFalse(mapper.contains("searchDTO.getCardNo()"), mapper);
            assertTrue(mapper.contains("searchDTO.getCode()"), mapper);
        }
    }

    /** The 2.x-compatible output reads each side by itself, as 2.x. */
    @Test
    public void theCompatibleOutputIsAsItWas() throws Exception {
        try (GuardedModel m = new GuardedModel().domain("shop", "jpa", "", MODEL)) {
            m.compatible();
            assertEquals(set("note"), m.writeOnly("MemberDTO"));
            assertTrue(m.fills("ShopMapper", "Member", "MemberDTO").contains("cardNo"));
        }
    }
}
