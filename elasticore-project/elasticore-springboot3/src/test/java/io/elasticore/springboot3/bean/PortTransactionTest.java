package io.elasticore.springboot3.bean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.runtime.port.DbmsService;
import io.elasticore.springboot3.dbms.DbmsSqlExecutor;
import io.elasticore.springboot3.dbms.meta.DbmsServiceImpl;
import jakarta.persistence.EntityManagerFactory;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A DBMS port's writes on the data source it names, in a transaction of that data source: a batch is written whole or
 * not at all, on the application's own data source and on a second one, through JPA and through JDBC.
 */
@DisplayName("A DBMS port's transaction and data source")
class PortTransactionTest {

    private static final String MAIN = "port-tx-main";
    private static final String REPORT = "port-tx-report";

    private final JdbcTemplate main = new JdbcTemplate(database(MAIN));
    private final JdbcTemplate report = new JdbcTemplate(database(REPORT));

    private static DataSource database(String name) {
        return new DriverManagerDataSource("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1", "sa", "");
    }

    private static DbmsService notes(String dataSource) {
        return new DbmsServiceImpl("test.NoteQuery", dataSource, "port/notes_dbms_port.yml");
    }

    /** One data source, as most applications have. */
    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class OneDataSource {
        @Bean
        @Primary
        DataSource dataSource() {
            return database(MAIN);
        }

        @Bean
        PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        JdbcDbmsGateway gateway(DataSource dataSource) {
            return new JdbcDbmsGateway(dataSource);
        }
    }

    @Configuration
    static class Jdbc extends OneDataSource {
        @Bean
        DataSource reportDataSource() {
            return database(REPORT);
        }
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Jpa {
        private static LocalContainerEntityManagerFactoryBean factory(String database) {
            LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(database(database));
            factory.setPersistenceUnitName(database);
            factory.setPersistenceProvider(new HibernatePersistenceProvider());
            factory.setPackagesToScan("io.elasticore.springboot3.bean.noentities");
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "none"));
            return factory;
        }

        @Bean
        @Primary
        LocalContainerEntityManagerFactoryBean entityManagerFactory() {
            return factory(MAIN);
        }

        @Bean
        LocalContainerEntityManagerFactoryBean reportEntityManagerFactory() {
            return factory(REPORT);
        }

