package io.elasticore.springboot3.bean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.dbms.meta.SqlQueryInfo;
import io.elasticore.springboot3.entity.grouped.GbCustomer;
import jakarta.persistence.EntityManagerFactory;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.transaction.support.TransactionTemplate;

/** The SQL and JPQL of a DBMS port as the JPA gateway runs it: its colons, its conditional lines, its pages and writes. */
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("A DBMS port's SQL and JPQL")
class PortSqlTest {

    private static SingleConnectionDataSource dataSource;
    private static LocalContainerEntityManagerFactoryBean factory;
    private static TransactionTemplate tx;
    private static DbTransactionGateway gateway;

    @BeforeAll
    static void customers() throws Exception {
        dataSource = new SingleConnectionDataSource("jdbc:h2:mem:port-sql;DB_CLOSE_DELAY=-1", "sa", "", true);
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPersistenceProvider(new HibernatePersistenceProvider());
        factory.setPackagesToScan("io.elasticore.springboot3.entity.grouped");
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        EntityManagerFactory emf = factory.getObject();
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
        gateway = new DbTransactionGateway(emf);
        new JdbcTemplate(dataSource)
                .execute("INSERT INTO GbCustomer (id, grade) VALUES (1, 'VIP'), (2, 'STD'), (3, 'STD')");
    }

    @AfterAll
    static void close() {
        factory.destroy();
        dataSource.destroy();
    }

    private static SqlQueryInfo sql(String sql) {
        SqlQueryInfo entry = new SqlQueryInfo();
        entry.setId("port.query");
        entry.setSql(sql);
        entry.setNativeQuery("true");
        return entry;
    }

    private static SqlQueryInfo jpql(String jpql) {
        SqlQueryInfo entry = sql(jpql);
        entry.setNativeQuery("false");
        return entry;
    }

