package io.elasticore.sample.petstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.elasticore.sample.petstore.domain.model.Product;
import io.elasticore.sample.petstore.infrastructure.persistence.ProductRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The paged native queries of repository.yml on whichever database the test runs: each page and the count the build
 * wrote, of a join and of a DISTINCT, both with an ORDER BY of their own. And what the build warns of is what Hibernate
 * or the database refuses.
 */
class PagedNativeQueryCheck {

    @Autowired JdbcTemplate jdbc;
    @Autowired ProductRepository products;
    @Autowired EntityManager em;

    /** Runs the check on three products of one category, each sold as two items. */
    private void onThreeProducts(Consumer<String> check) {
        try {
            jdbc.update("INSERT INTO ps_category (name, description) VALUES ('paged', 'x')");
            Long category =
                    jdbc.queryForObject("SELECT category_id FROM ps_category WHERE name = 'paged'", Long.class);
            for (String name : new String[] {"paged b", "paged c", "paged a"}) {
                jdbc.update("INSERT INTO ps_product (name, description, category_id) VALUES (?, 'x', ?)", name, category);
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
                return of.getDatabaseProductName();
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
                assertThat(first.getTotalElements()).as("the count of query " + query).isEqualTo(3);

                Page<Product> second = page(query, 1);
                assertThat(second).extracting(Product::getName).containsExactly("paged c");
                assertThat(second.getTotalElements()).as("the count of query " + query).isEqualTo(3);
            }
        });
    }

    private Page<Product> page(int query, int number) {
        PageRequest two = PageRequest.of(number, 2);
        return query == 0 ? products.pageOfCategory("paged", two) : products.pageBelow(new BigDecimal("0.02"), two);
    }

    /**
     * The warnings of a paged native query name the databases that refuse it, each with the vendor's own number; the
     * others take it. Every statement is judged in one run, and what the database said is in the failure.
     */
    public void whatTheBuildWarnsOfIsRefused() {
        String join = " p.name, c.name FROM ps_product p JOIN ps_category c ON c.category_id = p.category_id";
        String page = " ORDER BY p.product_id OFFSET 1 ROWS FETCH NEXT 1 ROWS ONLY";
        onThreeProducts(database -> assertSoftly(softly -> {
            boolean oracle = database.contains("Oracle");
            boolean sqlServer = database.contains("Microsoft");
            softly.assertThatThrownBy(() -> em.createNativeQuery("SELECT p.*," + join, Product.class)
                            .getResultList())
                    .as("an entity from a row with two columns of one name")
                    .hasStackTraceContaining("duplicated sql alias");
            softly.assertThat(outcome("SELECT" + join + page))
                    .as("a page of two columns of one name")
                    .startsWith(oracle ? "918 " : "answered");
            softly.assertThat(outcome("SELECT COUNT(*) FROM (SELECT DISTINCT UPPER(p.name) FROM ps_product p) X"))
                    .as("a count of a column without a name")
                    .startsWith(sqlServer ? "8155 " : "answered");
            // SQL Server has no FOR UPDATE at all.
            if (!sqlServer) {
                softly.assertThat(outcome("SELECT p.product_id FROM ps_product p" + page + " FOR UPDATE"))
                        .as("a page behind the first that locks")
                        .startsWith(oracle ? "2014 " : "answered");
            }
            // Why the build counts a join from its own FROM, and not around it.
            if (sqlServer || database.equals("H2")) {
                softly.assertThat(outcome("SELECT COUNT(*) FROM (SELECT" + join + ") X"))
                        .as("a count around two columns of one name")
                        .startsWith(sqlServer ? "8156 " : "42121 ");
            }
        }));
    }

    /** "answered", or the vendor's error number and what the database said. */
    private String outcome(String sql) {
        try {
            return jdbc.queryForList(sql).isEmpty() ? "no rows" : "answered";
        } catch (DataAccessException refused) {
            // Not the root cause: a driver may keep an exception of its own below its SQLException.
            for (Throwable t = refused; t != null; t = t.getCause()) {
                if (t instanceof SQLException said) return said.getErrorCode() + " " + said.getMessage();
            }
            return refused.toString();
        }
    }
}
