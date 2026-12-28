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
import org.springframework.data.jpa.domain.Specification;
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
        assertThat(found((Condition) (r, q, c) -> Members.equal(r, q, c, "posts.title", "tips")))
                .containsExactly(1L);
        assertThat(found((Condition) (r, q, c) -> Members.equal(r, q, c, "posts.title", "news")))
                .containsExactly(1L, 2L);
        assertThat(found((Condition) (r, q, c) -> Members.in(r, q, c, "posts.title", List.of("tips", "news"))))
                .containsExactly(1L, 2L);
        assertThat(found((Condition) (r, q, c) -> Members.equal(r, q, c, "posts.title", "none")))
                .isEmpty();
    }

    @Test
    @DisplayName("a field further on is read through each part of the path")
    void furtherOn() {
        assertThat(found((Condition) (r, q, c) -> Members.equal(r, q, c, "posts.author.nickname", "Kim")))
                .containsExactly(1L);
    }

    @Test
    @DisplayName("any condition is asked the same way, and a list further on too")
    void anyCondition() {
        assertThat(found(Members.<WordsMember, String>and(ALL, "posts.title", (c, m) -> c.like(m, "%s%"))))
                .containsExactly(1L, 2L);
        assertThat(found(Members.<WordsMember, Long>and(ALL, "posts.id", (c, m) -> c.greaterThan(m, 3L))))
                .containsExactly(2L);
        assertThat(found(Members.<WordsMember, Object>and(ALL, "posts.body", (c, m) -> c.isNull(m))))
                .containsExactly(1L, 2L);
        assertThat(found((Condition) (r, q, c) -> Members.in(r, q, c, "mentor.posts.title", List.of("tips", "news"))))
                .containsExactly(2L);
    }

    /** Kim wrote tips (1, 2) and news (3), Lee news (4). */
    @Test
    @DisplayName("what a search asks of one list is asked of one member, as the join of it did")
    void ofOneMember() {
        Specification<WordsMember> tips =
                Members.<WordsMember, String>and(ALL, "posts.title", (c, m) -> c.equal(m, "tips"));
        // A condition on the row itself in between changes nothing.
        Specification<WordsMember> named = tips.and((r, q, c) -> c.isNotNull(r.get("nickname")));
        assertThat(found(Members.<WordsMember, Long>and(named, "posts.id", (c, m) -> c.greaterThan(m, 1L))))
                .containsExactly(1L);
        assertThat(found(Members.<WordsMember, Long>and(named, "posts.id", (c, m) -> c.greaterThan(m, 2L))))
                .isEmpty();
        assertThat(found((Condition) (r, q, c) -> c.and(
                        c.equal(r.get("posts").get("title"), "tips"),
                        c.greaterThan(r.get("posts").<Long>get("id"), 2L))))
                .isEmpty();
        // A range with a post of Kim's before it and one after it has none of them in it.
        Specification<WordsMember> from =
                Members.<WordsMember, String>and(ALL, "posts.title", (c, m) -> c.greaterThan(m, "news"));
        assertThat(found(Members.<WordsMember, String>and(from, "posts.title", (c, m) -> c.lessThan(m, "tips"))))
                .isEmpty();
        // Another list is met by its own member, and so is another search.
        assertThat(found(Members.<WordsMember, Long>and(tips, "mentor.posts.id", (c, m) -> c.equal(m, 3L))))
                .isEmpty();
        assertThat(found(tips.or(Members.<WordsMember, Long>and(ALL, "posts.id", (c, m) -> c.equal(m, 4L)))))
                .containsExactly(1L, 2L);
        assertThat(found(Specification.<WordsMember>not(tips))).containsExactly(2L);
    }

    private static final Specification<WordsMember> ALL = (r, q, c) -> c.conjunction();

    @SuppressWarnings("unchecked")
    private static List<Long> found(Specification<WordsMember> search) {
        return found((Condition) (r, q, c) -> search.toPredicate((Root<WordsMember>) r, q, c));
    }

    @Test
    @DisplayName("a to-one relation is joined, and so is a list where there is no query to ask within")
    void joined() {
        assertThat(found((Condition) (r, q, c) -> Members.equal(r, q, c, "mentor.nickname", "Kim")))
                .containsExactly(2L);
        assertThat(found((Condition) (r, q, c) -> Members.equal(r, null, c, "posts.id", 4L)))
                .containsExactly(2L);
    }
}
