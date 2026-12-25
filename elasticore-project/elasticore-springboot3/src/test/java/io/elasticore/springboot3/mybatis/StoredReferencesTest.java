package io.elasticore.springboot3.mybatis;

import static org.assertj.core.api.Assertions.assertThat;

import io.elasticore.springboot3.domain.Lookup;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("StoredReferences: a row that is not found, and one the aggregate names already")
class StoredReferencesTest {

    /** Finds the texts that start with a letter from a to m. */
    private static final Lookup FIRST_HALF = (type, id) -> String.valueOf(id).charAt(0) <= 'm' ? id : null;

    private final List<Long> read = new ArrayList<>();

    /** Aggregate 1 is stored with references to x and z. */
    private Lookup over(Long key) {
        return StoredReferences.over(
                FIRST_HALF,
                key,
                k -> {
                    read.add(k);
                    return k == 1 ? Optional.of(List.of("x", "z")) : Optional.<List<String>>empty();
                },
                (names, lookup) -> names.forEach(name -> lookup.find(String.class, name)));
    }

    @Test
    void whatIsFoundAsksNothingMore() {
        assertThat(over(1L).find(String.class, "a")).isEqualTo("a");
        assertThat(over(1L).find(String.class, null)).isNull();
        assertThat(read).isEmpty();
    }

    @Test
    void whatIsStoredPassesAndNothingElse() {
        Lookup lookup = over(1L);
        assertThat(lookup.find(String.class, "x")).isNotNull();
        assertThat(lookup.find(String.class, "z")).isNotNull();
        assertThat(lookup.find(String.class, "y")).isNull();
        assertThat(lookup.find(Integer.class, "x")).as("a row of another type").isNull();
        assertThat(read).as("read once").containsExactly(1L);
    }

    @Test
    void aNewAggregateNamesNothingYet() {
        assertThat(over(null).find(String.class, "x")).isNull();
        assertThat(read).isEmpty();
        assertThat(over(2L).find(String.class, "x")).isNull();
    }
}
