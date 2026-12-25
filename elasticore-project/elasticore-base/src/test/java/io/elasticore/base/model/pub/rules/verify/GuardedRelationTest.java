package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.base.RuleText;
import java.util.Collections;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@code @access(admin)} on a relation: which row it points at is the administrator's to say. A DTO holds the relation as
 * the row's DTO and its key, so both are taken out of what anyone else sends, and an update keeps the stored key - on
 * the entity's own relation and on one it inherits, in the relation's own shape of every architecture.
 */
public class GuardedRelationTest {

    private static final String GUARDED = " @access(read=user, create=user, update=user)";

    private static final String TEAM = String.join(
            "\n",
            "entity:",
            "  RgTeam:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      teamId: long @id @sequence",
            "      name:   string(50)",
            "");

    private static final String OWN = String.join(
            "\n",
            "  RgOwn:",
            "    meta: entity @root @editable @expose(20)" + GUARDED,
            "    fields:",
            "      ownId: long @id @sequence",
            "      name:  string(50)",
            "      team:  RgTeam @ManyToOne @access(admin)",
            "      rank:  RgRank @access(admin) @default(\"LOW\")",
            "      place: RgPlace @Embedded @access(admin)",
            "  RgPlace:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      city: string(20)",
            // Members a request brings with their root, and one of them points at a team too.
            "  RgMany:",
            "    meta: entity @root @editable @expose(20)" + GUARDED,
            "    fields:",
            "      manyId: long @id @sequence",
            "      parts:  List<RgPart> @OneToMany(mappedBy=\"many\") @dtype(List<RgPartDTO>) @access(admin)",
            "  RgPart:",
            "    meta: entity @aggregate(RgMany) @dto",
            "    fields:",
            "      partId: long @id @sequence",
            "      many:   RgMany @ManyToOne",
            "      text:   string(20)",
            "      team:   RgTeam @ManyToOne @access(admin)",
            "");

    private static final String RANK = String.join(
            "\n",
            "enumeration:",
            "  RgRank:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(1) @code",
            "    enum:",
            "      LOW:  L",
            "      HIGH: H",
            "");

