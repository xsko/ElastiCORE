package io.elasticore.springboot3.mapper;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Fetch;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.EmbeddableType;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.SingularAttribute;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.query.QueryUtils;

/**
 * A page of a search, in an order that is the same for every page.
 *
 * <p>Spring Data writes the ORDER BY of a sort after the specification, and takes the key of a relation from the row's
 * own column in one version and from the joined row in another. Where the rows are distinct (@fetchjoin) a database
 * orders them by what is selected alone, and which of the two is selected depends on whether the relation is fetched. So
 * the order is written here: each relation it goes through is fetched, and the order is by the row that was fetched.
 */
public final class SearchPage {

    private SearchPage() {}

    /** The page of the rows the specification keeps; rows is the repository's findAll(specification, pageable). */
    public static <T> Page<T> of(
            Specification<T> specification, Pageable pageable, BiFunction<Specification<T>, Pageable, Page<T>> rows) {
        Sort sort = pageable.getSort();
        if (sort.isUnsorted()) return rows.apply(specification, pageable);
        Page<T> found = rows.apply(specification.and(sortedBy(sort)), new Unsorted(pageable));
        return new PageImpl<>(found.getContent(), pageable, found.getTotalElements());
    }

    /** Adds no condition: orders the rows, not their count. */
    private static <T> Specification<T> sortedBy(Sort sort) {
        return (root, query, cb) -> {
            if (query == null || Long.class.equals(query.getResultType())) return null;
            List<Order> orders = new ArrayList<>();
            if (query.isDistinct()) {
                for (Sort.Order order : sort) orders.addAll(byFetched(root, order, cb));
            } else {
                orders.addAll(QueryUtils.toOrders(sort, root, cb));
            }
            // The key last: rows that are equal in the rest have one order, and no page repeats a row of another.
            Set<String> named =
                    sort.stream().map(Sort.Order::getProperty).collect(Collectors.toCollection(HashSet::new));
            for (Expression<?> key : keys(root, root.getModel(), named)) orders.add(cb.asc(key));
            query.orderBy(orders);
            return null;
        };
    }

    /** The order by the property as Spring Data reads it, from the last relation on its path. */
    private static List<Order> byFetched(Root<?> root, Sort.Order order, CriteriaBuilder cb) {
        String[] path = order.getProperty().split("\\.");
        int relations = 0;
        ManagedType<?> type = root.getModel();
        for (int i = 0; i < path.length && type != null; i++) {
            SingularAttribute<?, ?> attribute = attribute(type, path[i]);
            if (attribute != null && attribute.isAssociation()) relations = i + 1;
            type = attribute != null && attribute.getType() instanceof ManagedType
                    ? (ManagedType<?>) attribute.getType()
                    : null;
        }
        From<?, ?> from = root;
        for (int i = 0; i < relations; i++) from = fetchedOnce(from, path[i]);
        // The relation itself is what is sorted by: its key.
        if (relations == path.length) return List.of(order.isAscending() ? cb.asc(from) : cb.desc(from));
        List<String> rest = List.of(path).subList(relations, path.length);
        return QueryUtils.toOrders(Sort.by(order.withProperty(String.join(".", rest))), from, cb);
    }

    /** Null where there is none: Spring Data says what is wrong with the property, or finds it by its own rules. */
    private static SingularAttribute<?, ?> attribute(ManagedType<?> type, String name) {
        for (Attribute<?, ?> a : type.getAttributes()) {
            if (a.getName().equals(name)) return a instanceof SingularAttribute ? (SingularAttribute<?, ?>) a : null;
        }
        return null;
    }

    private static From<?, ?> fetchedOnce(From<?, ?> from, String name) {
        From<?, ?> fetched = fetched(from, name);
        return fetched != null ? fetched : (From<?, ?>) from.fetch(name, JoinType.LEFT);
    }

    private static From<?, ?> fetched(From<?, ?> from, String name) {
        for (Fetch<?, ?> f : from.getFetches()) {
            if (f instanceof From && f.getAttribute().getName().equals(name)) return (From<?, ?>) f;
        }
        return null;
    }

    /** What the key consists of and the sort does not name. */
    private static List<Expression<?>> keys(From<?, ?> row, ManagedType<?> type, Set<String> named) {
        List<Expression<?>> out = new ArrayList<>();
        type.getSingularAttributes().stream()
                .filter(SingularAttribute::isId)
                .sorted(Comparator.comparing(Attribute::getName))
                .filter(a -> !named.contains(a.getName()))
                .forEach(a -> {
                    From<?, ?> relation = a.isAssociation() ? fetched(row, a.getName()) : null;
                    if (relation != null) out.add(relation);
                    else values(row.get(a.getName()), a, a.getName(), named, out);
                });
        return out;
    }

    /** The key itself, or the fields of an embedded one. */
    private static void values(
            Path<?> at, SingularAttribute<?, ?> attribute, String name, Set<String> named, List<Expression<?>> out) {
        if (named.contains(name)) return;
        if (!(attribute.getType() instanceof EmbeddableType)) {
            out.add(at);
            return;
        }
        ((EmbeddableType<?>) attribute.getType())
                .getSingularAttributes().stream()
                        .sorted(Comparator.comparing(Attribute::getName))
                        .forEach(a -> values(at.get(a.getName()), a, name + "." + a.getName(), named, out));
    }

    /** The page asked for, its sort left out: the specification has it. */
    private static final class Unsorted implements Pageable {

        private final Pageable page;

        Unsorted(Pageable page) {
            this.page = page;
        }

        @Override
        public boolean isPaged() {
            return page.isPaged();
        }

        @Override
        public int getPageNumber() {
            return page.getPageNumber();
        }

        @Override
        public int getPageSize() {
            return page.getPageSize();
        }

        @Override
        public long getOffset() {
            return page.getOffset();
        }

        @Override
        public Sort getSort() {
            return Sort.unsorted();
        }

        @Override
        public Pageable next() {
            return new Unsorted(page.next());
        }

        @Override
        public Pageable previousOrFirst() {
            return new Unsorted(page.previousOrFirst());
        }

        @Override
        public Pageable first() {
            return new Unsorted(page.first());
        }

        @Override
        public Pageable withPage(int pageNumber) {
            return new Unsorted(page.withPage(pageNumber));
        }

        @Override
        public boolean hasPrevious() {
            return page.hasPrevious();
        }
    }
}
