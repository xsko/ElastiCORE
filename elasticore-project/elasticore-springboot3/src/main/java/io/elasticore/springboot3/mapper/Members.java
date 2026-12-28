package io.elasticore.springboot3.mapper;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.ManagedType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.springframework.data.jpa.domain.Specification;

/**
 * A search condition on the members of an entity's list ({@code tags: List<Topic> @search(in)}), asked with EXISTS: a row
 * with two members that match comes once, and counts once.
 */
public final class Members {

    private Members() {}

    /** Whether a member is one of the values. */
    public static Predicate in(
            Root<?> root, CriteriaQuery<?> query, CriteriaBuilder cb, String path, Collection<?> values) {
        return Members.<Object>any(root, query, cb, path, member -> member.in(values));
    }

    /** Whether a member is the value. */
    public static Predicate equal(Root<?> root, CriteriaQuery<?> query, CriteriaBuilder cb, String path, Object value) {
        return Members.<Object>any(root, query, cb, path, member -> cb.equal(member, value));
    }

    private static <T> Predicate any(
            Root<?> root,
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            String path,
            Function<Path<T>, Predicate> condition) {
        return asked(root, query, cb, List.of(new Condition<T>(path, (c, member) -> condition.apply(member))));
    }

    /**
     * The search with a condition on a field of the members of a list more. What a search asks of one list is asked of one
     * member: {@code sku = A} and {@code qty >= 10} find a row with a line that is both, and a range one whose member is in
     * it. Conditions on another list are met by its own.
     *
     * @param path the field of the members, from the row: {@code lines.sku}, {@code order.lines.sku}
     */
    public static <E, T> Specification<E> and(
            Specification<E> search, String path, BiFunction<CriteriaBuilder, Path<T>, Predicate> condition) {
        boolean more = search instanceof Asked;
        List<Condition<?>> all = new ArrayList<>(more ? ((Asked<E>) search).conditions : List.of());
        all.add(new Condition<T>(path, condition));
        return new Asked<E>(more ? ((Asked<E>) search).rest : search, all);
    }

    private record Condition<T>(String path, BiFunction<CriteriaBuilder, Path<T>, Predicate> asks) {
        @SuppressWarnings("unchecked")
        Predicate of(CriteriaBuilder cb, Path<?> member) {
            return asks.apply(cb, (Path<T>) member);
        }
    }

    /** A search and what it asks of lists; a condition added to it later leaves that together. */
    private static final class Asked<E> implements Specification<E> {
        private static final long serialVersionUID = 1L;

        private final transient Specification<E> rest;
        private final transient List<Condition<?>> conditions;

        Asked(Specification<E> rest, List<Condition<?>> conditions) {
            this.rest = rest;
            this.conditions = conditions;
        }

        @Override
        public Specification<E> and(Specification<E> other) {
            return new Asked<E>(rest.and(other), conditions);
        }

        @Override
        public Predicate toPredicate(Root<E> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
            Predicate first = rest.toPredicate(root, query, cb);
            Predicate members = asked(root, query, cb, conditions);
            return first == null ? members : cb.and(first, members);
        }
    }

    /** The conditions, those of each list in one EXISTS. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Predicate asked(
            Root<?> root, CriteriaQuery<?> query, CriteriaBuilder cb, List<? extends Condition<?>> conditions) {
        Map<String, List<Condition<?>>> byList = new LinkedHashMap<>();
        for (Condition<?> condition : conditions) {
            byList.computeIfAbsent(listOf(root, condition.path), l -> new ArrayList<>())
                    .add(condition);
        }
        List<Predicate> all = new ArrayList<>();
        byList.forEach((list, its) -> {
            // A delete by specification has no query to make a subquery of; a to-one relation multiplies no row.
            Subquery<Integer> sq = query == null || list.isEmpty() ? null : query.subquery(Integer.class);
            From<?, ?> row = sq == null ? root : sq.correlate((Root) root);
            Map<String, From<?, ?>> joined = new HashMap<>();
            Predicate[] met = its.stream()
                    .map(c -> c.of(cb, member(row, attributes(root.getModel(), c.path.split("\\.", -1)), joined)))
                    .toArray(Predicate[]::new);
            all.add(
                    sq == null
                            ? cb.and(met)
                            : cb.exists(sq.select(cb.literal(1)).where(met)));
        });
        return all.size() == 1 ? all.get(0) : cb.and(all.toArray(new Predicate[0]));
    }

    /** The path as far as the first list on it; empty where there is none. */
    private static String listOf(Root<?> root, String path) {
        StringBuilder out = new StringBuilder();
        for (Attribute<?, ?> a : attributes(root.getModel(), path.split("\\.", -1))) {
            out.append(a.getName());
            if (a.isCollection()) return out.toString();
            out.append('.');
        }
        return "";
    }

    private static List<Attribute<?, ?>> attributes(ManagedType<?> type, String[] parts) {
        List<Attribute<?, ?>> out = new ArrayList<Attribute<?, ?>>();
        ManagedType<?> at = type;
        for (String part : parts) {
            if (at == null) throw new IllegalArgumentException(part + " is no part of " + String.join(".", parts));
            Attribute<?, ?> a = at.getAttribute(part);
            out.add(a);
            at = Words.typeOf(a);
        }
        return out;
    }

    private static Path<?> member(From<?, ?> row, List<Attribute<?, ?>> attributes, Map<String, From<?, ?>> joined) {
        From<?, ?> from = row;
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < attributes.size(); i++) {
            Attribute<?, ?> a = attributes.get(i);
            if (i == attributes.size() - 1 && !a.isCollection()) return from.get(a.getName());
            From<?, ?> at = from;
            from = joined.computeIfAbsent(path.append(a.getName()).append('.').toString(), p -> at.join(a.getName()));
        }
        return from;
    }
}
