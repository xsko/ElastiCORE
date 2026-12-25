package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A value object that refers to a row its filter hides: an update writes every column of a value with any of them. */
class HiddenValuesTest extends Behavior {

    private static final String KEY = "guidePamphletId";

    private long named;
    private long bookcase;

    /** Env guide 6-9: under ddd and hexagonal, where the API holds the value as it is, the key is not kept. */
    @BeforeEach
    void aBookcaseWhoseGuideIsHidden() {
        Assumptions.assumeTrue(
                LAYERED && "jpa".equals(STORE), "a value object keeps the key of a hidden row in layered JPA");
        named = pamphlet("a guide", 0);
        var shelf = of("aisle", "A", KEY, named);
        bookcase = post(
                        VISITOR,
                        "/shop/bookcase",
                        of(
                                "title",
                                "one",
                                "shelf",
                                shelf,
                                "spare",
                                shelf,
                                "rack",
                                of("label", "r", "shelf", shelf),
                                "shelves",
                                list(shelf, of("aisle", "B"))))
                .is(200)
                .id("bookcaseId");
        hide(1);
    }

    private long pamphlet(String title, int withheld) {
        return post(VISITOR, "/shop/pamphlet", of("title", title, "withheld", withheld))
                .is(200)
                .id("pamphletId");
    }

    private void hide(int withheld) {
        stored.set("pamphlets", "pamphletId", named, "withheld", withheld);
    }

    private static List<JsonNode> places(Answer read) {
        List<JsonNode> out = new ArrayList<>(
                List.of(read.at("shelf"), read.at("spare"), read.at("rack").path("shelf")));
        read.at("shelves").forEach(entry -> {
            if (entry.path("aisle").asText().startsWith("A")) out.add(entry);
        });
        return out;
    }

    private void namesItEverywhere(boolean shown) {
        Answer read = get(VISITOR, "/shop/bookcase/" + bookcase).is(200);
        List<JsonNode> places = places(read);
        assertThat(places).as(read.text()).hasSize(4).allSatisfy(place -> assertThat(
                        place.path(KEY).asLong())
                .isEqualTo(named));
        // An entry of a list says the key alone, of any row.
        assertThat(places.subList(0, 3)).as(read.text()).allSatisfy(place -> assertThat(
                        place.path("guide").path("title").asText("none"))
                .isEqualTo(shown ? "a guide" : "none"));
    }

    @Test
    @DisplayName("a value is answered with the key of a hidden row, and keeps it whatever is written of the value")
    void theKeyInAValue() {
        namesItEverywhere(false);
        var aisle = of("aisle", "A2");
        put(VISITOR, "/shop/bookcase", of("bookcaseId", bookcase, "title", "two"))
                .is(200);
        put(
                        VISITOR,
                        "/shop/bookcase",
                        of("bookcaseId", bookcase, "shelf", aisle, "spare", aisle, "rack", of("shelf", aisle)))
                .is(200);
        namesItEverywhere(false);

        Answer read = get(VISITOR, "/shop/bookcase/" + bookcase).is(200);
        assertThat(read.at("spare").path("aisle").asText()).isEqualTo("A2");
        put(VISITOR, "/shop/bookcase", sentBack(read, "title", "three")).is(200);
        put(VISITOR, "/shop/bookcase/batch", list(sentBack(read, "title", "four")))
                .is(200);
        hide(0);
        namesItEverywhere(true);
    }

    @Test
    @DisplayName("a value takes another row that is shown, and none that is hidden and not its own")
    void anotherRow() {
        long other = pamphlet("another guide", 0);
        long never = pamphlet("never named", 1);
        put(VISITOR, "/shop/bookcase", of("bookcaseId", bookcase, "spare", of(KEY, never)))
                .is(404);
        put(VISITOR, "/shop/bookcase", of("bookcaseId", bookcase, "spare", of(KEY, other)))
                .is(200);

        Answer read = get(VISITOR, "/shop/bookcase/" + bookcase).is(200);
        assertThat(read.at("spare").path("guide").path("title").asText()).isEqualTo("another guide");
        assertThat(read.at("spare").path(KEY).asLong()).isEqualTo(other);
        assertThat(read.at("shelf").path(KEY).asLong()).isEqualTo(named);
        assertThat(read.at("rack").path("shelf").path(KEY).asLong()).isEqualTo(named);
    }
}
