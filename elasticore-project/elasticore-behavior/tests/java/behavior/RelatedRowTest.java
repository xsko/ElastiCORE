package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Fields of a related row in a DTO: shown, and written only where the row's own API takes them. */
class RelatedRowTest extends Behavior {

    /** The property a request names an issuer by: ddd and hexagonal hold the id itself, in the DTO too. */
    private static String issuerRef() {
        return LAYERED ? "issuerNo" : "issuerId";
    }

    private long issuer() {
        return post(
                        VISITOR,
                        "/shop/issuer",
                        of(
                                "title", "T1", "grade", "sent", "series", "S1", "origin", "O1", "memo", "sent", "score",
                                "sent"))
                .is(200)
                .id("issuerId");
    }

    private long voucher(long issuer) {
        return post(VISITOR, "/shop/voucher", of("name", "A", issuerRef(), issuer))
                .is(200)
                .id("voucherId");
    }

    /** The fields of an issuer a request does not change, as they were stored. */
    private void unchanged(long issuer) {
        Map<String, Object> row = stored.row("issuer", "issuerId", issuer);
        assertThat(row.get("grade")).as(row.toString()).isNull();
        assertThat(row.get("series")).as(row.toString()).isEqualTo("S1");
        assertThat(row.get("origin")).as(row.toString()).isEqualTo("O1");
        assertThat(row.get("memo")).as(row.toString()).isNull();
        assertThat(row.get("score")).as(row.toString()).isNull();
    }

    @Test
    @DisplayName("an issuer's own update leaves what its DTO does not take")
    void updatedByItself() {
        long issuer = issuer();
        put(
                        VISITOR,
                        "/shop/issuer",
                        of(
                                "issuerId",
                                issuer,
                                "title",
                                "T2",
                                "grade",
                                "G2",
                                "series",
                                "S2",
                                "origin",
                                "O2",
                                "memo",
                                "M2",
                                "score",
                                "C2"))
                .is(200);
        assertThat(stored.row("issuer", "issuerId", issuer).get("title")).isEqualTo("T2");
        unchanged(issuer);
    }

    @Test
    @DisplayName("a search sorts by no field the DTO takes out")
    void sortedByWhatIsShown() {
        issuer();
        post(VISITOR, "/shop/issuer/search", of("sortCode", "title+")).is(200);
        post(VISITOR, "/shop/issuer/search", of("sortCode", "memo+")).is(400);
    }

    @Test
    @DisplayName("nothing is written of a row through a relation no answer shows")
    void throughAHiddenRelation() {
        long issuer = issuer();
        long voucher = post(VISITOR, "/shop/voucher", of("name", "A", "backerIssuerId", issuer))
                .is(200)
                .id("voucherId");
        put(VISITOR, "/shop/voucher", of("voucherId", voucher, "name", "B", "backerTitle", "T7"))
                .is(200);
        assertThat(stored.row("voucher", "voucherId", voucher).toString()).contains("=" + issuer);
        assertThat(stored.row("issuer", "issuerId", issuer).get("title")).isEqualTo("T1");
        assertThat(get(VISITOR, "/shop/voucher/" + voucher).is(200).text()).doesNotContain("T1", "acker");
    }

    @Test
    @DisplayName("an update of a voucher leaves it too, sent under the voucher's names for it")
    void updatedThroughAnother() {
        long issuer = issuer();
        long voucher = voucher(issuer);
        assertThat(get(VISITOR, "/shop/voucher/" + voucher)
                        .is(200)
                        .at("issuerSeries")
                        .asText())
                .isEqualTo("S1");

        Map<String, Object> sent = of("voucherId", voucher, "name", "B", "issuerTitle", "T2", "issuerGrade", "G2");
        sent.putAll(of(
                "issuerSeries",
                "S2",
                "issuerOrigin",
                "O2",
                "issuerMemo",
                "M2",
                "issuerScore",
                "C2",
                "issuerDesk",
                "D2"));
        put(VISITOR, "/shop/voucher", sent).is(200);

        unchanged(issuer);
        // Annotation guide, "@ref(fieldPath)": what the row's own API takes is written in layered, over JPA alone.
        boolean written = LAYERED && "jpa".equals(STORE);
        assertThat(stored.row("issuer", "issuerId", issuer).get("title")).isEqualTo(written ? "T2" : "T1");
        assertThat(stored.row("issuer", "issuerId", issuer).get("desk")).isEqualTo(written ? "D2" : "D1");
        Answer read = get(VISITOR, "/shop/voucher/" + voucher).is(200);
        assertThat(read.at("name").asText()).isEqualTo("B");
        assertThat(read.at("issuerTitle").asText()).isEqualTo(written ? "T2" : "T1");
        assertThat(read.at("issuerSeries").asText()).isEqualTo("S1");
        assertThat(read.at("issuerOrigin").asText()).isEqualTo("O1");
    }

