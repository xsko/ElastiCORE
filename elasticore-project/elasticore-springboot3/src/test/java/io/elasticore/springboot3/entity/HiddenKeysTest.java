package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.AssociationOverride;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Cacheable;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinColumns;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Version;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import org.hibernate.Hibernate;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.Cache;
import org.hibernate.annotations.CacheConcurrencyStrategy;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.boot.registry.BootstrapServiceRegistryBuilder;
import org.hibernate.boot.registry.classloading.internal.ClassLoaderServiceImpl;
import org.hibernate.boot.spi.SessionFactoryOptions;
import org.hibernate.cache.cfg.spi.DomainDataRegionBuildingContext;
import org.hibernate.cache.cfg.spi.DomainDataRegionConfig;
import org.hibernate.cache.spi.support.DomainDataStorageAccess;
import org.hibernate.cache.spi.support.RegionFactoryTemplate;
import org.hibernate.cache.spi.support.StorageAccess;
import org.hibernate.cfg.Configuration;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.envers.Audited;
import org.hibernate.envers.NotAudited;
import org.hibernate.envers.RelationTargetAuditMode;
import org.hibernate.integrator.spi.Integrator;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Card 1 and 3 are shown, 2 is hidden; so is seat a2. Loan 1 names card 1 and seat a1, loan 2 card 2 and seat a2. */
@DisplayName("HiddenKeys: the key a row keeps of one its filter hides, in what is read and in what an update writes")
class HiddenKeysTest {

    @Entity(name = "Card")
    @SQLRestriction("gone = 0")
    static class Card {
        @Id
        Long cardId;

        String name;
        int gone;
    }

    @Entity(name = "Seat")
    @SQLRestriction("gone = 0")
    @IdClass(SeatId.class)
    static class Seat {
        @Id
        String hall;

        @Id
        Integer no;

        int gone;
    }

    static class SeatId implements Serializable {
        String hall;
        Integer no;

        @Override
        public boolean equals(Object o) {
            return o instanceof SeatId s && Objects.equals(s.hall, hall) && Objects.equals(s.no, no);
        }

        @Override
        public int hashCode() {
            return Objects.hash(hall, no);
        }
    }

    /** Hibernate makes no proxy of a final class. */
    @Entity(name = "Stamp")
    @SQLRestriction("gone = 0")
    static final class Stamp {
        @Id
        Long stampId;

        int gone;
    }

    /** An update of it writes every column. */
    @Entity(name = "Loan")
    static class Loan {
        @Id
        Long loanId;

        String name;

        @ManyToOne
        Card card;

        @Column(name = "card_cardId", insertable = false, updatable = false)
        private Long card$cardId;

        @ManyToOne
        @JoinColumns({
            @JoinColumn(name = "seat_hall", referencedColumnName = "hall"),
            @JoinColumn(name = "seat_no", referencedColumnName = "no")
        })
        Seat seat;

        @Column(name = "seat_hall", insertable = false, updatable = false)
        private String seat$hall;

        @Column(name = "seat_no", insertable = false, updatable = false)
        private Integer seat$no;

        @ManyToOne
        Stamp stamp;

        @Column(name = "stamp_stampId", insertable = false, updatable = false)
        private Long stamp$stampId;

        @Version
        Long version;
    }

    /** An update of it writes what changed; the card is required, which the read-only column says. */
    @Entity(name = "Pass")
    @DynamicUpdate
    static class Pass {
        @Id
        Long passId;

        String name;

        @ManyToOne
        Card card;

        @Column(name = "card_cardId", nullable = false, insertable = false, updatable = false)
        private Long card$cardId;
    }

    @Entity(name = "Diary")
    @Audited
    static class Diary {
        @Id
        Long diaryId;

        String name;

        @ManyToOne
        @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
        Card card;

        @NotAudited
        @Column(name = "card_cardId", insertable = false, updatable = false)
        private Long card$cardId;
    }

    @Entity(name = "Shelf")
    @Cacheable
    @Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
    static class Shelf {
        @Id
        Long shelfId;

        String name;

        @ManyToOne
        Card card;

        @Column(name = "card_cardId", insertable = false, updatable = false)
        private Long card$cardId;
    }

    /** An update of it writes what changed. */
    @Entity(name = "Memo")
    @DynamicUpdate
    static class Memo {
        @Id
        Long memoId;

        @ManyToOne
        Card card;

        @Column(name = "card_cardId", insertable = false, updatable = false)
        private Long card$cardId;
    }

    @Embeddable
    static class Place {
        String street;

        @ManyToOne
        @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
        Card keeper;

        @NotAudited
        @Column(name = "keeper_cardId", insertable = false, updatable = false)
        private Long keeper$cardId;

        static Place of(String street, Card keeper) {
            Place out = new Place();
            out.street = street;
            out.keeper = keeper;
            return out;
        }
    }

    @Embeddable
    static class Trip {
        String title;

        @Embedded
        @AttributeOverride(name = "street", column = @Column(name = "goal_street"))
        @AttributeOverride(
                name = "keeper$cardId",
                column = @Column(name = "goal_keeper", insertable = false, updatable = false))
        @AssociationOverride(name = "keeper", joinColumns = @JoinColumn(name = "goal_keeper"))
        Place goal;
    }

