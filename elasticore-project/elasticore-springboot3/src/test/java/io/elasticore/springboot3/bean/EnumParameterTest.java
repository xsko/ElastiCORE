package io.elasticore.springboot3.bean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.dbms.meta.SqlQueryInfo;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.EntityManagerFactory;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An enumeration in the SQL of a port, over JPA and without it: a column holds its {@code @db} code, and the SQL is no
 * field of an entity, so no converter is applied. Hibernate bound the ordinal: a condition found nothing or failed, and
 * an update wrote 0 into a column of codes.
 */
class EnumParameterTest {

    /** As generated for {@code @db(code)} on a text. */
    public enum State {
        OPEN("OPN"),
        SHUT("SHT");

        final String code;

        State(String code) {
            this.code = code;
        }

        public static class EntityConverter implements AttributeConverter<State, String> {
            @Override
            public String convertToDatabaseColumn(State e) {
                return e == null ? null : e.code;
            }

            @Override
            public State convertToEntityAttribute(String val) {
                for (State s : values()) if (s.code.equals(val)) return s;
                throw new IllegalArgumentException("Unknown State code: " + val);
            }
        }
    }

    /** As generated for {@code @db(code)} on a number: 1 is the code of the first constant and the ordinal of the second. */
    public enum Pace {
        SLOW(1),
        FAST(2);

        final Integer code;

        Pace(Integer code) {
            this.code = code;
        }

        public static class EntityConverter implements AttributeConverter<Pace, Integer> {
            @Override
            public Integer convertToDatabaseColumn(Pace e) {
                return e == null ? null : e.code;
            }

            @Override
            public Pace convertToEntityAttribute(Integer val) {
                for (Pace s : values()) if (s.code.equals(val)) return s;
                throw new IllegalArgumentException("Unknown Pace code: " + val);
            }
        }
    }

    public enum Plain {
        A,
        B
    }

    private static LocalContainerEntityManagerFactoryBean factory;
    private static JdbcTemplate jdbc;
    private static TransactionTemplate tx;
    private static List<SqlPortGateway> gateways;

    @BeforeAll
    static void startDatabase() throws Exception {
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource("jdbc:h2:mem:enumport;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE enum_item (id INT PRIMARY KEY, state VARCHAR(3), pace INT)");
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPersistenceProvider(new HibernatePersistenceProvider());
        factory.setPackagesToScan("io.elasticore.springboot3.bean.noentities");
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "none"));
        factory.afterPropertiesSet();
        EntityManagerFactory emf = factory.getObject();
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
        gateways = List.of(new DbTransactionGateway(emf), new JdbcDbmsGateway(dataSource));
    }

    @AfterAll
    static void stopDatabase() {
        if (factory != null) factory.destroy();
        if (jdbc != null) jdbc.execute("DROP TABLE IF EXISTS enum_item");
    }

    @BeforeEach
    void rows() {
        jdbc.execute("DELETE FROM enum_item");
        jdbc.execute("INSERT INTO enum_item VALUES (1, 'OPN', 1), (2, 'SHT', 2), (3, NULL, NULL)");
    }

    private static <O> List<O> run(SqlPortGateway gateway, String sql, Map<String, ?> input, Class<O> type) {
        SqlQueryInfo entry = new SqlQueryInfo();
        entry.setId("enum.query");
        entry.setSql(sql);
        entry.setNativeQuery("true");
        return tx.execute(status -> {
            try {
                return gateway.executeQuery(entry, input, type, null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    void aConditionComparesTheCode() {
        for (SqlPortGateway g : gateways) {
            String state = "SELECT id FROM enum_item WHERE state = :v ORDER BY id";
            String pace = "SELECT id FROM enum_item WHERE pace = :v ORDER BY id";
            assertThat(run(g, state, Map.of("v", State.SHUT), Integer.class)).containsExactly(2);
            assertThat(run(g, pace, Map.of("v", Pace.SLOW), Integer.class)).containsExactly(1);
            assertThat(run(g, state, Collections.singletonMap("v", null), Integer.class))
                    .isEmpty();
        }
    }

    @Test
    void aListIsTheCodesOfItsConstants() {
        for (SqlPortGateway g : gateways) {
            String state = "SELECT id FROM enum_item WHERE state IN (:v) ORDER BY id";
            assertThat(run(g, state, Map.of("v", List.of(State.OPEN, State.SHUT)), Integer.class))
                    .containsExactly(1, 2);
            assertThat(run(
                            g,
                            "SELECT id FROM enum_item WHERE pace IN (:v)",
                            Map.of("v", List.of(Pace.FAST)),
                            Integer.class))
                    .containsExactly(2);
        }
    }

    @Test
    void anUpdateWritesTheCode() {
        for (SqlPortGateway g : gateways) {
            Integer rows = tx.execute(status -> g.update(
                    "UPDATE enum_item SET state = :s, pace = :p WHERE id = 3",
                    Map.of("s", State.OPEN, "p", Pace.FAST),
                    null));
            assertThat(rows).isEqualTo(1);
            assertThat(jdbc.queryForMap("SELECT state, pace FROM enum_item WHERE id = 3"))
                    .containsEntry("STATE", "OPN")
                    .containsEntry("PACE", 2);
            jdbc.execute("UPDATE enum_item SET state = NULL, pace = NULL WHERE id = 3");
        }
    }

    @Test
    void aNumberIsTheCodeWhereTheCodeIsOne() {
        for (SqlPortGateway g : gateways) {
            assertThat(run(g, "SELECT pace FROM enum_item ORDER BY id", Map.of(), Pace.class))
                    .containsExactly(Pace.SLOW, Pace.FAST, null);
            assertThat(run(g, "SELECT state FROM enum_item ORDER BY id", Map.of(), State.class))
                    .containsExactly(State.OPEN, State.SHUT, null);
        }
        assertThatThrownBy(() -> SqlPortGateway.convertValue(0, Pace.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has the code 0");
        // An enumeration without a number for a code: its ordinal, as before.
        assertThat(SqlPortGateway.convertValue(1, Plain.class)).isEqualTo(Plain.B);
        assertThat(SqlPortGateway.convertValue(1, State.class)).isEqualTo(State.SHUT);
        assertThat(SqlPortGateway.convertValue("OPEN", State.class)).isEqualTo(State.OPEN);
    }

    @Test
    void whatIsNoConstantWithACodeStaysAsItIs() {
        List<Long> ids = Arrays.asList(1L, 2L);
        assertThat(SqlPortGateway.bound(ids)).isSameAs(ids);
        assertThat(SqlPortGateway.bound(Plain.B)).isSameAs(Plain.B);
        assertThat(SqlPortGateway.bound(null)).isNull();
        assertThat((Object[]) SqlPortGateway.bound(new State[] {State.SHUT, null}))
                .containsExactly("SHT", null);
    }
}
