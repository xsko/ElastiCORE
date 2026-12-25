package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The lists of a row, read by another request than the one that wrote it, with spring.jpa.open-in-view off (application.yml). */
class ListsTest extends Behavior {

    private static Map<String, Object> page(String label, String sound) {
        return of("label", label, "clip", of("sound", sound));
    }

    @Test
    @DisplayName("texts, numbers, codes, value objects and a value in one: read, found, kept, replaced and emptied")
    void everyKindOfList() {
        valuesHoldValues();
        String name = "album " + System.nanoTime();
        Map<String, Object> lists = of(
                "tags",
                list("a", "b"),
                "years",
                list(2025, 2026),
                "moods",
                list("C", "L"),
                "pages",
                list(page("p1", "s1"), page("p2", "s2")),
                "cover",
                "AQID");
        Map<String, Object> body = of("name", name);
        body.putAll(lists);
        long id = post(VISITOR, "/shop/album", body).is(200).id("albumId");

        holds(get(VISITOR, "/shop/album/" + id).is(200), lists);
        Answer found = post(VISITOR, "/shop/album/search", of("name", name)).is(200);
        assertThat(found.at("content")).hasSize(1);
        holds(new Answer(200, found.text(), found.at("content").get(0)), lists);

        // An update that does not say them, one that sends the answer back, and what another request reads then.
        holds(put(VISITOR, "/shop/album", of("albumId", id, "name", name)).is(200), lists);
        holds(
                put(
                                VISITOR,
                                "/shop/album",
                                sentBack(get(VISITOR, "/shop/album/" + id).is(200), "name", name))
                        .is(200),
                lists);
        holds(get(VISITOR, "/shop/album/" + id).is(200), lists);

        Map<String, Object> others = of(
                "tags",
                list("c"),
                "years",
                list(),
                "moods",
                list("L"),
                "pages",
                list(page("p2", "s3")),
                "cover",
                "BAU=");
        Map<String, Object> change = of("albumId", id, "name", name);
        change.putAll(others);
        put(VISITOR, "/shop/album", change).is(200);
        holds(get(VISITOR, "/shop/album/" + id).is(200), others);
    }

    private static void holds(Answer answer, Map<String, Object> lists) {
        assertThat(answer.at("tags").toString()).isEqualTo(json(lists.get("tags")));
        // An empty list may be left out of an answer.
        assertThat(
                        answer.at("years").isMissingNode()
                                ? "[]"
                                : answer.at("years").toString())
                .isEqualTo(json(lists.get("years")));
        assertThat(answer.at("moods").toString()).isEqualTo(json(lists.get("moods")));
        assertThat(answer.at("cover").asText()).isEqualTo(lists.get("cover"));
        for (Object page : (Iterable<?>) lists.get("pages")) {
            Map<?, ?> p = (Map<?, ?>) page;
            assertThat(answer.at("pages").toString())
                    .contains("\"" + p.get("label") + "\"", "\"" + ((Map<?, ?>) p.get("clip")).get("sound") + "\"");
        }
        assertThat(answer.at("pages")).hasSize(((java.util.List<?>) lists.get("pages")).size());
    }

    private static String json(Object list) {
        StringBuilder out = new StringBuilder("[");
        for (Object item : (Iterable<?>) list) {
            if (out.length() > 1) out.append(',');
            out.append(item instanceof String ? "\"" + item + "\"" : item);
        }
        return out.append(']').toString();
    }
}
