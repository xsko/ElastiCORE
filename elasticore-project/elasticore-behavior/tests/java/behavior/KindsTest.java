package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Keys of every kind and fields of every value type (kinds.yml). That the generated code of this combination compiles is
 * the half of it; the other is that such a row is made, read, changed, found, referred to and deleted.
 */
class KindsTest extends Behavior {

    private Answer coin(Object... more) {
        Map<String, Object> coin = of("worth", 2.5, "weight", 7);
        coin.putAll(of(more));
        return post(VISITOR, "/shop/coin", coin).is(200);
    }

    @Test
    @DisplayName("a member with an int key the request gives, in a root with one the store counts")
    void aMemberWithAnIntKey() {
        membersAreWritten();
        int side = (int) (System.nanoTime() % 1_000_000_000);
        long id = coin("sides", list(of("sideNo", side, "motif", "a head"))).id("coinId");

        JsonNode sides = get(VISITOR, "/shop/coin/" + id).is(200).at("sides");
        assertThat(sides).hasSize(1);
        assertThat(sides.get(0).path("sideNo").asInt()).isEqualTo(side);
        assertThat(sides.get(0).path("motif").asText()).isEqualTo("a head");
    }

    @Test
    @DisplayName("an int key the store counts: the row and its lifecycle")
    void anIntKeyTheStoreCounts() {
        long id = coin().id("coinId");
        String path = "/shop/coin/" + id;

        put(VISITOR, "/shop/coin", of("coinId", id, "worth", 3, "weight", 8)).is(200);
        assertThat(get(VISITOR, path).is(200).at("weight").asInt()).isEqualTo(8);

        // A coin that is not spent is kept (states: delete).
        send(VISITOR, "DELETE", path, null).is(409);
        assertThat(post(VISITOR, path + "/spend", null).is(200).at("state").asText()).isEqualTo("SPN");
        post(VISITOR, path + "/spend", null).is(409);
        send(VISITOR, "DELETE", path, null).is(200);
        get(VISITOR, path).is(404);
    }

    @Test
    @DisplayName("a key of an enumeration kept by its code: the row made, read, changed, found, referred to and deleted")
    void aKeyOfAnEnumeration() {
        post(VISITOR, "/shop/alloy", of("metal", "GLD", "label", "red gold")).is(200);
        post(VISITOR, "/shop/alloy", of("metal", "SLV", "label", "sterling")).is(200);

        // The path has the constant's name, the JSON its code.
        Answer read = get(VISITOR, "/shop/alloy/GOLD").is(200);
        assertThat(read.at("metal").asText()).isEqualTo("GLD");
        assertThat(read.at("label").asText()).isEqualTo("red gold");
        put(VISITOR, "/shop/alloy", of("metal", "GLD", "label", "white gold")).is(200);
        assertThat(get(VISITOR, "/shop/alloy/GOLD").at("label").asText()).isEqualTo("white gold");
        assertThat(get(VISITOR, "/shop/alloy/SILVER").at("label").asText()).isEqualTo("sterling");

        for (Map<String, Object> search : List.of(of("metal", "GLD"), of("label", "white"))) {
            JsonNode found = post(VISITOR, "/shop/alloy/search", search).is(200).at("content");
            assertThat(found).as(search.toString()).hasSize(1);
            assertThat(found.get(0).path("metal").asText()).isEqualTo("GLD");
        }
        // Its search DTO is the application's, and names no page size.
        assertThat(post(VISITOR, "/shop/alloy/search", of()).is(200).at("content"))
                .hasSizeBetween(2, 20);
        assertThat(post(VISITOR, "/shop/alloy/search", of("pageSize", 1))
                        .is(200)
                        .at("content"))
                .hasSize(1);

        long ingot = post(VISITOR, "/shop/ingot", of("label", "a bar", "alloyMetal", "GLD")).is(200).id("ingotId");
        String path = "/shop/ingot/" + ingot;
        assertThat(get(VISITOR, path).is(200).at("alloyMetal").asText()).isEqualTo("GLD");
        assertThat(post(VISITOR, "/shop/ingot/search", of("alloyMetal", "GLD")).is(200).at("content")).hasSize(1);
        assertThat(post(VISITOR, "/shop/ingot/search", of("alloyMetal", "SLV")).is(200).at("content")).isEmpty();
        put(VISITOR, "/shop/ingot", of("ingotId", ingot, "label", "a bar", "alloyMetal", "SLV")).is(200);
        assertThat(get(VISITOR, path).is(200).at("alloyMetal").asText()).isEqualTo("SLV");

        send(VISITOR, "DELETE", path, null).is(200);
        for (String metal : new String[] {"GOLD", "SILVER"}) {
            send(VISITOR, "DELETE", "/shop/alloy/" + metal, null).is(200);
            get(VISITOR, "/shop/alloy/" + metal).is(404);
        }
    }

