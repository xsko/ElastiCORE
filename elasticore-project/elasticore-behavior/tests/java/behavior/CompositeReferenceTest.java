package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A reference to a row whose key has several fields (blueprint-inheritance): a request names the row by all of them
 * together, as it does by the one of a single key.
 */
class CompositeReferenceTest extends Behavior {

    @BeforeEach
    void keysHaveSeveralFields() {
        keysOfSeveralFields();
    }

    private Answer pitch(int aisle, int place) {
        return post(VISITOR, "/shop/pitch", of("aisle", aisle, "place", place, "label", "s" + place))
                .is(200);
    }

    private void pointsAt(long tent, int aisle, int place) {
        pointsAt(get(VISITOR, "/shop/tent/" + tent).is(200), aisle, place);
    }

    private void pointsAt(Answer read, int aisle, int place) {
        assertThat(read.at("pitchAisle").asInt()).as(read.text()).isEqualTo(aisle);
        assertThat(read.at("pitchPlace").asInt()).as(read.text()).isEqualTo(place);
        assertThat(read.at("pitch").at("/label").asText()).as(read.text()).isEqualTo("s" + place);
    }

    @Test
    @DisplayName("both together are stored, changed and searched, and an update without them keeps the reference")
    void bothTogether() {
        pitch(31, 1);
        pitch(31, 2);
        long id = post(VISITOR, "/shop/tent", of("colour", "red", "pitchAisle", 31, "pitchPlace", 1))
                .is(200)
                .id("tentId");
        pointsAt(id, 31, 1);

        // What a form does: the answer sent back, one value changed.
        Answer changed = put(
                        VISITOR,
                        "/shop/tent",
                        sentBack(get(VISITOR, "/shop/tent/" + id).is(200), "pitchPlace", 2))
                .is(200);
        pointsAt(changed, 31, 2);
        pointsAt(id, 31, 2);
        put(VISITOR, "/shop/tent", of("tentId", id, "colour", "blue")).is(200);
        pointsAt(id, 31, 2);

        Answer found = post(VISITOR, "/shop/tent/search", of("pitchAisle", 31, "pitchPlace", 2))
                .is(200);
        assertThat(found.at("content")).hasSize(1);
        // The rows it pointed at are as they were.
        for (int place = 1; place < 3; place++) {
            assertThat(get(VISITOR, "/shop/pitch/31/" + place)
                            .is(200)
                            .at("label")
                            .asText())
                    .isEqualTo("s" + place);
        }
    }

    @Test
    @DisplayName(
            "some of them are refused with the missing one, a row that is not there is not found, and nothing changes")
    void someOrNone() {
        pitch(32, 1);
        long id = post(VISITOR, "/shop/tent", of("pitchAisle", 32, "pitchPlace", 1))
                .is(200)
                .id("tentId");
        for (Map<String, Object> part : java.util.List.of(of("pitchAisle", 32), of("pitchPlace", 1))) {
            String missing = part.containsKey("pitchAisle") ? "pitchPlace" : "pitchAisle";
            assertThat(post(VISITOR, "/shop/tent", part).is(400).text())
                    .contains("reference-incomplete")
                    .contains(missing);
            part.put("tentId", id);
            assertThat(put(VISITOR, "/shop/tent", part).is(400).text()).contains(missing);
        }
        Map<String, Object> nowhere = of("pitchAisle", 32, "pitchPlace", 99);
        post(VISITOR, "/shop/tent", nowhere).is(404);
        nowhere.put("tentId", id);
        put(VISITOR, "/shop/tent", nowhere).is(404);
        pointsAt(id, 32, 1);

        Answer without = post(VISITOR, "/shop/tent", of("colour", "none")).is(200);
        assertThat(without.at("pitchAisle").isNumber()).as(without.text()).isFalse();
    }

    /** One @JoinColumn names one column: with a filter on the rows of the other entity the application did not start. */
    @Test
    @DisplayName("rows a filter may hide are referred to by both fields, required or not, read at once or later")
    void behindARowFilter() {
        for (int no = 1; no < 3; no++) {
            post(VISITOR, "/shop/bunk", of("cabin", "C33", "no", no, "gone", 0)).is(200);
            post(VISITOR, "/shop/stub", of("grade", "F1", "no", 330 + no, "gone", 0))
                    .is(200);
        }
        Map<String, Object> all = of("bedCabin", "C33", "bedNo", 1, "spareCabin", "C33", "spareNo", 2);
        all.putAll(of("cotCabin", "C33", "cotNo", 2, "nookCabin", "C33", "nookNo", 1));
        all.putAll(of("stubGrade", "F1", "stubNo", 331, "keptGrade", "F1", "keptNo", 332));
        long id = post(VISITOR, "/shop/sleeper", all).is(200).id("sleeperId");
        Answer read = get(VISITOR, "/shop/sleeper/" + id).is(200);
        all.forEach((name, value) ->
                assertThat(read.at(name).asText()).as(name + read.text()).isEqualTo("" + value));

        for (String required : new String[] {"bedNo", "cotNo", "stubNo"}) {
            Map<String, Object> less = new java.util.LinkedHashMap<>(all);
            less.remove(required);
            post(VISITOR, "/shop/sleeper", less).is(400);
            less.put(required, 99);
            post(VISITOR, "/shop/sleeper", less).is(404);
        }
        for (String[] optional :
                new String[][] {{"spareCabin", "spareNo"}, {"nookCabin", "nookNo"}, {"keptGrade", "keptNo"}}) {
            all.remove(optional[0]);
            all.remove(optional[1]);
        }
        post(VISITOR, "/shop/sleeper", all).is(200);
    }
}