    private static <R> R run(Callable<R> work) {
        return tx.execute(status -> {
            status.setRollbackOnly();
            try {
                return work.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static <O> List<O> list(SqlQueryInfo entry, Object input, Class<O> type) {
        return run(() -> gateway.executeQuery(entry, input, type, null));
    }

    private static final Map<String, Object> NOTHING = Map.of();

    /** A row of a customer. */
    public static class CustomerRow {
        private Long id;
        private String grade;
    }

    /** A row of a DTO that extends another one. */
    public static class NamedCustomerRow extends CustomerRow {
        private String fullName;
    }

    @Test
    @DisplayName("a column fills a field the DTO inherits, in SQL, in JPQL and in a generated adapter's rows")
    void aFieldOfTheClassAbove() {
        List<NamedCustomerRow> rows = new java.util.ArrayList<>();
        rows.addAll(list(
                sql("SELECT id, grade, 'Kim' AS full_name FROM GbCustomer WHERE id = 1"),
                NOTHING,
                NamedCustomerRow.class));
        rows.addAll(list(
                jpql("SELECT c.id AS id, c.grade AS grade, 'Kim' AS fullName FROM GbCustomer c WHERE c.id = 1"),
                NOTHING,
                NamedCustomerRow.class));
        rows.addAll(PortRows.list(
                List.of(Map.<String, Object>of("ID", 1, "GRADE", "VIP", "FULL_NAME", "Kim")), NamedCustomerRow.class));
        assertThat(rows).hasSize(3).allSatisfy(row -> {
            assertThat(((CustomerRow) row).id).isEqualTo(1L);
            assertThat(((CustomerRow) row).grade).isEqualTo("VIP");
            assertThat(row.fullName).isEqualTo("Kim");
        });
    }

    @Test
    @DisplayName("a colon in a quoted text or a comment is no parameter")
    void aColonInATextIsNoParameter() {
        String sql = String.join(
                "\n",
                "SELECT FORMATDATETIME(TIMESTAMP '2026-01-02 03:04:05', 'HH:mm:ss') AS at -- as hh:mm",
                "/* see http://example.com/a:b */",
                "FROM GbCustomer \"a:b\"",
                "WHERE id = :id AND CAST('10:30' AS VARCHAR) = '10:30'");
        assertThat(list(sql(sql), Map.of("id", 1L), String.class)).containsExactly("03:04:05");
        assertThat(list(jpql("SELECT 'a:b' AS t FROM GbCustomer c WHERE c.id = :id"), Map.of("id", 1L), String.class))
                .containsExactly("a:b");
    }

    /** The input of a port method that takes an object. */
    public static class Search {
        private final String grade;
        private final Integer age;

        Search(String grade, Integer age) {
            this.grade = grade;
            this.age = age;
        }

        public String getGrade() {
            return grade;
        }

        public Integer getAge() {
            return age;
        }
    }

    @Test
    @DisplayName("an empty text drops a conditional line, in one object and among several values")
    void anEmptyTextDropsTheLine() {
        SqlQueryInfo byGrade =
                sql("SELECT id FROM GbCustomer WHERE 1=1\nAND grade = :grade /* if:grade */\nORDER BY id");
        assertThat(list(byGrade, new Search("", null), Long.class)).containsExactly(1L, 2L, 3L);
        assertThat(list(byGrade, Map.of("grade", ""), Long.class)).containsExactly(1L, 2L, 3L);
        assertThat(list(byGrade, Map.of("grade", "VIP"), Long.class)).containsExactly(1L);
        assertThat(list(byGrade, new Search("VIP", null), Long.class)).containsExactly(1L);
    }

    @Test
    @DisplayName("a condition that cannot be read leaves the line out, and is warned of once")
    void aConditionThatCannotBeRead(CapturedOutput output) {
        for (String condition : List.of("input.graed != null", "input.grade ==", "input.grade")) {
            SqlQueryInfo typo = sql(
                    "SELECT id FROM GbCustomer WHERE 1=1\nAND grade = 'VIP' /* if:" + condition + " */\nORDER BY id");
            for (int call = 0; call < 2; call++) {
                assertThat(list(typo, new Search("VIP", null), Long.class)).containsExactly(1L, 2L, 3L);
            }
        }
        assertThat(output.toString().lines().filter(l -> l.contains("The condition of a DBMS port is taken as false")))
                .hasSize(3);
    }

    @Test
    @DisplayName("a value that was not given makes a condition false, without a word")
    void aValueThatWasNotGiven(CapturedOutput output) {
        for (String condition : List.of("input.age > 18", "input.age + 1 > 18", "input.grade != null", "!input.age")) {
            SqlQueryInfo adults = sql(
                    "SELECT id FROM GbCustomer WHERE 1=1\nAND grade = 'VIP' /* if:" + condition + " */\nORDER BY id");
            assertThat(list(adults, new Search(null, null), Long.class)).containsExactly(1L, 2L, 3L);
        }
        assertThat(list(
                        sql("SELECT id FROM GbCustomer WHERE 1=1\nAND grade = 'VIP' /* if:input.age > 18 */"),
                        new Search(null, 20),
                        Long.class))
                .containsExactly(1L);
        assertThat(output.toString()).doesNotContain("The condition of a DBMS port");
    }

    @Test
    @DisplayName("a parameter the input has no getter for is bound as NULL, and warned of")
    void aParameterNobodyHas(CapturedOutput output) {
        SqlQueryInfo byName = sql("SELECT id FROM GbCustomer WHERE grade = :graed");
        for (int call = 0; call < 2; call++) {
            assertThat(list(byName, new Search("VIP", null), Long.class)).isEmpty();
        }
        assertThat(output.toString().lines().filter(l -> l.contains(":graed"))).hasSize(1);
        assertThat(output.getErr()).doesNotContain("\tat ");
    }

    @Test
    @DisplayName("JPQL: a page counts the query's rows")
    void aJpqlPage() {
        SqlQueryInfo standard = jpql(
                "SELECT c.id AS id, c.grade AS grade FROM GbCustomer c WHERE c.grade = :grade AND id(c) > 0 ORDER BY c.id");
        Page<CustomerRow> page = run(() -> gateway.executePageQuery(
                standard, Map.of("grade", "STD"), CustomerRow.class, null, PageRequest.of(0, 1), true));
        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).extracting(c -> c.id).containsExactly(2L);
    }

    @Test
    @DisplayName("SQL: a page counts the query's rows")
    void anSqlPage() {
        Page<CustomerRow> page = run(() -> gateway.executePageQuery(
                sql("SELECT id, grade FROM GbCustomer WHERE grade = :grade ORDER BY id"),
                Map.of("grade", "STD"),
                CustomerRow.class,
                null,
                PageRequest.of(1, 1),
                true));
        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).extracting(c -> c.id).containsExactly(3L);
    }

    @Test
    @DisplayName("JPQL: a column without a name is one value, or is named in the refusal")
    void aJpqlColumnWithoutAName() {
        assertThat(list(jpql("SELECT COUNT(c) FROM GbCustomer c"), NOTHING, Long.class))
                .containsExactly(3L);
        SqlQueryInfo entity = jpql("SELECT c FROM GbCustomer c WHERE c.id = 1");
        assertThatThrownBy(() -> list(entity, NOTHING, CustomerRow.class)).hasStackTraceContaining("name each one");
        assertThatThrownBy(() -> list(entity, NOTHING, Map.class)).hasStackTraceContaining("name each one");
        assertThat(list(entity, NOTHING, GbCustomer.class))
                .extracting(c -> c.grade)
                .containsExactly("VIP");
    }

    @Test
    @DisplayName("the sort of an input: a column alone is ascending, and the last word is its direction")
    void theSortOfAnInput() {
        Map<String, Object> input = new HashMap<>();
        assertThat(PortRows.orderBy(input)).isNull();
        input.put("sortColumn", "grade");
        assertThat(PortRows.orderBy(input)).isEqualTo("grade ASC");
        input.put("sortAscending", false);
        assertThat(PortRows.orderBy(input)).isEqualTo("grade DESC");
        input.put("sortAscending", "false");
        assertThat(PortRows.orderBy(input)).isEqualTo("grade DESC");
        input.put("sortColumn", " ");
        assertThat(PortRows.orderBy(input)).isNull();
        input.put("sortCode", "id-");
        assertThat(PortRows.orderBy(input)).isEqualTo("id DESC");

        assertThat(PortRows.orderBy(new Sorted("grade", null))).isEqualTo("grade ASC");
        assertThat(PortRows.orderBy(new Sorted("grade", new Boolean(false)))).isEqualTo("grade DESC");
        assertThat(PortRows.orderBy(new Sorted(null, true))).isNull();
    }

    /** A search input with a column to sort by. */
    public static class Sorted {
        private final String column;
        private final Boolean ascending;

        Sorted(String column, Boolean ascending) {
            this.column = column;
            this.ascending = ascending;
        }

        public String getSortColumn() {
            return column;
        }

        public Boolean getSortAscending() {
            return ascending;
        }
    }
}