    /** With value objects: one, one behind a prefix, one in another, and a list of them. */
    @Entity(name = "Visit")
    @DynamicUpdate
    static class Visit {
        @Id
        Long visitId;

        String name;

        @Embedded
        Place place;

        @Embedded
        @AttributeOverride(name = "street", column = @Column(name = "home_street"))
        @AttributeOverride(
                name = "keeper$cardId",
                column = @Column(name = "home_keeper", insertable = false, updatable = false))
        @AssociationOverride(name = "keeper", joinColumns = @JoinColumn(name = "home_keeper"))
        Place home;

        @Embedded
        Trip trip;

        @ElementCollection
        @CollectionTable(name = "Stop", joinColumns = @JoinColumn(name = "visitId"))
        List<Place> stops;

        @Version
        Long version;
    }

    /** Kept in the second-level cache and in a history, and its list read with others. */
    @Entity(name = "Tour")
    @Audited
    @Cacheable
    @Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
    static class Tour {
        @Id
        Long tourId;

        @Embedded
        Place place;

        // Envers takes two entries of a list of values for one row of its history.
        @NotAudited
        @ElementCollection
        @BatchSize(size = 10)
        @CollectionTable(name = "TourStop", joinColumns = @JoinColumn(name = "tourId"))
        List<Place> stops;
    }

    /** Of the factory that has no listener. */
    @Entity(name = "Slip")
    static class Slip {
        @Id
        Long slipId;

        String name;

        @ManyToOne
        Card card;

        @Column(name = "card_cardId", insertable = false, updatable = false)
        private Long card$cardId;
    }

    private static final List<String> SQL = new ArrayList<>();
    private static SessionFactory factory;

    private static Configuration configuration(BootstrapServiceRegistryBuilder built, String db, Class<?>... types) {
        Configuration c = new Configuration(built.build());
        for (Class<?> type : types) c.addAnnotatedClass(type);
        c.setProperty("hibernate.connection.url", "jdbc:h2:mem:" + db + ";DB_CLOSE_DELAY=-1");
        c.setProperty("hibernate.connection.username", "sa");
        c.setProperty("hibernate.hbm2ddl.auto", "create");
        c.setProperty("hibernate.jdbc.batch_size", "20");
        c.setProperty("hibernate.cache.use_second_level_cache", "true");
        c.getProperties().put("hibernate.cache.region.factory_class", new InMemory());
        c.getProperties().put("hibernate.session_factory.statement_inspector", (StatementInspector) sql -> {
            SQL.add(sql);
            return sql;
        });
        return c;
    }

    @BeforeAll
    static void start() {
        factory = configuration(
                        new BootstrapServiceRegistryBuilder(),
                        "hiddenkeys",
                        Card.class,
                        Seat.class,
                        Stamp.class,
                        Loan.class,
                        Pass.class,
                        Diary.class,
                        Shelf.class,
                        Memo.class,
                        Visit.class,
                        Tour.class)
                .buildSessionFactory();
    }

    @AfterAll
    static void stop() {
        factory.close();
    }

    private static <T> T in(SessionFactory f, Function<Session, T> work) {
        try (Session s = f.openSession()) {
            var tx = s.beginTransaction();
            T out = work.apply(s);
            tx.commit();
            return out;
        }
    }

    private static void run(Consumer<Session> work) {
        in(factory, s -> {
            work.accept(s);
            return null;
        });
    }

    private static void sql(SessionFactory f, String... statements) {
        in(f, s -> {
            for (String each : statements) s.createNativeMutationQuery(each).executeUpdate();
            return null;
        });
    }

    @BeforeEach
    void rows() {
        for (String table : List.of(
                "Loan", "Pass", "Diary", "Shelf", "Memo", "Stop", "Visit", "TourStop", "Tour", "Card", "Seat", "Stamp"))
            sql(factory, "delete from " + table);
        sql(
                factory,
                "insert into Card(cardId, name, gone) values (1, 'a', 0), (2, 'b', 1), (3, 'c', 0)",
                "insert into Seat(hall, no, gone) values ('a', 1, 0), ('a', 2, 1)",
                "insert into Stamp(stampId, gone) values (1, 0), (2, 1)",
                "insert into Loan(loanId, name, card_cardId, seat_hall, seat_no, stamp_stampId, version)"
                        + " values (1, 'x', 1, 'a', 1, 1, 0), (2, 'y', 2, 'a', 2, 2, 0), (3, 'z', null, null, null, null, 0)",
                "insert into Pass(passId, name, card_cardId) values (1, 'x', 1), (2, 'y', 2)",
                "insert into Diary(diaryId, name, card_cardId) values (2, 'y', 2)",
                "insert into Memo(memoId, card_cardId) values (2, 2)",
                "insert into Visit(visitId, name, street, keeper_cardId, home_street, home_keeper, title, goal_street, goal_keeper, version)"
                        + " values (1, 'x', 's', 1, 's', 1, 't', 's', 1, 0), (2, 'y', 's', 2, 's', 2, 't', 's', 2, 0),"
                        + " (3, 'z', null, 2, null, null, null, null, 2, 0)",
                "insert into Stop(visitId, street, keeper_cardId) values (1, 'a', 1), (1, 'b', 3), (2, 'a', 1), (2, 'b', 2), (2, 'c', null)",
                "insert into Tour(tourId, street, keeper_cardId) values (1, 's', 2), (2, 's', 1)",
                "insert into TourStop(tourId, street, keeper_cardId) values (1, 'a', 1), (1, 'b', 2), (2, 'a', 1), (2, 'b', 2)",
                "insert into Shelf(shelfId, name, card_cardId) values (1, 'x', 1), (2, 'y', 2)");
        factory.getCache().evictAllRegions();
        SQL.clear();
    }

