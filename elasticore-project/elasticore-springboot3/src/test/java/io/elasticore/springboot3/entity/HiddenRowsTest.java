package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.domain.Lookup;
import io.elasticore.springboot3.entity.hidden.HrCard;
import io.elasticore.springboot3.entity.hidden.HrLoan;
import io.elasticore.springboot3.entity.hidden.HrSeat;
import io.elasticore.springboot3.validation.InvariantViolationException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityNotFoundException;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.hibernate.SessionFactory;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;

/** Loan 1 names card 2, which its filter hides; card 1 is shown, and replaces card 2. Hibernate on H2. */
@DisplayName("HiddenRows: a row that names a row a filter hides")
class HiddenRowsTest {

    private static final String CODE = "reference.Loan.card";

    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManager em;
    private static TransactionTemplate tx;

    @BeforeAll
    static void start() {
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:hiddenrows;DB_CLOSE_DELAY=-1", "sa", ""));
        factory.setPersistenceProvider(new HibernatePersistenceProvider());
        factory.setPackagesToScan("io.elasticore.springboot3.entity.hidden");
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        EntityManagerFactory emf = factory.getObject();
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
        tx.executeWithoutResult(s -> {
            HrCard gone = new HrCard(2L, "gone", 1, null);
            em.persist(gone);
            em.persist(new HrCard(3L, "gone too", 1, null));
            em.persist(new HrCard(1L, "shown", 0, gone));
            HrLoan loan = new HrLoan(1L, gone, 2L);
            loan.setPlace(new HrLoan.Place(gone));
            em.persist(loan);
            HrSeat seat = new HrSeat("a", 7, 1);
            em.persist(seat);
            em.persist(new HrSeat.Ticket(1L, seat));
        });
    }

    @AfterAll
    static void stop() {
        factory.destroy();
    }

    private static void inTransaction(Consumer<HrLoan> work) {
        tx.executeWithoutResult(s -> {
            s.setRollbackOnly();
            work.accept(em.find(HrLoan.class, 1L));
        });
    }

    @Test
    @DisplayName("is mapped without it, and asks the database once for it")
    void whatNamesAHiddenRow() {
        Statistics said = factory.getObject().unwrap(SessionFactory.class).getStatistics();
        said.setStatisticsEnabled(true);
        inTransaction(loan -> {
            said.clear();
            for (int i = 0; i < 3; i++) {
                assertThat(HiddenRows.<HrCard, String>ifShown(loan.getCard(), HrCard::getName))
                        .isNull();
            }
            assertThat(said.getPrepareStatementCount()).isEqualTo(1);
            assertThat(HiddenRows.<HrCard, Long>keyOf(loan.getCard(), HrCard::getId))
                    .isEqualTo(2L);
            assertThat(HiddenRows.<HrCard, Long>keyOf(new HrCard(5L, "new", 0, null), HrCard::getId))
                    .isEqualTo(5L);
            assertThat(HiddenRows.<HrCard, Long>keyOf(null, HrCard::getId)).isNull();
            assertThat(HiddenRows.<HrCard, String>ifShown(null, HrCard::getName))
                    .isNull();
            assertThat(HiddenRows.ifShown(em.getReference(HrCard.class, 1L), HrCard::getName))
                    .isEqualTo("shown");
        });
    }

    @Test
    @DisplayName("a key of several fields is said field by field")
    void aKeyOfTwoFields() {
        inTransaction(loan -> {
            HrSeat seat = em.find(HrSeat.Ticket.class, 1L).getSeat();
            assertThat(HiddenRows.<HrSeat, Integer>ifShown(seat, HrSeat::getNo)).isNull();
            assertThat(HiddenRows.<HrSeat, Integer>keyOf(seat, "no", HrSeat::getNo))
                    .isEqualTo(7);
            assertThat(HiddenRows.<HrSeat, String>keyOf(seat, "hall", r -> "")).isEqualTo("a");
            assertThat(HiddenRows.<HrSeat, Integer>keyOf(new HrSeat("b", 8, 0), "no", HrSeat::getNo))
                    .isEqualTo(8);
            assertThat(HiddenRows.<HrSeat, Integer>keyOf(null, "no", HrSeat::getNo))
                    .isNull();
        });
    }

