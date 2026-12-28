package io.elasticore.springboot3.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import io.elasticore.springboot3.mapper.words.WordsMember;
import io.elasticore.springboot3.mapper.words.WordsPost;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

@DisplayName("Members: a condition on a list gives a row once")
class MembersTest {

    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManagerFactory emf;

    @FunctionalInterface
    private interface Condition {
        Predicate on(Root<?> root, CriteriaQuery<?> query, CriteriaBuilder cb);
    }

    @BeforeAll
    static void startDatabase() {
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:members;DB_CLOSE_DELAY=-1", "sa", ""));
        factory.setPersistenceProvider(new HibernatePersistenceProvider());
        factory.setPackagesToScan("io.elasticore.springboot3.mapper.words");
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        emf = factory.getObject();

        EntityManager em = emf.createEntityManager();
        em.getTransaction().begin();
        WordsMember kim = new WordsMember();
        kim.id = 1L;
        kim.nickname = "Kim";
        em.persist(kim);
        WordsMember lee = new WordsMember();
        lee.id = 2L;
        lee.nickname = "Lee";
        lee.mentor = kim;
        em.persist(lee);
        String[] titles = {"tips", "tips", "news", "news"};
        for (int i = 0; i < titles.length; i++) {
            WordsPost p = new WordsPost();
            p.id = i + 1L;
            p.title = titles[i];
            p.author = i < 3 ? kim : lee;
            em.persist(p);
        }
        em.getTransaction().commit();
        em.close();
    }

    @AfterAll
    static void stopDatabase() {
        factory.destroy();
    }

    /** The members found, and how many the count of a page says. */
    private static List<Long> found(Condition condition) {
        EntityManager em = emf.createEntityManager();
        try {
            CriteriaBuilder cb = em.getCriteriaBuilder();
            CriteriaQuery<WordsMember> rows = cb.createQuery(WordsMember.class);
            Root<WordsMember> r = rows.from(WordsMember.class);
            rows.where(condition.on(r, rows, cb)).orderBy(cb.asc(r.get("id")));
            List<Long> found =
                    em.createQuery(rows).getResultList().stream().map(m -> m.id).collect(Collectors.toList());
            CriteriaQuery<Long> total = cb.createQuery(Long.class);
            Root<WordsMember> t = total.from(WordsMember.class);
            total.select(cb.count(t)).where(condition.on(t, total, cb));
            assertThat(em.createQuery(total).getSingleResult()).isEqualTo((long) found.size());
            return found;
        } finally {
            em.close();
        }
    }

    @Test
    @DisplayName("a row with two members that match comes once, and counts once")
    void once() {
        assertThat(found((r, q, c) -> Members.equal(r, q, c, "posts.title", "tips")))
                .containsExactly(1L);
        assertThat(found((r, q, c) -> Members.equal(r, q, c, "posts.title", "news")))
                .containsExactly(1L, 2L);
        assertThat(found((r, q, c) -> Members.in(r, q, c, "posts.title", List.of("tips", "news"))))
                .containsExactly(1L, 2L);
        assertThat(found((r, q, c) -> Members.equal(r, q, c, "posts.title", "none")))
                .isEmpty();
    }

    @Test
    @DisplayName("a field further on is read through each part of the path")
    void furtherOn() {
        assertThat(found((r, q, c) -> Members.equal(r, q, c, "posts.author.nickname", "Kim")))
                .containsExactly(1L);
    }

    @Test
    @DisplayName("any condition is asked the same way, and a list further on too")
    void anyCondition() {
        assertThat(found((r, q, c) -> Members.<String>any(r, q, c, "posts.title", m -> c.like(m, "%s%"))))
                .containsExactly(1L, 2L);
        assertThat(found((r, q, c) -> Members.<Long>any(r, q, c, "posts.id", m -> c.greaterThan(m, 3L))))
                .containsExactly(2L);
        assertThat(found((r, q, c) -> Members.<Object>any(r, q, c, "posts.body", c::isNull)))
                .containsExactly(1L, 2L);
        assertThat(found((r, q, c) -> Members.in(r, q, c, "mentor.posts.title", List.of("tips", "news"))))
                .containsExactly(2L);
    }

    @Test
    @DisplayName("a to-one relation is joined, and so is a list where there is no query to ask within")
    void joined() {
        assertThat(found((r, q, c) -> Members.equal(r, q, c, "mentor.nickname", "Kim")))
                .containsExactly(2L);
        assertThat(found((r, q, c) -> Members.equal(r, null, c, "posts.id", 4L)))
                .containsExactly(2L);
    }
}