    /** The name, the keys in the columns and the version of a loan. */
    private static String stored(long loan) {
        return in(factory, s -> {
            Object[] row = s.createNativeQuery(
                            "select name, card_cardId, seat_hall, seat_no, stamp_stampId, version from Loan where loanId = "
                                    + loan,
                            Object[].class)
                    .getSingleResult();
            StringBuilder out = new StringBuilder();
            for (Object o : row) out.append(out.length() == 0 ? "" : " ").append(o);
            return out.toString();
        });
    }

    /** The streets and keepers of a visit, and those of its list. */
    private static String visit(long id) {
        return in(factory, s -> {
            StringBuilder out = new StringBuilder();
            for (String sql : List.of(
                    "select street, keeper_cardId, home_street, home_keeper, goal_street, goal_keeper from Visit where visitId = "
                            + id,
                    "select street, keeper_cardId from Stop where visitId = " + id + " order by street")) {
                for (Object[] row : s.createNativeQuery(sql, Object[].class).getResultList()) {
                    out.append(out.length() == 0 ? "" : " | ");
                    for (int i = 0; i < row.length; i++)
                        out.append(i == 0 ? "" : " ").append(row[i]);
                }
            }
            return out.toString();
        });
    }

    private static String tourStops() {
        return in(factory, s -> {
            List<?> keys = s.createNativeQuery(
                            "select keeper_cardId from TourStop where tourId = 1 order by street", Long.class)
                    .getResultList();
            return keys.get(0) + " " + keys.get(1);
        });
    }

    private static Object keeper(Place place) {
        return HiddenKeys.of(place, "keeper", "cardId");
    }

    private static long updates() {
        return SQL.stream().filter(sql -> sql.startsWith("update ")).count();
    }

    private static Object card(Object entity) {
        return HiddenKeys.of(entity, "card", "cardId");
    }

    @Test
    @DisplayName(
            "a hidden row is read as none, and its key is known; of a row that was read, or of none, there is no key")
    void read() {
        run(s -> {
            for (Loan loan : List.of(
                    s.find(Loan.class, 2L),
                    s.createSelectionQuery("select l from Loan l left join fetch l.card where l.loanId = 2", Loan.class)
                            .getSingleResult())) {
                assertThat(loan.card).isNull();
                assertThat(card(loan)).isEqualTo(2L);
                assertThat(loan.seat).isNull();
                assertThat(HiddenKeys.of(loan, "seat", "hall")).isEqualTo("a");
                assertThat(HiddenKeys.of(loan, "seat", "no")).isEqualTo(2);
                assertThat(loan.stamp).isNull();
                assertThat(HiddenKeys.of(loan, "stamp", "stampId")).isEqualTo(2L);
            }
            for (Loan loan : s.createSelectionQuery("select l from Loan l where l.loanId <> 2", Loan.class)
                    .getResultList()) {
                assertThat(loan.card == null).isEqualTo(loan.loanId == 3);
                assertThat(card(loan)).isNull();
                assertThat(HiddenKeys.of(loan, "seat", "no")).isNull();
            }
            assertThat(card(s.getReference(Loan.class, 2L))).isEqualTo(2L);
        });
        assertThat(card(null)).isNull();
        assertThat(card(new Loan())).isNull();
        assertThat(HiddenKeys.of("another class", "card", "cardId")).isNull();
        assertThat(HiddenKeys.of(new Loan(), "card", "none")).isNull();
    }

    @Test
    @DisplayName("a required reference reads as none too, and the row is found; the table still requires it")
    void required() {
        run(s -> {
            Pass pass = s.find(Pass.class, 2L);
            assertThat(pass.card).isNull();
            assertThat(card(pass)).isEqualTo(2L);
            assertThat(s.createSelectionQuery("select p from Pass p", Pass.class)
                            .getResultList())
                    .hasSize(2);
            pass.name = "changed";
        });
        List<?> nullable = in(factory, s -> s.createNativeQuery(
                        "select is_nullable from information_schema.columns where table_name = 'PASS' and column_name = 'CARD_CARDID'",
                        String.class)
                .getResultList());
        assertThat(nullable).isEqualTo(List.of("NO"));
        run(s -> assertThat(card(s.find(Pass.class, 2L))).isEqualTo(2L));
    }

    @Test
    @DisplayName(
            "an update that writes every column writes the keys; the row says none as before, and the version moves once")
    void changed() {
        run(s -> {
            Loan loan = s.find(Loan.class, 2L);
            loan.name = "changed";
            s.flush();
            assertThat(loan.card).isNull();
            assertThat(card(loan)).isEqualTo(2L);
        });
        assertThat(updates()).isEqualTo(1);
        assertThat(stored(2)).isEqualTo("changed 2 a 2 2 1");
    }

