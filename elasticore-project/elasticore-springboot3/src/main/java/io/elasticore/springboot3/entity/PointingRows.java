package io.elasticore.springboot3.entity;

import io.elasticore.springboot3.validation.ConflictException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.metamodel.mapping.AttributeMapping;
import org.hibernate.metamodel.mapping.EntityMappingType;
import org.hibernate.metamodel.mapping.SelectableMapping;
import org.hibernate.query.NativeQuery;

/**
 * The rows of an entity that point to a row about to be deleted ({@code @onDelete} in the model, the members of an
 * aggregate), those its filter hides among them ({@code @jpa:SQLRestriction}).
 *
 * Hibernate puts the filter into every query of the entity, so a delete that asks for the rows of a post does not meet
 * its hidden remarks, and the foreign key they still hold refuses it. They are the post's all the same: asked for in
 * SQL, which has no filter.
 */
public final class PointingRows {

    private static final String ID = "id";

    private PointingRows() {}

    /**
     * Every row that points to the key, those the filter shows first.
     *
     * @param path from the row to the key: {@code post.postId}, or {@code postId} where a field holds it
     * @param deleted the field that says when a row was deleted, whose rows are left out; null for none
     */
    public static List<Object> all(EntityManager em, Class<?> type, String path, Object id, String deleted) {
        List<Object> rows = shown(em, "x", type, path, id, deleted);
        for (Object row : hidden(em, type, path, id, deleted)) rows.add(row);
        return rows;
    }

    /** Of them those the filter hides. */
    public static List<Object> hidden(EntityManager em, Class<?> type, String path, Object id, String deleted) {
        Pointing in = Pointing.of(em, type, path);
        // The columns of a row in several tables are not one table's to read.
        if (in == null || !in.oneTable()) return new ArrayList<>();
        NativeQuery<?> rows = in.session
                .createNativeQuery("select {x.*} from " + in.table + " x where " + in.where("x.", deleted))
                .addEntity("x", type);
        List<Object> hidden = new ArrayList<>(in.bound(rows, id).getResultList());
        // Of one table for a hierarchy, those of this entity.
        hidden.removeIf(row -> !type.isInstance(row));
        hidden.removeAll(shown(em, "x", type, path, id, deleted));
        return hidden;
    }

    /**
     * Refuses the delete while a row points to the key: 409 {@code restricted}, with their number and how many of them
     * the filter hides, which no search of the caller's would find.
     */
    public static void refuse(
            EntityManager em, Class<?> type, String path, Object id, String deleted, String target, String reference) {
        List<Object> count = shown(em, "count(x)", type, path, id, deleted);
        long shown = count.isEmpty() ? 0 : ((Number) count.get(0)).longValue();
        long hidden = numberOfHidden(em, type, path, id, deleted, shown);
        if (shown + hidden == 0) return;
        String rows = target + " {0} is still pointed to by {1} " + type.getSimpleName() + " rows";
        if (hidden > 0) rows += ", {2} of them hidden";
        throw new ConflictException(
                "restricted",
                rows + " (" + reference + " @onDelete(restrict))",
                String.valueOf(id),
                shown + hidden,
                hidden);
    }

    private static long numberOfHidden(
            EntityManager em, Class<?> type, String path, Object id, String deleted, long shown) {
        Pointing in = Pointing.of(em, type, path);
        if (in == null) return 0;
        if (in.entity.getSuperMappingType() != null)
            return hidden(em, type, path, id, deleted).size();
        NativeQuery<?> all = in.session.createNativeQuery(
                "select count(*) from " + in.table + " x where " + in.where("x.", deleted), Object.class);
        return Math.max(0, ((Number) in.bound(all, id).getSingleResult()).longValue() - shown);
    }

    /** Takes the key out of the rows a JPQL update has not met. A version that counts moves, as there. */
    public static void clear(EntityManager em, Class<?> type, String path, Object id) {
        Pointing in = Pointing.of(em, type, path);
        if (in == null) return;
        String version = in.countingVersion();
        NativeQuery<?> update = in.session.createNativeQuery("update " + in.table + " set " + in.column + " = null"
                + (version == null ? "" : ", " + version + " = " + version + " + 1") + " where " + in.where("", null));
        in.bound(update, id).executeUpdate();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> shown(
            EntityManager em, String what, Class<?> type, String path, Object id, String deleted) {
        Query shown = em.createQuery("select " + what + " from " + type.getName() + " x where x." + path + " = :id"
                + (deleted == null ? "" : " and x." + deleted + " is null"));
        return new ArrayList<Object>(shown.setParameter(ID, id).getResultList());
    }

    /** The column that points, as Hibernate has it. */
    private static final class Pointing {
        final Session session;
        final EntityMappingType entity;
        final Class<?> type;
        final SelectableMapping key;
        final String table;
        final String column;

        private Pointing(Session session, EntityMappingType entity, Class<?> type, SelectableMapping key) {
            this.session = session;
            this.entity = entity;
            this.type = type;
            this.key = key;
            this.table = key.getContainingTableExpression();
            this.column = key.getSelectionExpression();
        }

        /** Null for an EntityManager that is a mock, as in the generated service tests: it has no rows. */
        static Pointing of(EntityManager em, Class<?> type, String path) {
            Session session = em.unwrap(Session.class);
            if (session == null) return null;
            EntityMappingType entity = session.getSessionFactory()
                    .unwrap(SessionFactoryImplementor.class)
                    .getMappingMetamodel()
                    .getEntityDescriptor(type);
            int dot = path.indexOf('.');
            return new Pointing(session, entity, type, column(entity, dot < 0 ? path : path.substring(0, dot)));
        }

        private static SelectableMapping column(EntityMappingType entity, String attribute) {
            SelectableMapping[] found = new SelectableMapping[1];
            entity.forEachAttributeMapping(a -> {
                if (a.getAttributeName().equals(attribute)) a.forEachSelectable((i, column) -> found[0] = column);
            });
            if (found[0] == null) throw new IllegalArgumentException(entity.getEntityName() + " has no " + attribute);
            return found[0];
        }

        boolean oneTable() {
            boolean[] one = {table.equals(entity.getIdentifierMapping().getContainingTableExpression())};
            entity.forEachAttributeMapping(a -> {
                if (!a.isPluralAttributeMapping()) a.forEachSelectable((i, column) -> one[0] &= isHere(column));
            });
            return one[0];
        }

        private boolean isHere(SelectableMapping column) {
            return column.isFormula() || table.equals(column.getContainingTableExpression());
        }

        String where(String alias, String deleted) {
            return alias + column + " = :" + ID
                    + (deleted == null
                            ? ""
                            : " and " + alias + column(entity, deleted).getSelectionExpression() + " is null");
        }

        /** The version's column where it is a number. */
        String countingVersion() {
            AttributeMapping version = entity.getVersionMapping() == null
                    ? null
                    : entity.getVersionMapping().getVersionAttribute();
            if (version == null) return null;
            SelectableMapping column = column(entity, version.getAttributeName());
            Class<?> counted = column.getJdbcMapping().getJavaTypeDescriptor().getJavaTypeClass();
            return Number.class.isAssignableFrom(counted) ? column.getSelectionExpression() : null;
        }

        /** The key as the column has it: a converter's value for one that is an enumeration. */
        <Q> NativeQuery<Q> bound(NativeQuery<Q> query, Object id) {
            query.addSynchronizedEntityClass(type);
            query.setParameter(ID, key.getJdbcMapping().convertToRelationalValue(id));
            return query;
        }
    }
}
