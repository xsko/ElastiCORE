package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootVersion;

/**
 * Fields whose second letter is upper case. Jackson 2 calls xMasked by its accessor, xmasked, and Jackson 3 by the field:
 * under either name the field is what its marks say.
 */
class CapitalNamesTest extends Behavior {

    private static final boolean BY_ACCESSOR = SpringBootVersion.getVersion().startsWith("3.");
    private static final String TEL = "010-1234-5678";
    private static final String MASKED = "010-****-5678";
    private static final String[] OWN = {
        "xPlain", "xMasked", "URL", "xHidden", "xShown", "xTaken", "xNamed", "xGone", "capitalTel", "capitalGone"
    };
    private static final String[] HELD = {"yPlain", "yMasked", "yHidden", "yTaken", "yNamed", "plaqueTel"};

    private static String wire(String field) {
        return BY_ACCESSOR && !field.startsWith("capital") && !field.startsWith("plaque")
                ? field.toLowerCase(Locale.ROOT)
                : field;
    }

    /** Every field by each name a client may try. */
    private static Map<String, Object> all(String[] fields) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String field : fields) {
            out.put(field, TEL);
            out.put(field.toLowerCase(Locale.ROOT), TEL);
        }
        return out;
    }

    private static void saysWhatItsMarksSay(JsonNode row) {
        Map<String, Object> own = new LinkedHashMap<>();
        own.put(wire("xPlain"), TEL);
        own.put(wire("xMasked"), MASKED);
        own.put(wire("URL"), MASKED);
        own.put("capitalTel", MASKED);
        assertThat(telephones(row)).as(row.toString()).isEqualTo(own);
        Map<String, Object> held = new LinkedHashMap<>();
        held.put(wire("yPlain"), TEL);
        held.put(wire("yMasked"), MASKED);
        held.put("plaqueTel", MASKED);
        assertThat(telephones(row.path("plaque"))).as(row.toString()).isEqualTo(held);
    }

    /** The texts of the row's own that are one of the numbers sent, masked or not, by the name the answer has them. */
    private static Map<String, Object> telephones(JsonNode row) {
        Map<String, Object> out = new LinkedHashMap<>();
        row.fields().forEachRemaining(one -> {
            if (one.getValue().asText().startsWith("010-"))
                out.put(one.getKey(), one.getValue().asText());
        });
        return out;
    }

    @Test
    @DisplayName("a field xMasked is masked, hidden and kept from a request as any other")
    void theMarksHold() {
        String name = "capital " + System.nanoTime() % 100000;
        Map<String, Object> body = all(OWN);
        body.put("name", name);
        body.put("plaque", all(HELD));
        Answer created = post(VISITOR, "/account/capital", body).is(200);
        saysWhatItsMarksSay(created.body());
        long id = created.id("capitalId");
        saysWhatItsMarksSay(get(VISITOR, "/account/capital/" + id).is(200).body());
        onlyWhatARequestSets(id);
        JsonNode found = post(VISITOR, "/account/capital/search", of("name", name))
                .is(200)
                .at("content");
        assertThat(found).hasSize(1);
        saysWhatItsMarksSay(found.get(0));

        // Sent back as it was read, the row keeps what the masks hide.
        Map<String, Object> back = new LinkedHashMap<>();
        get(VISITOR, "/account/capital/" + id)
                .body()
                .fields()
                .forEachRemaining(e -> back.put(e.getKey(), e.getValue()));
        put(VISITOR, "/account/capital", back).is(200);
        onlyWhatARequestSets(id);
        saysWhatItsMarksSay(get(VISITOR, "/account/capital/" + id).is(200).body());
    }

    /** What a request does not set is not stored, under whatever name it was sent. */
    private void onlyWhatARequestSets(long id) {
        Map<String, Object> row = new LinkedHashMap<>();
        flat(stored.row("capital", "capitalId", id), row);
        for (String set : new String[] {"xplain", "xmasked", "url", "xtaken", "xnamed", "yplain", "ytaken"})
            assertThat(row).containsEntry(set, TEL);
        for (String kept : new String[] {"xhidden", "xshown", "xgone", "yhidden"})
            assertThat(row.get(kept)).as(kept + " of " + row).isNull();
    }

    /** The columns of the row and of its value object, in lower case. */
    private static void flat(Map<?, ?> row, Map<String, Object> out) {
        row.forEach((name, value) -> {
            if (value instanceof Map<?, ?> held) flat(held, out);
            else out.put(String.valueOf(name).toLowerCase(Locale.ROOT), value);
        });
    }

    @Test
    @DisplayName("GraphQL has such a field by its own name, sent and answered")
    void graphQlHasItsName() {
        String parts = "xPlain: \"" + TEL + "\", xMasked: \"" + TEL + "\", URL: \"" + TEL + "\", xTaken: \"" + TEL
                + "\", xNamed: \"" + TEL + "\"," + " plaque: {yPlain: \"" + TEL + "\", yMasked: \"" + TEL
                + "\", yTaken: \"" + TEL + "\", yNamed: \"" + TEL + "\"}";
        long id = graphQl(VISITOR, "mutation { createCapital(input: {name: \"graph\", " + parts + "}) { capitalId } }")
                .at("/createCapital/capitalId")
                .asLong();
        JsonNode row = graphQl(
                        VISITOR,
                        "{ capital(capitalId: " + id
                                + ") { xPlain xMasked URL xNamed plaque { yPlain yMasked yNamed } } }")
                .at("/capital");
        assertThat(telephones(row))
                .as(row.toString())
                .isEqualTo(of("xPlain", TEL, "xMasked", MASKED, "URL", MASKED, "xNamed", MASKED));
        assertThat(telephones(row.path("plaque")))
                .as(row.toString())
                .isEqualTo(of("yPlain", TEL, "yMasked", MASKED, "yNamed", MASKED));
        assertThat(stored.row("capital", "capitalId", id).toString()).contains(TEL);
    }
}
