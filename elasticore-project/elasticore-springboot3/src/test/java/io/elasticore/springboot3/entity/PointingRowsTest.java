package io.elasticore.springboot3.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.entity.pointing.PrGrade;
import io.elasticore.springboot3.entity.pointing.PrNote;
import io.elasticore.springboot3.entity.pointing.PrPost;
import io.elasticore.springboot3.entity.pointing.PrReply;
import io.elasticore.springboot3.entity.pointing.PrTag;
import io.elasticore.springboot3.validation.ConflictException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;

/** Post 1 has the notes 1 (shown), 2 and 3 (hidden) and 4 (hidden, deleted before); post 2 has the hidden note 5. */
@DisplayName("PointingRows: the rows behind a deleted one, those a filter hides among them")
class PointingRowsTest {

    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManager em;
    private static TransactionTemplate tx;

    @BeforeAll
    static void start() {
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new SingleConnectionDataSource("jdbc:h2:mem:pointingrows", "sa", "", true));
        factory.setPersistenceProvider(new HibernatePersistenceProvider());
        factory.setPackagesToScan("io.elasticore.springboot3.entity.pointing");
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        EntityManagerFactory emf = factory.getObject();
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
        tx.executeWithoutResult(s -> {
            PrPost first = new PrPost(1L);
            PrPost second = new PrPost(2L);
            em.persist(first);
            em.persist(second);
            em.persist(new PrNote(1L, first, 0, null, PrGrade.GOOD));
            em.persist(new PrNote(2L, first, 1, null, PrGrade.GOOD));
            em.persist(new PrNote(3L, first, 1, null, PrGrade.BAD));
            em.persist(new PrNote(4L, first, 1, "2024", PrGrade.BAD));
            em.persist(new PrNote(5L, second, 1, null, PrGrade.BAD));
            em.persist(new PrReply(1L, first, 1, "r"));
            em.persist(new PrTag(1L, first, 1));
        });
    }

    @AfterAll
    static void stop() {
        factory.destroy();
    }

    private static void rolledBack(Consumer<PrPost> work) {
        tx.executeWithoutResult(s -> {
            s.setRollbackOnly();
            work.accept(em.find(PrPost.class, 1L));
        });
    }

    private static List<Long> keys(List<Object> notes) {
        return notes.stream().map(n -> ((PrNote) n).getId()).toList();
    }

    @Test
    @DisplayName("all of them, and the hidden ones alone, as rows a delete can take: not those deleted before")
    void rows() {
        rolledBack(post -> {
            assertThat(keys(PointingRows.all(em, PrNote.class, "post.id", 1L, "deletedAt")))
                    .containsExactly(1L, 2L, 3L);
            assertThat(keys(PointingRows.hidden(em, PrNote.class, "post.id", 1L, "deletedAt")))
                    .containsExactly(2L, 3L);
            assertThat(keys(PointingRows.hidden(em, PrNote.class, "post.id", 1L, null)))
                    .containsExactly(2L, 3L, 4L);
            assertThat(keys(PointingRows.all(em, PrNote.class, "post.id", 77L, null)))
                    .isEmpty();
            // With what the database computes, and managed: removed as any other row is.
            assertThat(PointingRows.hidden(em, PrNote.class, "post.id", 1L, null))
                    .allSatisfy(n -> {
                        assertThat(em.contains(n)).isTrue();
                        assertThat(((PrNote) n).getTwice()).isEqualTo(2);
                    });
            for (Object note : PointingRows.all(em, PrNote.class, "post.id", 1L, null)) em.remove(note);
            em.createNativeQuery("delete from PrReplyText").executeUpdate();
            em.createNativeQuery("delete from PrReply").executeUpdate();
            em.createNativeQuery("delete from PrTag").executeUpdate();
            em.remove(post);
            em.flush();
            assertThat(em.createNativeQuery("select id from PrNote").getResultList())
                    .hasSize(1);
        });
    }

    @Test
    @DisplayName("a refusal says how many there are, and how many of them no search finds")
    void refused() {
        rolledBack(post -> {
            assertThatThrownBy(() ->
                            PointingRows.refuse(em, PrNote.class, "post.id", 1L, "deletedAt", "PrPost", "PrNote.post"))
                    .isInstanceOfSatisfying(ConflictException.class, e -> {
                        assertThat(e.getCode()).isEqualTo("restricted");
                        assertThat(e.getMessage())
                                .isEqualTo("PrPost 1 is still pointed to by 3 PrNote rows, 2 of them hidden"
                                        + " (PrNote.post @onDelete(restrict))");
                        assertThat(e.getArgs()).containsExactly("1", 3L, 2L);
                    });
            em.createNativeQuery("update PrNote set gone = 0").executeUpdate();
            assertThatThrownBy(
                            () -> PointingRows.refuse(em, PrNote.class, "post.id", 2L, null, "PrPost", "PrNote.post"))
                    .hasMessage("PrPost 2 is still pointed to by 1 PrNote rows (PrNote.post @onDelete(restrict))");
            assertThatCode(() -> PointingRows.refuse(em, PrNote.class, "post.id", 77L, null, "PrPost", "PrNote.post"))
                    .doesNotThrowAnyException();
        });
    }

    @Test
    @DisplayName("the key is taken out of the hidden rows too, and their version moves")
    void cleared() {
        rolledBack(post -> {
            PointingRows.clear(em, PrNote.class, "post.id", 1L);
            assertThat(em.createNativeQuery("select id from PrNote where post_id is null and version = 1")
                            .getResultList())
                    .hasSize(4);
            // A version that is a time is Hibernate's to give; a reference said by a field of its own.
            PointingRows.clear(em, PrReply.class, "postId", 1L);
            assertThat(em.createNativeQuery("select id from PrReply where postId is null")
                            .getResultList())
                    .hasSize(1);
        });
    }

    @Test
    @DisplayName("a key of a converter is asked for as the column has it")
    void aConvertedKey() {
        rolledBack(post -> {
            assertThat(keys(PointingRows.hidden(em, PrNote.class, "grade", PrGrade.BAD, null)))
                    .containsExactly(3L, 4L, 5L);
        });
    }

    @Test
    @DisplayName("a row in several tables is counted, and left to the foreign key: its columns are not one table's")
    void severalTables() {
        rolledBack(post -> {
            assertThat(PointingRows.all(em, PrReply.class, "postId", 1L, null)).isEmpty();
            assertThatThrownBy(
                            () -> PointingRows.refuse(em, PrReply.class, "postId", 1L, null, "PrPost", "PrReply.post"))
                    .hasMessage("PrPost 1 is still pointed to by 1 PrReply rows, 1 of them hidden"
                            + " (PrReply.post @onDelete(restrict))");
        });
    }

    @Test
    @DisplayName("of a table for a hierarchy only the rows of the entity asked for")
    void oneTableForAHierarchy() {
        rolledBack(post -> {
            assertThat(PointingRows.hidden(em, PrTag.class, "post.id", 1L, null))
                    .hasSize(1);
            assertThat(PointingRows.hidden(em, PrTag.Bold.class, "post.id", 1L, null))
                    .isEmpty();
            assertThatCode(() -> PointingRows.refuse(em, PrTag.Bold.class, "post.id", 1L, null, "PrPost", "Bold.post"))
                    .doesNotThrowAnyException();
        });
    }

    @Test
    @DisplayName("an EntityManager that is a mock has no hidden row")
    void aMock() {
        jakarta.persistence.Query query = (jakarta.persistence.Query) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {jakarta.persistence.Query.class},
                (proxy, method, args) -> method.getName().equals("getResultList") ? List.of() : proxy);
        EntityManager mock = (EntityManager) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {EntityManager.class},
                (proxy, method, args) -> method.getName().equals("createQuery") ? query : null);
        assertThat(PointingRows.all(mock, PrNote.class, "post.id", 1L, null)).isEmpty();
        assertThatCode(() -> {
                    PointingRows.refuse(mock, PrNote.class, "post.id", 1L, null, "PrPost", "PrNote.post");
                    PointingRows.clear(mock, PrNote.class, "post.id", 1L);
                })
                .doesNotThrowAnyException();
    }
}
