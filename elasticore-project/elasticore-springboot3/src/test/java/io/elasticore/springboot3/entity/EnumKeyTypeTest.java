package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Function;
import org.hibernate.Hibernate;
import org.hibernate.Session;
import org.hibernate.annotations.Type;
import org.hibernate.dialect.H2Dialect;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.hibernate.usertype.DynamicParameterizedType;
import org.hibernate.usertype.DynamicParameterizedType.ParameterType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A key that is an enumeration is kept by its code, whatever type the code is of: Hibernate takes the column the DDL
 * makes for it, and the row is stored, found and read by it. PostgreSQL loads several rows by an array of their keys, which
 * no other of the databases does: a dialect that says so runs that on H2.
 */
class EnumKeyTypeTest {

    /** What each generated EntityConverter does. */
    abstract static class Codes<E extends Enum<E>, C extends Comparable<C>> {
        private final Class<E> type;
        private final Function<E, C> code;

        Codes(Class<E> type, Function<E, C> code) {
            this.type = type;
            this.code = code;
        }

        public C convertToDatabaseColumn(E e) {
            return e == null ? null : code.apply(e);
        }

        public E convertToEntityAttribute(C val) {
            for (E e : type.getEnumConstants()) if (code.apply(e).compareTo(val) == 0) return e;
            throw new IllegalArgumentException("Unknown " + type.getSimpleName() + " code: " + val);
        }
    }

    enum Text {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Text, String> implements AttributeConverter<Text, String> {
            EntityConverter() {
                super(Text.class, e -> e == ONE ? "A" : "B'C");
            }
        }
    }

    enum Whole {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Whole, Integer> implements AttributeConverter<Whole, Integer> {
            EntityConverter() {
                super(Whole.class, e -> e == ONE ? 10 : 20);
            }
        }
    }

    enum Far {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Far, Long> implements AttributeConverter<Far, Long> {
            EntityConverter() {
                super(Far.class, e -> e == ONE ? 4L : 3000000000L);
            }
        }
    }

    enum Small {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Small, Short> implements AttributeConverter<Small, Short> {
            EntityConverter() {
                super(Small.class, e -> (short) (e == ONE ? 1 : 300));
            }
        }
    }

    enum Least {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Least, Byte> implements AttributeConverter<Least, Byte> {
            EntityConverter() {
                super(Least.class, e -> (byte) (e == ONE ? 1 : 100));
            }
        }
    }

    enum Share {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Share, BigDecimal> implements AttributeConverter<Share, BigDecimal> {
            EntityConverter() {
                super(Share.class, e -> new BigDecimal(e == ONE ? "0.5" : "2.2525"));
            }
        }
    }

    enum Vast {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Vast, BigInteger> implements AttributeConverter<Vast, BigInteger> {
            EntityConverter() {
                super(Vast.class, e -> e == ONE ? BigInteger.ONE : BigInteger.TEN.pow(24));
            }
        }
    }

    enum Ratio {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Ratio, Double> implements AttributeConverter<Ratio, Double> {
            EntityConverter() {
                super(Ratio.class, e -> e == ONE ? 0.5 : 2.25);
            }
        }
    }

    enum Part {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Part, Float> implements AttributeConverter<Part, Float> {
            EntityConverter() {
                super(Part.class, e -> e == ONE ? 0.5f : 2.25f);
            }
        }
    }

    enum Lane {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Lane, Boolean> implements AttributeConverter<Lane, Boolean> {
            EntityConverter() {
                super(Lane.class, e -> e == ONE);
            }
        }
    }

    enum Grade {
        ONE,
        TWO;

        static class EntityConverter extends Codes<Grade, Character> implements AttributeConverter<Grade, Character> {
            EntityConverter() {
                super(Grade.class, e -> e == ONE ? 'A' : 'B');
            }
        }
    }

    @Embeddable
    static class Key implements Serializable {
        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Text text;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Whole whole;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Far far;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Small small;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Least least;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Share share;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Vast vast;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Ratio ratio;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Part part;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Lane lane;

        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Grade grade;

