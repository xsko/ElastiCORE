package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Value objects: what one inherits from another, and one inside another, is stored and read as what is its own. */
class ValueObjectTest extends Behavior {

    private static Map<String, Object> site(String spotNo, double fee, double rate, String city) {
        return of("spotNo", spotNo, "fee", fee, "rate", rate, "city", city);
    }

    /** Every digit the model declares is there: 12.125 is not 12.13. */
    private static void sameSite(JsonNode found, String spotNo, String fee, String rate, String city) {
        assertThat(found.path("spotNo").asText()).as(found.toString()).isEqualTo(spotNo);
        assertThat(found.path("fee").decimalValue()).as(found.toString()).isEqualByComparingTo(fee);
        assertThat(found.path("rate").decimalValue()).as(found.toString()).isEqualByComparingTo(rate);
        assertThat(found.path("city").asText()).as(found.toString()).isEqualTo(city);
    }

    private static void is(Object stored, String expected) {
        assertThat(new BigDecimal(String.valueOf(stored))).isEqualByComparingTo(expected);
    }

    private long fair() {
        return post(VISITOR, "/shop/fair", of(
                        "name", "spring",
                        "gate", site("G1", 11.125, 1.23456, "Seoul"),
                        "hall", site("H1", 12.125, 2.23456, "Busan"),
                        "yard", site("Y1", 13.125, 3.23456, "Jeju"),
                        "kiosk", of("spotNo", "K1", "fee", 14.125, "rate", 4.23456)))
                .is(200)
                .id("fairId");
    }

    @Test
    @DisplayName("the inherited fields are kept in every place the value is embedded, and the parent by itself")
    void whatAValueInherits() {
        long id = fair();

        Answer read = get(VISITOR, "/shop/fair/" + id).is(200);
        sameSite(read.at("gate"), "G1", "11.125", "1.23456", "Seoul");
        sameSite(read.at("hall"), "H1", "12.125", "2.23456", "Busan");
        sameSite(read.at("yard"), "Y1", "13.125", "3.23456", "Jeju");
        assertThat(read.at("hall").path("open").asBoolean()).as("its @default").isTrue();
        assertThat(read.at("kiosk").path("spotNo").asText()).isEqualTo("K1");
        assertThat(read.at("kiosk").path("fee").decimalValue()).isEqualByComparingTo("14.125");

        if ("mongo".equals(STORE)) return; // a document inside the document: read above
        Map<String, Object> row = stored.row("fair", "fairId", id);
        assertThat(row).containsEntry("spotNo", "G1").containsEntry("hallSpotNo", "H1").containsEntry("yardSpotNo", "Y1").containsEntry("kioskSpotNo", "K1");
        is(row.get("fee"), "11.125");
        is(row.get("hallFee"), "12.125");
        is(row.get("yardRate"), "3.23456");
        is(row.get("kioskRate"), "4.23456");
    }

    @Test
    @DisplayName("an update writes them, and a value that is not sent stays")
    void anUpdateOfAValue() {
        long id = fair();

        put(VISITOR, "/shop/fair", of("fairId", id, "hall", site("H2", 22.125, 5.23456, "Daegu"))).is(200);

        Answer read = get(VISITOR, "/shop/fair/" + id).is(200);
        sameSite(read.at("hall"), "H2", "22.125", "5.23456", "Daegu");
        sameSite(read.at("gate"), "G1", "11.125", "1.23456", "Seoul");
        assertThat(read.at("name").asText()).isEqualTo("spring");
    }

    @Test
    @DisplayName("a part left out: kept where the DTO holds the value as a DTO, gone where it holds the value whole")
    void aPartLeftOut() {
        long id = fair();

        put(VISITOR, "/shop/fair", of("fairId", id, "hall", of("spotNo", "H2", "city", "Daegu"))).is(200);

        JsonNode hall = get(VISITOR, "/shop/fair/" + id).is(200).at("hall");
        assertThat(hall.path("spotNo").asText()).isEqualTo("H2");
        // Annotation guide, @embeddable: layered JPA writes the parts sent; everywhere else a value is replaced whole.
        if (LAYERED && "jpa".equals(STORE)) sameSite(hall, "H2", "12.125", "2.23456", "Daegu");
        else assertThat(hall.path("fee").isNumber()).as(hall.toString()).isFalse();
    }

