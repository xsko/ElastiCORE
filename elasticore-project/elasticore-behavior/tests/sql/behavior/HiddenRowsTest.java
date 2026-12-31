package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A row filter in the model ({@code @jpa:SQLRestriction}), an entity's own and that of the {@code @abstract} parent it
 * extends: a row it hides is in no answer. Over MyBatis the model's line does nothing, as the build says, and the
 * condition is in the mapper's {@code <sql id="from">}, as the build says too (overrides/).
 */
class HiddenRowsTest extends Behavior {
    private static final String HELD = "heldPamphletId";
    private static final String SEEN = "seenPamphletId";

    @ParameterizedTest(name = "{0}")
    @CsvSource({"leaflet, leafletId, leaflets, withdrawn", "pamphlet, pamphletId, pamphlets, withheld"})
    @DisplayName("a hidden row is in no list, no search and no count, is not found by its key, and stays in its table")
    void aHiddenRow(String entity, String key, String table, String hidden) {
        String path = "/shop/" + entity;
        long shown = post(VISITOR, path, of("title", "seen " + entity, hidden, 0))
                .is(200)
                .id(key);
        long gone = post(VISITOR, path, of("title", "gone " + entity, hidden, 1))
                .is(200)
                .id(key);

        get(VISITOR, path + "/" + shown).is(200);
        get(VISITOR, path + "/" + gone).is(404);
        put(VISITOR, path, of(key, shown, "title", "seen " + entity)).is(200);
        put(VISITOR, path, of(key, gone, "title", "changed")).is(404);
        send(VISITOR, "DELETE", path + "/" + gone, null).is(404);

        assertThat(keys(post(VISITOR, path + "/search", of()).is(200), key))
                .contains(shown)
                .doesNotContain(gone);
        Answer found =
                post(VISITOR, path + "/search", of("title", "gone " + entity)).is(200);
        assertThat(keys(found, key)).isEmpty();
        assertThat(found.at("totalElements").asInt(-1)).as(found.text()).isZero();
        assertThat(keys(post(VISITOR, path + "/search", of(key, gone)).is(200), key))
                .isEmpty();

        assertThat(stored.row(table, key, gone)).containsEntry("title", "gone " + entity);
    }

    @Test
    @DisplayName("a row that names a hidden row is answered with its key alone, can be changed, and keeps it")
    void aRowThatNamesAHiddenRow() {
        rowsAreHiddenByTheModel();
        String key = LAYERED ? "pamphletPamphletId" : "pamphletId";
        long shown = post(VISITOR, "/shop/pamphlet", of("title", "named and shown", "withheld", 0))
                .is(200)
                .id("pamphletId");
        long named = post(VISITOR, "/shop/pamphlet", of("title", "named", "withheld", 0))
                .is(200)
                .id("pamphletId");
        long never = post(VISITOR, "/shop/pamphlet", of("title", "never named", "withheld", 1))
                .is(200)
                .id("pamphletId");
        long first = post(VISITOR, "/shop/booklet", of("title", "first", "withheld", 0, key, shown))
                .is(200)
                .id("bookletId");
        long booklet = post(VISITOR, "/shop/booklet", of("title", "second", "withheld", 0, key, named))
                .is(200)
                .id("bookletId");
        stored.set("pamphlets", "pamphletId", named, "withheld", 1);

        Answer read = get(VISITOR, "/shop/booklet/" + booklet).is(200);
        assertThat(read.at(key).asLong()).as(read.text()).isEqualTo(named);
        assertThat(read.at("pamphlet").isMissingNode() || read.at("pamphlet").isNull())
                .as(read.text())
                .isTrue();
        // One such row takes no other out of the page.
        assertThat(keys(post(VISITOR, "/shop/booklet/search", of()).is(200), "bookletId"))
                .contains(first, booklet);
        // Its answer says the key, so a search by it finds the row.
        assertThat(keys(post(VISITOR, "/shop/booklet/search", of(key, named)).is(200), "bookletId"))
                .containsExactly(booklet);

        put(VISITOR, "/shop/booklet", of("bookletId", booklet, "title", "third"))
                .is(200);
        put(VISITOR, "/shop/booklet", sentBack(read, "title", "fourth")).is(200);
        put(VISITOR, "/shop/booklet/batch", list(sentBack(read, "title", "fifth")))
                .is(200);
        put(VISITOR, "/shop/booklet", of("bookletId", booklet, "title", "sixth", key, never))
                .is(404);
        post(VISITOR, "/shop/booklet", of("title", "new", "withheld", 0, key, named))
                .is(404);
        assertThat(stored.row("booklet", "bookletId", booklet))
                .containsEntry("title", "fifth")
                .containsEntry("pamphletPamphletId", named);

        // Hidden by the request itself: written and answered so, and then read by nobody.
        Answer hidden = put(VISITOR, "/shop/booklet", of("bookletId", booklet, "withheld", 1))
                .is(200);
        assertThat(hidden.at("withheld").asInt()).as(hidden.text()).isEqualTo(1);
        assertThat(hidden.at("title").asText()).as(hidden.text()).isEqualTo("fifth");
        get(VISITOR, "/shop/booklet/" + booklet).is(404);
        assertThat(stored.row("booklet", "bookletId", booklet))
                .containsEntry("withheld", 1)
                .containsEntry("pamphletPamphletId", named);
    }

