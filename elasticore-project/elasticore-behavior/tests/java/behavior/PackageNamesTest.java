package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Fields called as the first part of a package - io, java, org, lombok, behavior, shop (blueprint-package-names). That the
 * code compiles is the half of it; the other is that nobody sees another name than the model's.
 */
class PackageNamesTest extends Behavior {

    @BeforeEach
    void theCodeIsJava() {
        packageNamesAreFields();
    }

    private Answer gauge(String java) {
        return post(VISITOR, "/shop/gauge", of("java", java, "behavior", 7.25)).is(200);
    }

    @Test
    @DisplayName("a key called io: the row is made, read, changed, found, sorted, taken through its states and deleted")
    void aKeyCalledIo() {
        String mark = "G" + System.nanoTime() % 1_000_000;
        long first = gauge(mark + "a").id("io");
        long second = gauge(mark + "b").id("io");
        String path = "/shop/gauge/" + first;

        put(VISITOR, "/shop/gauge", of("io", first, "java", mark + "c", "lombok", "2026-12-26 10:00:00"))
                .is(200);
        Answer read = get(VISITOR, path).is(200);
        assertThat(read.id("io")).isEqualTo(first);
        assertThat(read.at("java").asText()).isEqualTo(mark + "c");
        assertThat(read.at("lombok").asText()).isEqualTo("2026-12-26 10:00:00");
        assertThat(read.at("behavior").decimalValue()).isEqualByComparingTo("7.25");

        JsonNode found = post(VISITOR, "/shop/gauge/search?sort=java,desc", of("java", mark))
                .is(200)
                .at("content");
        assertThat(found).hasSize(2);
        assertThat(found.get(0).path("io").asLong()).isEqualTo(first);
        assertThat(found.get(1).path("io").asLong()).isEqualTo(second);

        send(VISITOR, "DELETE", path, null).is(409);
        assertThat(post(VISITOR, path + "/halt", null).is(200).at("state").asText())
                .isEqualTo("HLT");
        post(VISITOR, path + "/halt", null).is(409);
        send(VISITOR, "DELETE", path, null).is(200);
        get(VISITOR, path).is(404);
    }

    @Test
    @DisplayName("a key called java, a date called io, a reference called org")
    void aKeyCalledJava() {
        long gauge = gauge("of the dial").id("io");
        String key = "D" + System.nanoTime() % 1_000_000;
        post(VISITOR, "/shop/dial", of("java", key, "io", "2026-12-01", "orgIo", gauge))
                .is(200);

        put(VISITOR, "/shop/dial", of("java", key, "io", "2026-12-02")).is(200);
        Answer read = get(VISITOR, "/shop/dial/" + key).is(200);
        assertThat(read.at("java").asText()).isEqualTo(key);
        assertThat(read.at("io").asText()).isEqualTo("2026-12-02");
        assertThat(read.id("orgIo")).isEqualTo(gauge);
        assertThat(read.at("shop").decimalValue()).isEqualByComparingTo("1.5");

        JsonNode found = post(VISITOR, "/shop/dial/search?sort=io,asc", of("orgIo", gauge))
                .is(200)
                .at("content");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).path("java").asText()).isEqualTo(key);

        send(VISITOR, "DELETE", "/shop/dial/" + key, null).is(200);
        get(VISITOR, "/shop/dial/" + key).is(404);
    }
}
