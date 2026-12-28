package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What a create, an update and a command answer is what the next read says of the row, field by field (filing.yml). */
class AnswerOfAWriteTest extends Behavior {

    private static final String FILING = "/shop/filing";

    private long goods(String name) {
        return post(VISITOR, "/shop/goods", of("name", name)).is(200).id("goodsId");
    }

    /** The answer, once the next read has said the same. */
    private Answer asStored(Answer written) {
        Answer read = get(ADMIN, FILING + "/" + written.is(200).id("filingId")).is(200);
        assertThat(written.body())
                .as(written.text() + "\nand the read says " + read.text())
                .isEqualTo(read.body());
        return read;
    }

    @Test
    @DisplayName("a create, updates, a row sent back and a move answer the row as stored")
    void everyWrite() {
        Map<String, Object> filing = of("title", "made", "price", 2, "rate", 1.5, "fixed", "first", "hidden", "h");
        filing.putAll(
                of("lead", "kim", "phone", "010-1234-5678", "heldOn", "2020-01-01", "stage", "FLD", "version", 7));
        filing.put(goodsRef(), goods("one"));
        if (membersWritten()) filing.put("parts", list(of("share", 1, "fixed", "first")));
        long id = asStored(post(ADMIN, FILING, filing)).id("filingId");

        Map<String, Object> change = of("filingId", id, "title", "changed", "price", 3, "rate", 2, "fixed", "other");
        change.putAll(of("lead", "lee", "phone", "010-9999-8888", "heldOn", "2021-01-01", "stage", "FLD"));
        // A reference of a root with a behaviour class is given when it is made.
        if (LAYERED) change.put(goodsRef(), goods("two"));
        Answer read = asStored(put(VISITOR, FILING, change));
        assertThat(read.at("title").asText()).isEqualTo("changed");
        assertThat(read.at("fixed").asText()).isEqualTo("first");

        // The answer is what the next update may start from: its version is the row's.
        read = asStored(put(
                VISITOR, FILING, sentBack(put(VISITOR, FILING, sentBack(read, "title", "again")), "title", "back")));
        assertThat(read.at("title").asText()).isEqualTo("back");

        put(VISITOR, FILING + "/batch", list(sentBack(read, "title", "in a batch")))
                .is(200);
        assertThat(get(ADMIN, FILING + "/" + id).at("title").asText()).isEqualTo("in a batch");

        read = asStored(post(ADMIN, FILING + "/" + id + "/file", of()));
        assertThat(read.at("stage").asText()).isEqualTo("FLD");
    }

    @Test
    @DisplayName("an update that does not say which row it is for is a 400 that names the key, in a batch too")
    void withoutAKey() {
        long id = post(ADMIN, FILING, of("title", "stays")).is(200).id("filingId");
        Map<String, Object> noKey = new LinkedHashMap<>(of("filingId", null, "title", "x"));
        for (Answer refused : new Answer[] {
            put(ADMIN, FILING, of("title", "x")),
            put(ADMIN, FILING, noKey),
            put(ADMIN, FILING + "/batch", list(of("filingId", id, "title", "x"), of("title", "x"))),
        }) {
            assertThat(refused.is(400).at("code").asText()).isEqualTo("key.required");
            assertThat(refused.at("detail").asText()).contains("filingId");
        }
        // A batch over MongoDB is its documents one by one (env guide): the first is written before the second is
        // refused.
        assertThat(get(ADMIN, FILING + "/" + id).at("title").asText()).isEqualTo("mongo".equals(STORE) ? "x" : "stays");
    }

    @Test
    @DisplayName("a null among the rows of a batch is a 400 that says which, and no row is changed")
    void aRowThatIsNone() {
        long id = post(ADMIN, FILING, of("title", "stays")).is(200).id("filingId");
        Answer refused = put(ADMIN, FILING + "/batch", list(of("filingId", id, "title", "x"), null))
                .is(400);
        assertThat(refused.at("code").asText()).isEqualTo("row.required");
        assertThat(refused.at("detail").asText()).contains("Row 2");
        assertThat(get(ADMIN, FILING + "/" + id).at("title").asText()).isEqualTo("stays");
    }
}
