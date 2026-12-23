package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** An order and its lines, a plan and its steps: what a request may do to the members of the root it names, and to no other. */
class MembersTest extends Behavior {

    private static final String LINE_TEL = "010-5555-6666";
    private static final String LINE_TEL_SHOWN = "010-****-6666";

    @BeforeEach
    void capability() {
        membersAreWritten();
    }

    private long goods(int price) {
        return post(VISITOR, "/shop/goods", of("name", "goods", "price", price)).is(200).id("goodsId");
    }

    private Map<String, Object> line(long goodsId, int quantity) {
        return of(goodsRef(), goodsId, "quantity", quantity, "tel", LINE_TEL);
    }

    private long order(String memo, Object... lines) {
        return post(VISITOR, "/shop/order", of("memo", memo, "lines", list(lines))).is(200).id("orderId");
    }

    private Answer read(long orderId) {
        return get(VISITOR, "/shop/order/" + orderId).is(200);
    }

    private static Number number(Map<String, Object> row, String field) {
        return (Number) row.get(field);
    }

    @Test
    @DisplayName("the lines of another order are out of reach: naming one by its key does not move or change it")
    void anotherRootsMemberIsOutOfReach() {
        long goods = goods(100);
        long mine = order("mine", line(goods, 1));
        long theirs = order("theirs", line(goods, 2));
        List<Map<String, Object>> before = stored.linesOf(theirs);
        Object theirLine = before.get(0).get("lineId");

        // Refused or taken for a line of my own: the order it belongs to must not notice either way.
        put(VISITOR, "/shop/order", of("orderId", mine, "lines", list(of("lineId", theirLine, goodsRef(), goods, "quantity", 7))));

        assertThat(stored.linesOf(theirs)).isEqualTo(before);
        assertThat(stored.linesOf(mine)).extracting(l -> l.get("lineId")).doesNotContain(theirLine);
    }

    @Test
    @DisplayName("nor on a create: a new order that names an existing line gets one of its own")
    void aCreateDoesNotTakeAnotherRootsMember() {
        long goods = goods(100);
        long theirs = order("theirs", line(goods, 2));
        List<Map<String, Object>> before = stored.linesOf(theirs);

        post(VISITOR, "/shop/order", of("memo", "new", "lines",
                list(of("lineId", before.get(0).get("lineId"), goodsRef(), goods, "quantity", 7))));

        assertThat(stored.linesOf(theirs)).isEqualTo(before);
    }

    @Test
    @DisplayName("an order read, changed in one field and sent back whole keeps its lines as they are")
    void aRootSentBackWholeKeepsItsMembers() {
        long goods = goods(100);
        long id = order("before", line(goods, 3));
        List<Map<String, Object>> before = stored.linesOf(id);

        put(VISITOR, "/shop/order", sentBack(read(id), "memo", "after")).is(200);

        assertThat(read(id).at("memo").asText()).isEqualTo("after");
        List<Map<String, Object>> after = stored.linesOf(id);
        assertThat(after).hasSize(1);
        assertThat(number(after.get(0), "quantity").intValue()).isEqualTo(3);
        assertThat(after.get(0).get("tel")).as("the text shown is masked; what is stored is not").isEqualTo(LINE_TEL);
        assertThat(after.get(0).get("price")).isEqualTo(before.get(0).get("price"));
    }

    @Test
    @DisplayName("a line named by its key takes what is sent and keeps the rest")
    void aMemberIsChangedWhereItStands() {
        long goods = goods(100);
        long id = order("o", line(goods, 3));
        Object lineId = stored.linesOf(id).get(0).get("lineId");

        put(VISITOR, "/shop/order", of("orderId", id, "lines", list(of("lineId", lineId, "quantity", 4)))).is(200);

        assertThat(stored.linesOf(id)).hasSize(1);
        Map<String, Object> after = stored.linesOf(id).get(0);
        assertThat(number(after, "quantity").intValue()).isEqualTo(4);
        assertThat(after.get("tel")).as("not sent, so not changed").isEqualTo(LINE_TEL);
    }

    @Test
    @DisplayName("a masked text of a line is shown masked, and another text replaces it")
    void aMaskedMemberFieldIsStillWritable() {
        long id = order("o", line(goods(100), 1));
        assertThat(read(id).at("lines").get(0).path("tel").asText()).isEqualTo(LINE_TEL_SHOWN);
        Object lineId = stored.linesOf(id).get(0).get("lineId");

        put(VISITOR, "/shop/order", of("orderId", id, "lines", list(of("lineId", lineId, "tel", "010-9999-0000")))).is(200);

        assertThat(stored.linesOf(id).get(0).get("tel")).isEqualTo("010-9999-0000");
    }

    @Test
    @DisplayName("lines are added and left out in one request")
    void membersAreAddedAndRemoved() {
        long goods = goods(100);
        long id = order("o", line(goods, 1), line(goods, 2));
        Object second = stored.linesOf(id).get(1).get("lineId");

        put(VISITOR, "/shop/order", of("orderId", id, "lines", list(of("lineId", second, "quantity", 20), line(goods, 30)))).is(200);

        assertThat(stored.linesOf(id)).extracting(l -> number(l, "quantity").intValue()).containsExactlyInAnyOrder(20, 30);
    }

