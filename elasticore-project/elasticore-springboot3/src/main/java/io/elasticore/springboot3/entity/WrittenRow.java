package io.elasticore.springboot3.entity;

import io.elasticore.springboot3.domain.Money;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.hibernate.Hibernate;
import org.hibernate.Session;
import org.hibernate.collection.spi.CollectionSemantics;
import org.hibernate.engine.FetchTiming;
import org.hibernate.engine.spi.EntityEntry;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.metamodel.mapping.AttributeMapping;
import org.hibernate.metamodel.mapping.EntityMappingType;
import org.hibernate.metamodel.mapping.ForeignKeyDescriptor;
import org.hibernate.metamodel.mapping.ManagedMappingType;
import org.hibernate.metamodel.mapping.SelectableMapping;
import org.hibernate.metamodel.mapping.internal.ToOneAttributeMapping;
import org.hibernate.persister.collection.CollectionPersister;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.proxy.HibernateProxy;
import org.springframework.orm.jpa.vendor.HibernateJpaDialect;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The row a generated JPA service has just saved, as the next read finds it: what the service answers is made from it.
 *
 * The entity in memory is that row but for a few things, and they are put right where it stands, without reading it: its
 * version, which a flush moves; a number with more digits than its column, a time with more than the database keeps; the
 * row a key names that the entity holds beside it, read-only. Only a value the database works out ({@code @formula}) has
 * to be asked for.
 *
 * A write that is a step of something longer - an import that saves a thousand rows, a batch - is not flushed for its
 * answer: the transaction of the caller says when. Outside of a transaction there is nothing to put right.
 */
public final class WrittenRow {

    private static final String[] SAVE_AND_UPDATE = {"save", "update"};

    private final EntityManager em;
    private final SharedSessionContractImplementor session;
    /** Whether the row is written by now: else its digits are still to be stored as they are. */
    private final boolean flushed;
    /** The rows seen, and of each the paths to be asked for: a value the database works out, or keeps in its own way. */
    private final IdentityHashMap<Object, Set<String>> computed = new IdentityHashMap<>();

    private WrittenRow(EntityManager em, SharedSessionContractImplementor session, boolean flushed) {
        this.em = em;
        this.session = session;
        this.flushed = flushed;
    }

    /**
     * Reads the rows of a batch in one statement, so that each update finds its row without one of its own. A key that is
     * not there is the update's to refuse.
     */
    public static <T> void ahead(EntityManager em, Class<T> type, Collection<?> keys) {
        Session session = em == null ? null : em.unwrap(Session.class);
        if (session == null) return;
        List<Object> all = new ArrayList<>(new LinkedHashSet<>(keys));
        all.remove(null);
        if (all.size() > 1) session.byMultipleIds(type).multiLoad(all);
    }

    /**
     * The saved row, as stored.
     *
     * @param service the service that saved it
     * @param methods its methods that answer the row; save and update where none is given. Where the transaction is one of
     *     theirs the row is flushed for the answer
     */
    public static <T> T of(EntityManager em, Object service, T saved, String... methods) {
        if (em == null || saved == null || !TransactionSynchronizationManager.isActualTransactionActive()) return saved;
        SharedSessionContractImplementor session = em.unwrap(SharedSessionContractImplementor.class);
        if (session == null) return saved;
        boolean own = isTheirs(service, methods.length == 0 ? SAVE_AND_UPDATE : methods);
        if (own) flush(em);
        WrittenRow written = new WrittenRow(em, session, own);
        written.settle(saved);
        if (own) written.askForWhatIsComputed();
        return saved;
    }

    /** Spring calls a transaction by the method it was begun for: probe.shop.application.ItemService.update. */
    private static boolean isTheirs(Object service, String... methods) {
        String transaction = TransactionSynchronizationManager.getCurrentTransactionName();
        for (String method : methods) {
            if ((service.getClass().getName() + "." + method).equals(transaction)) return true;
        }
        return false;
    }

    private static void flush(EntityManager em) {
        try {
            em.flush();
        } catch (RuntimeException e) {
            // As the commit would have said it: a duplicate key is a 409, not a 500.
            RuntimeException translated = new HibernateJpaDialect().translateExceptionIfPossible(e);
            throw translated != null ? translated : e;
        }
    }

    private void settle(Object row) {
        EntityEntry entry = session.getPersistenceContext().getEntry(row);
        if (entry == null || computed.containsKey(row)) return;
        computed.put(row, new LinkedHashSet<>());
        EntityPersister type = entry.getPersister();
        Owner owner = new Owner(type, row, entry.getLoadedState(), null);
        type.forEachAttributeMapping((AttributeMapping a) -> {
            if (a.isPluralAttributeMapping()) members(owner, a);
            else if (a instanceof ToOneAttributeMapping toOne) reference(owner, toOne);
            else if (a.isEmbeddedAttributeMapping()) value(owner, a, "", computed.get(row));
            else column(owner, a, "", computed.get(row));
        });
    }

