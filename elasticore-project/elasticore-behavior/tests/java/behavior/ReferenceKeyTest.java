package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A key that refers to another aggregate, under ddd and hexagonal, where it is held by its id (blueprint-reference-key,
 * blueprint-reference-keys). The numbers of a key are of one type, so a path that has them in another order than the model
 * finds another row.
 */
class ReferenceKeyTest extends Behavior {

    @BeforeEach
    void referencesAreHeldById() {
        keysReferById();
    }

    private long resort(String name) {
        return post(VISITOR, "/shop/resort", of("name", name)).is(200).id("resortId");
    }

    @Test
    @DisplayName("a reference to a row keyed by a reference is written, read, searched and checked")
    void aReferenceToARowKeyedByAReference() {
        long first = resort("H1");
        long second = resort("H2");
        for (long id : new long[] {first, second})
            post(VISITOR, "/shop/charter", of("resortId", id, "grade", "G" + id)).is(200);
        assertThat(get(VISITOR, "/shop/charter/" + second).is(200).at("grade").asText()).isEqualTo("G" + second);

        long id = post(VISITOR, "/shop/checkup", of("charterResortId", first, "note", "n"))
                .is(200)
                .id("checkupId");
        assertThat(get(VISITOR, "/shop/checkup/" + id).is(200).id("charterResortId")).isEqualTo(first);
        put(VISITOR, "/shop/checkup", of("checkupId", id, "charterResortId", second)).is(200);
        assertThat(get(VISITOR, "/shop/checkup/" + id).is(200).id("charterResortId")).isEqualTo(second);

        Answer found = post(VISITOR, "/shop/checkup/search", of("charterResortId", second)).is(200);
        assertThat(found.at("content")).hasSize(1);
        post(VISITOR, "/shop/checkup", of("charterResortId", second + 1000, "note", "n")).refused();
    }

    @Test
    @DisplayName("the path of a key of several fields has them in the order of the model, wherever the reference stands")
    void theOrderOfAKey() {
        long a = resort("A");
        long b = resort("B");
        order("/shop/chalet", new String[] {"resortId", "plot"}, a, b);
        order("/shop/pylon", new String[] {"plot", "resortId"}, a, b);
        order("/shop/trail", new String[] {"start", "resortId", "finish"}, a, b);
    }

    /** Two rows whose keys have the same numbers in another order: each is found, changed and deleted as itself. */
    private void order(String path, String[] key, long a, long b) {
        keysOfSeveralFields();
        long[] first = key.length == 2 ? new long[] {a, b} : new long[] {a, b, a};
        long[] second = key.length == 2 ? new long[] {b, a} : new long[] {b, a, b};
        int depth = 1;
        for (long[] row : new long[][] {first, second}) {
            var body = of("depth", depth++);
            for (int i = 0; i < key.length; i++) body.put(key[i], row[i]);
            post(VISITOR, path, body).is(200);
        }
        Answer read = get(VISITOR, path + at(first)).is(200);
        assertThat(read.at("depth").asInt()).as(read.text()).isEqualTo(1);
        for (int i = 0; i < key.length; i++) assertThat(read.id(key[i])).as(key[i] + read.text()).isEqualTo(first[i]);
        assertThat(get(VISITOR, path + at(second)).is(200).at("depth").asInt()).isEqualTo(2);

        put(VISITOR, path, sentBack(read, "depth", 7)).is(200);
        assertThat(get(VISITOR, path + at(first)).is(200).at("depth").asInt()).isEqualTo(7);
        assertThat(get(VISITOR, path + at(second)).is(200).at("depth").asInt()).isEqualTo(2);

        send(VISITOR, "DELETE", path + at(first), null).is(200);
        get(VISITOR, path + at(first)).refused();
        get(VISITOR, path + at(second)).is(200);
    }

    private static String at(long[] key) {
        return Arrays.stream(key).mapToObj(k -> "/" + k).collect(Collectors.joining());
    }
}
