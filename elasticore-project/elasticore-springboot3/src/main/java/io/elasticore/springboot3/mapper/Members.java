package io.elasticore.springboot3.mapper;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.Collection;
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
        return any(root, query, cb, path, member -> member.in(values));
    }

    /** Whether a member is the value. */
    public static Predicate equal(Root<?> root, CriteriaQuery<?> query, CriteriaBuilder cb, String path, Object value) {
        return any(root, query, cb, path, member -> cb.equal(member, value));
    }

    /** @param path the list, as the entity names it, or a field of its members: {@code tags}, {@code pages.text} */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Predicate any(
            Root<?> root,
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            String path,
            Function<Path<?>, Predicate> condition) {
        String[] parts = path.split("\\.", 2);
        // A delete by specification has no query to make a subquery of; a to-one relation multiplies no row.
        if (query == null || !root.getModel().getAttribute(parts[0]).isCollection()) {
            return condition.apply(member(root, parts));
        }
        Subquery<Integer> sq = query.subquery(Integer.class);
        From<?, ?> row = sq.correlate((Root) root);
        return cb.exists(sq.select(cb.literal(1)).where(condition.apply(member(row, parts))));
    }

    private static Path<?> member(From<?, ?> from, String[] parts) {
        Path<?> at = from.join(parts[0]);
        if (parts.length == 1) return at;
        for (String part : parts[1].split("\\.")) at = at.get(part);
        return at;
    }
}