        @Bean
        @Primary
        PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
            return new JpaTransactionManager(entityManagerFactory);
        }

        @Bean
        DbTransactionGateway gateway(EntityManagerFactory entityManagerFactory) throws Exception {
            return new DbTransactionGateway(entityManagerFactory);
        }
    }

    /** The same with a transaction manager of the application's for the second factory. */
    @Configuration
    static class JpaWithBothManagers extends Jpa {
        @Bean
        PlatformTransactionManager reportTransactionManager(
                @Qualifier("reportEntityManagerFactory") EntityManagerFactory reports) {
            return new JpaTransactionManager(reports);
        }
    }

    @BeforeEach
    void tables() {
        for (JdbcTemplate jdbc : List.of(main, report)) {
            jdbc.execute("DROP TABLE IF EXISTS port_note");
            jdbc.execute("CREATE TABLE port_note (id INT PRIMARY KEY, title VARCHAR(20))");
        }
    }

    @AfterEach
    void drop() {
        for (JdbcTemplate jdbc : List.of(main, report)) jdbc.execute("DROP TABLE IF EXISTS port_note");
    }

    private static Map<String, Object> note(Integer id) {
        return Map.of("id", id, "title", "note " + id);
    }

    private static int rows(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM port_note", Integer.class);
    }

    private void aBatchIsWrittenWholeOrNotAtAll(Class<?> application, String dataSource, JdbcTemplate written)
            throws Exception {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(application)) {
            DbmsSqlExecutor gateway = context.getBean(DbmsSqlExecutor.class);
            // One statement for every row, and one whose SQL depends on the row.
            for (String insert : List.of("insertNote", "insertGiven")) {
                assertThatThrownBy(() -> gateway.executeBatchUpdate(
                                notes(dataSource), insert, List.of(note(1), note(2), note(1))))
                        .isInstanceOf(RuntimeException.class);
                assertThat(rows(written)).as(insert + ": the third row fails").isZero();
                assertThat(gateway.executeBatchUpdate(notes(dataSource), insert, Arrays.asList(note(1), null, note(2))))
                        .isEqualTo(2);
                assertThat(rows(written)).isEqualTo(2);
                written.execute("DELETE FROM port_note");
            }
            assertThat(gateway.executeBatchUpdate(notes(dataSource), "insertNote", null))
                    .isZero();
        }
    }

    @Test
    @DisplayName("JDBC: a batch on the application's data source")
    void jdbcBatch() throws Exception {
        aBatchIsWrittenWholeOrNotAtAll(Jdbc.class, null, main);
    }

    @Test
    @DisplayName("JDBC: a batch on a second data source")
    void jdbcBatchOnTheSecond() throws Exception {
        aBatchIsWrittenWholeOrNotAtAll(Jdbc.class, "report", report);
    }

    @Test
    @DisplayName("JPA: a batch on the application's data source")
    void jpaBatch() throws Exception {
        aBatchIsWrittenWholeOrNotAtAll(Jpa.class, null, main);
    }

    @Test
    @DisplayName("JPA: a batch on a second data source, with a transaction manager of its own or none")
    void jpaBatchOnTheSecond() throws Exception {
        aBatchIsWrittenWholeOrNotAtAll(Jpa.class, "report", report);
        aBatchIsWrittenWholeOrNotAtAll(JpaWithBothManagers.class, "report", report);
    }

    private static int write(DbmsSqlExecutor gateway, String dataSource) {
        try {
            return gateway.executeUpdate(notes(dataSource), "insertNote", note(1));
        } catch (ReflectiveOperationException | java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("one write on a second data source, and a read of it")
    void oneWriteOnTheSecond() throws Exception {
        for (Class<?> application : List.of(Jdbc.class, Jpa.class)) {
            try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(application)) {
                DbmsSqlExecutor gateway = context.getBean(DbmsSqlExecutor.class);
                assertThat(write(gateway, "report")).isEqualTo(1);
                assertThat(gateway.inqueryList(notes("report"), "titles", Collections.emptyMap(), String.class))
                        .containsExactly("note 1");
                assertThat(rows(report)).isEqualTo(1);
                assertThat(rows(main)).isZero();
                report.execute("DELETE FROM port_note");
            }
        }
    }

    @Test
    @DisplayName("a write joins the transaction its caller runs on that data source")
    void aWriteJoinsTheCallersTransaction() {
        try (AnnotationConfigApplicationContext context =
                new AnnotationConfigApplicationContext(JpaWithBothManagers.class)) {
            DbmsSqlExecutor gateway = context.getBean(DbmsSqlExecutor.class);
            new TransactionTemplate(context.getBean("transactionManager", PlatformTransactionManager.class))
                    .executeWithoutResult(status -> {
                        assertThat(write(gateway, null)).isEqualTo(1);
                        status.setRollbackOnly();
                    });
            assertThat(rows(main)).isZero();
            new TransactionTemplate(context.getBean("reportTransactionManager", PlatformTransactionManager.class))
                    .executeWithoutResult(status -> {
                        assertThat(write(gateway, "report")).isEqualTo(1);
                        status.setRollbackOnly();
                    });
            assertThat(rows(report)).isZero();
        }
    }

    @Test
    @DisplayName("a data source nobody has is refused where there are several")
    void aDataSourceNobodyHas() {
        for (Class<?> application : List.of(Jdbc.class, Jpa.class)) {
            try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(application)) {
                DbmsSqlExecutor gateway = context.getBean(DbmsSqlExecutor.class);
                assertThatThrownBy(() -> write(gateway, "reprot"))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("reprot")
                        .hasMessageContaining("report");
                assertThatThrownBy(() ->
                                gateway.inqueryList(notes("reprot"), "titles", Collections.emptyMap(), String.class))
                        .hasMessageContaining("reprot");
                assertThat(rows(main)).isZero();
            }
        }
    }

    @Test
    @DisplayName("with one data source any name is that one, as before")
    void withOneDataSource() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(OneDataSource.class)) {
            DbmsSqlExecutor gateway = context.getBean(DbmsSqlExecutor.class);
            assertThat(write(gateway, "primaryDatasource")).isEqualTo(1);
            main.execute("DELETE FROM port_note");
            assertThat(write(gateway, "primary")).isEqualTo(1);
        }
    }
}
