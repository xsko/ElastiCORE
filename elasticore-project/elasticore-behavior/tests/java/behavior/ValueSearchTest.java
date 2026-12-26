package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Value objects in a search: found, sorted and shown by a part - its own, an inherited one, one of a value inside it. */
class ValueSearchTest extends Behavior {

    private void parcel(String name, String spotNo, double fee, double rate, String city) {
        post(
                        VISITOR,
                        "/shop/parcel",
                        of("name", name, "site", of("spotNo", spotNo, "fee", fee, "rate", rate, "city", city)))
                .is(200);
    }

    private void parcels(String city) {
        parcel("A", "S7", 11.125, 1.5, city);
        parcel("B", "S3", 13.125, 2.5, city);
        parcel("C", "T1", 12.125, 3.5, city);
    }

    private JsonNode rows(String path, Object... search) {
        return post(VISITOR, path + "/search", of(search)).is(200).at("content");
    }

    private static List<String> names(JsonNode rows) {
        List<String> out = new ArrayList<>();
        rows.forEach(row -> out.add(row.path("name").asText()));
        return out;
    }

    @Test
    @DisplayName("a search by a part compares the part, a bare @search by the pattern sent too")
    void foundByAPart() {
        parcels("Mokpo");

        assertThat(names(rows("/shop/parcel", "city", "Mokpo"))).containsExactlyInAnyOrder("A", "B", "C");
        assertThat(names(rows("/shop/parcel", "city", "Mokpo", "spotNo", "S%"))).containsExactlyInAnyOrder("A", "B");
        assertThat(names(rows("/shop/parcel", "city", "Mokpo", "spotNo", "T1"))).containsExactly("C");
        assertThat(names(rows("/shop/parcel", "city", "Mokpo", "rate", 2.5))).containsExactlyInAnyOrder("B", "C");
    }

    @Test
    @DisplayName("a sort may name a part the answer shows, an inherited one too")
    void sortedByAPart() {
        parcels("Yeosu");

        assertThat(names(rows("/shop/parcel", "city", "Yeosu", "sortCode", "site.spotNo+")))
                .containsExactly("B", "A", "C");
        assertThat(names(rows("/shop/parcel", "city", "Yeosu", "sortCode", "site.fee-")))
                .containsExactly("B", "C", "A");
        assertThat(post(VISITOR, "/shop/parcel/search", of("sortCode", "site+"))
                        .is(400)
                        .text())
                .contains("site.spotNo");
    }

    @Test
    @DisplayName("the search's own DTO shows a part under a name of its own, and nothing for a row without the value")
    void shownByAPart() {
        parcel("shown", "S1", 14.125, 1, "Tongyeong");
        JsonNode row = rows("/shop/parcel", "city", "Tongyeong").path(0);
        assertThat(row.path("siteFee").decimalValue()).as(row.toString()).isEqualByComparingTo("14.125");

        long bare = post(VISITOR, "/shop/parcel", of("name", "bare")).is(200).id("parcelId");
        JsonNode last = rows("/shop/parcel", "sortCode", "parcelId-").path(0);
        assertThat(last.path("parcelId").asLong()).as(last.toString()).isEqualTo(bare);
        assertThat(last.path("siteFee").isNumber()).as(last.toString()).isFalse();
    }

    @Test
    @DisplayName(
            "a part sent under a name of its own is stored, for a row without the value too - where values have setters")
    void sentByAPart() {
        long id = post(VISITOR, "/shop/parcel", of("name", "flat", "siteCity", "Gangneung", "siteSpotNo", "S9"))
                .is(200)
                .id("parcelId");

        Answer read = get(VISITOR, "/shop/parcel/" + id).is(200);
        // Annotation guide, "@ref(fieldPath)": in ddd and hexagonal a value object is replaced whole, by sending it.
        assertThat(read.at("siteCity").asText("")).isEqualTo(LAYERED ? "Gangneung" : "");
        if (!LAYERED) return;
        put(VISITOR, "/shop/parcel", of("parcelId", id, "siteCity", "Sokcho")).is(200);
        read = get(VISITOR, "/shop/parcel/" + id).is(200);
        assertThat(read.at("siteCity").asText()).isEqualTo("Sokcho");
        assertThat(read.at("siteSpotNo").asText()).isEqualTo("S9");
    }

    @Test
    @DisplayName("a value made of the parts sent has the ones it requires, or is refused - where values have setters")
    void aRequiredPartNotSent() {
        long bare = post(VISITOR, "/shop/parcel", of("name", "bare")).is(200).id("parcelId");
        Answer created = post(VISITOR, "/shop/parcel", of("name", "half", "siteCity", "Gangneung"));
        Answer updated = put(VISITOR, "/shop/parcel", of("parcelId", bare, "siteCity", "Gangneung"));
        // In ddd and hexagonal the part is read alone, so there is nothing to refuse.
        for (Answer answer : List.of(created, updated)) {
            if (LAYERED) assertThat(answer.is(400).text()).contains("siteSpotNo is required");
            else answer.is(200);
        }
        Answer read = get(VISITOR, "/shop/parcel/" + bare).is(200);
        assertThat(read.at("siteCity").isTextual()).as(read.text()).isFalse();
    }

    private void trip(String name, String street, String mark, String lat, String exit) {
        Map<String, Object> geo = of("mark", mark, "lat", new BigDecimal(lat));
        post(
                        VISITOR,
                        "/shop/trip",
                        of("name", name, "halt", of("street", street, "geo", geo, "exit", of("mark", exit))))
                .is(200);
    }

    @Test
    @DisplayName("all of it for a value inside a value, whose path has three parts")
    void aValueInsideAValue() {
        valuesHoldValues();
        trip("A", "north", "g7", "1.5", "e1");
        trip("B", "north", "g3", "3.5", "e2");
        trip("C", "north", "h1", "2.5", "e3");

        assertThat(names(rows("/shop/trip", "street", "north", "mark", "g%"))).containsExactlyInAnyOrder("A", "B");
        assertThat(names(rows("/shop/trip", "street", "north", "mark", "h1"))).containsExactly("C");
        assertThat(names(rows("/shop/trip", "street", "north", "lat", 2.5))).containsExactlyInAnyOrder("B", "C");

        JsonNode sorted = rows("/shop/trip", "street", "north", "sortCode", "halt.geo.mark+");
        assertThat(names(sorted)).containsExactly("B", "A", "C");
        assertThat(sorted.path(0).path("exitMark").asText())
                .as(sorted.toString())
                .isEqualTo("e2");
        assertThat(names(rows("/shop/trip", "street", "north", "sortCode", "halt.geo.lat-")))
                .containsExactly("B", "C", "A");
        assertThat(post(VISITOR, "/shop/trip/search", of("sortCode", "halt.geo+"))
                        .is(400)
                        .text())
                .contains("halt.geo.mark");
    }
}