    @Test
    @DisplayName("a row without the values is stored, and a value without an inherited part it requires is refused")
    void optionalAndRequired() {
        long id = post(VISITOR, "/shop/fair", of("name", "bare")).is(200).id("fairId");
        assertThat(get(VISITOR, "/shop/fair/" + id).is(200).at("hall").path("spotNo").isTextual()).isFalse();

        assertThat(post(VISITOR, "/shop/fair", of("name", "none", "hall", of("city", "Seoul"))).is(400).text()).contains("hall.spotNo");
    }

    @Test
    @DisplayName(
            "a value an update brings to a row without one, or in the place of the one there is, has the parts it requires")
    void aRequiredPartLeftOutOfAnUpdate() {
        long bare = post(VISITOR, "/shop/fair", of("name", "bare")).is(200).id("fairId");
        Map<String, Object> half = of("fairId", bare, "hall", of("city", "Daegu"));
        assertThat(put(VISITOR, "/shop/fair", half).is(400).text()).contains("hall.spotNo");
        assertThat(put(VISITOR, "/shop/fair/batch", list(half)).is(400).text()).contains("hall.spotNo");
        assertThat(get(VISITOR, "/shop/fair/" + bare)
                        .is(200)
                        .at("hall")
                        .path("city")
                        .isTextual())
                .isFalse();

        long id = fair();
        Answer answer = put(VISITOR, "/shop/fair", of("fairId", id, "hall", of("city", "Daegu")));
        JsonNode hall = get(VISITOR, "/shop/fair/" + id).is(200).at("hall");
        // Annotation guide, @embeddable: layered JPA writes the parts sent into the stored value, which has the rest.
        if (LAYERED && "jpa".equals(STORE)) {
            answer.is(200);
            sameSite(hall, "H1", "12.125", "2.23456", "Daegu");
        } else {
            assertThat(answer.is(400).text()).contains("hall.spotNo");
            sameSite(hall, "H1", "12.125", "2.23456", "Busan");
        }
    }

    @Test
    @DisplayName("a value inside a value is stored by a create, by an update, and shown")
    void aValueInsideAValue() {
        valuesHoldValues();
        long id = post(VISITOR, "/shop/route", of("name", "north", "first", halt("A", "1.123456", "2.123456"), "last", halt("B", "4.123456", "5.123456")))
                .is(200)
                .id("routeId");
        Answer read = get(VISITOR, "/shop/route/" + id).is(200);
        sameHalt(read.at("first"), "A", "1.123456", "2.123456");
        sameHalt(read.at("last"), "B", "4.123456", "5.123456");

        put(VISITOR, "/shop/route", of("routeId", id, "first", halt("C", "7.123456", "8.123456"))).is(200);

        read = get(VISITOR, "/shop/route/" + id).is(200);
        sameHalt(read.at("first"), "C", "7.123456", "8.123456");
        sameHalt(read.at("last"), "B", "4.123456", "5.123456");
        if ("mongo".equals(STORE)) return;
        Map<String, Object> row = stored.row("route", "routeId", id);
        assertThat(row).containsEntry("firstMark", "Cg").containsEntry("firstExitMark", "Ce").containsEntry("lastExitMark", "Be");
        is(row.get("lastExitLat"), "5.123456");
    }

    private static Map<String, Object> halt(String name, String lat, String exitLat) {
        return of("street", name, "geo", of("lat", new BigDecimal(lat), "mark", name + "g"), "exit", of("lat", new BigDecimal(exitLat), "mark", name + "e"));
    }

    private static void sameHalt(JsonNode found, String name, String lat, String exitLat) {
        assertThat(found.path("street").asText()).as(found.toString()).isEqualTo(name);
        assertThat(found.path("geo").path("mark").asText()).as(found.toString()).isEqualTo(name + "g");
        assertThat(found.path("geo").path("lat").decimalValue()).as(found.toString()).isEqualByComparingTo(lat);
        assertThat(found.path("exit").path("mark").asText()).as(found.toString()).isEqualTo(name + "e");
        assertThat(found.path("exit").path("lat").decimalValue()).as(found.toString()).isEqualByComparingTo(exitLat);
    }
}
