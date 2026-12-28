package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.domain.Money;
import io.elasticore.springboot3.entity.written.WrDeed;
import io.elasticore.springboot3.validation.BadRequestException;
import io.elasticore.springboot3.validation.RowKey;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.hibernate.SessionFactory;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;

@DisplayName("WrittenRow and RowKey: what a write answers, and which row an update is for")
class WrittenRowTest {

    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManager em;
    private static Statistics said;

    @BeforeAll
    static void start() {
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new SingleConnectionDataSource("jdbc:h2:mem:writtenrow", "sa", "", true));
        factory.setPersistenceProvider(new HibernatePersistenceProvider());
        factory.setPackagesToScan("io.elasticore.springboot3.entity.written");
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        EntityManagerFactory emf = factory.getObject();
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        said = emf.unwrap(SessionFactory.class).getStatistics();
        said.setStatisticsEnabled(true);
        in("rows", () -> {
            for (long id = 1; id < 3; id++) em.persist(new WrDeed.Goods(id, "goods " + id));
            return null;
        });
    }

    @AfterAll
    static void stop() {
        factory.destroy();
    }

    @BeforeEach
    void clear() {
        said.clear();
    }

    /** In a transaction of that name: Spring calls it by the method it was begun for. */
    private static <T> T in(String name, Supplier<T> work) {
        TransactionTemplate tx = new TransactionTemplate(new JpaTransactionManager(factory.getObject()));
        tx.setName(name);
        return tx.execute(s -> work.get());
    }

    private <T> T own(Supplier<T> work) {
        return in(getClass().getName() + ".update", work);
    }

    private static WrDeed deed() {
        WrDeed deed = new WrDeed();
        deed.rate = new BigDecimal("1.0005");
        deed.price = Money.of("2");
        deed.heldAt = Instant.parse("2026-12-25T10:00:00.123456789Z");
        deed.opensAt = LocalTime.of(9, 0, 1, 700_000_000);
        deed.whole = new BigDecimal("2.5");
        deed.plain = new BigDecimal("4");
        deed.goodsId = 1L;
        deed.home = new WrDeed.Home();
        deed.home.till = LocalTime.of(18, 0, 1, 700_000_000);
        deed.home.city = "c";
        deed.home.fee = new BigDecimal("1.25");
        return deed;
    }

    /** What the answer is made from, as text: every attribute, those of the rows behind it too. */
    private static String said(WrDeed d) {
        StringBuilder out = new StringBuilder()
                .append(List.of(d.id, d.gone, d.rate, d.price, d.heldAt, d.version, d.computed))
                .append(d.opensAt)
                .append(d.whole)
                .append(d.plain)
                .append(d.home == null ? null : d.home.city + d.home.fee + d.home.till)
                .append(d.goodsId)
                .append(d.goods == null ? null : d.goods.getName())
                .append(d.seal == null ? null : d.seal.weight);
        for (WrDeed.Part p : d.parts) out.append(p.id).append(p.share).append(p.twice);
        return out.toString();
    }

    private static void sameAsRead(WrDeed written, String answered) {
        in("read", () -> {
            assertThat(answered).isEqualTo(said(em.find(WrDeed.class, written.id)));
            return null;
        });
    }

    @Test
    @DisplayName("a new row and a changed one are answered as the next read has them, and nothing is written for it")
    void asTheNextReadHasThem() {
        String[] answered = new String[1];
        WrDeed made = own(() -> {
            WrDeed deed = deed();
            em.persist(deed);
            answered[0] = said(WrittenRow.of(em, this, deed));
            return deed;
        });
        assertThat(answered[0]).contains("1.001", "2.00", ".123457Z", "c1.3", "goods 1", "7");
        // The row, the value the database works out, the goods.
        assertThat(said.getPrepareStatementCount()).isEqualTo(3);
        assertThat(said.getEntityUpdateCount()).isZero();
        sameAsRead(made, answered[0]);

        said.clear();
        own(() -> {
            WrDeed deed = em.find(WrDeed.class, made.id);
            deed.rate = new BigDecimal("-2.0005");
            deed.goodsId = 2L;
            deed.home.city = null;
            deed.home.fee = null;
            deed.home.till = null;
            answered[0] = said(WrittenRow.of(em, this, deed));
            return null;
        });
        assertThat(answered[0]).contains("-2.001", "goods 2");
        assertThat(said.getEntityUpdateCount()).isEqualTo(1);
        sameAsRead(made, answered[0]);
    }

    @Test
    @DisplayName(
            "a row read with the entity, or of a class without a proxy, is read, and a hidden one is none, as in the next read")
    void aReferenceThatIsNotLazy() {
        in("rows", () -> {
            for (long id = 1; id < 3; id++) {
                WrDeed.Stamp stamp = new WrDeed.Stamp();
                stamp.id = id;
                stamp.gone = (int) id - 1;
                em.persist(stamp);
                WrDeed.Label label = new WrDeed.Label();
                label.id = id;
                label.gone = (int) id - 1;
                em.persist(label);
            }
            return null;
        });
        for (long id = 1; id < 3; id++) {
            WrDeed deed = deed();
            deed.stampId = id;
            deed.labelId = id;
            own(() -> {
                em.persist(deed);
                return WrittenRow.of(em, this, deed);
            });
            assertThat(deed.stampId).isEqualTo(id);
            assertThat(deed.stamp == null ? null : deed.stamp.id).isEqualTo(id == 1 ? 1L : null);
            assertThat(deed.label == null ? null : deed.label.id).isEqualTo(id == 1 ? 1L : null);
            in("read", () -> {
                WrDeed read = em.find(WrDeed.class, deed.id);
                assertThat(read.stamp == null).isEqualTo(deed.stamp == null);
                assertThat(read.label == null).isEqualTo(deed.label == null);
                return null;
            });
        }
    }

    @Test
    @DisplayName("the rows written with it too, in as many statements whether it has two or twenty")
    void theMembers() {
        List<Long> statements = new ArrayList<>();
        for (int members : new int[] {2, 20}) {
            String[] answered = new String[1];
            WrDeed made = own(() -> {
                WrDeed deed = deed();
                deed.seal = new WrDeed.Seal();
                deed.seal.weight = new BigDecimal("3.00049");
                deed.parts = new ArrayList<>();
                for (int i = 0; i < members; i++) {
                    WrDeed.Part part = new WrDeed.Part();
                    part.deed = deed;
                    part.share = new BigDecimal(i + ".12345");
                    deed.parts.add(part);
                }
                em.persist(deed);
                em.flush();
                said.clear();
                answered[0] = said(WrittenRow.of(em, this, deed));
                return deed;
            });
            assertThat(answered[0]).contains("1.123", "2.246", "3.000");
            statements.add(said.getPrepareStatementCount());
            assertThat(said.getEntityUpdateCount()).isZero();
            sameAsRead(made, answered[0]);
        }
        assertThat(statements).containsExactly(3L, 3L);
    }

    @Test
    @DisplayName("a write that hides its own row is answered with what was written")
    void aRowHiddenByItsWrite() {
        WrDeed hidden = own(() -> {
            WrDeed deed = deed();
            em.persist(deed);
            em.flush();
            deed.gone = 1;
            deed.price = Money.of("5");
            return WrittenRow.of(em, this, deed);
        });
        assertThat(hidden.price).hasToString("5.00");
        assertThat(hidden.gone).isEqualTo(1);
        assertThat(hidden.version).isEqualTo(1L);
        assertThat(in("read", () -> em.find(WrDeed.class, hidden.id))).isNull();
    }

    private void isLeftAlone(String transaction, Consumer<WrDeed> also) {
        in(transaction, () -> {
            WrDeed deed = deed();
            em.persist(deed);
            said.clear();
            deed.goodsId = 2L;
            assertThat(WrittenRow.of(em, this, deed)).isSameAs(deed);
            assertThat(deed.rate).isEqualTo("1.0005");
            assertThat(said.getFlushCount()).isZero();
            assertThat(said.getPrepareStatementCount()).isZero();
            also.accept(deed);
            return null;
        });
    }

    @Test
    @DisplayName("a step of a longer transaction is not flushed: only the row a key names is the one named")
    void inTheCallersTransaction() {
        for (String longer : new String[] {
            getClass().getName() + ".importRows", getClass().getName() + ".batchUpdate", "other.Service.update", null
        }) isLeftAlone(longer, deed -> assertThat(deed.goods.getId()).isEqualTo(2L));
        // A command says its own name.
        in(getClass().getName() + ".approve", () -> {
            WrDeed deed = deed();
            em.persist(deed);
            said.clear();
            WrittenRow.of(em, this, deed);
            assertThat(said.getFlushCount()).isZero();
            WrittenRow.of(em, this, deed, "approve");
            assertThat(said.getFlushCount()).isEqualTo(1);
            return null;
        });
    }

    @Test
    @DisplayName("without a transaction, an EntityManager or a row nothing is done")
    void withoutATransaction() {
        WrDeed deed = deed();
        assertThat(WrittenRow.of(em, this, deed)).isSameAs(deed);
        assertThat(deed.rate).isEqualTo("1.0005");
        assertThat(WrittenRow.of(null, this, deed)).isSameAs(deed);
        assertThat(WrittenRow.<WrDeed>of(em, this, null)).isNull();
        EntityManager mock = (EntityManager) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {EntityManager.class}, (proxy, method, args) -> null);
        own(() -> {
            assertThat(WrittenRow.of(mock, this, deed)).isSameAs(deed);
            // One that is not saved is nobody's row.
            assertThat(WrittenRow.of(em, this, deed)).isSameAs(deed);
            assertThat(deed.rate).isEqualTo("1.0005");
            return null;
        });
        WrittenRow.ahead(null, WrDeed.class, List.of(1L, 2L));
        WrittenRow.ahead(mock, WrDeed.class, List.of(1L, 2L));
    }

    @Test
    @DisplayName("a write the database refuses is said as a commit says it")
    void refusedAsACommit() {
        assertThatThrownBy(() -> own(() -> {
                    WrDeed deed = deed();
                    em.persist(deed);
                    WrDeed.Part part = new WrDeed.Part();
                    part.share = new BigDecimal("123456789");
                    part.deed = deed;
                    deed.parts = new ArrayList<>(List.of(part));
                    return WrittenRow.of(em, this, deed);
                }))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("the rows of a batch are read in one statement")
    void aBatch() {
        List<Long> keys = in("rows", () -> {
            List<Long> made = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                WrDeed deed = deed();
                em.persist(deed);
                made.add(deed.id);
            }
            return made;
        });
        in("batch", () -> {
            said.clear();
            WrittenRow.ahead(
                    em, WrDeed.class, Arrays.asList(keys.get(0), keys.get(1), null, keys.get(2), keys.get(1), -1L));
            for (int i = 0; i < 3; i++)
                assertThat(em.find(WrDeed.class, keys.get(i))).isNotNull();
            assertThat(said.getPrepareStatementCount()).isEqualTo(1);
            WrittenRow.ahead(em, WrDeed.class, Arrays.asList(keys.get(3), null));
            assertThat(said.getPrepareStatementCount())
                    .as("one row is found by its update")
                    .isEqualTo(1);
            return null;
        });
    }

    @Test
    @DisplayName("an update without a part of its key names that part, and a batch the row it has none for")
    void whichRow() {
        RowKey.required("itemId", 1L);
        RowKey.required("shop", "a", "no", 0);
        assertThatThrownBy(() -> RowKey.required("shop", "a", "no", null))
                .isInstanceOfSatisfying(BadRequestException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("key.required");
                    assertThat(e.getMessage()).isEqualTo("no is missing: it says which row to update");
                    assertThat(e.getArgs()).containsExactly("no");
                });
        RowKey.rows(List.of("a", "b"));
        assertThatThrownBy(() -> RowKey.rows(Arrays.asList("a", null)))
                .isInstanceOfSatisfying(BadRequestException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("row.required");
                    assertThat(e.getMessage()).isEqualTo("Row 2 is null: a batch has a row in every place");
                });
    }
}