        static Key of(boolean one) {
            Key key = new Key();
            key.text = one ? Text.ONE : Text.TWO;
            key.whole = one ? Whole.ONE : Whole.TWO;
            key.far = one ? Far.ONE : Far.TWO;
            key.small = one ? Small.ONE : Small.TWO;
            key.least = one ? Least.ONE : Least.TWO;
            key.share = one ? Share.ONE : Share.TWO;
            key.vast = one ? Vast.ONE : Vast.TWO;
            key.ratio = one ? Ratio.ONE : Ratio.TWO;
            key.part = one ? Part.ONE : Part.TWO;
            key.lane = one ? Lane.ONE : Lane.TWO;
            key.grade = one ? Grade.ONE : Grade.TWO;
            return key;
        }

        private Object[] all() {
            return new Object[] {text, whole, far, small, least, share, vast, ratio, part, lane, grade};
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key other && Arrays.equals(all(), other.all());
        }

        @Override
        public int hashCode() {
            return Objects.hash(all());
        }
    }

    @Entity(name = "KeyedByCodes")
    @Table(name = "keyed_by_codes")
    static class Row {
        @EmbeddedId
        Key id;

        String label;
    }

    /** Keyed by one constant, whose code is a text that needs its quote doubled in a literal. */
    @Entity(name = "Alloy")
    @Table(name = "alloy")
    static class Alloy {
        @Id
        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Text text;

        @OneToMany(mappedBy = "alloy")
        List<Ingot> ingots = new ArrayList<>();
    }

    /** The same with a number, and with a boolean. */
    @Entity(name = "Toll")
    @Table(name = "toll")
    static class Toll {
        @Id
        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Whole whole;
    }

    @Entity(name = "Gate")
    @Table(name = "gate")
    static class Gate {
        @Id
        @Convert(disableConversion = true)
        @Type(EnumKeyType.class)
        Lane lane;
    }

