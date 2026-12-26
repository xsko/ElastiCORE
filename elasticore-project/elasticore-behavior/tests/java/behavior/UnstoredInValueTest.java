package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What a value object takes from an @abstract class and MyBatis has no column for: the build says so, and no request has to send it. */
class UnstoredInValueTest extends Behavior {

    @Test
    @DisplayName("it is asked of no request, and a row is taken back as it was read")
    void whatIsNotStoredIsNotAsked() {
        Assumptions.assumeTrue(
                "mybatis".equals(STORE) && JAVA, "blueprint-value-unstored/ is in the Java combinations of MyBatis");
        long id = post(VISITOR, "/shop/jetty", of("raft", of("label", "north", "note", "first")))
                .is(200)
                .id("jettyId");
        put(VISITOR, "/shop/jetty", of("jettyId", id, "raft", of("label", "south", "note", "second")))
                .is(200);
        JsonNode read = get(VISITOR, "/shop/jetty/" + id).is(200).body();
        for (String field : new String[] {"spot", "crew", "crews"}) {
            assertThat(read.at("/raft/" + field).isValueNode())
                    .as(field + " in " + read)
                    .isTrue();
            assertThat(read.at("/raft/" + field).asText(""))
                    .as(field + " in " + read)
                    .isIn("", "null");
        }
        put(VISITOR, "/shop/jetty", read).is(200);
        JsonNode raft = get(VISITOR, "/shop/jetty/" + id).is(200).at("raft");
        assertThat(raft.path("label").asText()).as(raft.toString()).isEqualTo("south");
        assertThat(raft.path("note").asText()).as(raft.toString()).isEqualTo("second");
        // From a value another one extends, too.
        long other = post(VISITOR, "/shop/jetty", of("boom", of("badge", "red", "length", 3)))
                .is(200)
                .id("jettyId");
        JsonNode boom = get(VISITOR, "/shop/jetty/" + other).is(200).body();
        put(VISITOR, "/shop/jetty", boom).is(200);
        assertThat(boom.at("/boom/badge").asText()).as(boom.toString()).isEqualTo("red");
        assertThat(boom.at("/boom/length").asInt()).as(boom.toString()).isEqualTo(3);
        // What it does store is asked for as before.
        post(VISITOR, "/shop/jetty", of("raft", of("note", "alone"))).is(400);
    }
}
