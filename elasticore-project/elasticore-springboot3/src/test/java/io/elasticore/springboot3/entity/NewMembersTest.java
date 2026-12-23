package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.entity.refused.RfLine;
import io.elasticore.springboot3.entity.refused.RfOrder;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A new member whose key the request gives is an INSERT: where another root's row has the key, the merge that saves
 * the root does not reach it. Hibernate on H2, under Spring transactions.
 */
@DisplayName("NewMembers: a new member is inserted, never merged onto another root's row")
class NewMembersTest {

    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManager em;
    private static TransactionTemplate tx;
    private static long nextId = 100;

    @BeforeAll
    static void start() {
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:newmembers;DB_CLOSE_DELAY=-1", "sa", ""));
        // As Spring Boot sets it up: a commit that fails says what the database refused.
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setPackagesToScan("io.elasticore.springboot3.entity.refused");
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        EntityManagerFactory emf = factory.getObject();
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
    }

    @AfterAll
    static void stop() {
        factory.destroy();
    }

    private static RfLine line(long id, int qty, RfOrder order) {
        RfLine line = new RfLine();
        line.id = id;
        line.qty = qty;
        line.order = order;
        order.lines.add(line);
        return line;
    }

    /** An order with one line of quantity 1, committed: {order, line}. */
    private static long[] order() {
        long[] ids = {nextId++, nextId++};
        tx.executeWithoutResult(s -> {
            RfOrder o = new RfOrder();
            o.id = ids[0];
            line(ids[1], 1, o);
            em.persist(o);
        });
        return ids;
    }

    /** "order:quantity" of a line, as the table holds it. */
    private static String stored(long lineId) {
        return tx.execute(s -> {
            RfLine line = em.find(RfLine.class, lineId);
            return line == null ? null : line.order.id + ":" + line.qty;
        });
    }

    @Test
    @DisplayName("without it, the merge moves the other order's line and writes it")
    void withoutItTheMergeTakesTheRow() {
        long[] mine = order();
        long[] theirs = order();
        tx.executeWithoutResult(s -> {
            RfOrder o = em.find(RfOrder.class, mine[0]);
            line(theirs[1], 7, o);
            em.merge(o);
        });
        assertThat(stored(theirs[1])).isEqualTo(mine[0] + ":7");
    }

    @Test
    @DisplayName("with it, the transaction is refused and both orders are as they were")
    void aKeyThatIsTakenIsRefused() {
        long[] mine = order();
        long[] theirs = order();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                    RfOrder o = em.find(RfOrder.class, mine[0]);
                    o.memo = "changed";
                    line(theirs[1], 7, o);
                    NewMembers.insert(em, o);
                    em.merge(o);
                }))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(stored(theirs[1])).isEqualTo(theirs[0] + ":1");
        assertThat(stored(mine[1])).isEqualTo(mine[0] + ":1");
        tx.executeWithoutResult(
                s -> assertThat(em.find(RfOrder.class, mine[0]).memo).isNull());
    }

    @Test
    @DisplayName("also where the transaction has read the other line: refused at once, as the database would say it")
    void aRowTheTransactionHoldsIsNotTaken() {
        long[] mine = order();
        long[] theirs = order();
        tx.executeWithoutResult(s -> {
            RfLine other = em.find(RfLine.class, theirs[1]);
            RfOrder o = em.find(RfOrder.class, mine[0]);
            line(theirs[1], 7, o);
            assertThatThrownBy(() -> NewMembers.insert(em, o)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(other.qty).isEqualTo(1);
            assertThat(other.order.id).isEqualTo(theirs[0]);
            s.setRollbackOnly();
        });
        assertThat(stored(theirs[1])).isEqualTo(theirs[0] + ":1");
    }

    @Test
    @DisplayName("a new root with its members, and a new member beside a stored one, are written as before")
    void whatIsFreeIsWritten() {
        long id = nextId++;
        long first = nextId++;
        long second = nextId++;
        tx.executeWithoutResult(s -> {
            RfOrder o = new RfOrder();
            o.id = id;
            line(first, 1, o);
            NewMembers.insert(em, o);
            em.merge(o);
        });
        tx.executeWithoutResult(s -> {
            RfOrder o = em.find(RfOrder.class, id);
            o.lines.get(0).qty = 3;
            line(second, 2, o);
            NewMembers.insert(em, o);
            em.merge(o);
        });
        assertThat(stored(first)).isEqualTo(id + ":3");
        assertThat(stored(second)).isEqualTo(id + ":2");
    }

    @Test
    @DisplayName("what is not the database's to say is thrown as it is")
    void anotherExceptionIsThrownAsItIs() {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> NewMembers.insert(em, null)))
                .isInstanceOf(RuntimeException.class);
    }
}
