package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The parts of a value object: what each says holds in every place it is embedded, and an update keeps what it was not sent. */
class ValueObjectPartsTest extends Behavior {

    /** A number no other test of the run has taken. */
    private static String no(String of) {
        return of + Long.toString(System.nanoTime(), 36);
    }

    private static Map<String, Object> turn(String no) {
        return of(
                "turnNo",
                no,
                "memo",
                "m",
                "size",
                3,
                "heldAt",
                "2026-12-25 10:11:12",
                "tel",
                "010-1234-5678",
                "hush",
                "s-" + no);
    }

    private long shift(String day, String night) {
        return post(
                        VISITOR,
                        "/shop/shift",
                        of("name", "first", "phone", "010-9999-8888", "day", turn(day), "night", turn(night)))
                .is(200)
                .id("shiftId");
    }

    private Answer refused(Map<String, Object> day) {
        return post(VISITOR, "/shop/shift", of("name", "refused", "day", day)).is(400);
    }

    @Test
    @DisplayName("@unique: a number is taken once in each place, and may be the same in two")
    void uniqueInEachPlace() {
        stored.makeIndexes("shift");
        String no = no("D");
        shift(no, no);

        assertThat(post(VISITOR, "/shop/shift", of("name", "same", "day", turn(no)))
                        .is(409)
                        .at("code")
                        .asText())
                .isEqualTo("unique");
        assertThat(post(VISITOR, "/shop/shift", of("name", "same", "night", turn(no)))
                        .is(409)
                        .at("code")
                        .asText())
                .isEqualTo("unique");
        // Rows without the value, any number of them.
        post(VISITOR, "/shop/shift", of("name", "none")).is(200);
        post(VISITOR, "/shop/shift", of("name", "none")).is(200);
    }

    @Test
    @DisplayName("a datetime has the form of the row's own, in a request and in an answer")
    void aDatetimeOfAValue() {
        String no = no("T");
        Answer created = post(
                        VISITOR, "/shop/shift", of("name", "clock", "startAt", "2026-12-25 08:00:00", "day", turn(no)))
                .is(200);

        Answer read = get(VISITOR, "/shop/shift/" + created.id("shiftId")).is(200);
        assertThat(read.at("startAt").asText()).isEqualTo("2026-12-25 08:00:00");
        assertThat(read.at("day").path("heldAt").asText()).isEqualTo("2026-12-25 10:11:12");

        Map<String, Object> other = turn(no("T"));
        other.put("heldAt", "2026-12-25T10:11:12");
        assertThat(refused(other).text()).contains("day.heldAt");
    }

    @Test
    @DisplayName(
            "the parts of an @abstract class above are checked as the value's own, and a row without the value is stored")
    void thePartsOfTheClassAbove() {
        Map<String, Object> none = turn(no("M"));
        none.remove("memo");
        assertThat(refused(none).text()).contains("day.memo");
        Map<String, Object> large = turn(no("M"));
        large.put("memo", "m".repeat(31));
        large.put("size", 10);
        assertThat(refused(large).text()).contains("day.memo").contains("day.size");

        post(VISITOR, "/shop/shift", of("name", "bare")).is(200);
    }

    @Test
    @DisplayName("@transient: the request brings it, and no row has it")
    void aFieldInNoRow() {
        long id = post(VISITOR, "/shop/shift", of("name", "once", "coupon", "C1"))
                .is(200)
                .id("shiftId");

        assertThat(get(VISITOR, "/shop/shift/" + id).is(200).at("coupon").isTextual())
                .isFalse();
        assertThat(stored.row("shift", "shiftId", id)).doesNotContainKey("coupon");
    }

    @Test
    @DisplayName(
            "a row read and sent back as it was read is stored as before: masked, write-only and server-set parts too")
    void sentBackAsRead() {
        long id = shift(no("A"), no("B"));
        stored.set("shift", "shiftId", id, "day.rank", "gold");
        stored.set("shift", "shiftId", id, "night.rank", "tin");
        Map<String, Object> before = stored.row("shift", "shiftId", id);

        Answer read = get(VISITOR, "/shop/shift/" + id).is(200);
        assertThat(read.at("phone").asText()).isEqualTo("010-****-8888");
        assertThat(read.at("day").path("tel").asText()).isEqualTo("010-****-5678");
        assertThat(read.at("day").path("rank").asText()).isEqualTo("gold");
        assertThat(read.text()).doesNotContain("s-A").doesNotContain("hush");
        put(VISITOR, "/shop/shift", sentBack(read, "name", "first")).is(200);
        assertThat(stored.row("shift", "shiftId", id)).isEqualTo(before);
        put(VISITOR, "/shop/shift/batch", list(sentBack(read, "name", "first"))).is(200);
        assertThat(stored.row("shift", "shiftId", id)).isEqualTo(before);

        // Any other text is written, and nothing else moves.
        put(VISITOR, "/shop/shift", sentBack(read, "phone", "02-111-2222")).is(200);
        Map<String, Object> after = new LinkedHashMap<>(before);
        after.put("phone", "02-111-2222");
        assertThat(stored.row("shift", "shiftId", id)).isEqualTo(after);
    }