    /** A number has the digits of its column, a time those the database keeps. */
    private void column(Owner owner, AttributeMapping a, String in, Set<String> asked) {
        SelectableMapping column = single(a);
        if (column == null) return;
        if (column.isFormula()) {
            // Not a column the database generates: Hibernate reads one again itself (@Generated).
            if (in.isEmpty()) asked.add(a.getAttributeName());
            return;
        }
        Object value = owner.get(a);
        if (!flushed || value == null) return;
        Integer scale = column.getScale();
        if (value instanceof BigDecimal number && scale != null && scale > 0 && number.scale() != scale) {
            owner.set(a, number.setScale(scale, RoundingMode.HALF_UP));
        } else if (value instanceof Money money && scale != null && scale > 0) {
            if (money.toBigDecimal().scale() != scale) owner.set(a, money.rounded(scale));
        } else if (value instanceof BigDecimal || value instanceof Money) {
            // No digits are said, or none after the point: the type the column has decides.
            BigDecimal number = value instanceof Money money ? money.toBigDecimal() : (BigDecimal) value;
            if (scale == null || (scale <= 0 && number.scale() != 0)) asked.add(in + a.getAttributeName());
        } else if (value instanceof LocalTime time) {
            // A TIME column keeps no fraction of a second, a time(6) one six digits.
            if (time.get(ChronoField.NANO_OF_SECOND) != 0) asked.add(in + a.getAttributeName());
        } else if (value instanceof Temporal time && time.isSupported(ChronoField.NANO_OF_SECOND)) {
            long unit = 1;
            int digits = session.getFactory().getJdbcServices().getDialect().getDefaultTimestampPrecision();
            for (int i = digits; i < 9; i++) unit *= 10;
            long nanos = time.getLong(ChronoField.NANO_OF_SECOND);
            long kept = (nanos + unit / 2) / unit * unit;
            if (kept != nanos) owner.set(a, time.plus(kept - nanos, ChronoUnit.NANOS));
        }
    }

    /** The same of the parts of a value object; one with none is read as null. */
    private void value(Owner owner, AttributeMapping a, String in, Set<String> asked) {
        Object value = owner.get(a);
        if (!flushed || value == null) return;
        Owner parts =
                new Owner(a.asEmbeddedAttributeMapping().getEmbeddableTypeDescriptor(), value, null, owner.noted(a));
        boolean[] empty = {true};
        parts.type.forEachAttributeMapping((AttributeMapping part) -> {
            String path = in + a.getAttributeName() + ".";
            if (part.isEmbeddedAttributeMapping()) value(parts, part, path, asked);
            else if (!part.isPluralAttributeMapping()) column(parts, part, path, asked);
            empty[0] &= parts.get(part) == null;
        });
        if (empty[0]) owner.set(a, null);
    }

    /** The row that is the entity's to read alone, beside the field that holds its key: {@code card} beside cardId. */
    @SuppressWarnings("ReferenceEquality") // the attribute itself
    private void reference(Owner owner, ToOneAttributeMapping a) {
        SelectableMapping column = single(a);
        Object named = owner.get(a);
        boolean theirs = a.getSideNature() == ForeignKeyDescriptor.Nature.TARGET;
        if (column == null || theirs || column.isInsertable() || column.isUpdateable()) {
            // A row held as one of the entity's own.
            if (named != null && Hibernate.isInitialized(named) && !isManyToOne(a)) settle(Hibernate.unproxy(named));
            return;
        }
        AttributeMapping[] key = new AttributeMapping[1];
        owner.type.forEachAttributeMapping((AttributeMapping other) -> {
            SelectableMapping its = other.isPluralAttributeMapping() || other == a ? null : single(other);
            if (its != null && its.getSelectionExpression().equals(column.getSelectionExpression())) key[0] = other;
        });
        if (key[0] == null) return;
        Object id = owner.get(key[0]);
        if (Objects.equals(id, keyOf(named))) return;
        owner.set(a, id == null ? null : rowOf(a, id));
    }

    /**
     * What a read has there: a proxy for a lazy reference, the row for another, or none where its filter hides it. A lazy one
     * is the row too where Hibernate makes no proxy of the class (a final one; in Kotlin one with a final property).
     */
    private Object rowOf(ToOneAttributeMapping a, Object id) {
        EntityMappingType target = a.getEntityMappingType();
        Class<?> type = target.getMappedJavaType().getJavaTypeClass();
        boolean lazy = a.getMappedFetchOptions().getTiming() == FetchTiming.DELAYED
                && target.getEntityPersister().hasProxy();
        return lazy ? em.getReference(type, id) : em.find(type, id);
    }

