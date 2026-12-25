package io.elasticore.springboot3.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CopiesTest {

    enum Kind {
        A
    }

    static class Base {
        private List<String> marks;
    }

    static class Place extends Base {
        private static final List<String> SHARED = new ArrayList<>();

        private final String city;
        private BigDecimal fee;
        private Kind kind;
        private byte[] photo;
        private int[] nums;
        private Set<Kind> kinds;
        private Map<String, Place> near;
        private Place inside;
        private List<Place> stops;
        private Clerk clerk;

        protected Place() {
            this.city = null;
        }

        Place(String city) {
            this.city = city;
        }
    }

    /** An entity the value refers to. */
    static class Clerk {
        private final List<String> tags = new ArrayList<>(List.of("t"));
    }

    private static Place place(String city) {
        Place place = new Place(city);
        ((Base) place).marks = new ArrayList<>(Arrays.asList("x", null));
        place.fee = new BigDecimal("1.50");
        place.kind = Kind.A;
        place.photo = new byte[] {1, 2};
        place.nums = new int[] {3};
        place.kinds = Set.of(Kind.A);
        place.near = new HashMap<>(Map.of("n", new Place("near")));
        return place;
    }

    @Test
    void aValueHasItsOwnListsArraysAndValues() {
        Place place = place("Seoul");
        place.inside = place("Busan");
        place.stops = new ArrayList<>(List.of(place("Jeju")));
        place.clerk = new Clerk();

        Place copy = Copies.of(place, "inside", "near");

        assertThat(copy).isNotSameAs(place).usingRecursiveComparison().isEqualTo(place);
        ((Base) copy).marks.add("y");
        copy.photo[0] = 9;
        copy.nums[0] = 9;
        ((Base) copy.inside).marks.clear();
        ((Base) copy.stops.get(0)).marks.clear();
        assertThat(((Base) place).marks).containsExactly("x", null);
        assertThat(place.photo).containsExactly(1, 2);
        assertThat(place.nums).containsExactly(3);
        assertThat(((Base) place.inside).marks).hasSize(2);
        // The entries of a list are copied where they are named, too.
        assertThat(((Base) place.stops.get(0)).marks).isEmpty();
        assertThat(((Base) Copies.of(place, "stops").stops.get(0)).marks)
                .isNotSameAs(((Base) place.stops.get(0)).marks);
        assertThat(copy.near.get("n")).isNotSameAs(place.near.get("n"));
        assertThat(copy.kinds).isNotSameAs(place.kinds).containsExactly(Kind.A);
        // What cannot change is itself, and the entity is the one of the row.
        assertThat(copy.fee).isSameAs(place.fee);
        assertThat(copy.clerk).isSameAs(place.clerk);
        assertThat(copy.clerk.tags).containsExactly("t");
    }

    @Test
    void aValueThatIsNotNamedIsTheSame() {
        Place place = place("Seoul");
        place.inside = place("Busan");
        assertThat(Copies.of(place).inside).isSameAs(place.inside);
        assertThat(Copies.<Place>of(null)).isNull();
    }
}
