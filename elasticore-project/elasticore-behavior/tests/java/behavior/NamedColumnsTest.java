package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A pupil, whose enumerations are kept under the names @column gives them: written, read, found and sorted by them. */
class NamedColumnsTest extends Behavior {

    private Object kept(long pupil, String column) {
        return stored.named("pupil", "pupilId", pupil, column);
    }

    /** The names of the pupils a search finds, in its order. */
    private List<String> found(Map<String, Object> search) {
        List<String> out = new ArrayList<>();
        for (JsonNode row : post(VISITOR, "/shop/pupil/search", search).is(200).at("content")) {
            out.add(row.path("name").asText());
        }
        return out;
    }

    @Test
    @DisplayName("an enumeration is stored in the column the model names - its own, an inherited one's, a value object's")
    void storedUnderItsName() {
        Answer created = post(VISITOR, "/shop/pupil", of("name", "Kim", "level", "FST", "former", "SND", "entry", "SND",
                "seat", of("row", "FST", "side", "SND", "note", "by the door"))).is(200);
        long id = created.id("pupilId");

        assertThat(kept(id, "LEVEL_CD")).isEqualTo("FST");
        assertThat(kept(id, "FORMER_CD")).isEqualTo("SND");
        assertThat(kept(id, "ENTRY_CD")).isEqualTo("SND");
        // Layered JPA carries no value object in its DTO (env guide).
        if (created.body().has("seat") && !"mongo".equals(STORE)) {
            assertThat(kept(id, "ROW_CD")).isEqualTo("FST");
            assertThat(kept(id, "SIDE_CD")).as("what the seat inherits").isEqualTo("SND");
        }

        put(VISITOR, "/shop/pupil", of("pupilId", id, "level", "SND")).is(200);
        assertThat(kept(id, "LEVEL_CD")).isEqualTo("SND");
        assertThat(kept(id, "FORMER_CD")).as("not sent, so not changed").isEqualTo("SND");
        Answer read = get(VISITOR, "/shop/pupil/" + id).is(200);
        assertThat(read.at("level").asText()).isEqualTo("SND");
        assertThat(read.at("entry").asText()).isEqualTo("SND");
    }

    @Test
    @DisplayName("it is found and sorted by that column")
    void foundAndSortedByIt() {
        String second = "second " + System.nanoTime();
        String first = "first " + System.nanoTime();
        long mine = post(VISITOR, "/shop/pupil", of("name", second, "level", "SND", "former", "FST")).is(200).id("pupilId");
        post(VISITOR, "/shop/pupil", of("name", first, "level", "FST", "former", "FST")).is(200);

        assertThat(found(of("level", "SND", "former", "FST", "pageSize", 1000))).contains(second).doesNotContain(first);
        List<String> sorted = found(of("former", "FST", "sortCode", "level+", "pageSize", 1000));
        assertThat(sorted.indexOf(first)).isBetween(0, sorted.indexOf(second) - 1);
        assertThat(mine).isPositive();
    }

    @Test
    @DisplayName("a one-to-one holds one: the desk of a pupil is refused to the next, over JPA and MyBatis alike")
    void oneDeskOnePupil() {
        String desk = LAYERED ? "deskDeskId" : "deskId";
        long mine = post(VISITOR, "/shop/desk", of("label", "window")).is(200).id("deskId");
        post(VISITOR, "/shop/pupil", of("name", "Lee", desk, mine)).is(200);
        // Two pupils without a desk are no two of one.
        post(VISITOR, "/shop/pupil", of("name", "Choi")).is(200);
        post(VISITOR, "/shop/pupil", of("name", "Park")).is(200);

        oneToOneIsUnique();
        post(VISITOR, "/shop/pupil", of("name", "Jung", desk, mine)).is(409);
    }
}