    @Test
    @DisplayName("changed and flushed twice, it is written twice; flushed again, no more; nothing changed, not at all")
    void flushes() {
        run(s -> {
            Loan loan = s.find(Loan.class, 2L);
            loan.name = "one";
            s.flush();
            loan.name = "two";
            s.flush();
            s.flush();
        });
        assertThat(updates()).isEqualTo(2);
        assertThat(stored(2)).isEqualTo("two 2 a 2 2 2");
        SQL.clear();
        run(s -> s.find(Loan.class, 2L));
        assertThat(updates()).isZero();
    }

    @Test
    @DisplayName(
            "a reference that code sets is written as it is: none in the place of a shown one, another in that of a hidden one")
    void set() {
        run(s -> {
            Loan loan = s.find(Loan.class, 1L);
            loan.card = null;
            assertThat(card(loan)).isNull();
            s.flush();
            loan.name = "no card";
        });
        assertThat(stored(1)).isEqualTo("no card null a 1 1 2");
        run(s -> {
            Loan loan = s.find(Loan.class, 2L);
            loan.card = s.find(Card.class, 3L);
        });
        assertThat(stored(2)).isEqualTo("y 3 a 2 2 1");
        run(s -> {
            Loan loan = s.find(Loan.class, 2L);
            loan.card = null;
        });
        assertThat(stored(2)).isEqualTo("y null a 2 2 2");
    }

    @Test
    @DisplayName("replaced and taken away in one transaction, the hidden one does not come back")
    void replacedAndTakenAway() {
        run(s -> {
            Loan loan = s.find(Loan.class, 2L);
            loan.card = s.find(Card.class, 3L);
            s.flush();
            loan.card = null;
        });
        assertThat(stored(2)).isEqualTo("y null a 2 2 2");
    }

    @Test
    @DisplayName("merged from outside, a row keeps the keys")
    void merged() {
        Loan outside = in(factory, s -> s.find(Loan.class, 2L));
        outside.name = "merged";
        run(s -> s.merge(outside));
        assertThat(stored(2)).isEqualTo("merged 2 a 2 2 1");
    }

    @Test
    @DisplayName("read again, a row knows what it names then")
    void refreshed() {
        run(s -> {
            Loan loan = s.find(Loan.class, 1L);
            s.createNativeMutationQuery("update Card set gone = 1 where cardId = 1")
                    .executeUpdate();
            s.refresh(loan);
            assertThat(loan.card).isNull();
            assertThat(card(loan)).isEqualTo(1L);
            s.createNativeMutationQuery("update Card set gone = 0 where cardId = 1")
                    .executeUpdate();
            s.clear();
            loan = s.find(Loan.class, 1L);
            assertThat(loan.card).isNotNull();
            assertThat(card(loan)).isNull();
        });
    }

    @Test
    @DisplayName("a batch of updates keeps each row's")
    void batch() {
        for (int i = 10; i < 40; i++) {
            sql(
                    factory,
                    "insert into Loan(loanId, name, card_cardId, version) values (" + i + ", 'n', "
                            + (i % 2 == 0 ? 2 : 1) + ", 0)");
        }
        run(s -> s.createSelectionQuery("select l from Loan l where l.loanId >= 10", Loan.class)
                .getResultList()
                .forEach(loan -> loan.name = "batch"));
        List<Long> kept = in(factory, s -> s.createNativeQuery(
                        "select count(*) from Loan where name = 'batch' and card_cardId = case when mod(loanId, 2) = 0 then 2 else 1 end",
                        Long.class)
                .getResultList());
        assertThat(kept).isEqualTo(List.of(30L));
    }

    @Test
    @DisplayName("no later query of the session finds a reference to the hidden row in the place of none")
    void nothingIsLeftInTheSession() {
        sql(factory, "insert into Loan(loanId, name, card_cardId, version) values (4, 'later', 2, 0)");
        run(s -> {
            s.find(Loan.class, 2L).name = "written";
            s.flush();
            assertThat(s.find(Loan.class, 4L).card).isNull();
            assertThat(s.find(Card.class, 2L)).isNull();
        });
    }

    @Test
    @DisplayName(
            "Envers starts with the column in two attributes, and writes the key of the hidden row into the history")
    void audited() {
        run(s -> s.find(Diary.class, 2L).name = "audited");
        run(s -> assertThat(card(s.find(Diary.class, 2L))).isEqualTo(2L));
        List<String> history = in(factory, s -> s.createNativeQuery(
                        "select name || ' ' || card_cardId from Diary_AUD where diaryId = 2 order by REV desc",
                        String.class)
                .getResultList());
        assertThat(history.get(0)).isEqualTo("audited 2");
    }

    @Test
    @DisplayName("a row of the second-level cache is answered and written alike")
    void cached() {
        run(s -> s.find(Shelf.class, 1L));
        run(s -> s.find(Shelf.class, 2L));
        SQL.clear();
        run(s -> {
            assertThat(card(s.find(Shelf.class, 1L))).isNull();
            Shelf shelf = s.find(Shelf.class, 2L);
            assertThat(SQL).noneMatch(sql -> sql.contains("Shelf"));
            assertThat(shelf.card).isNull();
            assertThat(card(shelf)).isEqualTo(2L);
            shelf.name = "cached";
            s.flush();
            // The mode of the session is its own again.
            assertThat(s.getCacheMode()).isEqualTo(org.hibernate.CacheMode.NORMAL);
        });
        run(s -> {
            Shelf shelf = s.find(Shelf.class, 2L);
            assertThat(shelf.name).isEqualTo("cached");
            assertThat(card(shelf)).isEqualTo(2L);
        });
        run(s -> assertThat(s.createNativeQuery("select card_cardId from Shelf where shelfId = 2", Long.class)
                        .getSingleResult())
                .isEqualTo(2L));
    }

