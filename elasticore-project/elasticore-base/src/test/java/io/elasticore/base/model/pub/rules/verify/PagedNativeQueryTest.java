package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A query of {@code repository:} that is paged takes the Pageable, native or not: Spring Data starts no application whose
 * method answers a Page without one. A native Page is counted by a query of its own ({@code NativeCountTest}).
 */
public class PagedNativeQueryTest {

    private static final String ENTITY = String.join(
            "\n",
            "entity:",
            "  Stock:",
            "    meta: entity @root @dto @expose(20)",
            "    fields:",
            "      stockId: long @id @sequence",
            "      onHand: int",
            "dto:",
            "  StockRowDTO:",
            "    meta: dto",
            "    fields:",
            "      stockId: long",
            "repository:",
            "  Stock:",
            "    methods:",
            "");

    private static String method(String id, String answers, String query, boolean nativeQuery, boolean pageable) {
        return "      - id: " + id + "\n        params:\n          n: int\n"
                + (answers == null ? "" : "        return: " + answers + "\n")
                + "        query: \"" + query + "\"\n"
                + (nativeQuery ? "        nativeQuery: true\n" : "")
                + (pageable ? "        pageable: true\n" : "");
    }

    private static final String SQL = "SELECT * FROM stock WHERE on_hand < :n";
    private static final String JPQL = "SELECT s FROM Stock s WHERE s.onHand < :n";

    private static final String MODEL = ENTITY
            + method("paged", "Page<Stock>", SQL + " ORDER BY on_hand", true, true)
            + method("pageOnly", "Page<Stock>", SQL, true, false)
            + method("jpqlPageOnly", "Page<Stock>", JPQL, false, false)
            + method("sliced", "Slice<Stock>", SQL, true, false)
            + method("listed", "List<Stock>", SQL, true, true)
            + method(
                    "rows",
                    "Slice<StockRowDTO>",
                    "SELECT stock_id AS stockId FROM stock WHERE on_hand < :n",
                    true,
                    true)
            + method("plain", "List<Stock>", SQL, true, false);

    @ParameterizedTest
    @CsvSource({"layered", "ddd", "hexagonal"})
    @DisplayName("Java: the repository's methods, and the ports' and the adapter's")
    public void java(String architecture) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", MODEL)) {
            String repository = p.named("StockRepository.java");
            String on = "(@Param(\"n\") Integer n, Pageable pageable);";
            assertTrue(repository.contains("Page<Stock> paged" + on), repository);
            assertTrue(repository.contains("Page<Stock> pageOnly" + on), repository);
            assertTrue(repository.contains("Page<Stock> jpqlPageOnly" + on), repository);
            assertTrue(repository.contains("org.springframework.data.domain.Slice<Stock> sliced" + on), repository);
            assertTrue(repository.contains("List<Stock> listed" + on), repository);
            assertTrue(
                    repository.contains("org.springframework.data.domain.Slice<jakarta.persistence.Tuple> rows" + on),
                    repository);
            assertTrue(repository.contains("List<Stock> plain(@Param(\"n\") Integer n);"), repository);
            assertTrue(
                    repository.contains("value=\" SELECT * FROM stock WHERE on_hand < :n ORDER BY on_hand\","
                            + " countQuery=\" SELECT COUNT(*) FROM stock WHERE on_hand < :n\")"),
                    repository);
            // Only a native Page is counted: Spring Data derives the count of a JPQL one, a Slice and a List have none.
            assertEquals(2, repository.split("countQuery=", -1).length - 1, repository);
            if (architecture.equals("layered")) return;

