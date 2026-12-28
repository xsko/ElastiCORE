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
import java.util.List;
import java.util.function.Function;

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

    /**
     * Whether the condition holds for a member.
     *
     * @param path the list, as the entity names it, or a field of its members: {@code tags}, {@code pages.text}; the list
     *     may stand further on, {@code book.pages.text}
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> Predicate any(
            Root<?> root,
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            String path,
            Function<Path<T>, Predicate> condition) {
        String[] parts = path.split("\\.", -1);
        List<Attribute<?, ?>> attributes = attributes(root.getModel(), parts);
        // A delete by specification has no query to make a subquery of; a to-one relation multiplies no row.
        if (query == null || attributes.stream().noneMatch(Attribute::isCollection)) {
            return condition.apply((Path<T>) member(root, attributes));
        }
        Subquery<Integer> sq = query.subquery(Integer.class);
        From<?, ?> row = sq.correlate((Root) root);
        return cb.exists(sq.select(cb.literal(1)).where(condition.apply((Path<T>) member(row, attributes))));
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

    private static Path<?> member(From<?, ?> row, List<Attribute<?, ?>> attributes) {
        From<?, ?> from = row;
        for (int i = 0; i < attributes.size(); i++) {
            Attribute<?, ?> a = attributes.get(i);
            if (i == attributes.size() - 1 && !a.isCollection()) return from.get(a.getName());
            from = from.join(a.getName());
        }
        return from;
    }
}