    @Entity(name = "Ingot")
    @Table(name = "ingot")
    static class Ingot {
        @Id
        long id;

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "alloy")
        Alloy alloy;

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "toll")
        Toll toll;

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "gate")
        Gate gate;
    }

    /** H2 as PostgreSQL is: several rows by an array of their keys. */
    public static class ArraysDialect extends H2Dialect {
        @Override
        public boolean useArrayForMultiValuedParameters() {
            return true;
        }
    }

    private static final List<LocalContainerEntityManagerFactoryBean> FACTORIES = new ArrayList<>();
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void startDatabase() {
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource("jdbc:h2:mem:enumkeys;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        // The types of the generated DDL.
        jdbc.execute(
                "CREATE TABLE keyed_by_codes (text VARCHAR(3) NOT NULL, whole INTEGER NOT NULL, far BIGINT NOT NULL,"
                        + " small SMALLINT NOT NULL, least TINYINT NOT NULL, share DECIMAL(9,4) NOT NULL, vast DECIMAL(38,0) NOT NULL,"
                        + " ratio DOUBLE PRECISION NOT NULL, part REAL NOT NULL, lane BOOLEAN NOT NULL, grade VARCHAR(1) NOT NULL, label VARCHAR(20))");
        jdbc.execute("CREATE TABLE alloy (text VARCHAR(3) NOT NULL, PRIMARY KEY (text))");
        jdbc.execute("CREATE TABLE toll (whole INTEGER NOT NULL, PRIMARY KEY (whole))");
        jdbc.execute("CREATE TABLE gate (lane BOOLEAN NOT NULL, PRIMARY KEY (lane))");
        jdbc.execute(
                "CREATE TABLE ingot (id BIGINT NOT NULL, alloy VARCHAR(3) REFERENCES alloy, toll INTEGER REFERENCES toll,"
                        + " gate BOOLEAN REFERENCES gate, PRIMARY KEY (id))");
        for (Class<?> dialect : new Class<?>[] {H2Dialect.class, ArraysDialect.class}) {
            LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(dataSource);
            factory.setPersistenceProvider(new HibernatePersistenceProvider());
            factory.setManagedTypes(PersistenceManagedTypes.of(
                    Row.class.getName(),
                    Key.class.getName(),
                    Alloy.class.getName(),
                    Toll.class.getName(),
                    Gate.class.getName(),
                    Ingot.class.getName()));
            factory.setJpaPropertyMap(Map.of(
                    "hibernate.hbm2ddl.auto",
                    "validate",
                    "hibernate.dialect",
                    dialect.getName(),
                    "hibernate.default_batch_fetch_size",
                    "10"));
            factory.afterPropertiesSet();
            FACTORIES.add(factory);
        }
    }

    @AfterAll
    static void stopDatabase() {
        for (LocalContainerEntityManagerFactoryBean factory : FACTORIES) factory.destroy();
        if (jdbc != null) jdbc.execute("DROP ALL OBJECTS");
    }

    @AfterEach
    void noRows() {
        for (String table : new String[] {"keyed_by_codes", "ingot", "alloy", "toll", "gate"})
            jdbc.execute("DELETE FROM " + table);
    }

    /** The work in a transaction and a persistence context of its own, for each of the two dialects. */
    private static <T> T in(LocalContainerEntityManagerFactoryBean factory, Function<EntityManager, T> work) {
        EntityManagerFactory emf = factory.getObject();
        return new TransactionTemplate(new JpaTransactionManager(emf))
                .execute(status -> work.apply(EntityManagerFactoryUtils.getTransactionalEntityManager(emf)));
    }

    @Test
    void aRowIsStoredFoundAndReadByCodesOfEveryType() {
        LocalContainerEntityManagerFactoryBean plain = FACTORIES.get(0);
        in(plain, em -> {
            for (boolean one : new boolean[] {true, false}) {
                Row row = new Row();
                row.id = Key.of(one);
                row.label = String.valueOf(one);
                em.persist(row);
            }
            return null;
        });
        Map<String, Object> stored = jdbc.queryForMap("SELECT * FROM keyed_by_codes WHERE label = 'false'");
        assertThat(stored)
                .containsEntry("text", "B'C")
                .containsEntry("whole", 20)
                .containsEntry("far", 3000000000L)
                .containsEntry("share", new BigDecimal("2.2525"))
                .containsEntry("vast", new BigDecimal(BigInteger.TEN.pow(24)))
                .containsEntry("ratio", 2.25)
                .containsEntry("part", 2.25f)
                .containsEntry("lane", false)
                .containsEntry("grade", "B");
        assertThat(((Number) stored.get("small")).intValue()).isEqualTo(300);
        assertThat(((Number) stored.get("least")).intValue()).isEqualTo(100);

        for (boolean one : new boolean[] {true, false}) {
            Row found = in(plain, em -> em.find(Row.class, Key.of(one)));
            assertThat(found.label).isEqualTo(String.valueOf(one));
            assertThat(found.id).isEqualTo(Key.of(one));
        }
        List<Row> asked =
                in(plain, em -> em.createQuery("select r from KeyedByCodes r where r.id.share = :s", Row.class)
                        .setParameter("s", Share.TWO)
                        .getResultList());
        assertThat(asked).hasSize(1);
    }

    private static void ingots(LocalContainerEntityManagerFactoryBean factory) {
        in(factory, em -> {
            for (int i = 0; i < 2; i++) {
                Ingot ingot = new Ingot();
                ingot.id = i + 1;
                ingot.alloy = new Alloy();
                ingot.alloy.text = Text.values()[i];
                ingot.toll = new Toll();
                ingot.toll.whole = Whole.values()[i];
                ingot.gate = new Gate();
                ingot.gate.lane = Lane.values()[i];
                em.persist(ingot.alloy);
                em.persist(ingot.toll);
                em.persist(ingot.gate);
                em.persist(ingot);
            }
            return null;
        });
        assertThat(jdbc.queryForList("SELECT alloy FROM ingot ORDER BY id", String.class))
                .containsExactly("A", "B'C");
        assertThat(jdbc.queryForList("SELECT toll FROM ingot ORDER BY id", Integer.class))
                .containsExactly(10, 20);
    }

    @Test
    void severalRowsAreLoadedByTheirKeysAtOnce() {
        for (LocalContainerEntityManagerFactoryBean factory : FACTORIES) {
            ingots(factory);
            in(factory, em -> {
                Session session = em.unwrap(Session.class);
                assertThat(session.byMultipleIds(Alloy.class).multiLoad(List.of(Text.values())))
                        .extracting(a -> a.text)
                        .containsExactly(Text.values());
                assertThat(session.byMultipleIds(Toll.class).multiLoad(List.of(Whole.values())))
                        .extracting(a -> a.whole)
                        .containsExactly(Whole.values());
                assertThat(session.byMultipleIds(Gate.class).multiLoad(List.of(Lane.values())))
                        .extracting(a -> a.lane)
                        .containsExactly(Lane.values());
                return null;
            });
            // What is referred to, in batches, and the list of those that refer to it.
            in(factory, em -> {
                for (Ingot ingot :
                        em.createQuery("select i from Ingot i", Ingot.class).getResultList()) {
                    assertThat(Hibernate.unproxy(ingot.alloy, Alloy.class).ingots)
                            .containsExactly(ingot);
                    assertThat(Hibernate.unproxy(ingot.toll, Toll.class).whole)
                            .isEqualTo(Whole.values()[(int) ingot.id - 1]);
                    assertThat(Hibernate.unproxy(ingot.gate, Gate.class).lane)
                            .isEqualTo(Lane.values()[(int) ingot.id - 1]);
                }
                return null;
            });
            noRows();
        }
    }

    @Test
    void aConstantInAQueryIsItsCode() {
        String type = EnumKeyTypeTest.class.getName();
        for (LocalContainerEntityManagerFactoryBean factory : FACTORIES) {
            ingots(factory);
            for (String condition : new String[] {
                "i.alloy.text = " + type + "$Text.TWO",
                "i.toll.whole = " + type + "$Whole.TWO",
                "i.gate.lane = " + type + "$Lane.TWO",
                "i.alloy.text in (" + type + "$Text.TWO)",
            }) {
                List<Long> found =
                        in(factory, em -> em.createQuery("select i.id from Ingot i where " + condition, Long.class)
                                .getResultList());
                assertThat(found).as(condition).containsExactly(2L);
            }
            noRows();
        }
    }

    /** A cache several JVMs share has the key serialized with its hash: another one makes the same of the same constant. */
    @Test
    void theHashOfAKeyIsTheConstantsNames() {
        EnumKeyType type = typeOf(Share.class);
        assertThat(type.hashCode(Share.TWO)).isEqualTo("TWO".hashCode());
        assertThat(type.assemble(type.disassemble(Share.TWO), null)).isEqualTo(Share.TWO);
        assertThat(type.toString(Share.TWO)).isEqualTo("2.2525");
        assertThat(type.fromStringValue("2.25250")).isEqualTo(Share.TWO);
        assertThat(typeOf(Text.class).toSqlLiteral(Text.TWO)).isEqualTo("'B''C'");
    }

    private static EnumKeyType typeOf(Class<?> enumeration) {
        // What Hibernate tells a type of the field it is on.
        ParameterType field = mock(ParameterType.class);
        doReturn(enumeration).when(field).getReturnedClass();
        Properties said = new Properties();
        said.put(DynamicParameterizedType.PARAMETER_TYPE, field);
        EnumKeyType type = new EnumKeyType();
        type.setParameterValues(said);
        return type;
    }

    @Test
    void aValueThatIsNoCodeIsSaid() {
        jdbc.execute("CREATE TABLE wrong_codes (share VARCHAR(5))");
        jdbc.execute("INSERT INTO wrong_codes VALUES ('ONE')");
        EnumKeyType type = typeOf(Share.class);
        assertThatThrownBy(() ->
                        jdbc.query("SELECT share FROM wrong_codes", (rs, n) -> type.nullSafeGet(rs, 1, null, null)))
                .hasMessageContaining("ONE is no BigDecimal, the code of the key");
        jdbc.execute("DROP TABLE wrong_codes");
    }
}
