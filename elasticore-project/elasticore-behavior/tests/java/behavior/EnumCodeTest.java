package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** An enumeration whose code is a number, a decimal or a boolean: such a code is that in the JSON and in the column. */
class EnumCodeTest extends Behavior {

    private static final String VOYAGE = "/shop/voyage";

    @Test
    @DisplayName("a code of each type is written, stored, answered and found")
    void aCodeOfEachType() {
        long id = post(
                        VISITOR,
                        VOYAGE,
                        of(
                                "name",
                                "far",
                                "speed",
                                20,
                                "reach",
                                3000000000L,
                                "share",
                                0.0125,
                                "lane",
                                false,
                                "zone",
                                "SO"))
                .is(200)
                .id("voyageId");

        Answer read = get(VISITOR, VOYAGE + "/" + id).is(200);
        assertThat(read.at("speed").isNumber()).as("a number, not a text").isTrue();
        assertThat(read.at("speed").asInt()).isEqualTo(20);
        assertThat(read.at("reach").asLong()).isEqualTo(3000000000L);
        assertThat(read.at("share").decimalValue()).isEqualByComparingTo("0.0125");
        assertThat(read.at("lane").isBoolean()).isTrue();
        assertThat(read.at("lane").asBoolean()).isFalse();
        assertThat(read.at("zone").asText()).isEqualTo("SO");

        for (Object[] by : new Object[][] {
            {"speed", 20}, {"reach", 3000000000L}, {"share", 0.0125}, {"lane", false}, {"zone", "SO"}
        }) {
            JsonNode found = post(VISITOR, VOYAGE + "/search", of((String) by[0], by[1]))
                    .is(200)
                    .at("content");
            assertThat(found)
                    .as("found by " + by[0])
                    .anyMatch(row -> row.path("voyageId").asLong() == id);
        }

        put(VISITOR, VOYAGE, of("voyageId", id, "speed", 10, "reach", 4, "share", 0.5, "lane", true))
                .is(200);
        read = get(VISITOR, VOYAGE + "/" + id).is(200);
        assertThat(read.at("speed").asInt()).isEqualTo(10);
        assertThat(read.at("reach").asLong()).isEqualTo(4);
        assertThat(read.at("share").decimalValue()).isEqualByComparingTo("0.5");
        assertThat(read.at("lane").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("a key whose code is a number: the row made, read, changed, found, referred to and deleted")
    void aKeyThatIsANumberCode() {
        post(VISITOR, "/shop/toll", of("speed", 10, "label", "cheap")).is(200);
        post(VISITOR, "/shop/toll", of("speed", 20, "label", "dear")).is(200);
        post(VISITOR, "/shop/toll", of("speed", 20, "label", "again")).is(409);

        // The path has the constant's name, the JSON its code.
        Answer read = get(VISITOR, "/shop/toll/FAST").is(200);
        assertThat(read.at("speed").isNumber()).isTrue();
        assertThat(read.at("speed").asInt()).isEqualTo(20);
        assertThat(read.at("label").asText()).isEqualTo("dear");
        put(VISITOR, "/shop/toll", of("speed", 20, "label", "dearer")).is(200);
        assertThat(get(VISITOR, "/shop/toll/FAST").at("label").asText()).isEqualTo("dearer");
        assertThat(get(VISITOR, "/shop/toll/SLOW").at("label").asText()).isEqualTo("cheap");

        long fare = post(VISITOR, "/shop/fare", of("tollSpeed", 20)).is(200).id("fareId");
        String path = "/shop/fare/" + fare;
        assertThat(get(VISITOR, path).is(200).at("tollSpeed").asInt()).isEqualTo(20);
        assertThat(post(VISITOR, "/shop/fare/search", of("tollSpeed", 20))
                        .is(200)
                        .at("content"))
                .hasSize(1);
        assertThat(post(VISITOR, "/shop/fare/search", of("tollSpeed", 10))
                        .is(200)
                        .at("content"))
                .isEmpty();

        send(VISITOR, "DELETE", path, null).is(200);
        for (String speed : new String[] {"SLOW", "FAST"}) {
            send(VISITOR, "DELETE", "/shop/toll/" + speed, null).is(200);
            get(VISITOR, "/shop/toll/" + speed).is(404);
        }
    }

    @Test
    @DisplayName("a member's key whose code is a decimal, and a key that is a boolean")
    void aKeyThatIsADecimalOrABoolean() {
        for (Object[] row : new Object[][] {{"WIDE", true}, {"NARROW", false}}) {
            String path = "/shop/gate/" + row[0];
            post(VISITOR, "/shop/gate", of("lane", row[1], "label", "north")).is(200);
            put(VISITOR, "/shop/gate", of("lane", row[1], "label", row[0])).is(200);
            Answer read = get(VISITOR, path).is(200);
            assertThat(read.at("lane").isBoolean()).isTrue();
            assertThat(read.at("lane").asBoolean()).isEqualTo(row[1]);
            assertThat(read.at("label").asText()).isEqualTo(row[0]);
        }
        for (String lane : new String[] {"WIDE", "NARROW"}) {
            send(VISITOR, "DELETE", "/shop/gate/" + lane, null).is(200);
            get(VISITOR, "/shop/gate/" + lane).is(404);
        }

        membersAreWritten();
        Map<String, Object> bit = of("share", 0.0125, "motif", "a wave");
        long id = post(VISITOR, "/shop/fare", of("cuts", list(bit, of("share", 0.5, "motif", "a sail"))))
                .is(200)
                .id("fareId");
        String path = "/shop/fare/" + id;
        assertThat(get(VISITOR, path).is(200).at("cuts")).hasSize(2);
        bit.put("motif", "an anchor");
        put(VISITOR, "/shop/fare", of("fareId", id, "cuts", list(bit))).is(200);
        JsonNode cuts = get(VISITOR, path).is(200).at("cuts");
        assertThat(cuts).hasSize(1);
        assertThat(cuts.get(0).path("share").decimalValue()).isEqualByComparingTo("0.0125");
        assertThat(cuts.get(0).path("motif").asText()).isEqualTo("an anchor");
        send(VISITOR, "DELETE", path, null).is(200);
    }

    @Test
    @DisplayName("a number written as a text is read, and a code nobody has is the client's mistake")
    void whatIsAccepted() {
        long id =
                post(VISITOR, VOYAGE, of("name", "text", "speed", "20")).is(200).id("voyageId");
        assertThat(get(VISITOR, VOYAGE + "/" + id).is(200).at("speed").asInt()).isEqualTo(20);

        post(VISITOR, VOYAGE, of("name", "nobody", "speed", 7)).is(400);
        post(VISITOR, VOYAGE, of("name", "word", "speed", "quick")).is(400);
        post(VISITOR, VOYAGE, of("name", "share", "share", 0.7)).is(400);

        long none =
                post(VISITOR, VOYAGE, of("name", "none", "speed", null)).is(200).id("voyageId");
        assertThat(get(VISITOR, VOYAGE + "/" + none).is(200).at("speed").isValueNode())
                .isFalse();
    }
}