            String port = p.named("StockQueryPort.java");
            assertTrue(port.contains("import org.springframework.data.domain.Slice;"), port);
            assertTrue(port.contains("Page<Stock> paged(Integer n, Pageable pageable);"), port);
            assertTrue(port.contains("Slice<StockRowDTO> rows(Integer n, Pageable pageable);"), port);
            // Paged, so the application's question and not the domain's.
            assertTrue(port.contains("List<Stock> listed(Integer n, Pageable pageable);"), port);
            assertFalse(p.named("StockRepositoryPort.java").contains("Pageable"), port);
            String adapter = p.named("StockRepositoryAdapter.java");
            assertTrue(adapter.contains("return repository.paged(n, pageable);"), adapter);
            assertTrue(
                    adapter.contains("return repository.rows(n, pageable).map(row ->"
                            + " io.elasticore.springboot3.mapper.TupleMapper.one(row, StockRowDTO.class));"),
                    adapter);
        }
    }

    @Test
    @DisplayName("Kotlin: the same")
    public void kotlin() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", "jpa", "", MODEL)) {
            String repository = p.named("StockRepository.kt");
            String on = "(@Param(\"n\") n: Int, pageable: Pageable): ";
            assertTrue(repository.contains("fun paged" + on + "Page<Stock>"), repository);
            assertTrue(repository.contains("fun jpqlPageOnly" + on + "Page<Stock>"), repository);
            assertTrue(
                    repository.contains("fun sliced" + on + "org.springframework.data.domain.Slice<Stock>"),
                    repository);
            assertTrue(
                    repository.contains("countQuery=\" SELECT COUNT(*) FROM stock WHERE on_hand < :n\")"), repository);
            String adapter = p.named("StockRepositoryAdapter.kt");
            assertTrue(adapter.contains("repository.paged(n, pageable)"), adapter);
            assertTrue(
                    adapter.contains("repository.rows(n, pageable).map {"
                            + " io.elasticore.springboot3.mapper.TupleMapper.one(it, StockRowDTO::class.java) }"),
                    adapter);
        }
    }

    @Test
    @DisplayName("a LIMIT of the query's own beside the page's is said, a column of that name is not")
    public void aLimitOfItsOwn() throws Exception {
        String model = ENTITY
                + method("limited", "Page<Stock>", SQL + " LIMIT 3", true, true)
                + method("fetched", "List<Stock>", SQL + " FETCH FIRST 3 ROWS ONLY", true, true)
                + method("unpaged", "List<Stock>", SQL + " LIMIT 3", true, false)
                + method("column", "Page<Stock>", "SELECT * FROM stock WHERE limit < :n AND offset = 1", true, true);
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String said = ": the SQL has a LIMIT, OFFSET, FETCH or TOP of its own";
            assertTrue(p.log.contains("repository Stock.limited" + said), p.log);
            assertTrue(p.log.contains("repository Stock.fetched" + said), p.log);
            assertFalse(p.log.contains("Stock.unpaged" + said), p.log);
            assertFalse(p.log.contains("Stock.column" + said), p.log);
        }
    }

    @Test
    @DisplayName("what Hibernate or the project's databases refuse is said, and nothing of another database")
    public void whatIsRefused() throws Exception {
        String join = " FROM stock s JOIN stock o ON o.on_hand = s.on_hand WHERE s.on_hand < :n";
        String model = ENTITY
                + method("rows", "Slice<StockRowDTO>", "SELECT s.stock_id, o.stock_id" + join, true, false)
                + method("held", "Slice<Stock>", SQL + " FOR UPDATE", true, false)
                + method("next", "List<Stock>", SQL + " FOR UPDATE SKIP LOCKED", true, true)
                + method("nextInOrder", "List<Stock>", SQL + " ORDER BY stock_id FOR UPDATE", true, true)
                + method("once", "List<Stock>", SQL.replace("*", "DISTINCT *"), true, true);
        String on = "    ddl:\n      databases: ";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", on + "[h2, oracle]\n", model)) {
            assertTrue(p.log.contains("Stock.held: Oracle answers the first page alone"), p.log);
            assertTrue(p.log.contains("Stock.nextInOrder: Oracle answers no page"), p.log);
            // A List may be the first rows and no more, which Oracle answers; a DTO's row may have a name twice.
            for (String right : new String[] {"next:", "rows:", "once:"}) {
                assertFalse(p.log.contains("repository Stock." + right), p.log);
            }
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", on + "[h2, sqlserver]\n", model)) {
            assertTrue(p.log.contains("Stock.once: SQL Server pages a query with DISTINCT"), p.log);
            assertFalse(p.log.contains("repository Stock.rows"), p.log);
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", on + "[h2, postgresql]\n", model)) {
            assertFalse(p.log.contains("repository Stock."), p.log);
        }
        String entities = ENTITY
                + method("paged", "Page<Stock>", "SELECT s.*, o.stock_id" + join, true, true)
                + method("listed", "List<Stock>", "SELECT s.*, o.*" + join, true, false)
                + method("named", "Page<Stock>", "SELECT s.*, o.stock_id AS other_id" + join, true, true);
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", on + "[oracle]\n", entities)) {
            String said = ": the SQL answers two columns called stock_id, and Hibernate reads no Stock";
            assertTrue(p.log.contains("repository Stock.paged" + said), p.log);
            assertTrue(p.log.contains("repository Stock.listed" + said), p.log);
            assertFalse(p.log.contains("repository Stock.named"), p.log);
        }
    }

    @Test
    @DisplayName("a column of an @abstract class above is one of the entity's own: answered twice, it is said as well")
    public void twoColumnsFromTheClassAbove() throws Exception {
        String inherited = ENTITY.replace(
                "  Stock:\n    meta: entity @root @dto @expose(20)\n    fields:\n      stockId: long @id @sequence\n      onHand: int\n",
                "  Counted:\n    meta: entity @abstract\n    fields:\n      onHand: int\n"
                        + "  Stock:\n    meta: entity @root @dto @expose(20) @extend(Counted)\n    fields:\n      stockId: long @id @sequence\n");
        String join = " FROM stock s JOIN stock o ON o.stock_id = s.stock_id WHERE s.on_hand < :n";
        String model = inherited
                + method("above", "List<Stock>", "SELECT s.*, o.on_hand" + join, true, false)
                + method("aboveNamed", "List<Stock>", "SELECT s.*, o.on_hand AS other" + join, true, false);
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(p.log.contains("repository Stock.above: the SQL answers two columns called on_hand"), p.log);
            assertFalse(p.log.contains("repository Stock.aboveNamed"), p.log);
        }
    }

    @Test
    @DisplayName("a SELECT the SQL parser cannot read is paged as well, and counted without its lock")
    public void aSelectTheParserCannotRead() throws Exception {
        String locks = "SELECT * FROM stock WHERE on_hand < :n FOR UPDATE SKIP LOCKED";
        String model = ENTITY
                + method("taken", "Page<Stock>", locks, true, true)
                + method("takenToo", "Page<Stock>", locks, true, false)
                + method("next", "Slice<Stock>", locks, true, false)
                + method("rows", null, locks, true, true);
        for (String arch : new String[] {"layered", "hexagonal"}) {
            try (GeneratedProject p = GeneratedProject.ok(arch, "java", "jpa", "", model)) {
                String repository = p.named("StockRepository.java");
                for (String name : new String[] {"Page<Stock> taken", "Page<Stock> takenToo", "List<Stock> rows"}) {
                    assertTrue(repository.contains(name + "(@Param(\"n\") Integer n, Pageable pageable);"), repository);
                }
                assertTrue(
                        repository.contains("Slice<Stock> next(@Param(\"n\") Integer n, Pageable pageable);"),
                        repository);
                String count = "countQuery=\" SELECT COUNT(*) FROM stock WHERE on_hand < :n\")";
                assertEquals(2, repository.split(java.util.regex.Pattern.quote(count), -1).length - 1, repository);
                assertFalse(repository.contains("Modifying"), repository);
            }
        }
    }

    @Test
    @DisplayName("a Pageable the params name is the one the method has")
    public void aPageableOfTheParams() throws Exception {
        String model = ENTITY
                + method("own", "Page<Stock>", SQL, true, true)
                        .replace("          n: int\n", "          n: int\n          page: Pageable\n");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model)) {
            String repository = p.named("StockRepository.java");
            assertTrue(repository.contains("countQuery="), repository);
            assertTrue(
                    repository.contains("Page<Stock> own(@Param(\"n\") Integer n ,@Param(\"page\") Pageable page);"),
                    repository);
            String port = p.named("StockQueryPort.java");
            assertTrue(port.contains("Page<Stock> own(Integer n, Pageable page);"), port);
        }
    }

    @Test
    @DisplayName("MyBatis: a Slice stops the build as a Page does, and an ignored pageable: true is said")
    public void myBatis() throws Exception {
        for (String answers : new String[] {"Slice<Stock>", "Page<Stock>"}) {
            String model = ENTITY + method("sliced", answers, SQL, true, true);
            try (GeneratedProject p = GeneratedProject.of("layered", "java", "mybatis", "3", "", model)) {
                assertTrue(p.code != 0, p.log);
                assertTrue(p.failures.toString().contains("Stock.sliced"), p.failures.toString());
            }
        }
        try (GeneratedProject p = GeneratedProject.ok(
                "layered", "java", "mybatis", "", ENTITY + method("everyRow", "List<Stock>", SQL, true, true))) {
            assertTrue(p.log.contains("repository Stock.everyRow: pageable: true is not read"), p.log);
            assertTrue(p.named("StockRepository.java").contains("List<Stock> everyRow(Integer n)"), p.log);
        }
    }
}