    @Test
    @DisplayName("an update by a query writes its own columns, and the key stays")
    void byAQuery() {
        run(s -> s.createMutationQuery("update Loan l set l.name = 'query' where l.loanId = 2")
                .executeUpdate());
        assertThat(stored(2)).startsWith("query 2 a 2 2");
    }

    @Test
    @DisplayName(
            "a StatelessSession reads the key too; its update of every column writes what Hibernate lets the listener say")
    void stateless() {
        try (StatelessSession s = factory.openStatelessSession()) {
            var tx = s.beginTransaction();
            Loan loan = s.get(Loan.class, 2L);
            assertThat(loan.card).isNull();
            assertThat(card(loan)).isEqualTo(2L);
            loan.name = "stateless";
            s.update(loan);
            tx.commit();
        }
        // Up to Hibernate 6.6 it does not ask, or not with a session: none is written, as without the listener.
        boolean asks = !org.hibernate.Version.getVersionString().startsWith("6.");
        assertThat(stored(2)).isEqualTo(asks ? "stateless 2 a 2 2 1" : "stateless null null null null 1");
    }

    @Test
    @DisplayName("a query finds the key of a hidden row in the column of the reference")
    void aQueryOfTheDevelopers() {
        // From 7.4 on Hibernate reads the key at the end of the path from the row it names.
        String[] version = org.hibernate.Version.getVersionString().split("\\.");
        int number = Integer.parseInt(version[0]) * 100 + Integer.parseInt(version[1]);
        List<Long> byPath = number < 704 ? List.of(2L) : List.of();
        run(s -> {
            String loans = "select l.loanId from Loan l where ";
            assertThat(s.createSelectionQuery(loans + "l.card.cardId = 2", Long.class)
                            .getResultList())
                    .isEqualTo(byPath);
            for (String column : new String[] {"l.card$cardId", "fk(l.card)"}) {
                assertThat(s.createSelectionQuery(loans + column + " = 2", Long.class)
                                .getResultList())
                        .as(column)
                        .isEqualTo(List.of(2L));
            }
            assertThat(s.createSelectionQuery("select l.card$cardId from Loan l where l.loanId = 2", Long.class)
                            .getSingleResult())
                    .isEqualTo(2L);
        });
    }

    @Test
    @DisplayName("the generated mapper says the key of a shown row, of a hidden one and of a reference not read yet")
    void theKeyInAnAnswer() {
        run(s -> {
            Loan shown = s.find(Loan.class, 1L);
            Loan hidden = s.find(Loan.class, 2L);
            assertThat(HiddenRows.<Card, Object>keyOf(shown, "card", "cardId", shown.card, c -> c.cardId))
                    .isEqualTo(1L);
            assertThat(HiddenRows.<Card, Object>keyOf(hidden, "card", "cardId", hidden.card, c -> c.cardId))
                    .isEqualTo(2L);
            assertThat(HiddenRows.<Seat, Object>keyOf(hidden, "seat", "no", hidden.seat, c -> c.no))
                    .isEqualTo(2);
            assertThat(HiddenRows.<Card, Object>keyOf(
                            shown, "card", "cardId", s.getReference(Card.class, 3L), c -> c.cardId))
                    .isEqualTo(3L);
            SeatId other = new SeatId();
            other.hall = "b";
            other.no = 7;
            assertThat(HiddenRows.<Seat, Object>keyOf(
                            shown, "seat", "no", s.getReference(Seat.class, other), c -> c.no))
                    .isEqualTo(7);
        });
    }

    @Test
    @DisplayName("a request that names the hidden row the loan has leaves it; a hidden one it has not is refused")
    void theKeyInARequest() {
        run(s -> {
            Loan hidden = s.find(Loan.class, 2L);
            SQL.clear();
            assertThat((Object) HiddenRows.named(s, Card.class, 2L, hidden, "card.cardId", "reference.Loan.card"))
                    .isNull();
            assertThat(SQL).isEmpty();
            assertThat(HiddenRows.named(s, Card.class, 3L, hidden, "card.cardId", "reference.Loan.card").name)
                    .isEqualTo("c");
            Loan shown = s.find(Loan.class, 1L);
            assertThatThrownBy(() -> HiddenRows.named(s, Card.class, 2L, shown, "card.cardId", "reference.Loan.card"))
                    .hasMessageContaining("Card 2 does not exist");
        });
    }

    @Test
    @DisplayName("a request that takes the hidden row away writes none, also where an update writes what changed")
    void takenAway() {
        run(s -> {
            Loan loan = s.find(Loan.class, 2L);
            HiddenRows.none(s, loan, "card");
            assertThat(card(loan)).isNull();
            Memo memo = s.find(Memo.class, 2L);
            HiddenRows.none(s, memo, "card");
            HiddenRows.none(s, memo, "card");
            // Not of this session, and none: nothing to take away.
            HiddenRows.none(s, new Memo(), "card");
            HiddenRows.none(null, memo, "card");
        });
        assertThat(stored(2)).isEqualTo("y null a 2 2 1");
        assertThat(updates()).isEqualTo(2);
        run(s -> assertThat(s.createNativeQuery("select count(*) from Memo where card_cardId is null", Long.class)
                        .getSingleResult())
                .isEqualTo(1L));
    }