    @Test
    @DisplayName("a row that cannot be without the hidden row it names, which names one itself, is found and changed")
    void aRequiredHiddenRowThatNamesOneItself() {
        rowsAreHiddenByTheModel();
        String origin = "originPamphletId";
        long first = post(VISITOR, "/shop/pamphlet", of("title", "an origin", "withheld", 0))
                .is(200)
                .id("pamphletId");
        long named = post(VISITOR, "/shop/pamphlet", of("title", "with an origin", "withheld", 0, origin, first))
                .is(200)
                .id("pamphletId");
        long card = post(VISITOR, "/shop/bookletCard", of("title", "one", HELD, named, SEEN, first))
                .is(200)
                .id("cardId");
        stored.set("pamphlets", "pamphletId", named, "withheld", 1);

        Answer read = get(VISITOR, "/shop/bookletCard/" + card).is(200);
        assertThat(read.at(HELD).asLong()).as(read.text()).isEqualTo(named);
        assertThat(keys(post(VISITOR, "/shop/bookletCard/search", of()).is(200), "cardId"))
                .contains(card);
        put(VISITOR, "/shop/bookletCard", sentBack(read, "title", "two")).is(200);
        assertThat(stored.row("booklet_card", "cardId", card))
                .containsEntry("title", "two")
                .containsEntry(HELD, named);
    }

    @Test
    @DisplayName("a page of a search fetches a required reference, and a row whose reference is hidden is in the page")
    void aRequiredHiddenRowThatASearchFetches() {
        rowsAreHiddenByTheModel();
        long shown = pamphlet("shown to all");
        long named = pamphlet("told to nobody");
        long other = bookletCard("beside it", shown, shown);
        long card = bookletCard("before it", shown, named);
        stored.set("pamphlets", "pamphletId", named, "withheld", 1);

        for (Answer page : List.of(
                post(VISITOR, "/shop/bookletCard/search", of()),
                post(VISITOR, "/shop/bookletCard/search", of("title", "before it")))) {
            assertThat(keys(page.is(200), "cardId")).contains(card);
            assertThat(page.text()).doesNotContain("told to nobody");
        }
        assertThat(keys(post(VISITOR, "/shop/bookletCard/search", of()), "cardId"))
                .contains(other);
        Answer read = get(VISITOR, "/shop/bookletCard/" + card).is(200);
        assertThat(read.at(SEEN).asLong()).as(read.text()).isEqualTo(named);
        assertThat(read.text()).doesNotContain("told to nobody");
    }

