package io.elasticore.sample.petstore;

import static org.assertj.core.api.Assertions.assertThat;

import io.elasticore.sample.petstore.domain.model.Product;
import io.elasticore.sample.petstore.infrastructure.persistence.ProductRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import java.math.BigDecimal;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The paged native queries of repository.yml on whichever database the test runs: each page and the count the build
 * wrote, of a join and of a DISTINCT, both with an ORDER BY of their own. And what the build warns of is what Hibernate
 * or the database refuses.
 */
class PagedNativeQueryCheck {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ProductRepository products;

    @Autowired
    EntityManager em;

    @Autowired
    PlatformTransactionManager transactions;

    /** Runs the check on three products of one category, each sold as two items. */
    private void onThreeProducts(Consumer<String> check) {
        try {
            jdbc.update("INSERT INTO ps_category (name, description) VALUES ('paged', 'x')");
            Long category = jdbc.queryForObject("SELECT category_id FROM ps_category WHERE name = 'paged'", Long.class);
            for (String name : new String[] {"paged b", "paged c", "paged a"}) {
                jdbc.update(
                        "INSERT INTO ps_product (name, description, category_id) VALUES (?, 'x', ?)", name, category);
                Long product =
                        jdbc.queryForObject("SELECT product_id FROM ps_product WHERE name = ?", Long.class, name);
                for (int i = 0; i < 2; i++) {
                    jdbc.update(
                            "INSERT INTO ps_item (name, description, unit_cost, product_id) VALUES ('paged', 'x', 0.01, ?)",
                            product);
                }
            }
            check.accept(jdbc.execute((ConnectionCallback<String>) c -> {
                DatabaseMetaData of = c.getMetaData();
                return (of.getDatabaseProductName() + " " + of.getDatabaseProductVersion()).replaceAll("\\s+", " ");
            }));
        } finally {
            jdbc.update("DELETE FROM ps_item WHERE name = 'paged'");
            jdbc.update("DELETE FROM ps_product WHERE name LIKE 'paged %'");
            jdbc.update("DELETE FROM ps_category WHERE name = 'paged'");
        }
    }

    public void answersEachPageAndTheCount() {
        onThreeProducts(database -> {
            for (int query = 0; query < 2; query++) {
                Page<Product> first = page(query, 0);
                assertThat(first).extracting(Product::getName).containsExactly("paged a", "paged b");
                assertThat(first.getTotalElements())
                        .as("the count of query " + query)
                        .isEqualTo(3);

                Page<Product> second = page(query, 1);
                assertThat(second).extracting(Product::getName).containsExactly("paged c");
                assertThat(second.getTotalElements())
                        .as("the count of query " + query)
                        .isEqualTo(3);
            }
        });
    }

    private Page<Product> page(int query, int number) {
        PageRequest two = PageRequest.of(number, 2);
        return query == 0 ? products.pageOfCategory("paged", two) : products.pageBelow(new BigDecimal("0.02"), two);
    }

    /**
     * The warnings of a native query name what Hibernate or a database refuses, with its own error number; the others take
     * it. Every page is asked for through Hibernate, which writes it as each database's dialect does - on Oracle, around a
     * query that locks. All of it is judged in one run, and a failure says what was answered to each.
     */
    public void whatTheBuildWarnsOfIsRefused() {
        String twice = "SELECT p.name, c.name FROM ps_product p JOIN ps_category c ON c.category_id = p.category_id";
        String some = "SELECT p.product_id, p.name FROM ps_product p WHERE p.name LIKE 'paged %'";
        onThreeProducts(database -> {
            boolean oracle = database.contains("Oracle");
            boolean sqlServer = database.contains("Microsoft");
            List<String> answers = new ArrayList<String>();
            say(
                    answers,
                    "an entity from a row with two columns of one name",
                    "Encountered a duplicated sql alias",
                    answer(() -> em.createNativeQuery(twice.replace("SELECT", "SELECT p.*,"), Product.class)));

            say(answers, "two columns of one name, page 1", oracle ? "918 " : ANSWERED, page(twice, 0));
            say(answers, "two columns of one name, page 2", oracle ? "918 " : ANSWERED, page(twice, 1));

            say(
                    answers,
                    "a count of a column without a name",
                    sqlServer ? "8155 " : ANSWERED,
                    answer(() -> em.createNativeQuery(
                            "SELECT COUNT(*) FROM (SELECT DISTINCT UPPER(p.name) FROM ps_product p) X")));

            // SQL Server has no FOR UPDATE at all.
            if (!sqlServer) {
                String locks = some + " FOR UPDATE";
                String sorted = some + " ORDER BY p.name FOR UPDATE";
                say(answers, "a lock, page 1", ANSWERED, page(locks, 0));
                say(answers, "a lock, page 2", oracle ? "2014 " : ANSWERED, page(locks, 1));
                say(answers, "a lock and an ORDER BY, page 1", oracle ? "2014 " : ANSWERED, page(sorted, 0));
                say(answers, "a lock and an ORDER BY, page 2", oracle ? "2014 " : ANSWERED, page(sorted, 1));
            }

            // Hibernate gives SQL Server's page an ORDER BY of its own where the query has none.
            say(
                    answers,
                    "a DISTINCT without an ORDER BY",
                    sqlServer ? "145 " : ANSWERED,
                    page("SELECT DISTINCT p.name FROM ps_product p", 0));
            say(
                    answers,
                    "a UNION without an ORDER BY",
                    sqlServer ? "104 " : ANSWERED,
                    page("SELECT p.name FROM ps_product p UNION SELECT c.name FROM ps_category c", 0));

            // Why the build counts a join from its own FROM, and not around it.
            if (sqlServer || database.startsWith("H2")) {
                say(
                        answers,
                        "a count around two columns of one name",
                        sqlServer ? "8156 " : "42121 ",
                        answer(() -> em.createNativeQuery("SELECT COUNT(*) FROM (" + twice + ") X")));
            }

            // What is not as the build says comes first.
            Collections.sort(answers);
            assertThat(answers.get(0))
                    .as(database + "\n" + String.join("\n", answers))
                    .doesNotStartWith(OTHERWISE);
        });
    }

    private static final String ANSWERED = "answered";
    private static final String OTHERWISE = "  !! ";

    private static void say(List<String> answers, String what, String expected, String said) {
        boolean right = said.startsWith(expected);
        answers.add((right ? "  ok " : OTHERWISE) + what + ": " + said
                + (right ? "" : "   <- expected " + expected.trim()));
    }

    /** Two rows of the query, from the first or - as a later page - from the second on. */
    private String page(String sql, int first) {
        return answer(() ->
                em.createNativeQuery(sql, Tuple.class).setFirstResult(first).setMaxResults(2));
    }

    /** "answered", or the vendor's error number and what the database said. In a transaction, as a lock needs one. */
    private String answer(Supplier<Query> query) {
        try {
            return new TransactionTemplate(transactions).execute(status -> {
                status.setRollbackOnly();
                return query.get().getResultList().isEmpty() ? "no rows" : ANSWERED;
            });
        } catch (RuntimeException refused) {
            Throwable root = refused;
            for (Throwable t = refused; t != null; t = t.getCause()) {
                // Not the root cause: a driver may keep an exception of its own below its SQLException.
                if (t instanceof SQLException said) {
                    return said.getErrorCode() + " " + said.getMessage().replaceAll("\\s+", " ");
                }
                root = t;
            }
            return String.valueOf(root.getMessage()).replaceAll("\\s+", " ");
        }
    }
}
