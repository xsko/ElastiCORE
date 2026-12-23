package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A crew and its hands: what no request writes of a member, a key the application makes, and how many a root holds. */
class KeptMembersTest extends Behavior {

    @BeforeEach
    void capability() {
        membersAreWritten();
    }

    private long crew(Object... hands) {
        return post(VISITOR, "/shop/crew", of("name", "crew", "hands", list(hands))).is(200).id("crewId");
    }

    private JsonNode hands(long crewId) {
        return get(VISITOR, "/shop/crew/" + crewId).is(200).at("hands");
    }

    private static List<String> names(JsonNode hands) {
        List<String> out = new ArrayList<>();
        for (JsonNode hand : hands) out.add(hand.path("name").asText());
        return out;
    }

    private static Map<String, Object> named(String name) {
        return of("name", name);
    }

    @Test
    @DisplayName("a member's password and its administrator's field are not taken from the root's request")
    void theGuardedFieldsOfAMember() {
        long id = crew(of("name", "Kim", "pin", "plain", "grade", "captain"));
        String handId = hands(id).get(0).path("handId").asText();
        Map<String, Object> made = stored.memberOf("crew", id, "hands", "hand", "handId", handId);
        assertThat(made.get("pin")).as("nothing hashes it, so it is not stored").isNull();
        assertThat(made.get("grade")).isNull();

        put(VISITOR, "/shop/crew", of("crewId", id, "hands", list(of("handId", handId, "pin", "plain", "grade", "captain")))).is(200);

        assertThat(stored.memberOf("crew", id, "hands", "hand", "handId", handId)).isEqualTo(made);
    }

    @Test
    @DisplayName("a member sent back keeps its key; one that names another crew's hand is a new one here")
    void theKeyOfAMember() {
        long mine = crew(named("Kim"));
        long theirs = crew(named("Lee"));
        String own = hands(mine).get(0).path("handId").asText();
        String other = hands(theirs).get(0).path("handId").asText();
        Map<String, Object> before = stored.memberOf("crew", theirs, "hands", "hand", "handId", other);

        put(VISITOR, "/shop/crew", of("crewId", mine, "hands", list(of("handId", own, "name", "Kim the second"),
                of("handId", other, "name", "Lee, taken")))).is(200);

        assertThat(stored.memberOf("crew", theirs, "hands", "hand", "handId", other)).isEqualTo(before);
        assertThat(names(hands(theirs))).containsExactly("Lee");
        JsonNode after = hands(mine);
        assertThat(names(after)).containsExactlyInAnyOrder("Kim the second", "Lee, taken");
        for (JsonNode hand : after) {
            String key = hand.path("handId").asText();
            if (hand.path("name").asText().startsWith("Kim")) assertThat(key).isEqualTo(own);
            else assertThat(key).isNotEmpty().isNotEqualTo(other);
        }
    }

    @Test
    @DisplayName("a member that names another names one of its own crew: any other key is a hand that is not there")
    void whatAMemberRefersTo() {
        long mine = crew(named("Kim"), named("Park"));
        long theirs = crew(named("Lee"));
        String kim = hands(mine).get(0).path("handId").asText();
        String park = hands(mine).get(1).path("handId").asText();
        String other = hands(theirs).get(0).path("handId").asText();
        Map<String, Object> before = stored.memberOf("crew", mine, "hands", "hand", "handId", kim);

        put(VISITOR, "/shop/crew", of("crewId", mine, "hands", list(of("handId", kim, "mateHandId", other), of("handId", park)))).is(404);
        assertThat(stored.memberOf("crew", mine, "hands", "hand", "handId", kim)).isEqualTo(before);
        post(VISITOR, "/shop/crew", of("name", "new", "hands", list(of("name", "Choi", "mateHandId", other)))).is(404);

        put(VISITOR, "/shop/crew", of("crewId", mine, "hands", list(of("handId", kim, "mateHandId", park), of("handId", park)))).is(200);
        assertThat(hands(mine)).hasSize(2);
    }