    @Test
    @DisplayName("a row missing further on, and any other failure, is said as it was")
    void anotherFailureIsNotSwallowed() {
        inTransaction(loan -> {
            HrCard shown = em.getReference(HrCard.class, 1L);
            assertThatThrownBy(
                            () -> HiddenRows.ifShown(shown, c -> c.getReplaces().getName()))
                    .isInstanceOf(EntityNotFoundException.class);
            assertThatThrownBy(() -> HiddenRows.ifShown(shown, c -> List.of().get(0)))
                    .isInstanceOf(IndexOutOfBoundsException.class);
        });
    }

    @Test
    @DisplayName("a request may name the hidden row it is stored with, one shown, and no other")
    void whatARequestNames() {
        inTransaction(loan -> {
            HrCard same = HiddenRows.named(em, HrCard.class, 2L, loan, "card.id", CODE);
            assertThat(same.getId()).isEqualTo(2L);
            assertThat(HiddenRows.named(em, HrCard.class, 1L, loan, "card.id", CODE)
                            .getName())
                    .isEqualTo("shown");
            for (long other : new long[] {3L, 77L}) {
                assertThatThrownBy(() -> HiddenRows.named(em, HrCard.class, other, loan, "card.id", CODE))
                        .isInstanceOfSatisfying(InvariantViolationException.class, e -> {
                            assertThat(e.getCode()).isEqualTo(CODE);
                            assertThat(e.getMessage()).isEqualTo("HrCard " + other + " does not exist");
                        });
            }
            HrLoan made = new HrLoan(9L, null, null);
            assertThatThrownBy(() -> HiddenRows.named(em, HrCard.class, 2L, made, "card.id", CODE))
                    .as("a new row is stored with none")
                    .isInstanceOf(InvariantViolationException.class);
        });
    }

    @Test
    @DisplayName("a key of two fields may be sent again as it is, and no other")
    void whatARequestNamesByTwoFields() {
        inTransaction(loan -> {
            HrSeat.Ticket ticket = em.find(HrSeat.Ticket.class, 1L);
            assertThat(HiddenRows.names(em, ticket, "seat", "hall", "a", "no", 7))
                    .isTrue();
            assertThat(HiddenRows.names(em, ticket, "seat", "hall", "a", "no", 8))
                    .isFalse();
            assertThat(HiddenRows.names(em, ticket, "seat", "hall", "b", "no", 7))
                    .isFalse();
            assertThat(HiddenRows.names(em, ticket, "seat", "hall", "a", "no", null))
                    .isFalse();
            HrSeat.Ticket made = new HrSeat.Ticket(2L, null);
            assertThat(HiddenRows.names(em, made, "seat", "hall", "a", "no", 7)).isFalse();
        });
    }

    @Test
    @DisplayName("nor may one in a value object, which is no row to be asked")
    void whatARequestNamesInAValueObject() {
        inTransaction(loan -> {
            HrLoan.Place place = loan.getPlace();
            assertThat(HiddenRows.named(em, HrCard.class, 2L, place, "keeper.id", CODE))
                    .isSameAs(place.getKeeper());
            assertThat(HiddenRows.named(em, HrCard.class, 1L, place, "keeper.id", CODE)
                            .getName())
                    .isEqualTo("shown");
            for (HrLoan.Place other : new HrLoan.Place[] {place, new HrLoan.Place()}) {
                assertThatThrownBy(() -> HiddenRows.named(em, HrCard.class, 3L, other, "keeper.id", CODE))
                        .isInstanceOf(InvariantViolationException.class);
            }
        });
    }

