package behavior;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Shapes whose code did not compile, or whose rows no request could read. */
class ReportedShapesTest extends Behavior {

    @Test
    @DisplayName("a value whose every part is @writeonly is answered without them")
    void nothingOfTheValueIsShown() {
        long id = post(VISITOR, "/shop/carton", of("title", "a", "tally", of("code", "C-1")))
                .is(200)
                .id("cartonId");
        Answer read = get(VISITOR, "/shop/carton/" + id).is(200);
        assertThat(read.at("title").asText()).isEqualTo("a");
        assertThat(read.at("tally").has("code")).isFalse();
        post(VISITOR, "/shop/carton/search", of("title", "a")).is(200);
    }

    @Test
    @DisplayName("a key and a version marked @primitive are the store's to give, as others are")
    void aPrimitiveKey() {
        long one = post(VISITOR, "/shop/counterfoil", of("note", "a")).is(200).id("counterfoilId");
        long two = post(VISITOR, "/shop/counterfoil", of("note", "b")).is(200).id("counterfoilId");
        assertThat(one).isPositive();
        assertThat(two).isPositive().isNotEqualTo(one);
        assertThat(get(VISITOR, "/shop/counterfoil/" + one).is(200).at("note").asText())
                .isEqualTo("a");
        assertThat(get(VISITOR, "/shop/counterfoil/" + two).is(200).at("note").asText())
                .isEqualTo("b");
    }

    @Test
    @DisplayName("a request does not set a relation that only the behaviour class changes")
    void aClosedRelation() {
        assumeTrue(!LAYERED, "blueprint-closed-relation is ddd's and hexagonal's");
        long haulier = post(VISITOR, "/shop/haulier", of("name", "h")).is(200).id("haulierId");
        for (String type : new String[] {"consignment", "waybill"}) {
            long id = post(VISITOR, "/shop/" + type, of("note", "a", "haulierHaulierId", haulier))
                    .is(200)
                    .id(type + "Id");
            Answer read = get(VISITOR, "/shop/" + type + "/" + id).is(200);
            assertThat(read.at("note").asText()).isEqualTo("a");
            assertThat(read.at("haulierHaulierId").isNumber()).isFalse();
        }
    }
}