    @Test
    @DisplayName("so it is where another field has the key, and where the reference is lazy")
    void aRequiredHiddenRowByAnotherField() {
        rowsAreHiddenByTheModel();
        long label = pamphlet("told by a number");
        long spare = pamphlet("told of a spare");
        long slot = post(
                        VISITOR,
                        "/shop/bookletSlot",
                        of("title", "one", "labelNo", label, "labelPamphletId", label, "sparePamphletId", spare))
                .is(200)
                .id("slotId");
        for (long hidden : List.of(label, spare)) {
            stored.set("pamphlets", "pamphletId", hidden, "withheld", 1);

            Answer page = post(VISITOR, "/shop/bookletSlot/search", of()).is(200);
            assertThat(keys(page, "slotId")).contains(slot);
            for (Map<String, Object> by : List.of(of("labelPamphletId", label), of("sparePamphletId", spare))) {
                assertThat(keys(post(VISITOR, "/shop/bookletSlot/search", by).is(200), "slotId"))
                        .as(by.toString())
                        .containsExactly(slot);
            }
            Answer read = get(VISITOR, "/shop/bookletSlot/" + slot).is(200);
            assertThat(read.at("labelNo").asLong()).as(read.text()).isEqualTo(label);
            assertThat(read.at("sparePamphletId").asLong()).as(read.text()).isEqualTo(spare);
            put(VISITOR, "/shop/bookletSlot", of("slotId", slot, "title", "with " + hidden))
                    .is(200);
            assertThat(stored.row("booklet_slot", "slotId", slot))
                    .containsEntry("title", "with " + hidden)
                    .containsEntry("labelNo", label)
                    .containsEntry("sparePamphletId", spare);
        }
    }

    @Test
    @DisplayName("a key another field has names a row that is read, or the one the row has")
    void aKeyInAnotherField() {
        rowsAreHiddenByTheModel();
        long label = pamphlet("a label");
        long hidden = pamphlet("a hidden label");
        long spare = pamphlet("a spare for a label");
        long slot = post(VISITOR, "/shop/bookletSlot", slot(null, label, spare))
                .is(200)
                .id("slotId");
        stored.set("pamphlets", "pamphletId", hidden, "withheld", 1);

        for (long other : new long[] {hidden, 987654321L}) {
            put(VISITOR, "/shop/bookletSlot", slot(slot, other, spare)).is(404);
            post(VISITOR, "/shop/bookletSlot", slot(null, other, spare)).is(404);
        }
        assertThat(stored.row("booklet_slot", "slotId", slot)).containsEntry("labelNo", label);

        stored.set("pamphlets", "pamphletId", label, "withheld", 1);
        put(VISITOR, "/shop/bookletSlot", slot(slot, label, spare)).is(200);
        assertThat(stored.row("booklet_slot", "slotId", slot)).containsEntry("labelNo", label);
    }

    private static Object slot(Long slot, long label, long spare) {
        return of(
                "slotId",
                slot,
                "title",
                "of a label",
                "labelNo",
                label,
                "labelPamphletId",
                label,
                "sparePamphletId",
                spare);
    }

    @Test
    @DisplayName("a required reference is still required, and none is made to a hidden row")
    void aRequiredReferenceIsWritten() {
        rowsAreHiddenByTheModel();
        long shown = pamphlet("shown");
        long named = pamphlet("hidden later");
        long card = bookletCard("one", shown, named);
        stored.set("pamphlets", "pamphletId", named, "withheld", 1);

        post(VISITOR, "/shop/bookletCard", of("title", "new", HELD, shown, SEEN, named))
                .is(404);
        post(VISITOR, "/shop/bookletCard", of("title", "new", HELD, named, SEEN, shown))
                .is(404);
        post(VISITOR, "/shop/bookletCard", of("title", "new", HELD, shown, SEEN, null))
                .is(400);
        post(VISITOR, "/shop/bookletCard", of("title", "new", HELD, shown)).is(400);
        put(VISITOR, "/shop/bookletCard", of("cardId", card, HELD, named)).is(404);
        put(VISITOR, "/shop/bookletCard", of("cardId", card, "title", "two")).is(200);
        assertThat(stored.row("booklet_card", "cardId", card))
                .containsEntry("title", "two")
                .containsEntry(HELD, shown)
                .containsEntry(SEEN, named);
    }