    private Object keyOf(Object named) {
        if (named == null) return null;
        return named instanceof HibernateProxy proxy
                ? proxy.getHibernateLazyInitializer().getInternalIdentifier()
                : session.getContextEntityIdentifier(named);
    }

    private static boolean isManyToOne(ToOneAttributeMapping a) {
        return a.getCardinality() == ToOneAttributeMapping.Cardinality.MANY_TO_ONE;
    }

    /** The members written with the row; the list of a new row that was given none is empty, not absent. */
    private void members(Owner owner, AttributeMapping a) {
        CollectionPersister list = a.asPluralAttributeMapping().getCollectionDescriptor();
        Object members = owner.get(a);
        if (members == null) {
            if (flushed && list.isInverse()) owner.set(a, none(list));
        } else if (list.isOneToMany() && Hibernate.isInitialized(members) && members instanceof Collection<?> rows) {
            for (Object row : rows) if (row != null) settle(Hibernate.unproxy(row));
        }
    }

    private static Object none(CollectionPersister list) {
        CollectionSemantics<?, ?> semantics = list.getCollectionSemantics();
        return semantics.instantiateRaw(0, list);
    }

    /** One statement for the rows of each entity; a row its filter hides by now is in none, and stays as it is. */
    private void askForWhatIsComputed() {
        Map<EntityPersister, List<Object>> byType = new LinkedHashMap<>();
        computed.forEach((row, asked) -> {
            if (!asked.isEmpty())
                byType.computeIfAbsent(entryOf(row).getPersister(), t -> new ArrayList<>())
                        .add(row);
        });
        byType.forEach((type, rows) -> {
            Set<String> asked = new LinkedHashSet<>();
            for (Object row : rows) asked.addAll(computed.get(row));
            StringBuilder select = new StringBuilder("select r");
            for (String path : asked) select.append(", r.").append(path);
            Query query = em.createQuery(select + " from " + type.getEntityName() + " r where r in (:rows)")
                    .setParameter("rows", rows)
                    .setFlushMode(FlushModeType.COMMIT);
            for (Object found : query.getResultList()) {
                Object[] values = (Object[]) found;
                Owner owner = new Owner(type, values[0], entryOf(values[0]).getLoadedState(), null);
                int i = 1;
                for (String path : asked) put(owner, path, values[i++]);
            }
        });
    }

    private static void put(Owner owner, String path, Object value) {
        int dot = path.indexOf('.');
        String name = dot < 0 ? path : path.substring(0, dot);
        owner.type.forEachAttributeMapping((AttributeMapping a) -> {
            if (!a.getAttributeName().equals(name)) return;
            if (dot < 0) {
                owner.set(a, value);
                return;
            }
            Object held = owner.get(a);
            if (held == null) return;
            ManagedMappingType type = a.asEmbeddedAttributeMapping().getEmbeddableTypeDescriptor();
            put(new Owner(type, held, null, owner.noted(a)), path.substring(dot + 1), value);
        });
    }

    private EntityEntry entryOf(Object row) {
        return session.getPersistenceContext().getEntry(row);
    }

    /** The one column of the attribute, or null where it has several or none. */
    private static SelectableMapping single(AttributeMapping a) {
        List<SelectableMapping> columns = new ArrayList<>(1);
        a.forEachSelectable((i, column) -> columns.add(column));
        return columns.size() == 1 ? columns.get(0) : null;
    }

    /**
     * An entity or a value object, and what Hibernate has noted of it as stored - the values of an entity, a copy of a value
     * object: changed together, so that nothing here is a change to be written.
     */
    private static final class Owner {
        final ManagedMappingType type;
        final Object instance;
        final Object[] values;
        final Object copy;

        Owner(ManagedMappingType type, Object instance, Object[] values, Object copy) {
            this.type = type;
            this.instance = instance;
            this.values = values;
            this.copy = copy;
        }

        Object get(AttributeMapping a) {
            return a.getPropertyAccess().getGetter().get(instance);
        }

        /** What Hibernate has noted of the attribute, or null. */
        Object noted(AttributeMapping a) {
            if (values != null) return values[a.getStateArrayPosition()];
            return copy == null ? null : a.getPropertyAccess().getGetter().get(copy);
        }

        void set(AttributeMapping a, Object value) {
            a.getPropertyAccess().getSetter().set(instance, value);
            if (values != null) values[a.getStateArrayPosition()] = value;
            else if (copy != null) a.getPropertyAccess().getSetter().set(copy, value);
        }
    }
}
