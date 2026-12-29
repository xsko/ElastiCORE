package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A value object the API holds itself, that refers to rows a filter hides: one it requires, and one read when asked for. */
class HiddenWholeValuesTest extends Behavior {

    private long guide;
    private long other;
    private long bookcase;

    @BeforeEach
    void aBookcaseWhoseGuidesAreHidden() {
        Assumptions.assumeTrue(
                "jpa".equals(STORE) && !LAYERED, "the API holds the value itself under ddd and hexagonal");
        guide = pamphlet("a guide");
        other = pamphlet("another");
        var shelf = of("aisle", "A", "guide", of("pamphletId", guide), "other", of("pamphletId", other));
        bookcase = post(
                        VISITOR,
                        "/shop/bookcase",
                        of("title", "one", "shelf", shelf, "spare", shelf, "rack", of("label", "r", "shelf", shelf)))
                .is(200)
                .id("bookcaseId");
        for (long hidden : List.of(guide, other)) stored.set("pamphlets", "pamphletId", hidden, "withheld", 1);
    }

    private long pamphlet(String title) {
        return post(VISITOR, "/shop/pamphlet", of("title", title, "withheld", 0))
                .is(200)
                .id("pamphletId");
    }

    /** The keys in the table, those of the guides first, read by the names the naming dictionary of the combination gives them. */
    private List<Long> keys() {
        Map<String, Object> row = stored.row("bookcase", "bookcaseId", bookcase);
        List<Long> keys = new java.util.ArrayList<>();
        for (String word : List.of("guid", "other")) {
            row.forEach((field, value) -> {
                String name = field.toLowerCase(java.util.Locale.ROOT);
                if (name.contains(word) && name.contains("other") == word.equals("other")) {
                    keys.add(value == null ? null : ((Number) value).longValue());
                }
            });
        }
        return keys;
    }

    @Test
    @DisplayName("the row is read and found, without the hidden rows, and keeps their keys whatever is written of it")
    void theKeysStay() {
        List<Long> all = List.of(guide, guide, guide, other, other, other);
        assertThat(keys()).isEqualTo(all);
        Answer read = get(VISITOR, "/shop/bookcase/" + bookcase).is(200);
        assertThat(read.at("shelf").path("aisle").asText()).as(read.text()).isEqualTo("A");
        assertThat(read.at("shelf").path("guide").isNull()).as(read.text()).isTrue();
        assertThat(read.at("rack").path("shelf").path("other").isNull())
                .as(read.text())
                .isTrue();
        Answer page = post(VISITOR, "/shop/bookcase/search", of("title", "one")).is(200);
        assertThat(page.text()).contains("\"bookcaseId\":" + bookcase).doesNotContain("a guide", "$");

        put(VISITOR, "/shop/bookcase", of("bookcaseId", bookcase, "title", "two"))
                .is(200);
        assertThat(keys()).isEqualTo(all);
        put(VISITOR, "/shop/bookcase", sentBack(read, "title", "three")).is(200);
        assertThat(keys()).isEqualTo(all);
        var aisle = of("aisle", "A2");
        put(
                        VISITOR,
                        "/shop/bookcase",
                        of("bookcaseId", bookcase, "shelf", aisle, "spare", aisle, "rack", of("shelf", aisle)))
                .is(200);
        assertThat(keys()).isEqualTo(all);
        assertThat(get(VISITOR, "/shop/bookcase/" + bookcase)
                        .is(200)
                        .at("spare")
                        .path("aisle")
                        .asText())
                .isEqualTo("A2");
    }

    @Test
    @DisplayName(
            "a value taken over from an @abstract class: an unknown row is refused, a hidden one is refused, and none is no value")
    void aValueTakenOverFromAClassAbove() {
        long shown = pamphlet("a shown guide");
        long hidden = pamphlet("a hidden guide");
        stored.set("pamphlets", "pamphletId", hidden, "withheld", 1);

        long sled = post(VISITOR, "/shop/sled", of("title", "no value")).is(200).id("sledId");
        JsonNode read = get(VISITOR, "/shop/sled/" + sled).is(200).body();
        assertThat(read.path("shelf").isMissingNode() || read.path("shelf").isNull())
                .isTrue();

        assertThat(post(
                                VISITOR,
                                "/shop/sled",
                                of("title", "unknown", "shelf", of("aisle", "A", "guide", of("pamphletId", 987654321))))
                        .is(404)
                        .at("code")
                        .asText())
                .isEqualTo("reference.Sled.shelf.guide");
        assertThat(post(
                                VISITOR,
                                "/shop/sled",
                                of("title", "hidden", "shelf", of("aisle", "A", "guide", of("pamphletId", hidden))))
                        .is(404)
                        .at("code")
                        .asText())
                .isEqualTo("reference.Sled.shelf.guide");
        long withRow = post(
                        VISITOR,
                        "/shop/sled",
                        of("title", "shown", "shelf", of("aisle", "A", "guide", of("pamphletId", shown))))
                .is(200)
                .id("sledId");
        assertThat(get(VISITOR, "/shop/sled/" + withRow)
                        .is(200)
                        .at("shelf")
                        .path("aisle")
                        .asText())
                .isEqualTo("A");
    }

    @Test
    @DisplayName("a request names another row, or takes a shown one away: that one is written, the others stay")
    void anotherRow() {
        long unseen = pamphlet("one more");
        stored.set("pamphlets", "pamphletId", unseen, "withheld", 1);
        List<Long> before = keys();
        put(
                        VISITOR,
                        "/shop/bookcase",
                        of("bookcaseId", bookcase, "shelf", of("aisle", "B", "guide", of("pamphletId", unseen))))
                .is(404);
        assertThat(keys()).isEqualTo(before);

        long next = pamphlet("the next");
        var sent = of("aisle", "B", "guide", of("pamphletId", next));
        put(VISITOR, "/shop/bookcase", of("bookcaseId", bookcase, "shelf", sent))
                .is(200);
        assertThat(keys()).containsExactly(next, guide, guide, other, other, other);

        stored.set("pamphlets", "pamphletId", other, "withheld", 0);
        put(VISITOR, "/shop/bookcase", of("bookcaseId", bookcase, "spare", of("aisle", "C")))
                .is(200);
        assertThat(keys()).containsExactly(next, guide, guide, other, null, other);
    }
}