    @Test
    @DisplayName(
            "a row that names a hidden row is changed and keeps its key, whoever hides it: the model or the mapper")
    void anUnchangedReference() {
        String key = LAYERED ? "pamphletPamphletId" : "pamphletId";
        long named = post(VISITOR, "/shop/pamphlet", of("title", "still named", "withheld", 0))
                .is(200)
                .id("pamphletId");
        long booklet = post(VISITOR, "/shop/booklet", of("title", "one", "withheld", 0, key, named))
                .is(200)
                .id("bookletId");
        Answer read = get(VISITOR, "/shop/booklet/" + booklet).is(200);
        stored.set("pamphlets", "pamphletId", named, "withheld", 1);
        get(VISITOR, "/shop/pamphlet/" + named).is(404);

        put(VISITOR, "/shop/booklet", of("bookletId", booklet, "title", "two")).is(200);
        put(VISITOR, "/shop/booklet", sentBack(read, "title", "three")).is(200);
        put(VISITOR, "/shop/booklet/batch", list(sentBack(read, "title", "four")))
                .is(200);
        assertThat(stored.row("booklet", "bookletId", booklet))
                .containsEntry("title", "four")
                .containsEntry("pamphletPamphletId", named);
        // Nothing of the hidden row is in an answer of the one that names it.
        assertThat(get(VISITOR, "/shop/booklet/" + booklet).is(200).text()).doesNotContain("still named");
        assertThat(post(VISITOR, "/shop/booklet/search", of("title", "four"))
                        .is(200)
                        .text())
                .contains("four")
                .doesNotContain("still named");

        if (LAYERED && !"jpa".equals(STORE)) return; // no check there but the foreign key
        long other = post(VISITOR, "/shop/pamphlet", of("title", "never named", "withheld", 1))
                .is(200)
                .id("pamphletId");
        put(VISITOR, "/shop/booklet", of("bookletId", booklet, key, other)).is(404);
        post(VISITOR, "/shop/booklet", of("title", "new", "withheld", 0, key, named))
                .is(404);
    }

    @Test
    @DisplayName("a root is deleted with every member it has, one hidden among them")
    void aHiddenMemberGoesWithItsRoot() {
        membersAreWritten();
        Answer made = post(
                        VISITOR,
                        "/shop/leaflet",
                        of(
                                "title",
                                "with sheets",
                                "withdrawn",
                                0,
                                "sheets",
                                list(of("text", "one", "withheld", 0), of("text", "two", "withheld", 0))))
                .is(200);
        long leaflet = made.id("leafletId");
        List<Long> sheets = new ArrayList<>();
        for (JsonNode sheet : get(VISITOR, "/shop/leaflet/" + leaflet).is(200).at("sheets")) {
            sheets.add(sheet.path("sheetId").asLong());
        }
        assertThat(sheets).as(made.text()).hasSize(2);
        stored.set("leaflet_sheet", "sheetId", sheets.get(1), "withheld", 1);

        send(VISITOR, "DELETE", "/shop/leaflet/" + leaflet, null).is(200);
        assertThat(stored.row("leaflets", "leafletId", leaflet)).isNull();
        for (Long sheet : sheets) {
            assertThat(stored.row("leaflet_sheet", "sheetId", sheet)).isNull();
        }
    }

    private long pamphlet(String title) {
        return post(VISITOR, "/shop/pamphlet", of("title", title, "withheld", 0))
                .is(200)
                .id("pamphletId");
    }

    private long bookletCard(String title, long held, long seen) {
        return post(VISITOR, "/shop/bookletCard", of("title", title, HELD, held, SEEN, seen))
                .is(200)
                .id("cardId");
    }

    private static List<Long> keys(Answer answer, String key) {
        List<Long> found = new ArrayList<>();
        for (JsonNode row : answer.at("content")) found.add(row.path(key).asLong());
        return found;
    }
}
