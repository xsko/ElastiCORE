package io.elasticore.springboot3.entity;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.hibernate.query.sqm.ComparisonOperator;
import org.hibernate.query.sqm.tree.expression.SqmLiteral;
import org.hibernate.query.sqm.tree.predicate.SqmComparisonPredicate;
import org.hibernate.query.sqm.tree.predicate.SqmJunctionPredicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

/**
 * The where of an UpdateSpec or a DeleteSpec, and whether it leaves any row out. A condition that was left out -
 * {@link FieldInfo#where(Op, Object, boolean)} without a value, a Specification that answers null, or several of
 * them put together - holds for every row, so it guards the table no more than no condition does.
 */
final class WholeTable {

    private WholeTable() {}

    /** The conditions put together with AND, without those that hold for every row; null when none is left. */
    static <T> Predicate where(
            List<Specification<T>> conditions, Root<T> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        Predicate combined = null;
        for (Specification<T> spec : conditions) {
            Predicate p = spec.toPredicate(root, query, cb);
            if (p == null || holdsForEveryRow(p)) continue;
            combined = combined == null ? p : cb.and(combined, p);
        }
        return combined;
    }

    /** Whether it is cb.conjunction() - Hibernate's is 1 = 1 -, an AND of nothing else, or an OR with one of them. */
    private static boolean holdsForEveryRow(Predicate condition) {
        if (condition instanceof SqmJunctionPredicate junction) {
            return junction.getOperator() == Predicate.BooleanOperator.OR
                    ? junction.getPredicates().stream().anyMatch(WholeTable::holdsForEveryRow)
                    : junction.getPredicates().stream().allMatch(WholeTable::holdsForEveryRow);
        }
        return condition instanceof SqmComparisonPredicate comparison
                && !comparison.isNegated()
                && comparison.getSqmOperator() == ComparisonOperator.EQUAL
                && comparison.getLeftHandExpression() instanceof SqmLiteral<?> left
                && comparison.getRightHandExpression() instanceof SqmLiteral<?> right
                && left.getLiteralValue().equals(right.getLiteralValue());
    }
}