    @Test
    @DisplayName("the same where a field of the member says which one it is, and it can be changed after")
    void whatAMemberRefersToByAField() {
        long mine = crew(named("Kim"), named("Park"));
        long theirs = crew(named("Lee"));
        String kim = hands(mine).get(0).path("handId").asText();
        String park = hands(mine).get(1).path("handId").asText();
        String other = hands(theirs).get(0).path("handId").asText();
        Map<String, Object> before = stored.memberOf("crew", mine, "hands", "hand", "handId", kim);

        put(VISITOR, "/shop/crew", of("crewId", mine, "hands", list(of("handId", kim, "buddyNo", other), of("handId", park)))).is(404);
        assertThat(stored.memberOf("crew", mine, "hands", "hand", "handId", kim)).isEqualTo(before);
        post(VISITOR, "/shop/crew", of("name", "new", "hands", list(of("name", "Choi", "buddyNo", other)))).is(404);

        for (String own : List.of(park, kim)) {
            put(VISITOR, "/shop/crew", of("crewId", mine, "hands", list(of("handId", kim, "buddyNo", own), of("handId", park)))).is(200);
            assertThat(stored.memberOf("crew", mine, "hands", "hand", "handId", kim)).containsEntry("buddyNo", own);
        }
    }

    @Test
    @DisplayName("the crew's own reference to a hand is to one of its hands")
    void whatTheRootRefersTo() {
        long mine = crew(named("Kim"), named("Park"));
        long theirs = crew(named("Lee"));
        String kim = hands(mine).get(0).path("handId").asText();
        String other = hands(theirs).get(0).path("handId").asText();

        put(VISITOR, "/shop/crew", of("crewId", mine, "leadNo", other)).is(404);
        assertThat(stored.row("crew", "crewId", mine).get("leadNo")).isNull();
        post(VISITOR, "/shop/crew", of("name", "new", "leadNo", other, "hands", list(named("Choi")))).is(404);

        put(VISITOR, "/shop/crew", of("crewId", mine, "leadNo", kim)).is(200);
        assertThat(stored.row("crew", "crewId", mine)).containsEntry("leadNo", kim);
        put(VISITOR, "/shop/crew", sentBack(get(VISITOR, "/shop/crew/" + mine).is(200), "name", "after")).is(200);
        assertThat(stored.row("crew", "crewId", mine)).containsEntry("leadNo", kim).containsEntry("name", "after");
        assertThat(hands(mine)).hasSize(2);
    }

    @Test
    @DisplayName("a @readonly reference of a member is the server's: no request sets it, to its own crew's hand or another's")
    void whatOnlyTheServerRefersTo() {
        long mine = crew(named("Kim"), named("Park"));
        long theirs = crew(named("Lee"));
        String kim = hands(mine).get(0).path("handId").asText();
        String park = hands(mine).get(1).path("handId").asText();
        String other = hands(theirs).get(0).path("handId").asText();
        Map<String, Object> before = stored.memberOf("crew", mine, "hands", "hand", "handId", kim);

        for (String key : List.of(other, park)) {
            put(VISITOR, "/shop/crew", of("crewId", mine, "hands", list(of("handId", kim, "originHandId", key), of("handId", park)))).is(200);
            assertThat(stored.memberOf("crew", mine, "hands", "hand", "handId", kim)).isEqualTo(before);
        }
        long made = crew(of("name", "Choi", "originHandId", other));
        assertThat(hands(made).get(0).path("originHandId").asText("")).isEmpty();
    }

    @Test
    @DisplayName("a new member is asked for what it must have, one that stays only for what it changes")
    void whatAnEntryMustSay() {
        long id = crew(named("Kim"));
        String own = hands(id).get(0).path("handId").asText();

        put(VISITOR, "/shop/crew", of("crewId", id, "hands", list(of("handId", own), of("badge", "x")))).is(400);
        assertThat(names(hands(id))).containsExactly("Kim");
        put(VISITOR, "/shop/crew", of("crewId", id, "hands", list(of("handId", own)))).is(200);
        assertThat(names(hands(id))).containsExactly("Kim");
    }

    @Test
    @DisplayName("how many a root holds is asked when one arrives and when the last one leaves")
    void theLimitsOfTheList() {
        domainRulesHold();
        long id = crew(named("Kim"));
        Map<String, Object> own = of("handId", hands(id).get(0).path("handId").asText());

        put(VISITOR, "/shop/crew", of("crewId", id, "hands", list(own, named("a"), named("b"), named("c")))).is(422);
        put(VISITOR, "/shop/crew", of("crewId", id, "hands", list())).is(422);
        assertThat(names(hands(id))).containsExactly("Kim");

        put(VISITOR, "/shop/crew", of("crewId", id, "hands", list(own, named("a"), named("b")))).is(200);
        assertThat(hands(id)).hasSize(3);
    }
}