    /** Read, pointed at another issuer and sent back whole, as a form does it: the values are the first issuer's. */
    @Test
    @DisplayName("a voucher pointed at another issuer and sent back as it was read changes neither of the two")
    void pointedAtAnother() {
        long first = issuer();
        long second = post(VISITOR, "/shop/issuer", of("title", "T9", "series", "S9", "origin", "O9"))
                .is(200)
                .id("issuerId");
        long voucher = voucher(first);

        Map<String, Object> sent =
                sentBack(get(VISITOR, "/shop/voucher/" + voucher).is(200), issuerRef(), second);
        assertThat(sent.get("issuerTitle").toString()).contains("T1");
        shows(put(VISITOR, "/shop/voucher", sent).is(200), second, "T9");
        shows(get(VISITOR, "/shop/voucher/" + voucher).is(200), second, "T9");
        assertThat(stored.row("issuer", "issuerId", second).get("title")).isEqualTo("T9");
        assertThat(stored.row("issuer", "issuerId", second).get("series")).isEqualTo("S9");
        assertThat(stored.row("issuer", "issuerId", first).get("title")).isEqualTo("T1");
        unchanged(first);

        // The same in a batch, back to the first.
        put(
                        VISITOR,
                        "/shop/voucher/batch",
                        list(sentBack(get(VISITOR, "/shop/voucher/" + voucher).is(200), issuerRef(), first)))
                .is(200);
        shows(get(VISITOR, "/shop/voucher/" + voucher).is(200), first, "T1");
        assertThat(stored.row("issuer", "issuerId", first).get("title")).isEqualTo("T1");
        assertThat(stored.row("issuer", "issuerId", second).get("title")).isEqualTo("T9");
    }

    private void shows(Answer voucher, long issuer, String title) {
        assertThat(voucher.id(issuerRef())).isEqualTo(issuer);
        assertThat(voucher.at("issuerTitle").asText()).as(voucher.text()).isEqualTo(title);
    }

    @Test
    @DisplayName("sent back with the issuer it has, a changed title is that issuer's")
    void pointedAtTheSame() {
        long issuer = issuer();
        long voucher = voucher(issuer);
        put(
                        VISITOR,
                        "/shop/voucher",
                        sentBack(get(VISITOR, "/shop/voucher/" + voucher).is(200), "issuerTitle", "T2"))
                .is(200);
        boolean written = LAYERED && "jpa".equals(STORE);
        assertThat(stored.row("issuer", "issuerId", issuer).get("title")).isEqualTo(written ? "T2" : "T1");
        shows(get(VISITOR, "/shop/voucher/" + voucher).is(200), issuer, written ? "T2" : "T1");
        unchanged(issuer);
    }

    @Test
    @DisplayName("a create of a voucher points at the issuer and leaves the same")
    void createdForAnIssuer() {
        long issuer = issuer();
        Map<String, Object> sent = of("name", "C", issuerRef(), issuer, "issuerTitle", "T2", "issuerGrade", "G2");
        sent.putAll(of("issuerSeries", "S2", "issuerOrigin", "O2", "issuerMemo", "M2", "issuerScore", "C2"));
        long voucher = post(VISITOR, "/shop/voucher", sent).is(200).id("voucherId");

        assertThat(stored.row("issuer", "issuerId", issuer).get("title")).isEqualTo("T1");
        unchanged(issuer);
        assertThat(get(VISITOR, "/shop/voucher/" + voucher)
                        .is(200)
                        .at("issuerTitle")
                        .asText())
                .isEqualTo("T1");
    }
}
