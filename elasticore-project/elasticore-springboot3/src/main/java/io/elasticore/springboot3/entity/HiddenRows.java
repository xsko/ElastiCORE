package io.elasticore.springboot3.entity;

import jakarta.persistence.EntityNotFoundException;
import java.util.function.Function;
import org.hibernate.Hibernate;
import org.hibernate.ObjectNotFoundException;
import org.hibernate.proxy.HibernateProxy;
import org.springframework.beans.PropertyAccessorFactory;

/**
 * What the generated JPA code does with a lazy reference to a row its entity's filter hides
 * ({@code @jpa:SQLRestriction} in the model): a loan whose card is withdrawn.
 *
 * Hibernate reads no row for the card then, and throws where the reference is opened. One such loan took a whole page
 * of a search down. It is answered with the key and without the card instead.
 */
public final class HiddenRows {

    private HiddenRows() {}

    /**
     * What the function makes of the row named, or null where none is read for it. Of that row alone: one missing
     * further on is said as before.
     */
    public static <T, R> R ifShown(T named, Function<? super T, ? extends R> made) {
        if (named == null) return null;
        try {
            return made.apply(named);
        } catch (EntityNotFoundException | ObjectNotFoundException e) {
            if (hidden(named)) return null;
            throw e;
        }
    }

    /** Asked again, a reference that has looked for its row in vain throws without another statement. */
    private static boolean hidden(Object named) {
        try {
            Hibernate.unproxy(named);
            return false;
        } catch (EntityNotFoundException | ObjectNotFoundException e) {
            return true;
        }
    }

    /**
     * The key of the row named. A reference knows it, but does not say it any more once it has looked for its row in
     * vain.
     */
    @SuppressWarnings("unchecked")
    public static <T, K> K keyOf(T named, Function<? super T, ? extends K> key) {
        if (named == null) return null;
        return named instanceof HibernateProxy proxy
                ? (K) proxy.getHibernateLazyInitializer().getInternalIdentifier()
                : key.apply(named);
    }

    /** The same of one field of a key that has several. */
    @SuppressWarnings("unchecked")
    public static <T, K> K keyOf(T named, String field, Function<? super T, ? extends K> key) {
        if (!(named instanceof HibernateProxy)) return named == null ? null : key.apply(named);
        Object whole = keyOf(named, k -> null);
        return (K) PropertyAccessorFactory.forDirectFieldAccess(whole).getPropertyValue(field);
    }
}