    @Test
    @DisplayName(
            "a value object knows the key of the hidden row it names: alone, behind a prefix, in another value, in a list")
    void aValueObject() {
        run(s -> {
            Visit hidden = s.find(Visit.class, 2L);
            for (Place place : List.of(hidden.place, hidden.home, hidden.trip.goal, hidden.stops.get(1))) {
                assertThat(place.keeper).isNull();
                assertThat(keeper(place)).isEqualTo(2L);
            }
            Visit shown = s.find(Visit.class, 1L);
            for (Place place :
                    List.of(shown.place, shown.home, shown.trip.goal, shown.stops.get(0), hidden.stops.get(0))) {
                assertThat(place.keeper.cardId).isEqualTo(1L);
                assertThat(keeper(place)).isNull();
            }
            assertThat(keeper(hidden.stops.get(2))).isNull();
            // A value that has nothing but the hidden one is there, to say its key; one that has nothing is none.
            Visit alone = s.find(Visit.class, 3L);
            assertThat(keeper(alone.place)).isEqualTo(2L);
            assertThat(alone.home).isNull();
            assertThat(keeper(alone.trip.goal)).isEqualTo(2L);
        });
        assertThat(updates()).isZero();
        assertThat(SQL).noneMatch(sql -> sql.startsWith("delete ") || sql.startsWith("insert "));
        assertThat(keeper(new Place())).isNull();
    }

    @Test
    @DisplayName("a change of anything in the value keeps its key, and that of every other; it is written once")
    void aChangedValueObject() {
        run(s -> {
            Visit visit = s.find(Visit.class, 2L);
            visit.place.street = "p";
            visit.home.street = "h";
            visit.trip.title = "changed";
            s.flush();
            assertThat(visit.place.keeper).isNull();
            assertThat(keeper(visit.place)).isEqualTo(2L);
            s.flush();
            visit.name = "once more";
        });
        assertThat(updates()).isEqualTo(2);
        assertThat(visit(2)).isEqualTo("p 2 h 2 s 2 | a 1 | b 2 | c null");
        run(s -> s.find(Visit.class, 3L).place.street = "only");
        assertThat(visit(3)).isEqualTo("only 2 null null null 2");
    }

    @Test
    @DisplayName("what code sets in a value is written as it is: another row, none, no value, a value of its own")
    void aValueObjectSet() {
        run(s -> {
            Visit visit = s.find(Visit.class, 2L);
            visit.place.keeper = s.find(Card.class, 3L);
            visit.home = null;
            visit.trip.goal = Place.of("new", null);
            s.flush();
            visit.place.keeper = null;
        });
        assertThat(visit(2)).isEqualTo("s null null null new null | a 1 | b 2 | c null");
        run(s -> s.find(Visit.class, 1L).place.keeper = null);
        assertThat(visit(1)).isEqualTo("s null s 1 s 1 | a 1 | b 3");
    }

    @Test
    @DisplayName("a request takes the hidden row out of a value, or names it again; one the value has not is refused")
    void aValueObjectInARequest() {
        run(s -> {
            Visit visit = s.find(Visit.class, 2L);
            HiddenRows.none(s, visit.home, "keeper");
            HiddenRows.none(s, visit.trip.goal, "keeper");
            HiddenRows.none(s, new Place(), "keeper");
            assertThat(keeper(visit.home)).isNull();
            assertThat((Object)
                            HiddenRows.named(s, Card.class, 2L, visit.place, "keeper.cardId", "reference.Place.keeper"))
                    .isNull();
            // One that another row's list has is none of this value's.
            Place shown = s.find(Visit.class, 1L).place;
            assertThatThrownBy(
                            () -> HiddenRows.named(s, Card.class, 2L, shown, "keeper.cardId", "reference.Place.keeper"))
                    .hasMessageContaining("Card 2 does not exist");
        });
        assertThat(updates()).isEqualTo(1);
        assertThat(visit(2)).isEqualTo("s 2 s null s null | a 1 | b 2 | c null");
    }

    private static Trip trip(String title, Place goal) {
        Trip out = new Trip();
        out.title = title;
        out.goal = goal;
        return out;
    }

    @Test
    @DisplayName("a value made anew in the place of the stored one takes its keys, but where it names a row itself")
    void aValueObjectMadeAnew() {
        run(s -> {
            Visit visit = s.find(Visit.class, 2L);
            visit.place = HiddenRows.carried(visit.place, Place.of("p", null));
            visit.home = HiddenRows.carried(visit.home, Place.of("h", s.find(Card.class, 3L)));
            visit.trip = HiddenRows.carried(visit.trip, trip("n", Place.of("g", null)));
            assertThat(keeper(visit.trip.goal)).isEqualTo(2L);
        });
        assertThat(visit(2)).isEqualTo("p 2 h 3 g 2 | a 1 | b 2 | c null");

        run(s -> {
            Visit shown = s.find(Visit.class, 1L);
            // A row that is read was seen by who sends the value, and is gone where the value does not name it.
            shown.place = HiddenRows.carried(shown.place, Place.of("p", null));
            Place hidden = s.find(Visit.class, 2L).place;
            shown.home = HiddenRows.replaced(hidden, Place.of("h", null), "street");
            shown.trip.goal = HiddenRows.replaced(hidden, Place.of("g", null), "keeper");
        });
        assertThat(visit(1)).isEqualTo("p null h 2 g null | a 1 | b 3");
        assertThat(HiddenRows.<Place>carried(null, null)).isNull();
        assertThat(keeper(HiddenRows.carried(null, new Place()))).isNull();
        assertThat(keeper(HiddenRows.carried(new Trip(), new Place()))).isNull();
    }

