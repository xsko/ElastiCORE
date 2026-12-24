package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What an answer may hold: masked, hidden and guarded values, whichever way they are asked for. */
class ExposureTest extends Behavior {

    private static final String TEL = "010-1234-5678";
    private static final String SHOWN = "010-****-5678";

    private long goods(String name, String tel) {
        return post(VISITOR, "/shop/goods", of("name", name, "tel", tel)).is(200).id("goodsId");
    }

    @Test
    @DisplayName("a masked field is masked in a read, a search, what a write answers, and GraphQL")
    void aMaskHoldsOnEveryWayOut() {
        Answer created = post(VISITOR, "/shop/goods", of("name", "masked", "tel", TEL)).is(200);
        long id = created.id("goodsId");

        assertThat(created.at("tel").asText()).isEqualTo(SHOWN);
        assertThat(get(VISITOR, "/shop/goods/" + id).at("tel").asText()).isEqualTo(SHOWN);
        assertThat(post(VISITOR, "/shop/goods/search", of("name", "masked")).text()).contains(SHOWN).doesNotContain(TEL);
        assertThat(put(VISITOR, "/shop/goods", of("goodsId", id, "name", "masked")).is(200).at("tel").asText()).isEqualTo(SHOWN);
        assertThat(graphQl(VISITOR, "{ goods(goodsId: " + id + ") { tel } }").at("/goods/tel").asText()).isEqualTo(SHOWN);
        assertThat(graphQl(VISITOR, "{ goodses(search: {name: \"masked\"}) { content { tel } } }").toString()).doesNotContain(TEL);
    }

    @Test
    @DisplayName("a masked part of a value object is masked too, and one sent back as shown keeps the stored text")
    void aMaskHoldsInAValueObject() {
        Answer created = post(VISITOR, "/shop/order", of("memo", "home", "home", of("city", "Seoul", "tel", TEL))).is(200);
        long id = created.id("orderId");
        assertThat(created.text()).doesNotContain(TEL);
        Answer read = get(VISITOR, "/shop/order/" + id).is(200);
        assertThat(read.text()).doesNotContain(TEL);

        put(VISITOR, "/shop/order", sentBack(read, "memo", "changed")).is(200);

        assertThat(storedTelOf(id)).isEqualTo(created.body().has("home") ? TEL : null);
        if (!read.body().has("home")) return; // layered JPA: the DTO does not carry the value object (env guide)
        assertThat(read.at("home").path("tel").asText()).isEqualTo(SHOWN);
        assertThat(graphQl(VISITOR, "{ order(orderId: " + id + ") { home { city tel } } }").at("/order/home/tel").asText()).isEqualTo(SHOWN);
    }

    @Test
    @DisplayName("a mask holds for a field the DTO writes again, and the text sent back as shown is kept")
    void aMaskHoldsForAFieldWrittenAgain() {
        Answer created = post(user(7), "/shop/locker", of("label", "masked", "tel", TEL)).is(200);
        long id = created.id("lockerId");
        assertThat(created.at("tel").asText()).isEqualTo(SHOWN);
        Answer read = get(user(7), "/shop/locker/" + id).is(200);
        assertThat(read.at("tel").asText()).isEqualTo(SHOWN);
        assertThat(graphQl(user(7), "{ locker(lockerId: " + id + ") { tel } }").at("/locker/tel").asText()).isEqualTo(SHOWN);
        assertThat(post(user(7), "/shop/locker/search", of("tel", "010-1234%")).is(200).at("content")).isEmpty();

        put(user(7), "/shop/locker", sentBack(read, "label", "changed")).is(200);
        assertThat(stored.row("locker", "lockerId", id)).containsEntry("label", "changed").containsEntry("tel", TEL);
    }

    @Test
    @DisplayName("a field the DTO writes again arrives, also where the entity leaves it out of the JSON")
    void aFieldWrittenAgainArrives() {
        long id = post(user(7), "/shop/locker", of("label", "memo", "memo", "kept")).is(200).id("lockerId");
        assertThat(stored.row("locker", "lockerId", id)).containsEntry("memo", "kept");
        post(user(7), "/shop/locker", of("label", "memo", "memo", "k")).is(400);
    }

    private Object storedTelOf(long orderId) {
        Map<String, Object> row = stored.row("orders", "orderId", orderId);
        Object home = row.get("home");
        return home instanceof Map ? ((Map<?, ?>) home).get("tel") : row.get("tel");
    }

