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

            String path = "/depot/" + bin;
            assertThat(found(path, "binId", "level1", 7)).as(bin).containsExactlyInAnyOrder(first, second);
            assertThat(found(path, "binId", "level1", 7, "level24", 9)).as(bin).containsExactly(second);
            assertThat(found(path, "binId", "binId", first)).as(bin).containsExactly(first);
            assertThat(found(path, "binId", "level2", 7)).as(bin).isEmpty();
        }
    }

    @Test
    @DisplayName("a domain with as many as one class holds, each a range, is searched by both ends and by one")
    void rangesAtTheLimit() {
        conditionsAreInTheMapper();
        for (String lane : new String[] {"lane1", "lane4"}) {
            String path = "/yard/" + lane;
            long low =
                    post(VISITOR, path, of("level1", 5, "level41", 50)).is(200).id("laneId");
            long high =
                    post(VISITOR, path, of("level1", 6, "level41", 60)).is(200).id("laneId");

            assertThat(found(path, "laneId", "level1From", 5, "level1To", 6))
                    .as(lane)
                    .containsExactlyInAnyOrder(low, high);
            assertThat(found(path, "laneId", "level41From", 55)).as(lane).containsExactly(high);
            assertThat(found(path, "laneId", "level1From", 5, "level41To", 50))
                    .as(lane)
                    .containsExactly(low);
            assertThat(found(path, "laneId", "level40To", 50)).as(lane).isEmpty();
        }
    }

    private List<Long> found(String path, String key, Object... search) {
        List<Long> out = new ArrayList<>();
        for (JsonNode row : post(VISITOR, path + "/search", of(search)).is(200).at("content")) {
            out.add(row.path(key).asLong());
        }
        return out;
    }
}
