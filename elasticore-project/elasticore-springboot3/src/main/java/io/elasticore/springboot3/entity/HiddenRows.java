package io.elasticore.springboot3.entity;

import io.elasticore.springboot3.domain.Lookup;
import io.elasticore.springboot3.validation.InvariantViolationException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.Query;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.IdentifiableType;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.PluralAttribute;
import jakarta.persistence.metamodel.SingularAttribute;
import jakarta.persistence.metamodel.Type;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import org.hibernate.Hibernate;
import org.hibernate.ObjectNotFoundException;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.proxy.HibernateProxy;
import org.hibernate.type.CollectionType;
import org.hibernate.type.CompositeType;
import org.hibernate.type.EntityType;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.PropertyAccessorFactory;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

/**
 * What the generated JPA code does with a row that names a row its entity's filter hides
 * ({@code @jpa:SQLRestriction} in the model): a loan whose card is withdrawn.
 *
 * Hibernate reads no row for the card then, and throws where the loan's reference to it is opened. One such loan took
 * a whole page of a search down, and a change of anything else in it was refused. The loan is answered with the key
 * and without the card instead, and it may be saved again: what it names was right when it was written. A card it does
 * not name yet has to be one that is read.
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

    /**
     * The key of the row an entity names, by a reference that is null where that row is hidden: the entity has kept it
     * (HiddenKeys).
     *
     * @param field the field of the key, {@code cardId}
     */
    @SuppressWarnings("unchecked")
    public static <T, K> K keyOf(
            Object holder, String reference, String field, T named, Function<? super T, ? extends K> key) {
        if (named == null) return (K) HiddenKeys.of(holder, reference, field);
        if (!(named instanceof HibernateProxy)) return key.apply(named);
        Object whole = keyOf(named, k -> null);
        if (whole == null || BeanUtils.isSimpleValueType(whole.getClass()) || whole instanceof Enum<?>) {
            return (K) whole;
        }
        // A key that is a relation: its identifier is the row's own instance, its key reached field by field.
        Object value = whole;
        for (String part : field.split(java.util.regex.Pattern.quote(String.valueOf(HiddenKeys.MARK)), -1)) {
            if (value == null) return null;
            value = (value instanceof HibernateProxy
                            ? PropertyAccessorFactory.forBeanPropertyAccess(value)
                            : PropertyAccessorFactory.forDirectFieldAccess(value))
                    .getPropertyValue(part);
        }
        return (K) value;
    }

    /** The field of the key of the row a reference names that finds none; null where the row is read. */
    static Object keyIfHidden(Object named, String field) {
        return named instanceof HibernateProxy && hidden(named) ? keyOf(null, "", field, named, r -> null) : null;
    }

    /**
     * The value object a request sends, for the row that has one: with the keys of the hidden rows that one names, since
     * no answer has shown them. A reference the request names is as it says.
     */
    public static <T> T carried(Object stored, T sent) {
        HiddenKeys.carry(stored, sent, null);
        return sent;
    }

    /** The same value with one of its fields replaced: that one is as given, a hidden row it named before is gone. */
    public static <T> T replaced(Object value, T with, String field) {
        HiddenKeys.carry(value, with, field);
        return with;
    }

    /**
     * The copy of a value object for an answer: a reference in it that finds no row says none. Read before, any other
     * has its row (Copies).
     *
     * @param paths the values in it that hold some, as for the copy: {@code geo}
     */
    public static <T> T shown(T copy, String... paths) {
        shown(copy, "", List.of(paths));
        return copy;
    }

    private static void shown(Object value, String at, List<String> paths) {
        if (value instanceof Collection<?> items) for (Object item : items) shown(item, at, paths);
        if (value == null || value instanceof Collection<?>) return;
        ReflectionUtils.doWithFields(
                value.getClass(),
                f -> {
                    ReflectionUtils.makeAccessible(f);
                    Object has = f.get(value);
                    if (has instanceof HibernateProxy && hidden(has)) f.set(value, null);
                    else if (paths.contains(at + f.getName())) shown(has, at + f.getName() + ".", paths);
                },
                f -> !Modifier.isStatic(f.getModifiers()));
    }

    /** Takes a reference away whose row is hidden, and which says so already: the column is written as none. */
    public static void none(EntityManager em, Object holder, String reference) {
        HiddenKeys.drop(em, holder, reference);
    }

    /**
     * The row a request names by its key, for the row that refers to it.
     *
     * @param holder the row that refers to it, new or stored, or a value object of one
     * @param path from the holder to the key: {@code card.cardId}
     * @param code the refusal of a row that is not there, which the API answers with 404
     */
    public static <T> T named(EntityManager em, Class<T> type, Object id, Object holder, String path, String code) {
        // The hidden row it names already: the reference says none, as it was read, and its key stays.
        int dot = path.lastIndexOf('.');
        String reference = path.substring(0, dot);
        String field = path.substring(dot + 1);
        if (id != null && id.equals(HiddenKeys.of(holder, reference, field))) return null;
        T row = em.find(type, id);
        if (row != null) return row;
        // The one it has: a value object is no row whose column could be asked for it.
        Object held = PropertyAccessorFactory.forDirectFieldAccess(Hibernate.unproxy(holder))
                .getPropertyValue(reference);
        if (held instanceof HibernateProxy proxy
                && proxy.getHibernateLazyInitializer().getInternalIdentifier().equals(id)) return type.cast(held);
        if (stored(em, holder, path, id)) return em.getReference(type, id);
        // An entry a request sends for a list of values is new, and is one the list has.
        if (HiddenKeys.inAList(em, holder, reference, List.of(field), Collections.singletonList(id))) return null;
        throw new InvariantViolationException(
                code, type.getSimpleName() + " " + id + " does not exist", String.valueOf(id));
    }

    /**
     * Whether the holder names this row already, one with a key of several fields: a request may send the key again, though
     * the row is hidden by now.
     *
     * @param holder the row that refers to it, or a value object of one
     * @param key each field of the key and its value: {@code "area", "N", "no", 1}
     */
    public static boolean names(EntityManager em, Object holder, String reference, Object... key) {
        Object row = Hibernate.unproxy(holder);
        Object held = PropertyAccessorFactory.forDirectFieldAccess(row).getPropertyValue(reference);
        List<String> fields = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        boolean same = true;
        for (int i = 0; i < key.length; i += 2) {
            String field = (String) key[i];
            fields.add(field);
            values.add(key[i + 1]);
            Object has = keyOf(row, reference, field, held, r -> PropertyAccessorFactory.forDirectFieldAccess(r)
                    .getPropertyValue(field));
            same &= key[i + 1] != null && key[i + 1].equals(has);
        }
        return same || (held == null && HiddenKeys.inAList(em, row, reference, fields, values));
    }

    private static String nameOf(Object row) {
        return Hibernate.getClass(row).getName();
    }

    /** The EntityManager as the domain asks it, which also knows what a row is stored with. */
    public static Lookup lookup(EntityManager em) {
        return new Lookup() {
            @Override
            public Object find(Class<?> type, Object id) {
                return em.find(type, id);
            }

            @Override
            public boolean stored(Object row, String field, Object value) {
                return HiddenRows.stored(em, row, field, value);
            }
        };
    }

    /**
     * The key a request gives a field of the holder's own a reference is joined on: of a row that is there, or the one the
     * holder has.
     *
     * @param holder the entity or value object, not written yet
     * @param code the message code of a row that is not there
     */
    public static <K> K existing(EntityManager em, Class<?> type, K id, Object holder, String field, String code) {
        if (em == null || id == null) return id;
        Object row = Hibernate.unproxy(holder);
        if (id.equals(PropertyAccessorFactory.forDirectFieldAccess(row).getPropertyValue(field))
                || em.find(type, id) != null
                || stored(em, row, field, id)
                || HiddenKeys.inAListByField(em, row, field, id)) return id;
        throw new InvariantViolationException(
                code, type.getSimpleName() + " " + id + " does not exist", String.valueOf(id));
    }

    /**
     * The query that counts the row where the path from it has the value: a list of values on the way is joined. The key
     * of a reference is asked of the reference's own column. Hibernate 7.4 reads card.cardId from the card's row, and
     * finds none where that is hidden.
     */
    private static String asked(SessionImplementor session, Class<?> entity, String path, Object value) {
        ManagedType<?> type = session.getMetamodel().managedType(entity);
        org.hibernate.type.Type mapped = null;
        String from = entity.getName() + " r";
        String way = "r";
        String asked = "r";
        for (String name : path.split("\\.", -1)) {
            Attribute<?, ?> at = type == null ? null : type.getAttribute(name);
            boolean column = isKeyByColumn(mapped, type, at, value);
            mapped = way.equals("r")
                    ? typeOf(session.getFactory().getMappingMetamodel().getEntityDescriptor(entity), name)
                    : partOf(mapped, name);
            asked = column ? "fk(" + way + ")" : way + "." + name;
            way += "." + name;
            Type<?> next = at instanceof SingularAttribute<?, ?> one ? one.getType() : null;
            if (at instanceof PluralAttribute<?, ?, ?> many) {
                from += " join " + way + " e";
                way = "e";
                asked = way;
                next = many.getElementType();
                if (mapped instanceof CollectionType list) mapped = list.getElementType(session.getFactory());
            }
            type = next instanceof ManagedType<?> inner ? inner : null;
        }
        return "select count(r) from " + from + " where r = :row and " + asked + " = :value";
    }

    /** Whether the attribute is the whole key of the row a reference names by it: the reference's column has it then. */
    private static boolean isKeyByColumn(
            org.hibernate.type.Type reference, ManagedType<?> type, Attribute<?, ?> at, Object value) {
        return reference instanceof EntityType named
                && named.isReferenceToPrimaryKey()
                && type instanceof IdentifiableType<?> row
                && row.hasSingleIdAttribute()
                && at instanceof SingularAttribute<?, ?> id
                && id.isId()
                && id.getPersistentAttributeType() == Attribute.PersistentAttributeType.BASIC
                && ClassUtils.isAssignableValue(id.getJavaType(), value);
    }

    private static org.hibernate.type.Type typeOf(EntityPersister entity, String name) {
        int at = List.of(entity.getPropertyNames()).indexOf(name);
        // The key of the row itself is no property.
        return at < 0 ? null : entity.getPropertyTypes()[at];
    }

    private static org.hibernate.type.Type partOf(org.hibernate.type.Type value, String name) {
        return value instanceof CompositeType parts ? parts.getSubtypes()[parts.getPropertyIndex(name)] : null;
    }

    /** Read from the column: a reference Hibernate has loaded as none does not know its key any more. */
    private static boolean stored(EntityManager em, Object row, String path, Object value) {
        SessionImplementor session = value == null ? null : em.unwrap(SessionImplementor.class);
        if (session == null || session.getPersistenceContext().getEntry(Hibernate.unproxy(row)) == null) return false;
        Object rows = em.createQuery(asked(session, Hibernate.getClass(row), path, value))
                .setParameter("row", row)
                .setParameter("value", value)
                // The row is half changed: it is not written to be asked.
                .setFlushMode(FlushModeType.COMMIT)
                .getSingleResult();
        return ((Number) rows).longValue() > 0;
    }
}
