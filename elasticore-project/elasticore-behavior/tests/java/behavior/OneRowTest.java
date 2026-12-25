package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A ship, its cabin and its berth: what a request may do to the one row a relation holds, and to nobody else's. */
class OneRowTest extends Behavior {

    private static final String TEL = "010-5555-6666";

    @BeforeEach
    void capability() {
        oneRowIsWritten();
    }

    /** A relation without a cascade writes no row in layered JPA: the berth is a member there is no aggregate for. */
    private static List<String> relations() {
        return LAYERED && "jpa".equals(STORE) ? List.of("cabin") : List.of("cabin", "berth");
    }

    private long ship(String relation, String label) {
        return post(VISITOR, "/shop/ship", of("name", label, relation, of("label", label, "tel", TEL))).is(200).id("shipId");
    }

    private JsonNode held(long shipId, String relation) {
        return get(VISITOR, "/shop/ship/" + shipId).is(200).at(relation);
    }

    private long key(long shipId, String relation) {
        return held(shipId, relation).path(relation + "Id").asLong();
    }

    private Map<String, Object> row(long shipId, String relation, long key) {
        return stored.memberOf("ship", shipId, relation, relation, relation + "Id", key);
    }

    @Test
    @DisplayName("read, changed in one field and sent back whole, the row is as it was")
    void sentBackWhole() {
        for (String relation : relations()) {
            long id = ship(relation, "one");
            long key = key(id, relation);
            Map<String, Object> before = row(id, relation, key);
            assertThat(before.get("tel")).isEqualTo(TEL);

            put(VISITOR, "/shop/ship", sentBack(get(VISITOR, "/shop/ship/" + id).is(200), "name", "after")).is(200);

            assertThat(row(id, relation, key)).as(relation).isEqualTo(before);
        }
    }

    @Test
    @DisplayName("the row is changed where it stands: what is left out stays, and so does its key")
    void changedWhereItStands() {
        for (String relation : relations()) {
            long id = ship(relation, "one");
            long key = key(id, relation);

            put(VISITOR, "/shop/ship", of("shipId", id, relation, of("label", "two"))).is(200);

            assertThat(key(id, relation)).as(relation).isEqualTo(key);
            Map<String, Object> after = row(id, relation, key);
            assertThat(after.get("label")).isEqualTo("two");
            assertThat(after.get("tel")).as("not sent, so not changed").isEqualTo(TEL);
            assertThat(after.get("seen")).isEqualTo("no");
        }
    }

    @Test
    @DisplayName("the row of another ship is out of reach, by the key inside or beside it, on an update and a create")
    void anotherRootsRow() {
        for (String relation : relations()) {
            long mine = ship(relation, "mine");
            long theirs = ship(relation, "theirs");
            long own = key(mine, relation);
            long other = key(theirs, relation);
            Map<String, Object> before = row(theirs, relation, other);

            put(VISITOR, "/shop/ship", of("shipId", mine, relation, of(relation + "Id", other, "label", "taken"))).is(200);
            assertThat(row(theirs, relation, other)).as(relation).isEqualTo(before);
            assertThat(row(mine, relation, own).get("label")).isEqualTo("taken");

            long made = post(VISITOR, "/shop/ship", of("name", "new", relation, of(relation + "Id", other, "label", "taken")))
                    .is(200).id("shipId");
            assertThat(row(theirs, relation, other)).as(relation).isEqualTo(before);
            assertThat(key(made, relation)).isNotEqualTo(other);

            // Beside it, the key points at a row in layered JPA - refused here, since a ship holds that one.
            String beside = relation + Character.toUpperCase(relation.charAt(0)) + relation.substring(1) + "Id";
            Answer pointed = put(VISITOR, "/shop/ship", of("shipId", mine, beside, other));
            assertThat(pointed.status()).as(pointed.text()).isLessThan(500);
            assertThat(row(theirs, relation, other)).as(relation).isEqualTo(before);
            assertThat(key(mine, relation)).isEqualTo(own);
            assertThat(key(theirs, relation)).isEqualTo(other);
        }
    }

