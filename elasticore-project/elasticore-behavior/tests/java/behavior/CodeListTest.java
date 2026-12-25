package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A crate, whose lists of enumerations are kept by their codes - text and a number - in the tables the DDL makes. */
class CodeListTest extends Behavior {

    private static List<String> texts(JsonNode list) {
        List<String> out = new ArrayList<>();
        for (JsonNode one : list) out.add(one.asText());
        return out;
    }

    @Test
    @DisplayName("a list of codes is stored and answered, and an update replaces it")
    void aListOfCodes() {
        listsOfValuesAreKept();
        long id = post(VISITOR, "/shop/crate", of("name", "glass", "marks", List.of("FRG", "UPR"), "paces", List.of("FAST", "SLOW")))
                .is(200)
                .id("crateId");

        Answer read = get(VISITOR, "/shop/crate/" + id).is(200);
        assertThat(texts(read.at("marks"))).containsExactlyInAnyOrder("FRG", "UPR");
        assertThat(texts(read.at("paces"))).containsExactlyInAnyOrder("FAST", "SLOW");

        put(VISITOR, "/shop/crate", of("crateId", id, "marks", List.of("CLD"))).is(200);
        read = get(VISITOR, "/shop/crate/" + id).is(200);
        assertThat(texts(read.at("marks"))).containsExactly("CLD");
        assertThat(texts(read.at("paces"))).as("not sent, so not changed").containsExactlyInAnyOrder("FAST", "SLOW");
    }

    @Test
    @DisplayName("and so is one inside a value object")
    void aListInAValueObject() {
        listsOfValuesAreKept();
        long id = post(VISITOR, "/shop/crate", of("name", "cheese", "lid", of("color", "red", "seals", List.of("CLD", "FRG"))))
                .is(200)
                .id("crateId");

        Answer read = get(VISITOR, "/shop/crate/" + id).is(200);
        assertThat(read.at("lid").path("color").asText()).isEqualTo("red");
        assertThat(texts(read.at("lid").path("seals"))).containsExactlyInAnyOrder("CLD", "FRG");
    }

    @Test
    @DisplayName("a list whose table the model names has its rows there, and one of another entity its own")
    void aTableTheModelNames() {
        listsOfValuesAreKept();
        long crate = post(VISITOR, "/shop/crate", of("name", "tea", "lineMarks", List.of("FRG", "CLD")))
                .is(200)
                .id("crateId");
        long line = post(VISITOR, "/shop/crateLine", of("name", "tea", "marks", List.of("UPR")))
                .is(200)
                .id("crateLineId");
        put(VISITOR, "/shop/crate", of("crateId", crate, "lineMarks", List.of("CLD")))
                .is(200);

        assertThat(texts(get(VISITOR, "/shop/crateLine/" + line).is(200).at("marks")))
                .containsExactly("UPR");
        put(VISITOR, "/shop/crateLine", of("crateLineId", line, "marks", List.of()))
                .is(200);
        assertThat(texts(get(VISITOR, "/shop/crateLine/" + line).is(200).at("marks")))
                .isEmpty();
        assertThat(texts(get(VISITOR, "/shop/crate/" + crate).is(200).at("lineMarks")))
                .containsExactly("CLD");
    }
}