    /** A relation of an @abstract class: the DTO has the row and its key, as of one the entity declares. */
    private static final String INHERITED = String.join(
            "\n",
            "  RgBase:",
            "    meta: entity @abstract",
            "    fields:",
            "      team: RgTeam @ManyToOne @access(admin)",
            "      boss: RgTeam @ManyToOne @dtype(RgTeamDTO) @access(admin)",
            "  RgChild:",
            "    meta: entity @root @editable @expose(20) @extend(RgBase)" + GUARDED,
            "    fields:",
            "      childId: long @id @sequence",
            "      name:    string(50)",
            "");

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
    public void neitherTheRowNorItsKeyIsTakenFromAnyoneElse(String architecture, String language, String mode)
            throws Exception {
        boolean kt = "kotlin".equals(language);
        try (GuardedModel m = new GuardedModel().domain("rgshop", mode, "", TEAM + OWN + INHERITED + RANK)) {
            m.generated(architecture, language);
            for (String entity : new String[] {"RgOwn", "RgMany", "RgChild"}) {
                Set<String> unknown = GuardedModel.used(m.file(entity + "CoreService"), "dto", kt);
                unknown.removeAll(m.names(entity + "DTO"));
                assertEquals(Collections.emptySet(), unknown, m.file(entity + "CoreService"));
            }

            boolean byId = !"layered".equals(architecture);
            String key = byId ? "teamId" : "teamTeamId";
            Set<String> sent = m.names("RgOwnDTO");
            assertTrue(sent.contains("team") && sent.contains(key), sent.toString());
            String service = m.file("RgOwnCoreService");
            String create = method(service, "accessCreate", kt);
            String update = method(service, "accessUpdate", kt);
            String all = method(service, "accessUpdateAll", kt);
            for (String each : new String[] {create, update, all}) {
                assertTrue(each.contains(set("team", "null", kt)), service);
            }
            assertTrue(all.contains(set(key, "null", kt)), service);
            if (byId) {
                // The id field beside the relation is what is stored: guarded as any field of the administrator's.
                assertTrue(update.contains(set(key, kt ? "entity.teamId" : "entity.getTeamId()", kt)), service);
                assertTrue(create.contains(kt ? "RgOwn().teamId" : "new RgOwn().getTeamId()"), service);
            } else {
                assertTrue(create.contains(set(key, "null", kt)), service);
                assertTrue(
                        update.contains(set(
                                key,
                                kt
                                        ? "entity.team?.teamId"
                                        : "entity.getTeam() == null ? null : entity.getTeam().getTeamId()",
                                kt)),
                        service);
            }

            // A value object, held as it is or as its embeddable's DTO.
            boolean asDto = "layered".equals(architecture) && "jpa".equals(mode);
            assertTrue(sent.contains("place"), sent.toString());
            assertTrue(
                    update.contains(set("place", asDto ? "null" : kt ? "entity.place" : "entity.getPlace()", kt)),
                    service);

            // An enum is a value: copied back as any other, and a create without one starts with the default.
            assertTrue(update.contains(set("rank", kt ? "entity.rank" : "entity.getRank()", kt)), service);
            assertTrue(create.contains(kt ? "RgOwn().rank" : "new RgOwn().getRank()"), service);

            // A list of members is the administrator's too: left out, it leaves the members as they are.
            assertTrue(
                    method(m.file("RgManyCoreService"), "accessUpdate", kt).contains(set("parts", "null", kt)),
                    m.file("RgManyCoreService"));
            // And a member's relation, which no service of its own guards, is not written with its root.
            if (byId || !"jpa".equals(mode)) {
                Set<String> stored = m.fills("RgshopMapper", "RgPartDTO", "RgPart");
                assertFalse(stored.contains("team") || stored.contains("teamId"), stored.toString());
                assertTrue(stored.contains("text"), stored.toString());
            }
            Set<String> child = m.names("RgChildDTO");
            String kept = method(m.file("RgChildCoreService"), "accessUpdate", kt);
            for (String relation : new String[] {"team", "boss"}) {
                // An identity named as the row's key where that says the relation already.
                String its = byId && "team".equals(relation) ? "teamId" : relation + "TeamId";
                assertTrue(child.contains(relation) && child.contains(its), child.toString());
                String held = RuleText.capital(relation);
                String stored = byId
                        ? kt ? "entity." + its : "entity.get" + RuleText.capital(its) + "()"
                        : kt
                                ? "entity." + relation + "?.teamId"
                                : "entity.get" + held + "() == null ? null : entity.get" + held + "().getTeamId()";
                assertTrue(kept.contains(set(relation, "null", kt)) && kept.contains(set(its, stored, kt)), kept);
            }
        }
    }

