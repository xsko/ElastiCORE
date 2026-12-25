package io.elasticore.base.model.pub.rules.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.Database;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The count of a native query: its own FROM and WHERE counted, or the whole query where more decides how many rows there are. */
class NativeCountTest {

    @ParameterizedTest(name = "{0}")
    @DisplayName("the count of a native query")
    @CsvSource(
            delimiter = '|',
            value = {
                // Its own FROM and WHERE, whatever stands before the FROM and in parentheses.
                "SELECT * FROM stock WHERE n < :n | SELECT COUNT(*) FROM stock WHERE n < :n",
                "select s.* from stock s order by s.id; | SELECT COUNT(*) from stock s",
                "SELECT s.*, ROW_NUMBER() OVER (ORDER BY s.n) rn FROM stock s | SELECT COUNT(*) FROM stock s",
                "SELECT (SELECT MAX(o.n) FROM other o) AS m FROM stock | SELECT COUNT(*) FROM stock",
                "SELECT ' from x ' AS t FROM stock | SELECT COUNT(*) FROM stock",
                "SELECT * FROM (SELECT * FROM a UNION SELECT * FROM b) s | SELECT COUNT(*) FROM (SELECT * FROM a UNION SELECT * FROM b) s",
                "SELECT * FROM a WHERE id IN (SELECT id FROM b ORDER BY n LIMIT 3) | SELECT COUNT(*) FROM a WHERE id IN (SELECT id FROM b ORDER BY n LIMIT 3)",
                // The whole of it.
                "SELECT DISTINCT kind FROM stock ORDER BY kind | SELECT COUNT(*) FROM (SELECT DISTINCT kind FROM stock) X",
                "SELECT kind FROM stock GROUP BY kind | SELECT COUNT(*) FROM (SELECT kind FROM stock GROUP BY kind) X",
                "SELECT * FROM a UNION SELECT * FROM b ORDER BY 1 | SELECT COUNT(*) FROM (SELECT * FROM a UNION SELECT * FROM b) X",
                "SELECT * FROM a ORDER BY n LIMIT 3 | SELECT COUNT(*) FROM (SELECT * FROM a ORDER BY n LIMIT 3) X",
                "SELECT 1 | SELECT COUNT(*) FROM (SELECT 1) X",
                "SELECT * FROM a QUALIFY RANK() OVER (ORDER BY n) = 1 | SELECT COUNT(*) FROM (SELECT * FROM a QUALIFY RANK() OVER (ORDER BY n) = 1) X",
                // Without the lock.
                "SELECT * FROM a WITH (UPDLOCK, READPAST) WHERE n < 3 | SELECT COUNT(*) FROM a WHERE n < 3",
                "SELECT * FROM a x with(rowlock, xlock) JOIN b ON b.n = x.n | SELECT COUNT(*) FROM a x JOIN b ON b.n = x.n",
                "SELECT * FROM a WITH (INDEX(ix), UPDLOCK) | SELECT COUNT(*) FROM a WITH (INDEX(ix), UPDLOCK)",
                "SELECT * FROM a WHERE n < 3 FOR UPDATE | SELECT COUNT(*) FROM a WHERE n < 3",
                "SELECT * FROM a x ORDER BY x.n FOR UPDATE OF x SKIP LOCKED; | SELECT COUNT(*) FROM a x",
                "SELECT * FROM a FOR NO KEY UPDATE NOWAIT | SELECT COUNT(*) FROM a",
                "SELECT * FROM a FOR SHARE | SELECT COUNT(*) FROM a",
                "SELECT * FROM a LOCK IN SHARE MODE | SELECT COUNT(*) FROM a",
                "SELECT * FROM a WHERE t = 'for update' | SELECT COUNT(*) FROM a WHERE t = 'for update'",
                "WITH l AS (SELECT * FROM a FOR UPDATE) SELECT * FROM l | WITH l AS (SELECT * FROM a FOR UPDATE) SELECT COUNT(*) FROM l",
                "(SELECT * FROM a) UNION (SELECT * FROM b) | SELECT COUNT(*) FROM ((SELECT * FROM a) UNION (SELECT * FROM b)) X",
                // OPTION at the end of the count too.
                "SELECT DISTINCT n FROM a ORDER BY n OPTION (RECOMPILE); | SELECT COUNT(*) FROM (SELECT DISTINCT n FROM a) X OPTION (RECOMPILE)",
                "WITH l AS (SELECT 1 AS n) SELECT * FROM l OPTION (MAXRECURSION 0) | WITH l AS (SELECT 1 AS n) SELECT COUNT(*) FROM l OPTION (MAXRECURSION 0)",
                "SELECT * FROM option | SELECT COUNT(*) FROM option",
                // Behind a WITH.
                "WITH l AS (SELECT * FROM a) SELECT * FROM l WHERE n < 3 | WITH l AS (SELECT * FROM a) SELECT COUNT(*) FROM l WHERE n < 3",
                "WITH l AS (SELECT * FROM a) SELECT DISTINCT n FROM l | WITH l AS (SELECT * FROM a) SELECT COUNT(*) FROM (SELECT DISTINCT n FROM l) X",
            })
    void counts(String query, String count) {
        assertEquals(count, NativeCount.of(query));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("what a database refuses of a paged native query is said")
    @CsvSource(
            delimiter = '|',
            nullValues = "-",
            value = {
                // The SQL pages itself, on every database.
                "SELECT * FROM stock LIMIT 3 | - | LIMIT",
                "SELECT TOP 3 * FROM stock | sqlserver | LIMIT",
                "SELECT DISTINCT TOP (3) kind FROM stock ORDER BY kind | sqlserver | LIMIT",
                "SELECT top, n FROM stock | sqlserver | -",
                "SELECT s.top FROM stock s | sqlserver | -",
                // Two columns of one name: every database pages them.
                "SELECT s.name, o.name FROM stock s JOIN other o ON o.n = s.n | oracle | -",
                "SELECT s.name, o.name FROM stock s JOIN other o ON o.n = s.n | sqlserver | -",
                // A column without a name, where SQL Server counts from outside.
                "SELECT kind, COUNT(*) FROM stock GROUP BY kind | sqlserver | each column has a name",
                "SELECT kind, COUNT(*) AS n FROM stock GROUP BY kind | sqlserver | -",
                "SELECT kind, COUNT(*) FROM stock GROUP BY kind | h2 | -",
                "SELECT UPPER(kind) FROM stock | sqlserver | -",
                // A lock, which Oracle's page is written around.
                "SELECT * FROM stock FOR UPDATE SKIP LOCKED | oracle | the first page alone",
                "SELECT * FROM stock ORDER BY n FOR UPDATE | oracle | no page of a query with ORDER BY and FOR UPDATE",
                "SELECT * FROM (SELECT * FROM stock ORDER BY n) s FOR UPDATE | oracle | the first page alone",
                "SELECT * FROM stock ORDER BY n FOR UPDATE | postgresql | -",
                "SELECT * FROM stock ORDER BY n | oracle | -",
                // No order, where SQL Server wants one of the columns.
                "SELECT DISTINCT s.* FROM stock s | sqlserver | errors 145 and 104",
                "WITH l AS (SELECT * FROM stock) SELECT DISTINCT n FROM l | sqlserver | errors 145 and 104",
                "SELECT n FROM stock UNION SELECT n FROM other | sqlserver | errors 145 and 104",
                "SELECT n FROM stock UNION SELECT n FROM other ORDER BY n | sqlserver | -",
                "SELECT * FROM (SELECT n FROM stock UNION SELECT n FROM other) s | sqlserver | -",
                "SELECT s.n FROM stock s WHERE s.n IN (SELECT DISTINCT n FROM other) | sqlserver | -",
                "SELECT DISTINCT s.* FROM stock s | oracle | -",
            })
    void refuses(String query, String database, String said) {
        List<Database> databases =
                database == null ? Collections.<Database>emptyList() : Collections.singletonList(Database.of(database));
        List<String> all = NativeCount.refused(query, "Page<Stock>", databases);
        assertEquals(said == null ? 0 : 1, all.size(), all.toString());
        if (said != null) assertTrue(all.get(0).contains(said), all.toString());
    }

    private static final List<String> OWN = Arrays.asList("stock_id", "name");

    @ParameterizedTest(name = "{0}")
    @DisplayName("a column name the query answers twice, the entity's star read as its columns")
    @CsvSource(
            delimiter = '|',
            nullValues = "-",
            value = {
                "SELECT s.name, o.NAME FROM stock s JOIN other o ON o.n = s.n | name",
                "SELECT s.name, o.name AS other_name FROM stock s JOIN other o ON o.n = s.n | -",
                "SELECT s.name, o.name other_name FROM stock s JOIN other o ON o.n = s.n | -",
                "SELECT s.name, MAX(o.n) AS name FROM stock s JOIN other o ON o.n = s.n GROUP BY s.name | name",
                "SELECT s.name, MAX(o.n) name FROM stock s JOIN other o ON o.n = s.n GROUP BY s.name | name",
                "SELECT s.*, o.name FROM stock s JOIN other o ON o.n = s.n | name",
                "SELECT DISTINCT s.*, o.name FROM stock AS s JOIN other o ON o.n = s.n | name",
                "SELECT s.*, o.name FROM other s JOIN stock o ON o.n = s.n | -",
                "SELECT stock.*, x.* FROM stock JOIN stock x ON x.n = stock.n | stock_id",
                "SELECT s.*, o.* FROM stock s JOIN other o ON o.n = s.n | -",
                "SELECT * FROM stock | -",
                "SELECT COUNT(*), MAX(n), 1, 1, NULL, NULL FROM stock | -",
                "SELECT COALESCE(s.name, o.name), s.name FROM stock s JOIN other o ON o.n = s.n | -",
                "SELECT CASE WHEN n > 1 THEN name END, name FROM stock | -",
                "WITH l AS (SELECT name, name FROM a) SELECT s.*, l.name FROM stock s JOIN l ON l.n = s.n | name",
                "SELECT name FROM a UNION SELECT name FROM b | -",
                "SELECT 1 | -",
            })
    void answersTwice(String query, String name) {
        assertEquals(name, NativeCount.twice(query, "stock", OWN));
    }
}
