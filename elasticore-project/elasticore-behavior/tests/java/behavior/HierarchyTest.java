package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Entities that extend one another, four levels deep: a row of each is stored in the tables the DDL makes, and read. */
class HierarchyTest extends Behavior {

    private static final String[] FIELDS = {"name", "deck", "cabin", "speed"};

    @Test
    @DisplayName("a table for each entity (JOINED): a row of each level is stored and read")
    void aTableForEach() {
        entitiesOfOneHierarchyAreKept();
        eachLevel("vesselId", false, "vessel", "ferry", "liner", "clipper");
    }

    @Test
    @DisplayName("one table for all (SINGLE_TABLE), the same")
    void oneTable() {
        entitiesOfOneHierarchyAreKept();
        eachLevel("toolId", false, "tool", "drill", "hammer", "breaker");
    }

    @Test
    @DisplayName("a table with every column for each (TABLE_PER_CLASS), the same")
    void aWholeTableForEach() {
        entitiesOfOneHierarchyAreKept();
        eachLevel("engineId", true, "engine", "diesel", "turbo", "rotor");
    }

    private void eachLevel(String key, boolean given, String... paths) {
        for (int level = 0; level < paths.length; level++) {
            Map<String, Object> row = new LinkedHashMap<>();
            if (given) row.put(key, 100L + level);
            row.put("name", paths[level]);
            for (int i = 1; i <= level; i++) row.put(FIELDS[i], 10 * i);
            long id = post(VISITOR, "/shop/" + paths[level], row).is(200).id(key);

            Answer read = get(VISITOR, "/shop/" + paths[level] + "/" + id).is(200);
            assertThat(read.at("name").asText()).isEqualTo(paths[level]);
            for (int i = 1; i <= level; i++) {
                assertThat(read.at(FIELDS[i]).asInt()).as(paths[level] + "." + FIELDS[i]).isEqualTo(10 * i);
            }
        }
    }
}
