package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A domain with more searched fields than one class can hold the conditions of: that it compiles is half of the test. */
class ManySearchesTest extends Behavior {

    @Test
    @DisplayName("each entity of such a domain is searched by its own fields, one or several")
    void eachEntityIsSearched() {
        conditionsAreInTheMapper();
        for (String bin : new String[] {"bin1", "bin11", "bin22"}) {
            long first = post(VISITOR, "/depot/" + bin, of("level1", 7, "level24", 8))
                    .is(200)
                    .id("binId");
            long second = post(VISITOR, "/depot/" + bin, of("level1", 7, "level24", 9))
                    .is(200)
                    .id("binId");

            assertThat(found(bin, "level1", 7)).as(bin).containsExactlyInAnyOrder(first, second);
            assertThat(found(bin, "level1", 7, "level24", 9)).as(bin).containsExactly(second);
            assertThat(found(bin, "binId", first)).as(bin).containsExactly(first);
            assertThat(found(bin, "level2", 7)).as(bin).isEmpty();
        }
    }

    private List<Long> found(String bin, Object... search) {
        List<Long> out = new ArrayList<>();
        for (JsonNode row :
                post(VISITOR, "/depot/" + bin + "/search", of(search)).is(200).at("content")) {
            out.add(row.path("binId").asLong());
        }
        return out;
    }
}
