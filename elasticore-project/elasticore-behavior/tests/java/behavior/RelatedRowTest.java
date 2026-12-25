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
        return post(VISITOR, "/shop/issuer", of("title", "T1", "grade", "sent", "series", "S1", "origin", "O1", "memo", "sent", "score", "sent"))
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
        put(VISITOR, "/shop/issuer", of("issuerId", issuer, "title", "T2", "grade", "G2", "series", "S2", "origin", "O2", "memo", "M2", "score", "C2"))
                .is(200);
        assertThat(stored.row("issuer", "issuerId", issuer).get("title")).isEqualTo("T2");
        unchanged(issuer);
    }

    @Test
    @DisplayName("an update of a voucher leaves it too, sent under the voucher's names for it")
    void updatedThroughAnother() {
        long issuer = issuer();
        long voucher = voucher(issuer);
        assertThat(get(VISITOR, "/shop/voucher/" + voucher).is(200).at("issuerSeries").asText()).isEqualTo("S1");

        Map<String, Object> sent = of("voucherId", voucher, "name", "B", "issuerTitle", "T2", "issuerGrade", "G2");
        sent.putAll(of("issuerSeries", "S2", "issuerOrigin", "O2", "issuerMemo", "M2", "issuerScore", "C2"));
        put(VISITOR, "/shop/voucher", sent).is(200);

        unchanged(issuer);
        // Annotation guide, "@ref(fieldPath)": what the row's own API takes is written in layered, over JPA alone.
        boolean written = LAYERED && "jpa".equals(STORE);
        assertThat(stored.row("issuer", "issuerId", issuer).get("title")).isEqualTo(written ? "T2" : "T1");
        Answer read = get(VISITOR, "/shop/voucher/" + voucher).is(200);
        assertThat(read.at("name").asText()).isEqualTo("B");
        assertThat(read.at("issuerTitle").asText()).isEqualTo(written ? "T2" : "T1");
        assertThat(read.at("issuerSeries").asText()).isEqualTo("S1");
        assertThat(read.at("issuerOrigin").asText()).isEqualTo("O1");
    }

    @Test
    @DisplayName("a create of a voucher points at the issuer and leaves the same")
    void createdForAnIssuer() {
        long issuer = issuer();
        Map<String, Object> sent = of("name", "C", issuerRef(), issuer, "issuerGrade", "G2");
        sent.putAll(of("issuerSeries", "S2", "issuerOrigin", "O2", "issuerMemo", "M2", "issuerScore", "C2"));
        long voucher = post(VISITOR, "/shop/voucher", sent).is(200).id("voucherId");

        unchanged(issuer);
        assertThat(get(VISITOR, "/shop/voucher/" + voucher).is(200).at("issuerTitle").asText()).isEqualTo("T1");
    }
}
