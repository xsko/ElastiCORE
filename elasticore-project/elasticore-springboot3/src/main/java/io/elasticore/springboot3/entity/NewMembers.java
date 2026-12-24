package io.elasticore.springboot3.entity;

import jakarta.persistence.EntityManager;
import org.springframework.orm.jpa.vendor.HibernateJpaDialect;

/**
 * Inserts the members a request added to an aggregate whose members' keys the request gives.
 *
 * Spring Data's save merges a root that is not new, and the merge goes on to its members: for one it does not know it
 * reads the row with that key and copies the request onto it, whosever row that is. Persisted first, a new member is
 * an INSERT and nothing else - where a row has its key already, the database refuses it (409) and nothing is written.
 *
 * Generated where such a key exists. A key the database or {@code @genid} makes is never the request's
 * ({@link MemberMatch}), so a merge has no row to find.
 */
public final class NewMembers {

    private NewMembers() {}

    /**
     * Persists the root, a new one or one the transaction has read, and with it each member that is not stored yet.
     * What the database refuses is said as the repository's save would say it.
     */
    public static void insert(EntityManager em, Object root) {
        try {
            em.persist(root);
        } catch (RuntimeException ex) {
            RuntimeException translated = new HibernateJpaDialect().translateExceptionIfPossible(ex);
            throw translated != null ? translated : ex;
        }
    }
}