    @Test
    @DisplayName("a row a request has hidden is not read back")
    void aRowHiddenNow() {
        inTransaction(loan -> {
            HrCard card = em.find(HrCard.class, 1L);
            assertThat(HiddenRows.isShown(em, card)).isTrue();
            em.createNativeQuery("update HrCard set gone = 1 where id = 1").executeUpdate();
            assertThat(HiddenRows.isShown(em, card)).isFalse();
        });
        EntityManager mock = (EntityManager) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {EntityManager.class}, (proxy, method, args) -> null);
        assertThat(HiddenRows.isShown(mock, new HrCard(5L, "new", 0, null))).isTrue();
    }

    @Test
    @DisplayName("what a row is stored with is asked without writing what the request has changed so far")
    void whatIsStored() {
        inTransaction(loan -> {
            Lookup lookup = HiddenRows.lookup(em);
            loan.setPassId(3L);
            loan.setCard(null);
            assertThat(lookup.stored(loan, "passId", 2L)).isTrue();
            assertThat(lookup.stored(loan, "passId", 3L)).isFalse();
            assertThat(lookup.stored(loan, "passId", null)).isFalse();
            assertThat(lookup.stored(loan, "card.id", 2L)).isTrue();
            assertThat(lookup.find(HrCard.class, 1L)).isNotNull();
            assertThat(lookup.find(HrCard.class, 2L)).isNull();
            Lookup map = (type, id) -> null;
            assertThat(map.stored(loan, "passId", 2L))
                    .as("a Lookup that does not know")
                    .isFalse();
        });
    }

    @Test
    @DisplayName("an update of every column keeps the key of the hidden row, opened before or not")
    void theKeyStays() {
        tx.executeWithoutResult(s -> {
            HrLoan loan = em.find(HrLoan.class, 1L);
            assertThat(HiddenRows.<HrCard, String>ifShown(loan.getCard(), HrCard::getName))
                    .isNull();
            assertThat(HiddenRows.<HrCard, String>ifShown(loan.getPass(), HrCard::getName))
                    .isNull();
            loan.setNote("changed");
        });
        tx.executeWithoutResult(s -> assertThat(em.createNativeQuery("select card_id, pass_id, note from HrLoan")
                        .getResultList()
                        .get(0))
                .isEqualTo(new Object[] {2L, 2L, "changed"}));
    }

    @Test
    @DisplayName("a key in a field of its own names a row that is read, or the one it is stored with")
    void aKeyInAFieldOfItsOwn() {
        inTransaction(loan -> {
            assertThat(HiddenRows.existing(em, HrCard.class, 2L, loan, "passId", CODE))
                    .isEqualTo(2L);
            assertThat(HiddenRows.existing(em, HrCard.class, 1L, loan, "passId", CODE))
                    .isEqualTo(1L);
            assertThat(HiddenRows.<Long>existing(em, HrCard.class, null, loan, "passId", CODE))
                    .isNull();
            assertThat(HiddenRows.existing(null, HrCard.class, 77L, loan, "passId", CODE))
                    .as("no EntityManager to ask")
                    .isEqualTo(77L);
            loan.setPassId(1L);
            assertThat(HiddenRows.existing(em, HrCard.class, 2L, loan, "passId", CODE))
                    .as("changed, and stored with it")
                    .isEqualTo(2L);
            for (long other : new long[] {3L, 77L}) {
                assertThatThrownBy(() -> HiddenRows.existing(em, HrCard.class, other, loan, "passId", CODE))
                        .isInstanceOfSatisfying(InvariantViolationException.class, e -> {
                            assertThat(e.getCode()).isEqualTo(CODE);
                            assertThat(e.getMessage()).isEqualTo("HrCard " + other + " does not exist");
                            assertThat(e.getArgs()).containsExactly(String.valueOf(other));
                        });
            }
            assertThatThrownBy(
                            () -> HiddenRows.existing(em, HrCard.class, 2L, new HrLoan(9L, null, null), "passId", CODE))
                    .as("a new row is stored with none")
                    .isInstanceOf(InvariantViolationException.class);
        });
    }
}