    @Test
    @DisplayName("a ship without one gets a row of its own")
    void aNewRow() {
        for (String relation : relations()) {
            long id = post(VISITOR, "/shop/ship", of("name", "bare")).is(200).id("shipId");

            put(VISITOR, "/shop/ship", of("shipId", id, relation, of("label", "late", "tel", TEL))).is(200);

            Map<String, Object> made = row(id, relation, key(id, relation));
            assertThat(made.get("label")).as(relation).isEqualTo("late");
            assertThat(made.get("tel")).isEqualTo(TEL);
        }
    }

    @Test
    @DisplayName("a key one relation of the root holds opens no other: the row that has it is another root's")
    void aKeyOfAnotherRelation() {
        String key = "K-" + System.nanoTime();
        long theirs = post(VISITOR, "/shop/pier", of("name", "a", "mooring", of("mooringNo", key, "label", "theirs"))).is(200).id("pierId");
        long mine = post(VISITOR, "/shop/pier", of("name", "b", "permit", of("permitNo", key, "label", "mine"))).is(200).id("pierId");
        Map<String, Object> before = stored.memberOf("pier", theirs, "mooring", "mooring", "mooringNo", key);

        Answer taken = put(VISITOR, "/shop/pier", of("pierId", mine, "mooring", of("mooringNo", key, "label", "taken")));

        // In a document the key is unique in its root only.
        taken.is(membersAreRows() ? 409 : 200);
        assertThat(before.get("label")).isEqualTo("theirs");
        assertThat(stored.memberOf("pier", theirs, "mooring", "mooring", "mooringNo", key)).isEqualTo(before);
    }

    @Test
    @DisplayName("the row a root holds as one refers to a member of that root alone")
    void whatTheRowRefersTo() {
        membersAreWritten();
        long theirs = post(VISITOR, "/shop/pier", of("name", "a", "posts", list(of("label", "theirs")))).is(200).id("pierId");
        long mine = post(VISITOR, "/shop/pier", of("name", "b", "posts", list(of("label", "mine")))).is(200).id("pierId");
        long other = get(VISITOR, "/shop/pier/" + theirs).is(200).at("posts").get(0).path("postId").asLong();
        long own = get(VISITOR, "/shop/pier/" + mine).is(200).at("posts").get(0).path("postId").asLong();
        String key = "M-" + System.nanoTime();
        if (!oneRowRefersToMembers()) {
            // The mooring's post is a document of its own, inside the mooring: a request's key names none.
            put(VISITOR, "/shop/pier", of("pierId", mine, "mooring", of("mooringNo", key, "postPostId", other))).is(200);
            Answer read = get(VISITOR, "/shop/pier/" + mine).is(200);
            assertThat(read.at("mooring").path("postPostId").asLong()).as(read.text()).isNotEqualTo(other);
            assertThat(read.text()).doesNotContain("theirs");
            return;
        }

        put(VISITOR, "/shop/pier", of("pierId", mine, "mooring", of("mooringNo", key, "postPostId", other))).is(404);
        assertThat(get(VISITOR, "/shop/pier/" + mine).is(200).at("mooring").path("mooringNo").asText("")).isEmpty();
        post(VISITOR, "/shop/pier", of("name", "c", "mooring", of("mooringNo", key, "postPostId", other))).is(404);

        put(VISITOR, "/shop/pier", of("pierId", mine, "mooring", of("mooringNo", key, "postPostId", own))).is(200);
        assertThat(get(VISITOR, "/shop/pier/" + mine).is(200).at("mooring").path("postPostId").asLong()).isEqualTo(own);
    }

    @Test
    @DisplayName("nor is it named by anything but its own root's request")
    void whatNamesTheRow() {
        membersAreWritten();
        String secret = "T-" + System.nanoTime();
        String own = "O-" + System.nanoTime();
        post(VISITOR, "/shop/pier", of("name", "a", "mooring", of("mooringNo", secret, "label", "theirs"))).is(200);
        long mine = post(VISITOR, "/shop/pier", of("name", "b", "mooring", of("mooringNo", own, "label", "mine"))).is(200).id("pierId");

        put(VISITOR, "/shop/pier", of("pierId", mine, "mooring", of("twinMooringNo", secret))).is(404);
        put(VISITOR, "/shop/pier", of("pierId", mine, "mooring", of("twinMooringNo", own))).is(200);

        Answer read = get(VISITOR, "/shop/pier/" + mine).is(200);
        assertThat(read.text()).contains("mine").doesNotContain(secret, "theirs");
        put(VISITOR, "/shop/pier", sentBack(read, "name", "after")).is(200);
    }

