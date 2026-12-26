package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import java.util.List;
import java.util.function.Consumer;
import org.hibernate.SessionFactory;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Loan 1 names card 2, which its filter hides, and loan 2 card 1, which is shown and names card 2. Hibernate on H2. */
@DisplayName("HiddenRows: a lazy reference to a row a filter hides")
class HiddenRowsTest {

    @Entity(name = "HiddenRowsCard")
    @SQLRestriction("gone = 0")
    static class Card {
        @Id
        Long id;

        int gone;

        @ManyToOne(fetch = FetchType.LAZY)
        Card next;

        Card() {}

        Card(Long id, int gone, Card next) {
            this.id = id;
            this.gone = gone;
            this.next = next;
        }

        Long getId() {
            return id;
        }

        int getGone() {
            return gone;
        }

        Card getNext() {
            return next;
        }
    }

    @Entity(name = "HiddenRowsLoan")
    static class Loan {
        @Id
        Long id;

        @ManyToOne(fetch = FetchType.LAZY)
        Card card;

        Loan() {}

        Loan(Long id, Card card) {
            this.id = id;
            this.card = card;
        }
    }

    private static SessionFactory factory;

    @BeforeAll
    static void start() {
        factory = new Configuration()
                .addAnnotatedClass(Card.class)
                .addAnnotatedClass(Loan.class)
                .setProperty("hibernate.connection.url", "jdbc:h2:mem:hiddenrows;DB_CLOSE_DELAY=-1")
                .setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .buildSessionFactory();
        inTransaction(em -> {
            Card gone = new Card(2L, 1, null);
            Card shown = new Card(1L, 0, gone);
            em.persist(gone);
            em.persist(shown);
            em.persist(new Loan(1L, gone));
            em.persist(new Loan(2L, shown));
        });
    }

    @AfterAll
    static void stop() {
        factory.close();
    }

    private static void inTransaction(Consumer<EntityManager> work) {
        factory.inTransaction(work::accept);
    }

    @Test
    @DisplayName("the row is none, and its key is said, also after the row was looked for")
    void whatNamesAHiddenRow() {
        inTransaction(em -> {
            Card card = em.find(Loan.class, 1L).card;
            assertThat(HiddenRows.<Card, Long>keyOf(card, Card::getId)).isEqualTo(2L);
            assertThat(HiddenRows.<Card, Integer>ifShown(card, Card::getGone)).isNull();
            assertThat(HiddenRows.<Card, Long>keyOf(card, Card::getId)).isEqualTo(2L);
        });
    }

    @Test
    @DisplayName("a row that is shown is what it was, and none is none")
    void whatNamesAShownRow() {
        inTransaction(em -> {
            Card card = em.find(Loan.class, 2L).card;
            assertThat(HiddenRows.<Card, Integer>ifShown(card, Card::getGone)).isZero();
            assertThat(HiddenRows.<Card, Long>keyOf(card, Card::getId)).isEqualTo(1L);
            assertThat(HiddenRows.<Card, Long>keyOf(new Card(5L, 0, null), Card::getId))
                    .isEqualTo(5L);
            assertThat(HiddenRows.<Card, Long>keyOf(new Card(5L, 0, null), "id", Card::getId))
                    .isEqualTo(5L);
            assertThat(HiddenRows.<Card, Long>keyOf(null, Card::getId)).isNull();
            assertThat(HiddenRows.<Card, Long>keyOf(null, "id", Card::getId)).isNull();
            assertThat(HiddenRows.<Card, Long>ifShown(null, Card::getId)).isNull();
        });
    }

    @Test
    @DisplayName("a row missing further on, and any other failure, is said as it was")
    void anotherFailure() {
        inTransaction(em -> {
            Card card = em.find(Loan.class, 2L).card;
            assertThatThrownBy(() -> HiddenRows.ifShown(card, c -> c.getNext().getGone()))
                    .isInstanceOfAny(EntityNotFoundException.class, org.hibernate.ObjectNotFoundException.class);
            assertThatThrownBy(() -> HiddenRows.ifShown(card, c -> List.of().get(0)))
                    .isInstanceOf(IndexOutOfBoundsException.class);
        });
    }
}