    @Test
    @DisplayName("a masked number is not found by its first digits; the whole number still finds its row")
    void aMaskedFieldIsNotSearchedByPattern() {
        String tel = "010-7421-" + (1000 + (int) (System.nanoTime() % 9000));
        goods("searched", tel);

        for (String pattern : new String[] {"010-7421%", "%" + tel.substring(9), "%7421%"}) {
            assertThat(post(VISITOR, "/shop/goods/search", of("tel", pattern)).at("content")).as(pattern).isEmpty();
        }
        assertThat(post(VISITOR, "/shop/goods/search", of("tel", tel)).at("content")).hasSize(1);
    }

    @Test
    @DisplayName("a password and a write-only field are in no answer, also where the DTO writes the field again")
    void whatIsWriteOnlyIsNotAnswered() {
        Answer created = post(VISITOR, "/account/member", of("name", "kim", "secret", "pw-12345", "cardNo", "4111-1111", "email", "a@b.c")).is(200);
        long id = created.id("memberId");
        Object hash = stored.row("member", "memberId", id).get("secret");
        assertThat(hash).isNotNull().isNotEqualTo("pw-12345");
        assertThat(stored.row("member", "memberId", id).get("cardNo")).isEqualTo("4111-1111");

        Caller owner = user(id);
        for (Answer answer : new Answer[] {
            created,
            get(owner, "/account/member/" + id).is(200),
            post(owner, "/account/member/search", of("name", "kim")).is(200),
            put(owner, "/account/member", of("memberId", id, "name", "kim2")).is(200)
        }) {
            assertThat(answer.text()).doesNotContain(hash.toString(), "pw-12345", "4111-1111");
        }
        assertThat(stored.row("member", "memberId", id).get("secret")).as("an update without it keeps it").isEqualTo(hash);

        put(owner, "/account/member", of("memberId", id, "secret", "pw-67890")).is(200);
        assertThat(stored.row("member", "memberId", id).get("secret")).as("and one with it changes it, hashed").isNotIn(hash, "pw-67890");
    }

    @Test
    @DisplayName("rows only a manager reads are in no list of a row everyone reads")
    void aGuardedRowIsNotCarriedInAList() {
        String secret = "margin " + System.nanoTime();
        long board = post(VISITOR, "/shop/board", of("title", "board")).is(200).id("boardId");
        post(VISITOR, "/shop/report", of("text", secret, "boardBoardId", board, "boardId", board));
        get(VISITOR, "/shop/report/1").refused();

        assertThat(get(VISITOR, "/shop/board/" + board).is(200).text()).doesNotContain(secret);
        assertThat(post(VISITOR, "/shop/board/search", of("title", "board")).is(200).text()).doesNotContain(secret);
        assertThat(put(VISITOR, "/shop/board", of("boardId", board, "title", "again")).is(200).text()).doesNotContain(secret);
    }

    @Test
    @DisplayName("nor is the row of another domain that only its owner reads")
    void aGuardedRowOfAnotherDomainIsNotCarried() {
        String email = "e" + System.nanoTime() + "@b.c";
        long member = post(VISITOR, "/account/member", of("name", "lee", "secret", "pw-12345", "email", email)).is(200).id("memberId");
        Answer created = post(user(900), "/shop/ticket", of("title", "t", "memberMemberId", member, "memberId", member)).is(200);
        long id = created.id("ticketId");

        assertThat(created.text()).doesNotContain(email);
        assertThat(get(user(901), "/shop/ticket/" + id).is(200).text()).doesNotContain(email);
        assertThat(post(user(901), "/shop/ticket/search", of()).is(200).text()).doesNotContain(email);
    }

    @Test
    @DisplayName("@view: a field for the create only is taken there and shown nowhere")
    void aViewHidesWhatItLeavesOut() {
        Answer created = post(VISITOR, "/shop/badge", of("label", "b", "pin", "pin-1", "code", "code-1", "issued", "client-1")).is(200);
        long id = created.id("badgeId");
        assertThat(stored.row("badge", "badgeId", id)).containsEntry("pin", "pin-1").containsEntry("code", "code-1");
        assertThat(stored.row("badge", "badgeId", id).get("issued")).as("a field for reading only is not the request's").isNull();

        put(VISITOR, "/shop/badge", of("badgeId", id, "pin", "pin-2", "code", "code-2")).is(200);
        assertThat(stored.row("badge", "badgeId", id)).containsEntry("pin", "pin-1").containsEntry("code", "code-2");

        for (Answer answer : new Answer[] {
            created, get(VISITOR, "/shop/badge/" + id).is(200), post(VISITOR, "/shop/badge/search", of("label", "b")).is(200)
        }) {
            assertThat(answer.text()).contains("label").doesNotContain("pin-1", "code-1", "code-2");
        }
        JsonNode page = post(VISITOR, "/shop/badge/search", of("label", "b")).body();
        assertThat(page.path("content")).as("the page itself is still there").isNotEmpty();
    }