    @Test
    @DisplayName("a member names the row its root holds as one by its key, and no other root's")
    void aMemberNamesTheRow() {
        membersAreWritten();
        // A document has a copy of it inside the member, and nothing to name.
        if (!membersAreRows()) return;
        String secret = "S-" + System.nanoTime();
        String own = "P-" + System.nanoTime();
        post(VISITOR, "/shop/pier", of("name", "a", "permit", of("permitNo", secret, "label", "theirs"))).is(200);
        long mine = post(VISITOR, "/shop/pier", of("name", "b", "permit", of("permitNo", own, "label", "mine"),
                "posts", list(of("label", "post")))).is(200).id("pierId");
        long post = get(VISITOR, "/shop/pier/" + mine).is(200).at("posts").get(0).path("postId").asLong();

        put(VISITOR, "/shop/pier", of("pierId", mine, "posts", list(of("postId", post, "permitPermitNo", secret)))).is(404);
        put(VISITOR, "/shop/pier", of("pierId", mine, "posts", list(of("postId", post, "permitPermitNo", own)))).is(200);
        // One that holds no permit has none to name.
        long bare = post(VISITOR, "/shop/pier", of("name", "c", "posts", list(of("label", "bare")))).is(200).id("pierId");
        long other = get(VISITOR, "/shop/pier/" + bare).is(200).at("posts").get(0).path("postId").asLong();
        put(VISITOR, "/shop/pier", of("pierId", bare, "posts", list(of("postId", other, "permitPermitNo", secret)))).is(404);

        assertThat(stored.memberOf("pier", mine, "posts", "post", "postId", post)).containsEntry("permitPermitNo", own);
        Answer read = get(VISITOR, "/shop/pier/" + mine).is(200);
        assertThat(read.at("posts").get(0).path("permitPermitNo").asText()).isEqualTo(own);
        put(VISITOR, "/shop/pier", sentBack(read, "name", "after")).is(200);
        assertThat(stored.memberOf("pier", mine, "posts", "post", "postId", post)).containsEntry("permitPermitNo", own);
    }

    private static Map<String, Object> crane(String label, String serialNo) {
        return of("label", label, "serialNo", serialNo, "approvedBy", "me");
    }

    private void crane(long dockId, String label, String serialNo) {
        Answer dock = get(VISITOR, "/shop/dock/" + dockId).is(200);
        assertThat(dock.at("crane").path("label").asText()).as(dock.text()).isEqualTo(label);
        assertThat(dock.at("crane").path("serialNo").asText()).as(dock.text()).isEqualTo(serialNo);
        assertThat(dock.at("crane").path("approvedBy").asText("")).as(dock.text()).isEmpty();
    }

    @Test
    @DisplayName("@view: the row is read with its root's request, as an update reads it where it stands and as a create does where it is new")
    void itsViewsHold() {
        long id = post(VISITOR, "/shop/dock", of("name", "d", "crane", crane("a", "S-1"))).is(200).id("dockId");
        crane(id, "a", "S-1");

        put(VISITOR, "/shop/dock", of("dockId", id, "crane", crane("a2", "S-9"))).is(200);
        crane(id, "a2", "S-1");
        graphQl(
                VISITOR,
                "mutation { updateDock(input: {dockId: " + id
                        + ", crane: {label: \"a3\", serialNo: \"S-9\"}}) { dockId } }");
        crane(id, "a3", "S-1");
        // What no request sets is not to be sent there.
        assertThat(graphQl(VISITOR, "{ __type(name: \"CraneInput\") { inputFields { name } } }")
                        .findValuesAsText("name"))
                .contains("serialNo")
                .doesNotContain("approvedBy");

        long bare = post(VISITOR, "/shop/dock", of("name", "e")).is(200).id("dockId");
        Answer refused = put(VISITOR, "/shop/dock", of("dockId", bare, "crane", of("label", "b"))).is(400);
        assertThat(refused.text()).contains("serialNo");
        put(VISITOR, "/shop/dock", of("dockId", bare, "crane", crane("b", "S-2"))).is(200);
        crane(bare, "b", "S-2");
    }
}
