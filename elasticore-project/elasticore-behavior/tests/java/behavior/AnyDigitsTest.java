package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A decimal code of more digits than its field says: the column has room for it, and the build says which type to write. */
class AnyDigitsTest extends Behavior {

    private static final String POTION = "/shop/potion";

    @Test
    @DisplayName(
            "a code of more digits than its field, behind the point and before it: written whole, read, found, changed")
    void everyDigitIsKept() {
        long id = post(VISITOR, POTION, of("name", "strong", "dose", 0.0125, "barrel", 123456))
                .is(200)
                .id("potionId");
        long other = post(VISITOR, POTION, of("name", "mild", "dose", 5, "barrel", 0.25))
                .is(200)
                .id("potionId");

        keeps(id, "0.0125", "123456");
        keeps(other, "5", "0.25");
        for (Object[] by : new Object[][] {{"dose", 0.0125}, {"barrel", 123456}}) {
            JsonNode found = post(VISITOR, POTION + "/search", of((String) by[0], by[1]))
                    .is(200)
                    .at("content");
            assertThat(found).as("found by " + by[0]).hasSize(1);
            assertThat(found.get(0).path("potionId").asLong()).isEqualTo(id);
        }

        put(VISITOR, POTION, of("potionId", other, "dose", 0.0125)).is(200);
        keeps(other, "0.0125", "0.25");
        assertThat(post(VISITOR, POTION + "/search", of("dose", 0.0125)).is(200).at("content"))
                .hasSize(2);
        assertThat(post(VISITOR, POTION + "/search", of("dose", 5)).is(200).at("content"))
                .isEmpty();
    }

    private void keeps(long potion, String dose, String barrel) {
        Answer read = get(VISITOR, POTION + "/" + potion).is(200);
        assertThat(read.at("dose").decimalValue()).isEqualByComparingTo(dose);
        assertThat(read.at("barrel").decimalValue()).isEqualByComparingTo(barrel);
    }
}
