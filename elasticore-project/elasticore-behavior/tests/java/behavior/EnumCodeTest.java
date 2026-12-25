package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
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
                        of("name", "far", "speed", 20, "reach", 3000000000L, "share", 0.0125, "lane", false, "zone", "SO"))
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
            JsonNode found = post(VISITOR, VOYAGE + "/search", of((String) by[0], by[1])).is(200).at("content");
            assertThat(found).as("found by " + by[0]).anyMatch(row -> row.path("voyageId").asLong() == id);
        }

        put(VISITOR, VOYAGE, of("voyageId", id, "speed", 10, "reach", 4, "share", 0.5, "lane", true)).is(200);
        read = get(VISITOR, VOYAGE + "/" + id).is(200);
        assertThat(read.at("speed").asInt()).isEqualTo(10);
        assertThat(read.at("reach").asLong()).isEqualTo(4);
        assertThat(read.at("share").decimalValue()).isEqualByComparingTo("0.5");
        assertThat(read.at("lane").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("a number written as a text is read, and a code nobody has is the client's mistake")
    void whatIsAccepted() {
        long id = post(VISITOR, VOYAGE, of("name", "text", "speed", "20")).is(200).id("voyageId");
        assertThat(get(VISITOR, VOYAGE + "/" + id).is(200).at("speed").asInt()).isEqualTo(20);

        post(VISITOR, VOYAGE, of("name", "nobody", "speed", 7)).is(400);
        post(VISITOR, VOYAGE, of("name", "word", "speed", "quick")).is(400);
        post(VISITOR, VOYAGE, of("name", "share", "share", 0.7)).is(400);

        long none = post(VISITOR, VOYAGE, of("name", "none", "speed", null)).is(200).id("voyageId");
        assertThat(get(VISITOR, VOYAGE + "/" + none).is(200).at("speed").isValueNode()).isFalse();
    }
}