    private long trunk(String no) {
        return post(
                        VISITOR,
                        "/shop/trunk",
                        of(
                                "name",
                                "c",
                                "box",
                                of("title", "t", "turn", turn(no)),
                                "tags",
                                list(tag("a", 1), tag("b", 2), tag("c", 3))))
                .is(200)
                .id("trunkId");
    }

    private static Map<String, Object> tag(String word, int n) {
        return of("word", word, "tel", "010-111" + n + "-4444", "hush", "t" + n);
    }

    @Test
    @DisplayName("the same one step further in, and in the entries of a list")
    void sentBackAsReadFromFurtherIn() {
        valuesHoldValues();
        long id = trunk(no("C"));
        stored.set("trunk", "trunkId", id, "box.turn.rank", "gold");
        Map<String, Object> before = stored.row("trunk", "trunkId", id);
        List<Map<String, Object>> tags = stored.valuesOf("trunk", "trunkId", id, "tags");

        Answer read = get(VISITOR, "/shop/trunk/" + id).is(200);
        assertThat(read.at("box").path("turn").path("tel").asText()).isEqualTo("010-****-5678");
        assertThat(read.at("tags")).hasSize(3);
        assertThat(read.at("tags").get(0).path("tel").asText()).isEqualTo("010-****-4444");
        put(VISITOR, "/shop/trunk", sentBack(read, "name", "c")).is(200);

        assertThat(stored.row("trunk", "trunkId", id)).isEqualTo(before);
        assertThat(stored.valuesOf("trunk", "trunkId", id, "tags")).containsExactlyInAnyOrderElementsOf(tags);

        // The second entry taken out: the third keeps its own number, though all three are masked alike.
        List<Object> left = new ArrayList<>();
        for (JsonNode entry : read.at("tags")) if (!entry.path("word").asText().equals("b")) left.add(entry);
        put(VISITOR, "/shop/trunk", sentBack(read, "tags", left)).is(200);
        assertThat(stored.valuesOf("trunk", "trunkId", id, "tags"))
                .extracting(t -> t.get("word") + " " + t.get("tel") + " " + t.get("hush"))
                .containsExactlyInAnyOrder("a 010-1111-4444 t1", "c 010-1113-4444 t3");
    }

    @Test
    @DisplayName("@unique in a list of values: a code is taken once among the entries of all rows")
    void uniqueInAList() {
        valuesHoldValues();
        stored.makeIndexes("trunk");
        String code = no("G");
        post(VISITOR, "/shop/trunk", of("name", "one", "tags", list(of("word", "a", "code", code), of("word", "none"))))
                .is(200);

        Answer taken = post(VISITOR, "/shop/trunk", of("name", "two", "tags", list(of("word", "b", "code", code))))
                .is(409);
        assertThat(taken.at("code").asText()).isEqualTo("unique");
        // Entries without a code, an empty list and none, any number of them.
        for (int i = 0; i < 2; i++) {
            post(VISITOR, "/shop/trunk", of("name", "free", "tags", list(of("word", "c"), of("word", "d"))))
                    .is(200);
            post(VISITOR, "/shop/trunk", of("name", "empty", "tags", list())).is(200);
            post(VISITOR, "/shop/trunk", of("name", "bare")).is(200);
        }
    }

    @Test
    @DisplayName("a value that may refer to a row is stored without one: on the generated DDL its key has the prefix")
    void aRelationInAValue() {
        valuesHoldValues();
        Answer created = post(VISITOR, "/shop/trunk", of("name", "k", "care", of("level", "high")))
                .is(200);
        // Layered JPA holds a value as its DTO alone, and this one has none.
        if (LAYERED && "jpa".equals(STORE)) return;
        assertThat(get(VISITOR, "/shop/trunk/" + created.id("trunkId"))
                        .is(200)
                        .at("care")
                        .path("level")
                        .asText())
                .isEqualTo("high");
    }

    @Test
    @DisplayName("fields called as the generated code calls something of its own are stored, searched and found")
    void fieldsNamedAsTheCode() {
        String[] names = {
            "q",
            "r",
            "c",
            "p",
            "sp",
            "searchDTO",
            "dto",
            "entity",
            "helper",
            "found",
            "root",
            "query",
            "from",
            "behavior",
            "org",
            "java",
            "io"
        };
        String mine = no("n");
        Map<String, Object> sign = of();
        for (String name : names) sign.put(name, mine.substring(mine.length() - 8) + name.charAt(0));
        long id = post(VISITOR, "/shop/sign", sign).is(200).id("signId");
        post(VISITOR, "/shop/sign", of("q", "other", "root", "other")).is(200);

        Answer read = get(VISITOR, "/shop/sign/" + id).is(200);
        for (String name : names) {
            assertThat(read.at(name).asText()).as(name).isEqualTo(sign.get(name));
            Answer found =
                    post(VISITOR, "/shop/sign/search", of(name, sign.get(name))).is(200);
            assertThat(found.at("content")).as(name + ": " + found.text()).hasSize(1);
            assertThat(found.at("content").get(0).path("signId").asLong())
                    .as(name)
                    .isEqualTo(id);
        }
    }
}