    @Test
    @DisplayName("the same line sent twice is not two")
    void aMemberNamedTwice() {
        long goods = goods(100);
        long id = order("o", line(goods, 1));
        Object lineId = stored.linesOf(id).get(0).get("lineId");

        Answer answer = put(VISITOR, "/shop/order", of("orderId", id, "lines",
                list(of("lineId", lineId, "quantity", 2), of("lineId", lineId, "quantity", 3))));

        assertThat(answer.status()).as(answer.text()).isLessThan(500);
        assertThat(stored.linesOf(id).stream().filter(l -> lineId.equals(l.get("lineId"))).count()).isLessThanOrEqualTo(1);
    }

    @Test
    @DisplayName("an empty list takes the lines away; a list that is left out or null does not")
    void anEmptyListIsAnAnswer() {
        long id = order("o", line(goods(100), 1));

        put(VISITOR, "/shop/order", of("orderId", id, "memo", "left out")).is(200);
        assertThat(stored.linesOf(id)).hasSize(1);
        put(VISITOR, "/shop/order", of("orderId", id, "lines", null)).is(200);
        assertThat(stored.linesOf(id)).hasSize(1);

        put(VISITOR, "/shop/order", of("orderId", id, "lines", list())).is(200);
        assertThat(stored.linesOf(id)).isEmpty();
        assertThat(read(id).at("lines")).isEmpty();
    }

    @Nested
    @DisplayName("@snapshot")
    class Snapshots {

        @BeforeEach
        void capability() {
            domainRulesHold();
        }

        @Test
        @DisplayName("the price a line was made at stays when the goods get dearer and the order is saved again")
        void theValueTakenStays() {
            long goods = goods(100);
            long id = order("o", line(goods, 1));
            assertThat(number(stored.linesOf(id).get(0), "price").intValue()).isEqualTo(100);
            put(VISITOR, "/shop/goods", of("goodsId", goods, "price", 999)).is(200);

            put(VISITOR, "/shop/order", sentBack(read(id), "memo", "after")).is(200);

            assertThat(number(stored.linesOf(id).get(0), "price").intValue()).isEqualTo(100);
        }

        @Test
        @DisplayName("a line turned to other goods takes their price")
        void anotherRowIsAnotherValue() {
            long id = order("o", line(goods(100), 1));
            Object lineId = stored.linesOf(id).get(0).get("lineId");

            put(VISITOR, "/shop/order", of("orderId", id, "lines", list(of("lineId", lineId, goodsRef(), goods(250), "quantity", 1)))).is(200);

            assertThat(number(stored.linesOf(id).get(0), "price").intValue()).isEqualTo(250);
        }
    }

    @Nested
    @DisplayName("members whose key the request gives")
    class AssignedKeys {

        private final String mark = Long.toString(System.nanoTime(), 36);

        private String plan(String no, String stepNo) {
            post(VISITOR, "/shop/plan", of("planNo", no + mark, "title", no, "steps", list(of("stepNo", stepNo + mark, "text", "of " + no)))).is(200);
            return no + mark;
        }

        @Test
        @DisplayName("a step of another plan is not taken over: the request is refused and nothing is written")
        void aTakenKeyIsRefused() {
            String mine = plan("A", "a1");
            String theirs = plan("B", "b1");

            Answer answer = put(VISITOR, "/shop/plan", of("planNo", mine, "title", "changed", "steps", list(of("stepNo", "b1" + mark, "text", "taken"))));

            assertThat(stored.stepsOf(theirs)).extracting(s -> s.get("text")).containsExactly("of B");
            if (!membersAreRows()) return;
            answer.is(409);
            assertThat(stored.stepsOf(mine)).extracting(s -> s.get("text")).containsExactly("of A");
            assertThat(get(VISITOR, "/shop/plan/" + mine).at("title").asText()).isEqualTo("A");
        }

        @Test
        @DisplayName("nor by a new plan")
        void aTakenKeyIsRefusedOnACreate() {
            String theirs = plan("C", "c1");

            Answer answer = post(VISITOR, "/shop/plan", of("planNo", "D" + mark, "steps", list(of("stepNo", "c1" + mark, "text", "taken"))));

            assertThat(stored.stepsOf(theirs)).extracting(s -> s.get("text")).containsExactly("of C");
            if (!membersAreRows()) return;
            answer.is(409);
            get(VISITOR, "/shop/plan/D" + mark).is(404);
        }

        @Test
        @DisplayName("a step of its own is changed, a new key is a new step")
        void itsOwnAndNew() {
            String id = plan("E", "e1");

            put(VISITOR, "/shop/plan", of("planNo", id, "steps",
                    list(of("stepNo", "e1" + mark, "text", "changed"), of("stepNo", "e2" + mark, "text", "new")))).is(200);

            assertThat(stored.stepsOf(id)).extracting(s -> s.get("text")).containsExactly("changed", "new");
        }
    }
}
