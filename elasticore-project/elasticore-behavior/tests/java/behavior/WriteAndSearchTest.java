package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Plain writes and searches: what an update leaves alone, what a create fills in, which days a range holds. */
class WriteAndSearchTest extends Behavior {

    private static int stock(Map<String, Object> goods) {
        return ((Number) goods.get("stock")).intValue();
    }

    @Test
    @DisplayName("a create that leaves a field with @default out stores the default, a required one too")
    void aCreateTakesTheDefault() {
        Answer created = post(VISITOR, "/shop/goods", of("name", "defaults")).is(200);

        assertThat(created.at("stock").asInt()).isEqualTo(5);
        assertThat(created.at("active").asBoolean()).isTrue();
        Map<String, Object> row = stored.row("goods", "goodsId", created.id("goodsId"));
        assertThat(stock(row)).isEqualTo(5);
        assertThat(row).containsEntry("active", true);
    }

    @Test
    @DisplayName("an update that leaves such a field out keeps what is stored")
    void anUpdateDoesNotTakeTheDefault() {
        long id = post(VISITOR, "/shop/goods", of("name", "kept", "stock", 40, "active", false)).is(200).id("goodsId");

        Answer updated = put(VISITOR, "/shop/goods", of("goodsId", id, "name", "renamed")).is(200);

        assertThat(updated.at("stock").asInt()).isEqualTo(40);
        Map<String, Object> row = stored.row("goods", "goodsId", id);
        assertThat(stock(row)).isEqualTo(40);
        assertThat(row).containsEntry("active", false).containsEntry("name", "renamed");

        put(VISITOR, "/shop/goods/batch", list(of("goodsId", id, "name", "in a batch"))).is(200);
        assertThat(stock(stored.row("goods", "goodsId", id))).isEqualTo(40);
        graphQl(VISITOR, "mutation { updateGoods(input: {goodsId: " + id + ", name: \"by GraphQL\"}) { goodsId } }");
        assertThat(stock(stored.row("goods", "goodsId", id))).isEqualTo(40);
    }

    @Test
    @DisplayName("a write that read an older version is refused")
    void aStaleVersionIsRefused() {
        long id = post(VISITOR, "/shop/goods", of("name", "v")).is(200).id("goodsId");
        Answer read = get(VISITOR, "/shop/goods/" + id).is(200);

        put(VISITOR, "/shop/goods", sentBack(read, "name", "first")).is(200);
        put(VISITOR, "/shop/goods", sentBack(read, "name", "second")).is(409);

        assertThat(stored.row("goods", "goodsId", id)).containsEntry("name", "first");
    }

    @Test
    @DisplayName("a range of dates holds its first and its last day, and no other")
    void aRangeOfDates() {
        String name = "sold " + System.nanoTime();
        for (String day : new String[] {"2025-12-31", "2026-01-01", "2026-01-31", "2026-02-01"}) {
            post(VISITOR, "/shop/goods", of("name", name, "soldOn", day)).is(200);
        }

        assertThat(found(of("name", name, "soldOnFrom", "2026-01-01", "soldOnTo", "2026-01-31"), "soldOn"))
                .containsExactlyInAnyOrder("2026-01-01", "2026-01-31");
        assertThat(found(of("name", name, "soldOnFrom", "2026-01-31"), "soldOn"))
                .containsExactlyInAnyOrder("2026-01-31", "2026-02-01");
        assertThat(found(of("name", name, "soldOnTo", "2026-01-31"), "soldOn"))
                .containsExactlyInAnyOrder("2025-12-31", "2026-01-01", "2026-01-31");
    }

    private List<String> found(Map<String, Object> search, String field) {
        List<String> out = new ArrayList<>();
        for (JsonNode row : post(VISITOR, "/shop/goods/search", search).is(200).at("content")) out.add(row.path(field).asText());
        return out;
    }
}
