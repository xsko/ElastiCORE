package io.elasticore.springboot3.mapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/** A field Mapper fills, by what kind of value it is of: the sets, maps, decimals and objects it left null. */
@ExtendWith(OutputCaptureExtension.class)
class MapperKindsTest {

    enum Grade {
        GOLD
    }

    public static class Tag {
        String name;

        public Tag() {}

        Tag(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }

    public static class TagDTO {
        private String name;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }

    /** What a query or an entity holds. */
    public static class Source {
        Set<String> words = new LinkedHashSet<>(List.of("a", "b"));
        Set<Tag> tags = new LinkedHashSet<>(List.of(new Tag("new")));
        List<Tag> listed = List.of(new Tag("x"));
        TreeSet<String> ordered = new TreeSet<>(List.of("c", "d"));
        Map<String, Integer> counts = Map.of("a", 1);
        Map<String, List<Tag>> groups = Map.of("g", List.of(new Tag("in")));
        Object anything = 7L;
        Double average = 12.5;
        Integer whole = 3;
        Long big = 5L;
        String grade = "GOLD";
        Integer small = 4;
    }

    public static class Target {
        Set<String> words;
        Set<TagDTO> tags;
        Set<TagDTO> listed;
        TreeSet<String> ordered;
        Map<String, Integer> counts;
        Map<String, List<TagDTO>> groups;
        Object anything;
        BigDecimal average;
        BigDecimal whole;
        BigInteger big;
        Grade grade;
        short small;
    }

    private static Target mapped() {
        return Mapper.of(new Source(), Target.class).execute();
    }

    @Test
    void aSetAndAMapAreCopiedAndTheirElementsMadeIntoTheDeclaredKind() {
        Target to = mapped();
        assertThat(to.words).containsExactly("a", "b");
        assertThat(to.ordered).containsExactly("c", "d");
        assertThat(to.counts).containsExactly(Map.entry("a", 1));
        // The entity itself in a set of DTOs would be a ClassCastException where it is read.
        assertThat((Object) to.tags.iterator().next()).isInstanceOf(TagDTO.class);
        assertThat(to.tags.iterator().next().getName()).isEqualTo("new");
        assertThat(to.listed.iterator().next().getName()).isEqualTo("x");
        assertThat((Object) to.groups.get("g").get(0)).isInstanceOf(TagDTO.class);
        assertThat(to.groups.get("g").get(0).getName()).isEqualTo("in");
    }

    @Test
    void theCopyIsNotTheSourcesOwn() {
        Source from = new Source();
        Target to = Mapper.of(from, Target.class).execute();
        to.words.add("later");
        assertThat(from.words).containsExactly("a", "b");
    }

    @Test
    void aNumberGoesIntoADecimalAndAnotherWidth() {
        Target to = mapped();
        assertThat(to.average).isEqualByComparingTo("12.5");
        assertThat(to.whole).isEqualByComparingTo("3");
        assertThat(to.big).isEqualTo(BigInteger.valueOf(5));
        assertThat(to.small).isEqualTo((short) 4);
    }

    @Test
    void anObjectTakesTheValueAndAnEnumItsName() {
        Target to = mapped();
        assertThat(to.anything).isEqualTo(7L);
        assertThat(to.grade).isEqualTo(Grade.GOLD);
    }

    /** getClass() is no property: the map held a "class" key with the Class object. */
    @Test
    void aMapHoldsThePropertiesAndNoClass() {
        Map<String, Object> map = new LinkedHashMap<>();
        Mapper.of(new Tag("new"), map).execute();
        assertThat(map).containsOnlyKeys("name").containsEntry("name", "new");
    }

    public static class Numbered {
        Integer count = 1;

        public Integer getCount() {
            return count;
        }
    }

    public static class Refusing {
        private Integer count;

        public Integer getCount() {
            return count;
        }

        public void setCount(Integer count) {
            throw new IllegalStateException("no count here");
        }
    }

    @Test
    void aValueTheTargetDoesNotTakeIsLogged(CapturedOutput output) {
        Mapper.of(new Numbered(), new Refusing()).execute();
        assertThat(output.getAll()).contains("no count here").contains("WARN");
    }

    /** A list of a kind of its own stays what it was made: what it always did. */
    @Test
    void aListOfDtosIsMadeAsBefore() {
        Source from = new Source();
        from.listed = new ArrayList<>(List.of(new Tag("1"), new Tag("2")));
        assertThat(Mapper.of(from, Target.class).<Target>execute().listed).hasSize(2);
    }
}
