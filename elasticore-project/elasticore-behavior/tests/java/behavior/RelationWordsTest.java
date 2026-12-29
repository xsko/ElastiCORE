package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A word on a relation means what it means on any other field: for the row an answer shows of it and for the key a request
 * names it by. What a word says is {@link EveryMarkTest}'s table, so that a declared relation and one of an
 * {@code @abstract} class cannot be wrong alike.
 */
class RelationWordsTest extends Behavior {

    /** The relations of hinge.yml, each named by its words as the fields of EveryMarkTest are. */
    private static final String[] WORDS = "pl ro ni wo nt ji vr vw vc fx ig rx wx woro vwro igro rxwo wxro".split(" ");

    private static String key(String word) {
        return word + "NutId";
    }

    /** The stored field of a relation: layered MongoDB keeps the relation itself, elsewhere its key. */
    private static String column(String word) {
        if (!"mongo".equals(STORE)) return word + "_nut_id";
        return LAYERED ? word : key(word);
    }

    /** The name a stored value is read by in the document. */
    private static String storedName(String word) {
        return "mongo".equals(STORE) && LAYERED ? word : key(word);
    }

    private Map<String, Long> nuts(String title) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String word : WORDS) {
            out.put(
                    word,
                    post(VISITOR, "/account/nut", of("title", title + "-" + word + "-"))
                            .is(200)
                            .id("nutId"));
        }
        return out;
    }

    /** A body that names the row of each relation both ways: by its key, and as the nested row. */
    private static Map<String, Object> naming(Map<String, Object> body, Map<String, Long> nuts) {
        nuts.forEach((word, nut) -> {
            body.put(key(word), nut);
            body.put(word, of("nutId", nut));
        });
        return body;
    }

    private void shown(String by, JsonNode row, Map<String, Object> stored, List<String> wrong) {
        for (String word : WORDS) {
            boolean shows = EveryMarkTest.asItIs(word);
            JsonNode id = row.path(key(word));
            if (shows != id.isNumber()
                    || (shows && id.asLong() != ((Number) stored.get(storedName(word))).longValue())) {
                wrong.add(by + (shows ? " leaves out " : " shows ") + key(word) + ": " + id);
            }
            // The nested row is an answer's: some lists answer the key alone.
            if (!shows && !row.path(word).isMissingNode()) wrong.add(by + " shows " + word + ": " + row.path(word));
        }
    }

    private void theWordsHold(String table) {
        String path = "/account/" + table;
        String id = table + "Id";
        String run = table + System.nanoTime();
        Map<String, Long> first = nuts(run + "a");
        List<String> wrong = new ArrayList<>();

        long row = post(VISITOR, path, naming(of("name", run), first)).is(200).id(id);
        Map<String, Object> made = stored.row(table, id, row);
        for (String word : WORDS) {
            Object expected = EveryMarkTest.created(word) ? first.get(word) : null;
            if (!same(made.get(storedName(word)), expected))
                wrong.add("a create sets " + word + " to " + made.get(storedName(word)));
            // What the server sets, as code of the application would.
            if (expected == null) stored.set(table, id, row, column(word), first.get(word));
        }
        Map<String, Object> now = stored.row(table, id, row);

        shown("a read", get(VISITOR, path + "/" + row).is(200).body(), now, wrong);
        shown(
                "a search",
                post(VISITOR, path + "/search", of("name", run))
                        .is(200)
                        .at("content")
                        .get(0),
                now,
                wrong);
        String file = post(VISITOR, path + "/export", of("search", of("name", run)))
                .is(200)
                .text();
        if (!file.contains(run)) wrong.add("the export has not the row");
        for (String word : WORDS) {
            if (!EveryMarkTest.asItIs(word) && file.contains(run + "a-" + word + "-"))
                wrong.add("the export has " + word);
            for (String by : new String[] {key(word), word + ".title"}) {
                int sorted = post(VISITOR, path + "/search", of("name", run, "sortCode", by + "-"))
                        .status();
                if (!EveryMarkTest.asItIs(word) && sorted != 400) wrong.add("a sort by " + by + " is " + sorted);
            }
        }

        // A search says nothing of a relation @writeonly keeps from the answers: a key sent for it is not looked at.
        String fields = graphQl(
                        VISITOR,
                        "{ __type(name: \"" + Character.toUpperCase(table.charAt(0)) + table.substring(1)
                                + "\") { fields { name } } }")
                .toString();
        assertThat(fields).contains("\"name\":\"name\"");
        for (String word : WORDS) {
            if (EveryMarkTest.asItIs(word)) continue;
            JsonNode found = post(VISITOR, path + "/search", of("name", run, key(word), 987654321))
                    .is(200)
                    .at("content");
            if (List.of("wo", "nt", "woro", "rxwo").contains(word) && found.size() != 1)
                wrong.add("a search looks at " + key(word));
            if (fields.contains("\"" + key(word) + "\"") || fields.contains("\"" + word + "\""))
                wrong.add("GraphQL has " + word);
        }

        Map<String, Long> second = nuts(run + "b");
        JsonNode answer = put(VISITOR, path, naming(of(id, row, "name", run), second))
                .is(200)
                .body();
        Map<String, Object> after = stored.row(table, id, row);
        shown("an update", answer, after, wrong);
        for (String word : WORDS) {
            Object expected = EveryMarkTest.updated(word) ? second.get(word) : now.get(storedName(word));
            if (!same(after.get(storedName(word)), expected)) {
                wrong.add("an update makes " + word + " " + after.get(storedName(word)) + " for " + expected);
            }
        }
        assertThat(wrong).isEmpty();
    }

    private static boolean same(Object a, Object b) {
        return a == null || b == null ? a == b : ((Number) a).longValue() == ((Number) b).longValue();
    }

    @Test
    @DisplayName("on a relation the row declares")
    void declared() {
        theWordsHold("clasp");
    }

    @Test
    @DisplayName("on a relation the row takes over from an abstract class")
    void takenOver() {
        theWordsHold("latch");
    }
}
