package io.elasticore.springboot3.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import io.elasticore.springboot3.mapper.sorts.Sorts;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.SingularAttribute;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.support.SimpleJpaRepository;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

@DisplayName("SearchPage: every path a search can sort by, whatever is fetched, on every page")
class SearchPageTest {

    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManagerFactory emf;

    @BeforeAll
    static void startDatabase() {
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:sorts;DB_CLOSE_DELAY=-1", "sa", ""));
        factory.setPersistenceProvider(new HibernatePersistenceProvider());
        factory.setPackagesToScan("io.elasticore.springboot3.mapper.sorts");
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        emf = factory.getObject();

        EntityManager em = emf.createEntityManager();
        em.getTransaction().begin();
        // Names against the order of the keys, two racks of one name, one in no area.
        List<Sorts.Area> areas = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Sorts.Area a = new Sorts.Area();
            a.areaId = i + 1L;
            a.name = "area " + (2 - i);
            em.persist(a);
            areas.add(a);
        }
        List<Sorts.Rack> racks = new ArrayList<>();
        String[] names = {"c", "a", "b", "a"};
        for (int i = 0; i < names.length; i++) {
            Sorts.Rack r = new Sorts.Rack();
            r.rackId = i + 1L;
            r.name = names[i];
            r.area = i == 3 ? null : areas.get(i % 2);
            em.persist(r);
            racks.add(r);
        }
        for (int i = 0; i < 9; i++) {
            Sorts.Reel r = new Sorts.Reel();
            r.reelId = 9L - i;
            r.title = "t" + i % 2;
            r.home = i % 5 == 4 ? null : racks.get(i % 4);
            r.idle = i % 4 == 3 ? null : racks.get((i + 1) % 4);
            r.must = racks.get((i + 2) % 4);
            r.seenNo = i % 3 == 2 ? null : i % 4 + 1L;
            if (i % 6 != 5) {
                r.place = new Sorts.Place();
                r.place.spot = "s" + i % 3;
                r.place.keeper = i % 4 == 2 ? null : racks.get(3 - i % 4);
            }
            em.persist(r);
            for (int n = 0; n < 2; n++) {
                Sorts.Knot k = new Sorts.Knot();
                k.knotId = i * 2L + n;
                k.reel = r;
                em.persist(k);
            }
            Sorts.Pair p = new Sorts.Pair();
            p.one = i % 3 + 1L;
            p.two = 9L - i;
            p.title = "t" + i % 2;
            em.persist(p);
            Sorts.Slot s = new Sorts.Slot();
            s.key = new Sorts.SlotKey();
            s.key.one = i % 3 + 1L;
            s.key.two = 9L - i;
            s.title = "t" + i % 2;
            em.persist(s);
        }
        em.getTransaction().commit();
        em.close();
    }

    @AfterAll
    static void stopDatabase() {
        factory.destroy();
    }

    /** What the generated withJoinFetches() does; nothing without a relation. */
    private static Specification<Sorts.Reel> fetching(String relations) {
        return (root, query, cb) -> {
            if (!relations.isEmpty() && !Long.class.equals(query.getResultType())) {
                for (String r : relations.split(" ")) root.fetch(r, JoinType.LEFT);
                query.distinct(true);
            }
            return null;
        };
    }

    /** A condition of an application's own that joins a list: a row for each member but for the distinct. */
    private static Specification<Sorts.Reel> joining() {
        return (root, query, cb) -> cb.isNotNull(root.join("knots").get("knotId"));
    }

    /** Every value a path of the model leads to: what a search DTO can offer to sort by. */
    private static List<String> paths(ManagedType<?> type, String prefix, int relations) {
        List<String> out = new ArrayList<>();
        for (SingularAttribute<?, ?> a : type.getSingularAttributes()) {
            String path = prefix + a.getName();
            // The relation itself sorts as its key.
            if (a.isAssociation()) out.add(path);
            if (!(a.getType() instanceof ManagedType)) out.add(path);
            else if (!a.isAssociation()) out.addAll(paths((ManagedType<?>) a.getType(), path + ".", relations));
            else if (relations > 0) out.addAll(paths((ManagedType<?>) a.getType(), path + ".", relations - 1));
        }
        return new ArrayList<>(new TreeSet<>(out));
    }

    @SuppressWarnings("unchecked")
    private static Comparable<Object> value(Object row, String path) {
        try {
            Object at = org.hibernate.Hibernate.unproxy(row);
            for (String name : path.split("\\.")) {
                if (at == null) return null;
                at = org.hibernate.Hibernate.unproxy(
                        at.getClass().getField(name).get(at));
            }
            if (at instanceof Sorts.Rack) at = ((Sorts.Rack) at).rackId;
            if (at instanceof Sorts.Area) at = ((Sorts.Area) at).areaId;
            return (Comparable<Object>) at;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(path, e);
        }
    }

    /** The order asked for, no value lowest as H2 has it, and the key where that leaves rows equal. */
    private static <T> Comparator<T> by(Sort sort, String... key) {
        Comparator<T> all = null;
        for (Sort.Order o : sort.and(Sort.by(key))) {
            Comparator<T> one = Comparator.comparing(
                    row -> value(row, o.getProperty()), Comparator.nullsFirst(Comparator.naturalOrder()));
            if (o.isDescending()) one = one.reversed();
            all = all == null ? one : all.thenComparing(one);
        }
        return all;
    }

    private static <T> void check(Class<T> type, String what, Specification<T> spec, Sort sort, String... key) {
        EntityManager em = emf.createEntityManager();
        try {
            Function<T, String> id = row ->
                    java.util.Arrays.stream(key).map(k -> "" + value(row, k)).collect(Collectors.joining("-"));
            SimpleJpaRepository<T, Object> rows = new SimpleJpaRepository<>(type, em);
            List<String> expected =
                    rows.findAll().stream().sorted(by(sort, key)).map(id).collect(Collectors.toList());
            assertThat(expected).hasSize(9);
            em.clear();
            for (int size : new int[] {20, 4, 1}) {
                List<String> found = new ArrayList<>();
                for (int n = 0; n * size < 9; n++) {
                    Pageable page = PageRequest.of(n, size, sort);
                    Page<T> answer = SearchPage.of(spec, page, rows::findAll);
                    assertThat(answer.getPageable()).isEqualTo(page);
                    answer.forEach(row -> found.add(id.apply(row)));
                }
                assertThat(found).as(what + ", " + sort + ", pages of " + size).isEqualTo(expected);
            }
        } finally {
            em.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "home", "idle", "must", "seen", "place", "knots", "home idle must seen", "home knots"})
    @DisplayName("each path sorts both ways, alone and before another, and the pages hold what the whole has")
    void everyPath(String fetched) {
        List<String> paths = paths(emf.getMetamodel().managedType(Sorts.Reel.class), "", 2);
        assertThat(paths)
                .contains(
                        "reelId",
                        "title",
                        "home.rackId",
                        "home.name",
                        "idle.rackId",
                        "must.area.areaId",
                        "seen.area.name",
                        "home",
                        "place.keeper",
                        "place.spot",
                        "place.keeper.rackId",
                        "place.keeper.area.name");
        for (String path : paths) {
            check(Sorts.Reel.class, fetched, fetching(fetched), Sort.by(path), "reelId");
            check(Sorts.Reel.class, fetched, fetching(fetched), Sort.by(path).descending(), "reelId");
            check(Sorts.Reel.class, fetched, fetching(fetched), Sort.by("home.name", path), "reelId");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"home", "knots", "home knots"})
    @DisplayName("a Specification of the application's own that joins a list gives a row once beside a fetch")
    void aListIsJoined(String fetched) {
        for (String path : new String[] {"seen.name", "home.rackId", "place.keeper.name", "title"}) {
            check(Sorts.Reel.class, fetched, joining().and(fetching(fetched)), Sort.by(path), "reelId");
        }
    }

    @Test
    @DisplayName("a key of two fields ends the order, each of them where the sort does not name it")
    void aKeyOfTwoFields() {
        Specification<Sorts.Pair> pairs = (root, query, cb) -> null;
        Specification<Sorts.Slot> slots = (root, query, cb) -> null;
        for (Sort sort : new Sort[] {Sort.by("title"), Sort.by("title").descending()}) {
            check(Sorts.Pair.class, "two", pairs, sort, "one", "two");
            check(Sorts.Pair.class, "two", pairs, sort.and(Sort.by("two").descending()), "one", "two");
            check(Sorts.Slot.class, "slot", slots, sort, "key.one", "key.two");
            check(Sorts.Slot.class, "slot", slots, sort.and(Sort.by("key.one").descending()), "key.one", "key.two");
        }
    }

    @Test
    @DisplayName("without a sort the repository is asked as it was, with the page itself")
    void withoutASort() {
        Specification<Sorts.Reel> spec = fetching("home");
        Pageable page = PageRequest.of(0, 5);
        Page<Sorts.Reel> none = Page.empty(page);
        assertThat(SearchPage.of(spec, page, (s, p) -> s == spec && p == page ? none : null))
                .isSameAs(none);
    }
}
