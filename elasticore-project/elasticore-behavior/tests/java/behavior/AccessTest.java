package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Who may do what: {@code @access}, {@code @owner}, and the fields only an administrator writes. */
class AccessTest extends Behavior {

    @Test
    @DisplayName("@access with nothing in it opens nothing: every operation is the administrator's")
    void aBareAccessIsClosed() {
        long id = post(ADMIN, "/shop/closed", of("text", "x")).is(200).id("closedId");

        post(VISITOR, "/shop/closed", of("text", "x")).is(401);
        get(VISITOR, "/shop/closed/" + id).is(401);
        post(VISITOR, "/shop/closed/search", of()).is(401);
        get(user(7), "/shop/closed/" + id).is(403);
        put(user(7), "/shop/closed", of("closedId", id, "text", "y")).is(403);
        send(user(7), "DELETE", "/shop/closed/" + id, null).is(403);

        get(ADMIN, "/shop/closed/" + id).is(200);
        assertThat(stored.row("closed", "closedId", id)).containsEntry("text", "x");
    }

    @Test
    @DisplayName("a row belongs to who made it, also where the owner field is not the request's to write")
    void theCreatorIsTheOwner() {
        long id = post(user(7), "/shop/note", of("text", "mine", "writerId", 8)).is(200).id("noteId");
        assertThat(((Number) stored.row("note", "noteId", id).get("writerId")).longValue()).isEqualTo(7L);

        get(user(7), "/shop/note/" + id).is(200);
        put(user(7), "/shop/note", of("noteId", id, "text", "changed")).is(200);
        assertThat(post(user(7), "/shop/note/search", of()).is(200).text()).contains("changed");

        get(user(8), "/shop/note/" + id).is(404);
        put(user(8), "/shop/note", of("noteId", id, "text", "taken")).is(404);
        send(user(8), "DELETE", "/shop/note/" + id, null).is(404);
        assertThat(post(user(8), "/shop/note/search", of()).is(200).text()).doesNotContain("changed");
        assertThat(stored.row("note", "noteId", id)).containsEntry("text", "changed");
    }

    @Test
    @DisplayName("a row keyed by its owner is made by whoever is signed in, and a visitor has no key to give it")
    void aVisitorMakesNoRowKeyedByItsOwner() {
        assertThat(post(VISITOR, "/shop/profile", of("holder", 7, "text", "x")).is(401).text()).contains("not-signed-in");
        post(VISITOR, "/shop/profile", of("text", "x")).is(401);

        post(user(7), "/shop/profile", of("holder", 8, "text", "mine")).is(200);
        assertThat(stored.row("profile", "holder", 7L)).containsEntry("text", "mine");
        assertThat(get(VISITOR, "/shop/profile/7").is(200).text()).contains("mine");
    }

    @Test
    @DisplayName("a guarded field the DTO leaves out is no request's to write, and the row is still its maker's")
    void whatTheDtoLeavesOutIsNotWritten() {
        long id = post(user(7), "/shop/locker", of("label", "a", "pin", "1234", "grade", "GOLD", "holder", 8)).is(200).id("lockerId");
        put(user(7), "/shop/locker", of("lockerId", id, "label", "b", "pin", "1234", "grade", "GOLD", "holder", 8)).is(200);

        Map<String, Object> row = stored.row("locker", "lockerId", id);
        assertThat(row).containsEntry("label", "b").containsEntry("grade", "BASIC");
        assertThat(row.get("pin")).isNull();
        assertThat(((Number) row.get("holder")).longValue()).isEqualTo(7L);
        assertThat(get(user(7), "/shop/locker/" + id).is(200).text()).doesNotContain("BASIC", "holder");
        get(user(8), "/shop/locker/" + id).is(404);
    }

