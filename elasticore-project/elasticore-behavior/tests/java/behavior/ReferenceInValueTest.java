package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The entity a value object refers to, in an answer that holds the value itself: its key and its plain fields, each as the
 * entity's own API shows it, and nothing else - whatever marks the others have.
 */
class ReferenceInValueTest extends Behavior {

    private long warden;

    /** What the entity's own API answers of the fields the reference may show, by their names in the class. */
    private Map<String, JsonNode> plain;

    private void aWardenWithEveryMark() {
        valuesHoldValues();
        Assumptions.assumeTrue(EveryMarkTest.WHOLE, "the DTO of the value, in layered JPA, holds the entity's DTO");
        Map<String, Object> body = of("name", "warden " + System.nanoTime(), "secret", "Secret-1", "rank", "RANK-1");
        body.putAll(of("phone", "010-1234-5678", "hint", "HINT-1", "born", "2026-12-25"));
        body.putAll(
                of("medal", of("shape", "round", "metal", "tin"), "cabinet", of("shelf", "SHELF-1", "lock", "LOCK-1")));
        for (String field : EveryMarkTest.FIELDS) body.put(EveryMarkTest.inJson(field), "k-" + field);
        body.put(
                "bossWardenId",
                post(ADMIN, "/shop/warden", of("name", "boss")).is(200).id("wardenId"));
        warden = post(ADMIN, "/shop/warden", body).is(200).id("wardenId");
        // Those no request sets.
        for (String field : EveryMarkTest.FIELDS) stored.set("warden", "wardenId", warden, field, "k-" + field);

        JsonNode itself = get(VISITOR, "/shop/warden/" + warden).is(200).body();
        plain = new TreeMap<>();
        for (String field : new String[] {"wardenId", "name", "born", "medal"}) plain.put(field, itself.path(field));
        for (String field : EveryMarkTest.FIELDS) {
            if (EveryMarkTest.asItIs(field)) plain.put(field, itself.path(EveryMarkTest.inJson(field)));
        }
        assertThat(plain).hasSize(13);
        // The id a domain model has beside a relation; the relation itself is not there.
        if (!LAYERED) plain.put("bossWardenId", itself.path("bossWardenId"));
        assertThat(plain.values()).noneMatch(v -> v.isMissingNode() || v.isNull());
    }

    private Map<String, Object> stand(String city) {
        return of("city", city, "warden", of("wardenId", warden), "deputy", of("wardenId", warden));
    }

    private long duty(String name) {
        Map<String, Object> watch = of("label", "w", "stand", stand("Busan"), "helpers", list(of("wardenId", warden)));
        return post(VISITOR, "/shop/duty", of("name", name, "stand", stand("Seoul"), "watch", watch))
                .is(200)
                .id("dutyId");
    }

    /** The value's own reference, one it takes over from an @abstract class, and one of a list. */
    private void isPlain(JsonNode duty, JsonNode watch) {
        isPlain(duty.path("stand").path("warden"));
        isPlain(duty.path("stand").path("deputy"));
        isPlain(watch.path("stand").path("warden"));
        isPlain(watch.path("stand").path("deputy"));
        assertThat(watch.path("helpers")).hasSize(1);
        isPlain(watch.path("helpers").get(0));
    }

    private void isPlain(JsonNode said) {
        Map<String, JsonNode> fields = new TreeMap<>();
        said.fields().forEachRemaining(f -> fields.put(f.getKey(), f.getValue()));
        assertThat(fields).isEqualTo(plain);
    }

    @Test
    @DisplayName("a read, a search and an export have the key and the plain fields, in a value and in a value of it")
    void anAnswerHasThePlainFields() {
        aWardenWithEveryMark();
        String name = "duty " + System.nanoTime();
        long id = duty(name);

        JsonNode read = get(VISITOR, "/shop/duty/" + id).is(200).body();
        isPlain(read, read.path("watch"));
        JsonNode found = post(VISITOR, "/shop/duty/search", of("name", name))
                .is(200)
                .at("content")
                .get(0);
        isPlain(found, found.path("watch"));

        String file =
                post(VISITOR, "/shop/duty/export", of("name", name)).is(200).text();
        assertThat(file)
                .contains("k-pl", "k-ro")
                .doesNotContain("pbkdf2", "RANK-1", "1234", "HINT-1", "SHELF-1", "LOCK-1");
        for (String field : EveryMarkTest.FIELDS) {
            if (!EveryMarkTest.asItIs(field)) assertThat(file).doesNotContain("k-" + field);
        }
    }

    @Test
    @DisplayName(
            "a value held twice has the list of each place apart, and a row sent back as read adds nothing to them")
    void aListForEachPlace() {
        aWardenWithEveryMark();
        long other = post(ADMIN, "/shop/warden", of("name", "other")).is(200).id("wardenId");
        Map<String, Object> watch = of("label", "w", "helpers", list(of("wardenId", warden)));
        Map<String, Object> spare = of("label", "s", "helpers", list(of("wardenId", other), of("wardenId", warden)));
        long id = post(VISITOR, "/shop/duty", of("name", "twice", "watch", watch, "spare", spare))
                .is(200)
                .id("dutyId");
        for (int i = 0; i < 3; i++) {
            Answer read = get(VISITOR, "/shop/duty/" + id).is(200);
            assertThat(read.at("watch").path("helpers").findValuesAsText("wardenId"))
                    .containsExactly(String.valueOf(warden));
            assertThat(read.at("spare").path("helpers").findValuesAsText("wardenId"))
                    .containsExactlyInAnyOrder(String.valueOf(other), String.valueOf(warden));
            put(VISITOR, "/shop/duty", sentBack(read, "name", "twice " + i)).is(200);
        }
    }

    @Test
    @DisplayName("GraphQL's schema has the same fields of it, and answers them")
    void graphQlHasThePlainFields() {
        aWardenWithEveryMark();
        long id = duty("duty " + System.nanoTime());

        JsonNode type = graphQl(VISITOR, "{ __type(name: \"StandWarden\") { fields { name } } }")
                .path("__type")
                .path("fields");
        assertThat(type.findValuesAsText("name")).containsExactlyInAnyOrderElementsOf(plain.keySet());
        JsonNode said = graphQl(
                        VISITOR,
                        "{ duty(dutyId: " + id + ") { stand { warden { wardenId name pl medal { shape } } } } }")
                .at("/duty/stand/warden");
        assertThat(said.path("pl").asText()).isEqualTo("k-pl");
        assertThat(said.path("name")).isEqualTo(plain.get("name"));
        assertThat(said.path("medal").path("shape").asText()).isEqualTo("round");
    }

    @Test
    @DisplayName("a request says which entity it is, and writes nothing of it")
    void aRequestWritesNothingOfIt() {
        aWardenWithEveryMark();
        long id = duty("duty " + System.nanoTime());
        Map<String, Object> before = stored.row("warden", "wardenId", warden);

        Map<String, Object> forged =
                of("wardenId", warden, "name", "forged", "pl", "forged", "ro", "forged", "wo", "forged");
        put(VISITOR, "/shop/duty", of("dutyId", id, "stand", of("city", "Jeju", "warden", forged, "deputy", forged)))
                .is(200);

        assertThat(stored.row("warden", "wardenId", warden)).isEqualTo(before);
        JsonNode read = get(VISITOR, "/shop/duty/" + id).is(200).body().path("stand");
        assertThat(read.path("city").asText()).isEqualTo("Jeju");
        isPlain(read.path("warden"));
        isPlain(read.path("deputy"));
    }
}