    @Test
    @DisplayName("a member with a key of an enumeration kept by its code: made, changed and taken out with its root")
    void aMemberWithAKeyOfAnEnumeration() {
        membersAreWritten();
        Map<String, Object> copper = of("metal", "CPR", "motif", "a crown");
        long id = post(VISITOR, "/shop/ingot", of("label", "marked", "marks", list(copper, of("metal", "GLD", "motif", "a lion"))))
                .is(200)
                .id("ingotId");
        String path = "/shop/ingot/" + id;
        assertThat(get(VISITOR, path).is(200).at("marks")).hasSize(2);

        copper.put("motif", "a ship");
        put(VISITOR, "/shop/ingot", of("ingotId", id, "label", "marked", "marks", list(copper))).is(200);
        JsonNode marks = get(VISITOR, path).is(200).at("marks");
        assertThat(marks).hasSize(1);
        assertThat(marks.get(0).path("metal").asText()).isEqualTo("CPR");
        assertThat(marks.get(0).path("motif").asText()).isEqualTo("a ship");
        send(VISITOR, "DELETE", path, null).is(200);
        get(VISITOR, path).is(404);
    }

    @Test
    @DisplayName("an int key the request gives, and a reference to an int key that is searched")
    void anIntKeyTheRequestGives() {
        long coin = coin().id("coinId");
        int no = (int) (System.nanoTime() % 1_000_000_000);
        post(VISITOR, "/shop/purse", of("purseNo", no, "label", "red", "favoriteCoinId", coin)).is(200);

        post(VISITOR, "/shop/purse", of("purseNo", no, "label", "again")).is(409);
        JsonNode found = post(VISITOR, "/shop/purse/search", of("favoriteCoinId", coin)).is(200).at("content");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).path("purseNo").asInt()).isEqualTo(no);
        assertThat(post(VISITOR, "/shop/purse/search", of("favoriteCoinId", coin + 1)).is(200).at("content")).isEmpty();
        send(VISITOR, "DELETE", "/shop/purse/" + no, null).is(200);
        get(VISITOR, "/shop/purse/" + no).is(404);
    }

    @Test
    @DisplayName("@snapshot takes a part of the value object of the row it refers to, and nothing where that has none")
    void aSnapshotOfAValuesPart() {
        domainRulesHold();
        long minted = coin("mint", of("city", "Seoul")).id("coinId");
        long plain = coin().id("coinId");
        int no = (int) (System.nanoTime() % 1_000_000_000);

        post(VISITOR, "/shop/purse", of("purseNo", no, "favoriteCoinId", minted)).is(200);
        assertThat(get(VISITOR, "/shop/purse/" + no).is(200).at("mintCity").asText()).isEqualTo("Seoul");
        post(VISITOR, "/shop/purse", of("purseNo", -no, "favoriteCoinId", plain)).is(200);
        JsonNode none = get(VISITOR, "/shop/purse/" + -no).is(200).at("mintCity");
        assertThat(none.isNull() || none.isMissingNode()).as(none.toString()).isTrue();
    }

    @Test
    @DisplayName("a date and a number longer than a long are keys like any other")
    void aDateAndABigNumber() {
        String day = java.time.LocalDate.of(1000, 1, 1).plusDays(System.nanoTime() % 3_000_000).toString();
        String no = "9" + java.math.BigInteger.valueOf(System.nanoTime()).add(java.math.BigInteger.TEN.pow(24));
        for (String[] row : new String[][] {{"feast", "heldOn", day}, {"census", "censusNo", no}}) {
            String path = "/shop/" + row[0];
            Object key = "census".equals(row[0]) ? new java.math.BigInteger(no) : day;
            post(VISITOR, path, of(row[1], key, "label", "first")).is(200);
            put(VISITOR, path, of(row[1], key, "label", "second")).is(200);
            assertThat(get(VISITOR, path + "/" + row[2]).is(200).at("label").asText()).isEqualTo("second");
            send(VISITOR, "DELETE", path + "/" + row[2], null).is(200);
            get(VISITOR, path + "/" + row[2]).is(404);
        }
    }

    @Test
    @DisplayName("fields and a key called as the generated code calls things of its own")
    void namesOfTheGeneratedCode() {
        String key = "g" + System.nanoTime() % 100_000_000;
        post(VISITOR, "/shop/glyph", of("e", key, "row", "first", "found", "here", "gt", key)).is(200);

        Answer read = get(VISITOR, "/shop/glyph/" + key).is(200);
        assertThat(read.at("e").asText()).isEqualTo(key);
        assertThat(read.at("row").asText()).isEqualTo("first");
        assertThat(post(VISITOR, "/shop/glyph/search", of("gt", key)).is(200).at("content")).hasSize(1);
        assertThat(post(VISITOR, "/shop/glyph/search", of("gt", key + "x")).is(200).at("content")).isEmpty();
        Answer spent = post(VISITOR, "/shop/glyph/" + key + "/spend", null).is(200);
        assertThat(spent.at("refused").isMissingNode()).as(spent.text()).isFalse();
        send(VISITOR, "DELETE", "/shop/glyph/" + key, null).is(200);
        get(VISITOR, "/shop/glyph/" + key).is(404);
    }

    @Test
    @DisplayName("a field of every value type starts with its default and is found by a bare @search")
    void aFieldOfEveryType() {
        Answer made = post(VISITOR, "/shop/sample", of("flagged", true, "heldOn", "2026-01-02")).is(200);
        long id = made.id("sampleId");

        assertThat(made.at("textual").asText()).isEqualTo("none");
        assertThat(made.at("counted").asInt()).isEqualTo(5);
        assertThat(made.at("summed").asLong()).isEqualTo(7);
        assertThat(made.at("huge").asLong()).isEqualTo(9);
        assertThat(made.at("pieces").asInt()).isEqualTo(3);
        assertThat(made.at("ratio").asDouble()).isEqualTo(1.5);
        assertThat(made.at("amount").asDouble()).isEqualTo(2.5);
        assertThat(made.at("score").asDouble()).isEqualTo(0.5);
        assertThat(made.at("weight").asDouble()).isEqualTo(0.5);
        assertThat(made.at("kind").asText()).isEqualTo("MNT");

        for (Object[] asked : new Object[][] {
            {"counted", 5, 6}, {"huge", 9, 10}, {"ratio", 1.5, 1.6}, {"flagged", true, false}, {"heldOn", "2026-01-02", "2026-01-03"},
            {"kind", "MNT", "SPN"}
        }) {
            String field = (String) asked[0];
            assertThat(found(id, field, asked[1])).as(field).isTrue();
            assertThat(found(id, field, asked[2])).as(field).isFalse();
        }
    }

    @Test
    @DisplayName(
            "constants called open and value: the key and the default of a row, by the name in the path and by the code elsewhere")
    void constantsCalledByWordsOfKotlin() {
        Answer made = post(VISITOR, "/shop/tariff", of("offer", "OPN", "label", "from nine"))
                .is(200);
        assertThat(made.at("after").asText()).isEqualTo("VAL");
        post(VISITOR, "/shop/tariff", of("offer", "VAL", "after", "CLO", "label", "half price"))
                .is(200);

        assertThat(get(VISITOR, "/shop/tariff/open").is(200).at("offer").asText())
                .isEqualTo("OPN");
        assertThat(get(VISITOR, "/shop/tariff/value").is(200).at("after").asText())
                .isEqualTo("CLO");
        JsonNode found =
                post(VISITOR, "/shop/tariff/search", of("after", "VAL")).is(200).at("content");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).path("offer").asText()).isEqualTo("OPN");

        for (String offer : new String[] {"open", "value"}) {
            send(VISITOR, "DELETE", "/shop/tariff/" + offer, null).is(200);
            get(VISITOR, "/shop/tariff/" + offer).is(404);
        }
    }

    /** Whether a search by the value finds the row. */
    private boolean found(long id, String field, Object value) {
        for (int page = 0; ; page++) {
            Answer answer = post(VISITOR, "/shop/sample/search", of(field, value, "pageNumber", page, "pageSize", 20)).is(200);
            for (JsonNode row : answer.at("content")) if (row.path("sampleId").asLong() == id) return true;
            if (answer.at("last").asBoolean(true)) return false;
        }
    }
}