    @Test
    @DisplayName(
            "a reference not read yet is carried by its key, and an answer has none of a hidden row, one of a shown")
    void aLazyReferenceInAValue() {
        run(s -> {
            Place named = Place.of("s", s.getReference(Card.class, 2L));
            assertThat(keeper(HiddenRows.carried(named, new Place()))).isEqualTo(2L);
            Card shown = s.getReference(Card.class, 1L);
            assertThat(keeper(HiddenRows.carried(Place.of("s", shown), new Place())))
                    .isNull();

            assertThat(HiddenRows.shown(named).keeper).isNull();
            assertThat(HiddenRows.shown(Place.of("s", shown)).keeper).isSameAs(shown);
            Trip trip = trip("t", Place.of("s", s.getReference(Card.class, 2L)));
            assertThat(HiddenRows.shown(trip).goal.keeper).isNotNull();
            assertThat(HiddenRows.shown(trip, "goal").goal.keeper).isNull();
            assertThat(HiddenRows.<Place>shown(null)).isNull();
        });
    }

    @Test
    @DisplayName("a list of values is written whole with the keys, whatever changed in it, and not again")
    void aListOfValues() {
        run(s -> {
            List<Place> stops = s.find(Visit.class, 2L).stops;
            stops.add(Place.of("d", s.find(Card.class, 3L)));
            s.flush();
            assertThat(stops.get(1).keeper).isNull();
            assertThat(keeper(stops.get(1))).isEqualTo(2L);
            SQL.clear();
            s.flush();
            assertThat(SQL).isEmpty();
            stops.get(1).street = "bb";
            stops.get(0).keeper = null;
        });
        assertThat(visit(2)).isEqualTo("s 2 s 2 s 2 | a null | bb 2 | c null | d 3");
        run(s -> {
            Visit visit = s.find(Visit.class, 2L);
            visit.stops.get(1).keeper = s.find(Card.class, 1L);
            s.flush();
            visit.stops.get(1).keeper = null;
        });
        assertThat(visit(2)).isEqualTo("s 2 s 2 s 2 | a null | bb null | c null | d 3");
        run(s -> {
            List<Place> stops = s.find(Tour.class, 1L).stops;
            HiddenRows.none(s, stops.get(1), "keeper");
            assertThat(keeper(stops.get(1))).isNull();
        });
        assertThat(tourStops()).isEqualTo("1 null");
    }

    @Test
    @DisplayName(
            "another list in its place has the keys of the values it takes over, and of those a request sends back")
    void anotherList() {
        run(s -> {
            Visit visit = s.find(Visit.class, 2L);
            visit.stops = new ArrayList<>(visit.stops.subList(1, 2));
            s.flush();
        });
        assertThat(visit(2)).isEqualTo("s 2 s 2 s 2 | b 2");
        run(s -> {
            Visit visit = s.find(Visit.class, 2L);
            Place sent = Place.of("sent", null);
            sent.keeper = HiddenRows.named(s, Card.class, 2L, sent, "keeper.cardId", "reference.Place.keeper");
            assertThat(sent.keeper).isNull();
            visit.stops = new ArrayList<>(List.of(sent));
        });
        assertThat(visit(2)).isEqualTo("s 2 s 2 s 2 | sent 2");
        run(s -> {
            s.find(Visit.class, 1L);
            assertThatThrownBy(() ->
                            HiddenRows.named(s, Card.class, 2L, new Place(), "keeper.cardId", "reference.Place.keeper"))
                    .hasMessageContaining("Card 2 does not exist");
        });
    }

    @Test
    @DisplayName("merged from outside, a row keeps the keys in its values")
    void mergedValues() {
        Visit outside = in(factory, s -> {
            Visit visit = s.find(Visit.class, 2L);
            Hibernate.initialize(visit.stops);
            return visit;
        });
        outside.place.street = "merged";
        outside.stops.get(0).street = "aa";
        run(s -> s.merge(outside));
        assertThat(visit(2)).isEqualTo("merged 2 s 2 s 2 | aa 1 | b 2 | c null");
    }

    @Test
    @DisplayName("values of the second-level cache, of a list read with others and of a history are kept alike")
    void cachedAndAuditedValues() {
        run(s -> s.find(Tour.class, 1L));
        SQL.clear();
        run(s -> {
            Tour tour = s.find(Tour.class, 1L);
            assertThat(SQL).noneMatch(sql -> sql.contains("Tour"));
            assertThat(keeper(tour.place)).isEqualTo(2L);
            Tour other = s.find(Tour.class, 2L);
            assertThat(tour.stops).hasSize(2);
            assertThat(Hibernate.isInitialized(other.stops)).isTrue();
            assertThat(keeper(other.stops.get(0))).isNull();
            assertThat(keeper(other.stops.get(1))).isEqualTo(2L);
            tour.place.street = "u";
            tour.stops.get(0).street = "aa";
        });
        run(s -> {
            Tour tour = s.find(Tour.class, 1L);
            assertThat(tour.place.street).isEqualTo("u");
            assertThat(keeper(tour.place)).isEqualTo(2L);
            assertThat(keeper(tour.stops.get(1))).isEqualTo(2L);
        });
        List<String> history = in(factory, s -> s.createNativeQuery(
                        "select street || ' ' || keeper_cardId from Tour_AUD where tourId = 1 order by REV desc",
                        String.class)
                .getResultList());
        assertThat(history.get(0)).isEqualTo("u 2");
        assertThat(tourStops()).isEqualTo("1 2");
    }