    @Test
    @DisplayName("@view: what an update does not read it leaves alone, a number and a field that is cleared by nothing too")
    void anUpdateKeepsWhatItDoesNotRead() {
        long id = post(VISITOR, "/shop/badge", of("label", "b", "size", 7, "owner", "kim")).is(200).id("badgeId");

        for (Map<String, Object> request : List.of(
                of("badgeId", id, "label", "b2"), of("badgeId", id, "label", "b3", "size", 9, "owner", "lee"))) {
            Answer updated = put(VISITOR, "/shop/badge", request).is(200);
            assertThat(updated.at("size").asInt()).as(updated.text()).isEqualTo(7);
            assertThat(updated.at("owner").asText()).as(updated.text()).isEqualTo("kim");
        }
        graphQl(VISITOR, "mutation { updateBadge(input: {badgeId: " + id + ", size: 9, owner: \"lee\"}) { badgeId } }");
        Answer read = get(VISITOR, "/shop/badge/" + id).is(200);
        assertThat(read.at("size").asInt()).as(read.text()).isEqualTo(7);
        assertThat(read.at("owner").asText()).as(read.text()).isEqualTo("kim");
        // One a create is not given starts as a number does.
        assertThat(post(VISITOR, "/shop/badge", of("label", "b")).is(200).at("size").asText()).isEqualTo("0");
    }

    @Test
    @DisplayName("@view: a full update is asked for the required fields it reads, and for no other")
    void aFullUpdateIsNotAskedForWhatItDoesNotRead() {
        long id = post(VISITOR, "/shop/pass", of("name", "p", "pin", "P-1")).is(200).id("passId");

        put(VISITOR, "/shop/pass", of("passId", id, "name", "p2")).is(200);
        put(VISITOR, "/shop/pass", of("passId", id, "name", "p3", "pin", "P-2")).is(200);
        assertThat(stored.row("pass", "passId", id)).containsEntry("name", "p3").containsEntry("pin", "P-1");

        Answer refused = put(VISITOR, "/shop/pass", of("passId", id, "pin", "P-2")).is(400);
        assertThat(refused.text()).contains("name").doesNotContain("pin");
        post(VISITOR, "/shop/pass", of("name", "p")).is(400);
    }

    @Test
    @DisplayName("@view: a member an update adds is read as a create reads it, one that stands as an update does")
    void aMemberAnUpdateAddsIsANewOne() {
        membersAreWritten();
        Answer created = post(VISITOR, "/shop/kit", of("name", "k", "parts", list(part("a", "S-1", 1)))).is(200);
        long id = created.id("kitId");
        JsonNode first = created.at("parts").get(0);
        assertThat(first.path("checked").asText("")).as(created.text()).isEmpty();
        long standing = first.path("partId").asLong();

        Map<String, Object> changed = part("a2", "S-9", 9);
        changed.put("partId", standing);
        // The last names a part this kit has not: it is a new one, whatever key it says.
        Map<String, Object> unknown = part("c", "S-3", 3);
        unknown.put("partId", standing + 1_000_000);
        put(VISITOR, "/shop/kit", of("kitId", id, "parts", list(changed, part("b", "S-2", 2), unknown))).is(200);

        Map<String, String> parts = new java.util.TreeMap<>();
        for (JsonNode p : get(VISITOR, "/shop/kit/" + id).is(200).at("parts")) {
            parts.put(p.path("label").asText(), p.path("serialNo").asText() + " " + p.path("checked").asText("") + " " + p.path("turns").asText());
        }
        assertThat(parts).isEqualTo(Map.of("a2", "S-1 by me 1", "b", "S-2  2", "c", "S-3  3"));

        // And it is asked for what a create is asked for.
        Answer refused = put(VISITOR, "/shop/kit", of("kitId", id, "parts", list(of("label", "d")))).is(400);
        assertThat(refused.text()).contains("serialNo");
    }

    private static Map<String, Object> part(String label, String serialNo, int turns) {
        return of("label", label, "serialNo", serialNo, "checked", "by me", "turns", turns);
    }
}