    /** Joined on a field of the entity's own, that field says which row it is: the administrator's as the relation is. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "hexagonal,java,jpa",
        "hexagonal,kotlin,jpa",
        "layered,java,mybatis",
        "hexagonal,java,mybatis",
        "layered,java,mongo"
    })
    public void theFieldARelationIsJoinedOnIsGuardedWithIt(String architecture, String language, String mode)
            throws Exception {
        boolean kt = "kotlin".equals(language);
        String joined = String.join(
                "\n",
                "  RgJoined:",
                "    meta: entity @root @editable @expose(20)" + GUARDED,
                "    fields:",
                "      joinedId: long @id @sequence",
                "      name:     string(50)",
                "      teamNo:   long",
                "      team:     RgTeam @ManyToOne @joinBy(teamNo) @access(admin)",
                // The derived search asks for a value of the team, which MongoDB has in another document.
                "dto:",
                "  RgJoinedSrchDTO:",
                "    meta: dto @searchable(entity=RgJoined,pageSize=20)",
                "    fields:",
                "      name: string(50)",
                "");
        try (GuardedModel m = new GuardedModel().domain("rgshop", mode, "", TEAM + joined)) {
            m.generated(architecture, language);
            String service = m.file("RgJoinedCoreService");
            Set<String> unknown = GuardedModel.used(service, "dto", kt);
            unknown.removeAll(m.names("RgJoinedDTO"));
            assertEquals(Collections.emptySet(), unknown, service);
            String stored = kt ? "entity.teamNo" : "entity.getTeamNo()";
            assertTrue(method(service, "accessUpdate", kt).contains(set("teamNo", stored, kt)), service);
            assertTrue(method(service, "accessUpdateAll", kt).contains(set("teamNo", "null", kt)), service);
            assertTrue(
                    method(service, "accessCreate", kt)
                            .contains(kt ? "RgJoined().teamNo" : "new RgJoined().getTeamNo()"),
                    service);
            // The key beside it is that field again: what is stored, also where the row is not read.
            if (m.names("RgJoinedDTO").contains("teamTeamId"))
                assertTrue(method(service, "accessUpdate", kt).contains(set("teamTeamId", stored, kt)), service);
        }
    }

    /** An owner said by a @readonly relation is claimed for whoever creates the row, since no request can say it. */
    @Test
    public void anOwnerRelationTheServerSetsIsClaimed() throws Exception {
        String model = TEAM + "  RgTicket:\n    meta: entity @root @editable @expose(20) @owner(team)"
                + " @access(read=owner, create=user, update=owner)\n    fields:\n"
                + "      ticketId: long @id @sequence\n      title: string(50)\n      team: RgTeam @ManyToOne%s\n";
        for (String[] each : new String[][] {{"java", "jpa"}, {"java", "mybatis"}, {"kotlin", "jpa"}}) {
            boolean kt = "kotlin".equals(each[0]);
            try (GuardedModel m =
                    new GuardedModel().domain("rgshop", each[1], "", String.format(model, " @readonly"))) {
                m.generated("hexagonal", each[0]);
                String service = m.file("RgTicketCoreService");
                String claim = method(service, "claimOwner", kt);
                assertTrue(claim.contains(kt ? "teamId = " : "setTeamId("), service);
                assertTrue(
                        service.contains(kt ? "        claimOwner(entity)\n" : "        claimOwner(entity);\n"),
                        service);
                assertFalse(
                        m.fills("RgshopMapper", "RgTicketDTO", "RgTicket").contains("teamId"), m.file("RgshopMapper"));
            }
        }
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", String.format(model, ""))) {
            m.generated("hexagonal", "java");
            assertFalse(m.file("RgTicketCoreService").contains("claimOwner"), m.file("RgTicketCoreService"));
        }
    }

    /** What an administrator set and someone else left out has to be told from 0: @primitive or not, it is boxed. */
    @Test
    public void aPrimitiveOneIsDeclaredBoxed() throws Exception {
        String model = TEAM + "  RgStand:\n    meta: entity @root @editable @expose(20)" + GUARDED + "\n    fields:\n"
                + "      standId: long @id @sequence\n      teamNo: long @primitive\n      rank: int @primitive @access(admin)\n"
                + "      seats: int @primitive\n      team: RgTeam @ManyToOne @joinBy(teamNo) @access(admin)\n";
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", model)) {
            m.generated("layered", "java");
            Set<String> declared = m.declared("RgStandDTO");
            assertTrue(declared.contains("teamNo: Long") && declared.contains("rank: Integer"), declared.toString());
            assertTrue(declared.contains("seats: int"), declared.toString());
        }
    }

    /** Where the mark can be kept by nothing, the build says so: the row's own key, a field declared for others too. */
    @Test
    public void aJoinFieldThatCannotBeGuardedStopsTheBuild() throws Exception {
        String key = TEAM + "  RgBadge:\n    meta: entity @root @expose(20)" + GUARDED + "\n    fields:\n"
                + "      teamNo: long @id\n      team: RgTeam @OneToOne @joinBy(teamNo) @access(admin)\n";
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", key)) {
            String log = m.refused("layered", "java");
            assertTrue(log.contains("RgBadge.team: @access(admin) is kept by nothing - teamNo says which row"), log);
        }
        String parent = TEAM + "  RgAbove:\n    meta: entity @abstract\n    fields:\n      teamNo: long%s\n"
                + "  RgBadge:\n    meta: entity @root @expose(20) @extend(RgAbove)" + GUARDED + "\n    fields:\n"
                + "      badgeId: long @id @sequence\n      team: RgTeam @ManyToOne @joinBy(teamNo) @access(admin)\n";
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", String.format(parent, ""))) {
            assertTrue(m.refused("layered", "java").contains("Write @access(admin) on it."));
        }
        try (GuardedModel m =
                new GuardedModel().domain("rgshop", "jpa", "", String.format(parent, " @access(admin)"))) {
            m.generated("layered", "java");
            assertTrue(method(m.file("RgBadgeCoreService"), "accessUpdate", false)
                    .contains("dto.setTeamNo(entity.getTeamNo());"));
        }
        // An owner is the service's to write as it is.
        String owner = TEAM + "  RgBadge:\n    meta: entity @root @expose(20) @owner(teamNo)" + GUARDED
                + "\n    fields:\n      badgeId: long @id @sequence\n      teamNo: long\n"
                + "      team: RgTeam @ManyToOne @joinBy(teamNo) @access(admin)\n";
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", owner)) {
            m.generated("layered", "java");
        }
    }

    /** @forceupdate writes what comes without a value, so anyone's update would take the row away. */
    @Test
    public void aForcedRelationWithoutAKeyStopsTheBuild() throws Exception {
        String forced = TEAM + OWN.replace("@Embedded @access(admin)", "@Embedded @access(admin) @forceupdate") + RANK;
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", forced)) {
            String log = m.refused("layered", "java");
            assertTrue(log.contains("RgOwn.place: @access(admin) cannot be kept with @forceupdate"), log);
        }
        // With a key beside it, the stored one is put back: a relation of an @abstract class has one.
        String above =
                INHERITED.replace("@dtype(RgTeamDTO) @access(admin)", "@dtype(RgTeamDTO) @access(admin) @forceupdate");
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", TEAM + above)) {
            m.generated("layered", "java");
            assertTrue(
                    method(m.file("RgChildCoreService"), "accessUpdate", false)
                            .contains(
                                    "dto.setBossTeamId(entity.getBoss() == null ? null : entity.getBoss().getTeamId());"),
                    m.file("RgChildCoreService"));
        }
    }

    /** A DTO that names the key itself, under a name of its own. */
    @Test
    public void aKeyOfTheDtosOwnIsGuardedToo() throws Exception {
        String dto = "dto:\n  RgOwnDTO:\n    meta: dto @template(RgOwn)\n    fields:\n"
                + "      teamNo: long @ref(team.teamId)\n";
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", TEAM + OWN + dto + RANK)) {
            m.generated("layered", "java");
            String service = m.file("RgOwnCoreService");
            Set<String> unknown = GuardedModel.used(service, "dto", false);
            unknown.removeAll(m.names("RgOwnDTO"));
            assertEquals(Collections.emptySet(), unknown, service);
            assertTrue(
                    method(service, "accessUpdate", false)
                            .contains("dto.setTeamNo(entity.getTeam() == null ? null : entity.getTeam().getTeamId());"),
                    service);
        }
    }

    /** An update that writes nulls would clear a row the DTO has no key of: the build stops rather than let it. */
    @Test
    public void whatAnUpdateWouldClearStopsTheBuild() throws Exception {
        String nulls = OWN.replaceFirst("@expose\\(20\\)", "@expose(20) @dynamicupdate(false)") + RANK;
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", TEAM + nulls)) {
            String log = m.refused("layered", "java");
            assertTrue(log.contains("RgOwn.place: @access(admin) cannot be kept with @dynamicupdate(false)"), log);
            assertFalse(log.contains("RgOwn.team: @access(admin) cannot"), log);
        }
        // With a key beside it, the stored one is put back, of a relation of an @abstract class too.
        String above = INHERITED.replace("@extend(RgBase)", "@extend(RgBase) @dynamicupdate(false)");
        try (GuardedModel m = new GuardedModel().domain("rgshop", "jpa", "", TEAM + above)) {
            m.generated("layered", "java");
        }
        try (GuardedModel m = new GuardedModel()
                .domain(
                        "rgshop",
                        "jpa",
                        "",
                        // A value object held as a DTO has no key either.
                        TEAM
                                + OWN.replaceFirst("@expose\\(20\\)", "@expose(20) @dynamicupdate(false)")
                                        .replace("      place: RgPlace @Embedded @access(admin)\n", "")
                                + RANK)) {
            m.generated("layered", "java");
        }
    }

    private static String set(String field, String value, boolean kotlin) {
        return kotlin
                ? "dto." + field + " = " + value + "\n"
                : "dto.set" + Character.toUpperCase(field.charAt(0)) + field.substring(1) + "(" + value + ");";
    }

    /** The body of the service's method of that name. */
    private static String method(String service, String name, boolean kotlin) {
        int from = service.indexOf((kotlin ? "private fun " : "private void ") + name + "(");
        assertTrue(from >= 0, service);
        return service.substring(from, service.indexOf("\n    }\n", from));
    }
}
