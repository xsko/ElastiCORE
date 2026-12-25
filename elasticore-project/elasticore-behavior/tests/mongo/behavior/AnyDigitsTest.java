package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A decimal code of more digits than its field says, which stops the build where a column would round it. */
class AnyDigitsTest extends Behavior {

    private static final String POTION = "/shop/potion";

    @Test
    @DisplayName("a document keeps a code of four digits behind the point: written, read, found by it and changed")
    void aDocumentKeepsEveryDigit() {
        long id = post(VISITOR, POTION, of("name", "strong", "dose", 0.0125))
                .is(200)
                .id("potionId");
        long other =
                post(VISITOR, POTION, of("name", "mild", "dose", 5)).is(200).id("potionId");

        assertThat(get(VISITOR, POTION + "/" + id).is(200).at("dose").decimalValue())
                .isEqualByComparingTo("0.0125");
        assertThat(get(VISITOR, POTION + "/" + other).is(200).at("dose").decimalValue())
                .isEqualByComparingTo("5");

        JsonNode found =
                post(VISITOR, POTION + "/search", of("dose", 0.0125)).is(200).at("content");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).path("potionId").asLong()).isEqualTo(id);

        put(VISITOR, POTION, of("potionId", other, "dose", 0.0125)).is(200);
        assertThat(post(VISITOR, POTION + "/search", of("dose", 0.0125)).is(200).at("content"))
                .hasSize(2);
        assertThat(post(VISITOR, POTION + "/search", of("dose", 5)).is(200).at("content"))
                .isEmpty();
    }
}