    @Test
    @DisplayName("a relation of @access(admin) points where the administrator says, whatever anyone else sends")
    void aGuardedRelationIsTheAdministrators() {
        long mine = post(VISITOR, "/shop/goods", of("name", "mine")).is(200).id("goodsId");
        long theirs = post(VISITOR, "/shop/goods", of("name", "theirs")).is(200).id("goodsId");

        long id = post(user(7), "/shop/booth", of("name", "a", goodsRef(), mine, "goods", of("goodsId", mine))).is(200).id("boothId");
        assertThat(get(ADMIN, "/shop/booth/" + id).is(200).at(goodsRef()).isNumber()).isFalse();

        put(ADMIN, "/shop/booth", of("boothId", id, goodsRef(), theirs)).is(200);
        assertThat(get(ADMIN, "/shop/booth/" + id).at(goodsRef()).asLong()).isEqualTo(theirs);

        put(user(7), "/shop/booth", of("boothId", id, "name", "b", goodsRef(), mine, "goods", of("goodsId", mine))).is(200);
        Answer read = get(ADMIN, "/shop/booth/" + id).is(200);
        assertThat(read.at("name").asText()).isEqualTo("b");
        assertThat(read.at(goodsRef()).asLong()).isEqualTo(theirs);
    }

    @Test
    @DisplayName("so does one a field of the row says (@joinBy), also while it points at nothing")
    void aGuardedRelationSaidByAField() {
        long mine = post(VISITOR, "/shop/goods", of("name", "mine")).is(200).id("goodsId");
        long theirs = post(VISITOR, "/shop/goods", of("name", "theirs")).is(200).id("goodsId");

        long id = post(user(7), "/shop/stall", of("name", "a", "goodsNo", mine)).is(200).id("stallId");
        put(user(7), "/shop/stall", of("stallId", id, "name", "b", "goodsNo", mine)).is(200);
        assertThat(stored.row("stall", "stallId", id).get("goodsNo")).isNull();

        put(ADMIN, "/shop/stall", of("stallId", id, "goodsNo", theirs)).is(200);
        put(user(7), "/shop/stall", of("stallId", id, "name", "c", "goodsNo", mine)).is(200);
        Map<String, Object> row = stored.row("stall", "stallId", id);
        assertThat(row).containsEntry("name", "c");
        assertThat(((Number) row.get("goodsNo")).longValue()).isEqualTo(theirs);
    }

    @Test
    @DisplayName("a @readonly relation points where the server says: no request sets it, the administrator's neither")
    void aReadonlyRelationIsTheServers() {
        long goods = post(VISITOR, "/shop/goods", of("name", "made")).is(200).id("goodsId");
        Map<String, Object> maker = of("name", "a", "makerGoodsId", goods, "makerId", goods, "maker", of("goodsId", goods));

        long id = post(ADMIN, "/shop/booth", maker).is(200).id("boothId");
        maker.put("boothId", id);
        put(ADMIN, "/shop/booth", maker).is(200);

        Answer read = get(ADMIN, "/shop/booth/" + id).is(200);
        assertThat(read.at("makerGoodsId").isNumber()).as(read.text()).isFalse();
        assertThat(read.at("maker").path("name").asText("")).as(read.text()).isEmpty();
    }

    @Test
    @DisplayName("a key the client makes up for a generated key is not used")
    void aGeneratedKeyIsTheServers() {
        Answer created = post(user(7), "/shop/note", of("noteId", 987654, "text", "with a key")).is(200);

        assertThat(created.id("noteId")).isNotEqualTo(987654L);
        assertThat(stored.row("note", "noteId", 987654L)).isNull();
    }

    @Test
    @DisplayName("a role is the administrator's to give, and a password is hashed, also where the entity inherits them")
    void inheritedFieldsAreGuarded() {
        long id = post(VISITOR, "/account/clerk", of("name", "park", "password", "pw-12345", "role", "ADMIN")).is(200).id("clerkId");
        Map<String, Object> row = stored.row("clerk", "clerkId", id);
        assertThat(row.get("password")).isNotNull().isNotEqualTo("pw-12345");
        assertThat(row.get("role")).isNotEqualTo("ADMIN");

        Answer update = put(user(id), "/account/clerk", of("clerkId", id, "name", "park", "role", "ADMIN"));
        assertThat(update.status()).as(update.text()).isLessThan(500);
        assertThat(stored.row("clerk", "clerkId", id).get("role")).isNotEqualTo("ADMIN");

        put(ADMIN, "/account/clerk", of("clerkId", id, "role", "MANAGER")).is(200);
        assertThat(stored.row("clerk", "clerkId", id)).containsEntry("role", "MANAGER");
        assertThat(stored.row("clerk", "clerkId", id)).containsEntry("password", row.get("password"));
    }
}
