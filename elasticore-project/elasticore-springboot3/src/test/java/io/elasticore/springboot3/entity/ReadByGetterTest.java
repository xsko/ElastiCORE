package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.entity.given.GvBuyer;
import io.elasticore.springboot3.entity.given.GvSale;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.hibernate.Hibernate;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;

/** A sale is given a buyer that has no key yet; Hibernate on H2, under Spring transactions. */
@DisplayName("ReadByGetter: the key of a row given before it was saved is stored")
class ReadByGetterTest {

    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManager em;
    private static TransactionTemplate tx;

    @BeforeAll
    static void start() {
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:readbygetter;DB_CLOSE_DELAY=-1", "sa", ""));
        factory.setPersistenceProvider(new HibernatePersistenceProvider());
        factory.setPackagesToScan("io.elasticore.springboot3.entity.given");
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

    /** What is stored for a sale after the work, and the buyer it was given. */
    private static void stores(BiConsumer<GvSale, GvBuyer> work) {
        GvBuyer buyer = new GvBuyer();
        GvSale sale = new GvSale();
        tx.executeWithoutResult(s -> work.accept(sale, buyer));
        assertThat(stored(sale.saleId, GvSale::getBuyerId))
                .isEqualTo(buyer.buyerId)
                .isNotNull();
        Long storedBuyerId = stored(sale.saleId, s -> ((GvBuyer) Hibernate.unproxy(s.getBuyer())).buyerId);
        assertThat(storedBuyerId).isEqualTo(buyer.buyerId);
    }

    private static <T> T stored(Long saleId, Function<GvSale, T> what) {
        return tx.execute(s -> what.apply(em.find(GvSale.class, saleId)));
    }

    @Test
    @DisplayName("saved before the sale, after it, and after the sale was written")
    void whateverTheOrder() {
        stores((sale, buyer) -> {
            sale.setBuyer(buyer);
            em.persist(buyer);
            em.persist(sale);
        });
        stores((sale, buyer) -> {
            sale.setBuyer(buyer);
            em.persist(sale);
            em.persist(buyer);
        });
        stores((sale, buyer) -> {
            em.persist(sale);
            em.flush();
            sale.setBuyer(buyer);
            em.persist(buyer);
        });
    }

    @Test
    @DisplayName("a buyer that is never saved is refused, not stored as none")
    void neverSaved() {
        GvSale sale = new GvSale();
        sale.setBuyer(new GvBuyer());
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> em.persist(sale)))
                .hasRootCauseInstanceOf(Exception.class);
        assertThat(sale.saleId == null || stored(sale.saleId, s -> s) == null).isTrue();
    }

    @Test
    @DisplayName("a change is seen, and none is written where there is none")
    void changed() {
        GvBuyer one = new GvBuyer();
        GvBuyer two = new GvBuyer();
        GvSale sale = new GvSale();
        tx.executeWithoutResult(s -> {
            em.persist(one);
            sale.setBuyer(one);
            em.persist(sale);
        });
        tx.executeWithoutResult(s -> {
            em.find(GvSale.class, sale.saleId).setBuyer(two);
            em.persist(two);
        });
        assertThat(stored(sale.saleId, GvSale::getBuyerId)).isEqualTo(two.buyerId);
        tx.executeWithoutResult(s -> em.find(GvSale.class, sale.saleId).setBuyer(null));
        String storedBuyerId = stored(sale.saleId, s -> String.valueOf(s.getBuyerId()));
        assertThat(storedBuyerId).isEqualTo("null");
    }

    /** No getter, no way to read by it: said when the application starts. */
    @Test
    void aFieldWithoutAGetter() {
        assertThatThrownBy(() -> new ReadByGetter().buildPropertyAccess(GvBuyer.class, "buyerId", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("GvBuyer.buyerId has no getter");
    }
}
