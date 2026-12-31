package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** DTOs written out over their entity: what they take from it, and what they leave out of it. */
class DeclaredDtoTest extends Behavior {

    private static final String TEL = "010-7777-8888";

    private long harbor(String label) {
        return post(VISITOR, "/shop/harbor", of("name", label, "office", of("label", label, "tel", TEL)))
                .is(200)
                .id("harborId");
    }

    private Map<String, Object> office(long harborId) {
        long key = get(VISITOR, "/shop/harbor/" + harborId).is(200).at("office").path("officeId").asLong();
        return stored.memberOf("harbor", harborId, "office", "office", "officeId", key);
    }

    private Map<String, Object> licence(long harborId, String licenceNo) {
        return stored.memberOf("harbor", harborId, "licence", "licence", "licenceNo", licenceNo);
    }

    @Test
    @DisplayName("a row the DTO takes from its entity is changed where it stands, and no other root's is")
    void theRowTakenFromTheEntity() {
        oneRowIsWritten();
        long mine = harbor("mine");
        long theirs = harbor("theirs");
        Map<String, Object> before = office(mine);
        Map<String, Object> other = office(theirs);
        assertThat(before.get("tel")).isEqualTo(TEL);

        put(VISITOR, "/shop/harbor", sentBack(get(VISITOR, "/shop/harbor/" + mine).is(200), "name", "after")).is(200);
        assertThat(office(mine)).isEqualTo(before);

        put(VISITOR, "/shop/harbor", of("harborId", mine, "office", of("officeId", other.get("officeId"), "label", "taken"))).is(200);
        assertThat(office(theirs)).isEqualTo(other);
        assertThat(office(mine).get("label")).isEqualTo("taken");
        assertThat(office(mine).get("officeId")).isEqualTo(before.get("officeId"));
        assertThat(office(mine).get("tel")).as("not sent, so not changed").isEqualTo(TEL);

        long made = post(VISITOR, "/shop/harbor", of("name", "new", "office", of("officeId", other.get("officeId"), "label", "own")))
                .is(200)
                .id("harborId");
        assertThat(office(theirs)).isEqualTo(other);
        assertThat(office(made).get("officeId")).isNotEqualTo(other.get("officeId"));
    }

    @Test
    @DisplayName("a DTO, a search and the DTO of a value, written out without saying of what, are the entity's")
    void withoutAWord() {
        String name = "lantern" + System.nanoTime();
        long id = post(VISITOR, "/shop/lantern", of("name", name, "wick", of("stuff", "hemp", "width", 3)))
                .is(200)
                .id("lanternId");
        Answer read = get(VISITOR, "/shop/lantern/" + id).is(200);
        assertThat(read.at("name").asText()).isEqualTo(name);
        assertThat(read.at("wick").path("stuff").asText()).isEqualTo("hemp");
        assertThat(read.at("wick").path("width").asInt()).isEqualTo(3);
        assertThat(read.body().has("note")).as("a field the DTO does not declare").isFalse();

        put(VISITOR, "/shop/lantern", of("lanternId", id, "name", name + "b")).is(200);
        assertThat(get(VISITOR, "/shop/lantern/" + id).is(200).at("wick").path("stuff").asText()).isEqualTo("hemp");
        assertThat(post(VISITOR, "/shop/lantern/search", of("name", name)).is(200).at("content")).hasSize(1);
        assertThat(post(VISITOR, "/shop/lantern/search", of("name", name + "c")).is(200).at("content")).isEmpty();
    }

    @Test
    @DisplayName("a key the request gives is the new row's; the row held keeps the one it has")
    void aGivenKey() {
        oneRowIsWritten();
        String one = "L-" + System.nanoTime();
        long mine = post(VISITOR, "/shop/harbor", of("name", "a", "licence", of("licenceNo", one, "label", "first")))
                .is(200)
                .id("harborId");
        assertThat(licence(mine, one).get("label")).isEqualTo("first");

        put(VISITOR, "/shop/harbor", of("harborId", mine, "licence", of("licenceNo", "L-other", "label", "second"))).is(200);
        assertThat(licence(mine, one).get("label")).isEqualTo("second");
        assertThat(licence(mine, one).get("seen")).isEqualTo("no");

        long bare = post(VISITOR, "/shop/harbor", of("name", "b")).is(200).id("harborId");
        put(VISITOR, "/shop/harbor", of("harborId", bare, "licence", of("licenceNo", one + "-b", "label", "late"))).is(200);
        assertThat(licence(bare, one + "-b").get("label")).isEqualTo("late");

        if (!membersAreRows()) return;
        Map<String, Object> before = licence(mine, one);
        long none = post(VISITOR, "/shop/harbor", of("name", "c")).is(200).id("harborId");
        put(VISITOR, "/shop/harbor", of("harborId", none, "licence", of("licenceNo", one, "label", "taken"))).is(409);
        post(VISITOR, "/shop/harbor", of("name", "d", "licence", of("licenceNo", one, "label", "taken"))).is(409);
        assertThat(licence(mine, one)).isEqualTo(before);
    }
}
