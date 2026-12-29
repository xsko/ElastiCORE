package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The pages of a sort whose rows are equal in what it sorts by. */
class PageOrderTest extends Behavior {

    @Test
    @DisplayName("rows equal in the sort come in the order of their keys, each on one page")
    void equalRows() {
        String mark = "P" + System.nanoTime() % 1_000_000;
        List<Long> made = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            made.add(post(VISITOR, "/shop/pendulum", of("java", mark, "behavior", 7.25))
                    .is(200)
                    .id("io"));
        }
        made.sort(null);
        for (String sort : new String[] {"java+", "java-"}) {
            List<Long> paged = new ArrayList<>();
            for (int page = 0; page < 3; page++) {
                JsonNode found = post(
                                VISITOR,
                                "/shop/pendulum/search",
                                of("java", mark, "sortCode", sort, "pageSize", 2, "pageNumber", page))
                        .is(200)
                        .at("content");
                found.forEach(row -> paged.add(row.path("io").asLong()));
            }
            assertThat(paged).as(sort).isEqualTo(made);
        }
    }
}
