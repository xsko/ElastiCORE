package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A mark holds on every way to the value: in a DTO made from more than one thing, at each step of a {@code @ref}, and under
 * the name of a relation's key. The same requests over HTTP: elasticore-behavior, GuardedPathsTest.
 */
public class GuardedPathsModelTest {

    private static final String MARKS = String.join(
            "\n",
            "entity:",
            "  GpDraft:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      draftId: long @id @sequence",
            "      title:   string(30)",
            "      pin:     string(255)",
            "  GpTeller:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      tellerId: long @id @sequence",
            "      title:    string(30)",
            "      pin:      string(255) @password",
            "      desk:     GpDesk @ManyToOne",
            "      home:     GpDesk @ManyToOne @writeonly",
            "  GpDesk:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      deskId: long @id @sequence",
            "      name:   string(30)",
            "      code:   string(30) @writeonly",
            "dto:",
            "  GpNoteDTO:",
            "    meta: dto @template(GpDraft)",
            "    fields:",
            "      draftId: --",
            "      pin:     --",
            "  GpTellerRowDTO:",
            "    meta: dto @searchResult(GpTeller) @extend(GpNoteDTO)",
            "    fields:",
            "      tellerId: long",
            "      pin:      string(255)",
            "      deskName: string(30) @ref(desk.name)",
            "      deskCode: string(30) @ref(desk.code)",
            "      homeName: string(30) @ref(home.name)",
            "  GpBothDTO:",
            "    meta: dto @template(GpDraft, GpTeller)",
            "    fields:",
            "      pin: string(255)",
            "  GpDraftRowDTO:",
            "    meta: dto @searchResult(GpDraft)",
            "    fields:",
            "      draftId: long",
            "      pin:     string(255)",
            "");

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "hexagonal,java,jpa",
        "ddd,java,mybatis",
        "layered,kotlin,mybatis",
        "layered,java,mongo"
    })
    public void theEntityADtoAnswersForSaysItsMarks(String architecture, String language, String mode)
            throws Exception {
        try (GuardedModel m = new GuardedModel().domain("gpshop", mode, "", MARKS)) {
            m.generated(architecture, language);
            Set<String> shown = m.fills("GpshopMapper", "GpTeller", "GpTellerRowDTO");
            assertTrue(shown.containsAll(Arrays.asList("tellerId", "deskName")), shown.toString());
            for (String kept : new String[] {"pin", "deskCode", "homeName"}) {
                assertFalse(shown.contains(kept), kept + " of " + shown);
                assertTrue(m.writeOnly("GpTellerRowDTO").contains(kept), kept);
            }
            // Made from both, it stands for either's.
            assertTrue(m.writeOnly("GpBothDTO").contains("pin"), m.file("GpBothDTO"));
            // The same name in an entity that marks nothing is shown.
            assertTrue(m.fills("GpshopMapper", "GpDraft", "GpDraftRowDTO").contains("pin"));
        }
    }

    private static final String OWNERS = String.join(
            "\n",
            "entity:",
            "  GpPatron:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      patronId: long @id @sequence",
            "      name:     string(30)",
            "  GpJournal:",
            "    meta: entity @root @editable @expose(20) @owner(patronId) @access(read=owner, create=user, update=owner, delete=owner)",
            "    fields:",
            "      journalId: long @id @sequence",
            "      patronId:  long",
            "      patron:    GpPatron @ManyToOne @joinBy(patronId)",
            "      friendNo:  long",
            "      friend:    GpPatron @ManyToOne @joinBy(friendNo)",
            "      title:     string(30)",
            "  GpRoster:",
            "    meta: entity @root @editable @expose(20) @access(read=user, create=user, update=user)",
            "    fields:",
            "      rosterId: long @id @sequence",
            "      keeperNo: long @access(admin)",
            "      keeper:   GpPatron @ManyToOne @joinBy(keeperNo)",
            "  GpCrest:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      patronId: long @id",
            "      patron:   GpPatron @ManyToOne @joinBy(patronId)",
            "      title:    string(30)",
            "");

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,mybatis",
        "layered,java,mybatis"
    })
    public void theKeyOfARelationSaysNoGuardedField(String architecture, String language, String mode)
            throws Exception {
        boolean kt = "kotlin".equals(language);
        try (GuardedModel m = new GuardedModel().domain("gpshop", mode, "", OWNERS)) {
            m.generated(architecture, language);
            for (String[] each : new String[][] {
                {"GpJournal", "patronPatronId", "patronId"}, {"GpRoster", "keeperPatronId", "keeperNo"}
            }) {
                assertTrue(m.names(each[0] + "DTO").contains(each[1]), each[1]);
                String service = m.file(each[0] + "CoreService");
                String stored = kt ? "entity." + each[2] : "entity.get" + capital(each[2]) + "()";
                assertTrue(method(service, "accessCreate").contains(set(each[1], "null", kt)), service);
                assertTrue(method(service, "accessUpdate").contains(set(each[1], stored, kt)), service);
                assertTrue(method(service, "accessUpdateAll").contains(set(each[1], "null", kt)), service);
            }
            // A relation joined on a field that is anyone's to write stays anyone's.
            assertFalse(m.file("GpJournalCoreService").contains(set("friendPatronId", "null", kt)));

            // The key of a row is written from the relation's where the row has none.
            String crest = m.mapping("GpshopMapper", "GpCrestDTO", "GpCrest");
            String none = kt
                    ? "if(to.patronId == null) setVal(from.patronPatronId"
                    : "if(to.getPatronId() == null) setVal(from.getPatronPatronId()";
            assertTrue(crest.contains(none), crest);
            String journal = m.mapping("GpshopMapper", "GpJournalDTO", "GpJournal");
            assertFalse(journal.contains("== null) setVal("), journal);
        }
    }

    @Test
    public void aPrimitiveKeyIsNoneAtZero() throws Exception {
        String model = OWNERS.replace("      patronId: long @id\n", "      patronId: long @id @primitive\n");
        try (GuardedModel m = new GuardedModel().domain("gpshop", "jpa", "", model)) {
            m.generated("layered", "java");
            String crest = m.mapping("GpshopMapper", "GpCrestDTO", "GpCrest");
            assertTrue(crest.contains("if(to.getPatronId() == 0) setVal(from.getPatronPatronId()"), crest);
        }
    }

    private static final String LEVELS = String.join(
            "\n",
            "entity:",
            "  GpWaiver:",
            "    meta: entity @root @expose(20) @owner(holder) @access(read=owner, create=user, update=owner, delete=owner, grant=admin)",
            "    fields:",
            "      waiverId: long @id @sequence",
            "      holder:   long @readonly",
            "      title:    string(30) @editable",
            "      status:   GpState",
            "    states:",
            "      status:",
            "        initial: ASKED",
            "        grant:   ASKED -> GRANTED",
            "  GpClosed:",
            "    meta: entity @root @editable @expose(20) @access(*=admin)",
            "    fields:",
            "      closedId: long @id @sequence",
            "      text:     string(30)",
            "  GpOpen:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      openId: long @id @sequence",
            "      text:   string(30)",
            "enumeration:",
            "  GpState:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(3) @code",
            "    enum:",
            "      ASKED:   ASK",
            "      GRANTED: GRT",
            "");

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "hexagonal,kotlin,mybatis",
        "layered,kotlin,mongo",
        "hexagonal,java,mongo"
    })
    public void whoMayIsAskedBeforeTheRowIsRead(String architecture, String language, String mode) throws Exception {
        boolean kt = "kotlin".equals(language);
        try (GuardedModel m = new GuardedModel().domain("gpshop", mode, "", LEVELS)) {
            m.generated(architecture, language);
            for (String entity : new String[] {"GpWaiver", "GpClosed"}) {
                String service = m.file(entity + "CoreService");
                askedFirst(service, "findById", "read");
                String delete = method(service, "deleteById");
                assertTrue(delete.contains("accessDelete("), delete);
                askedFirst(service, "accessDelete", "delete");
                askedFirst(service, "accessUpdate", "update");
            }
            String waiver = m.file("GpWaiverCoreService");
            askedFirst(waiver, "grant", "grant");
            String whose = kt ? "entity?.holder" : "entity == null ? null : entity.getHolder()";
            assertTrue(
                    method(waiver, "accessDelete").contains("ACCESS.owns(currentUser, \"delete\", " + whose + ")"),
                    waiver);
            String closed = m.file("GpClosedCoreService");
            assertTrue(method(closed, "accessDelete").contains("ACCESS.owns(currentUser, \"delete\", null)"), closed);
            assertFalse(m.file("GpOpenCoreService").contains("ACCESS"), m.file("GpOpenCoreService"));
        }
    }

    /** The check is the method's first statement: nothing of the row was read by then. */
    private static void askedFirst(String service, String name, String operation) {
        String body = method(service, name);
        String first = body.substring(body.indexOf('\n') + 1).trim();
        assertTrue(first.startsWith("ACCESS.require(currentUser, \"" + operation + "\")"), name + ":\n" + body);
        assertEquals(1, body.split("ACCESS\\.require\\(", -1).length - 1, body);
    }

    private static String capital(String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String set(String field, String value, boolean kotlin) {
        return kotlin ? "dto." + field + " = " + value : "dto.set" + capital(field) + "(" + value + ")";
    }

    /** The declaration of a method and its body, by its name. */
    private static String method(String service, String name) {
        java.util.regex.Matcher at = java.util.regex.Pattern.compile(
                        "(?m)^    [\\w<>?.@ ]*\\b" + name + "\\([^;\\n]*\\{\\s*$")
                .matcher(service);
        assertTrue(at.find(), name + " in\n" + service);
        int end = service.indexOf("\n    }", at.start());
        return service.substring(at.start(), end);
    }
}
