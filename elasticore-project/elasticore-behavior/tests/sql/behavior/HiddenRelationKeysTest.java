package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** A row that names hidden rows whose key is a relation, or holds one: optional and required, itself and in a value. */
class HiddenRelationKeysTest extends Behavior {

    @Autowired
    private JdbcTemplate jdbc;

    /** A row whose numbers are all the same one, so it names the rows of that number; no request writes such a key. */
    private void row(String table, long number, int gone) {
        String name = NamesInTables.ofTheCombination().table(table);
        List<String> columns = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        jdbc.query("SELECT * FROM " + name + " WHERE 1 = 0", rows -> {
            var about = rows.getMetaData();
            for (int i = 1; i <= about.getColumnCount(); i++) {
                columns.add(about.getColumnName(i));
                boolean text = about.getColumnType(i) == java.sql.Types.VARCHAR;
                boolean flag = about.getColumnName(i).equalsIgnoreCase("gone");
                values.add(text ? "t" : flag ? (Object) gone : (Object) number);
            }
            return null;
        });
        jdbc.update(
                "INSERT INTO " + name + " (" + String.join(", ", columns) + ") VALUES ("
                        + String.join(", ", java.util.Collections.nCopies(columns.size(), "?")) + ")",
                values.toArray());
    }

    @Test
    @DisplayName("the row is read, found and written, and keeps the keys of the hidden rows")
    void theKeysStay() {
        Assumptions.assumeTrue("jpa".equals(STORE), "@jpa:SQLRestriction hides rows over JPA alone");
        Assumptions.assumeTrue(
                LAYERED || "java".equals(System.getProperty("behavior.language")), "a value object: not in Kotlin yet");
        for (int gone : new int[] {0, 1}) {
            long number = 9100 + gone;
            row("quay", number, 0);
            for (String table : List.of("bollard", "cleat")) row(table, number, gone);
            row("barge", number, 0);
            Map<String, Object> before = stored.row("barge", "bargeId", number);
            assertThat(before.values()).doesNotContainNull().hasSizeGreaterThan(12);

            get(VISITOR, "/shop/barge/" + number).is(200);
            Answer found =
                    post(VISITOR, "/shop/barge/search", of("bargeId", number)).is(200);
            assertThat(found.text()).contains(String.valueOf(number));
            put(VISITOR, "/shop/barge", of("bargeId", number, "title", "new")).is(200);
            before.put("title", "new");
            assertThat(stored.row("barge", "bargeId", number)).isEqualTo(before);
        }
    }
}