    @Test
    @DisplayName("without the listener a row is read and written as if it had no such attribute, and it is said")
    void withoutIt() {
        BootstrapServiceRegistryBuilder without = new BootstrapServiceRegistryBuilder()
                .applyClassLoaderService(new ClassLoaderServiceImpl() {
                    @Override
                    public <S> Collection<S> loadJavaServices(Class<S> contract) {
                        return contract == Integrator.class ? List.of() : super.loadJavaServices(contract);
                    }
                });
        try (SessionFactory f =
                configuration(without, "hiddenkeysoff", Card.class, Slip.class).buildSessionFactory()) {
            sql(
                    f,
                    "insert into Card(cardId, name, gone) values (2, 'b', 1)",
                    "insert into Slip(slipId, name, card_cardId) values (2, 'y', 2)");
            in(f, s -> {
                Slip slip = s.find(Slip.class, 2L);
                assertThat(slip.card).isNull();
                assertThat(card(slip)).isNull();
                return null;
            });
            assertThat(HiddenKeys.notKept(f.unwrap(SessionFactoryImplementor.class)))
                    .isEqualTo(java.util.Set.of("Slip"));
        }
        assertThat(HiddenKeys.notKept(factory.unwrap(SessionFactoryImplementor.class)))
                .isEmpty();
    }

    /** A second-level cache of maps. */
    static final class InMemory extends RegionFactoryTemplate {

        private static final class Region implements DomainDataStorageAccess {
            private final Map<Object, Object> held = new ConcurrentHashMap<>();

            @Override
            public Object getFromCache(Object key, SharedSessionContractImplementor session) {
                return held.get(key);
            }

            @Override
            public void putIntoCache(Object key, Object value, SharedSessionContractImplementor session) {
                held.put(key, value);
            }

            @Override
            public boolean contains(Object key) {
                return held.containsKey(key);
            }

            @Override
            public void evictData() {
                held.clear();
            }

            @Override
            public void evictData(Object key) {
                held.remove(key);
            }

            @Override
            public void release() {
                held.clear();
            }
        }

        @Override
        protected DomainDataStorageAccess createDomainDataStorageAccess(
                DomainDataRegionConfig config, DomainDataRegionBuildingContext context) {
            return new Region();
        }

        @Override
        protected StorageAccess createQueryResultsRegionStorageAccess(String name, SessionFactoryImplementor f) {
            return new Region();
        }

        @Override
        protected StorageAccess createTimestampsRegionStorageAccess(String name, SessionFactoryImplementor f) {
            return new Region();
        }

        @Override
        protected void prepareForUse(SessionFactoryOptions settings, Map<String, Object> values) {}

        @Override
        protected void releaseFromUse() {}
    }

    @Test
    @DisplayName("what a row is stored with is asked through a value, a value in it and a list of them")
    void whatIsStoredInValues() {
        run(s -> {
            Visit visit = s.find(Visit.class, 2L);
            io.elasticore.springboot3.domain.Lookup lookup = HiddenRows.lookup(s);
            for (String path : new String[] {
                "place.keeper.cardId", "trip.goal.keeper.cardId", "stops.keeper.cardId", "stops.keeper$cardId"
            }) {
                assertThat(lookup.stored(visit, path, 2L)).as(path).isTrue();
                assertThat(lookup.stored(visit, path, 3L)).as(path).isFalse();
            }
            assertThat(lookup.stored(visit, "stops.street", "b")).isTrue();
            assertThat(lookup.stored(s.find(Visit.class, 1L), "stops.keeper.cardId", 2L))
                    .as("of another row")
                    .isFalse();
        });
    }

    @Test
    @DisplayName("an entry sent for a list of values has a value in a field of its own that an entry of the list has")
    void anEntryByAFieldOfItsOwn() {
        run(s -> {
            Visit visit = s.find(Visit.class, 2L);
            assertThat(HiddenKeys.inAListByField(s, new Trip(), "title", "b"))
                    .as("a list of another class")
                    .isFalse();
            assertThat(org.hibernate.Hibernate.isInitialized(visit.stops)).isFalse();
            assertThat(HiddenKeys.inAListByField(s, new Place(), "street", "b"))
                    .as("the list is read for it")
                    .isTrue();
            assertThat(HiddenKeys.inAListByField(s, new Place(), "street", "none"))
                    .isFalse();
            assertThat(HiddenKeys.inAListByField(s, new Place(), "noField", "b"))
                    .isFalse();
            assertThat(HiddenKeys.inAListByField(s, visit, "name", "b"))
                    .as("a row, and no value")
                    .isFalse();
        });
    }
}
