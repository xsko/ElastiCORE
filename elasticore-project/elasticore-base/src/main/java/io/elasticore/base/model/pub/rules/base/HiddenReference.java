package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.ValuePart;
import io.elasticore.base.model.pub.rules.ddd.DddReferenceRules;
import io.elasticore.base.model.pub.rules.verify.SpecFactory;
import io.elasticore.base.util.StringUtils;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A to-one reference to an entity whose row filter may hide the row it names (the 3.0 code over JPA).
 *
 * Hibernate reads no row for it. Read with its holder the reference is null then, and the key that stands in the holder's
 * column is lost to the answer, and to an update that writes the column. So the holder, an entity or a value object, has
 * that column once more, read-only, as card$cardId: a name no model has, which the runtime keeps to the key of a hidden row (HiddenKeys). The
 * reference stays what it was, fetched as before, for code of the developer's that takes it for the row.
 *
 * A lazy reference knows its key itself (HiddenRows), but not where a search has fetched it: it has the attribute too. Another
 * aggregate's in ddd and hexagonal has none, its key is a field of the entity.
 */
public final class HiddenReference {

    /** Between the reference and the field of the key, as in the runtime's HiddenKeys. */
    private static final String MARK = "$";

    private HiddenReference() {}

    /** Whether the reference is lazy whatever its entity: by @fetch(LAZY), or as one of another aggregate. */
    static boolean isLazy(EntitySpec e, FieldSpec f) {
        return "LAZY".equalsIgnoreCase(f.dslValue("fetch"))
                || (SpecFactory.domainModel() && DddReferenceRules.crossesBoundary(e, f));
    }

    /** Whether the reference is a lazy one that may name a hidden row. */
    static boolean isLazyToHidden(EntitySpec e, FieldSpec f) {
        return f != null && e.mayBeHidden(f.coreItemType()) && isLazy(e, f);
    }

    /** Whether the entity has the key of the reference once more. */
    static boolean keepsItsKey(EntitySpec e, FieldSpec f) {
        return !keysOf(e, f).isEmpty();
    }

    /**
     * The fields of the key the entity, or value object, has once more for the reference; none for one that needs no such
     * attribute, none for one whose column is not the reference's own (@joinBy, the other side of a one-to-one, @join) or
     * which is part of the entity's key, and none where the key is a reference itself.
     */
    public static List<FieldSpec> keysOf(EntitySpec e, FieldSpec f) {
        return keysOf(e, f, isOfAValue(e));
    }

    /** The same of a reference the entity reaches in a value object of its. */
    private static List<FieldSpec> keysOf(EntitySpec e, FieldSpec f, boolean ofAValue) {
        if (f == null
                || !f.isEntityRef()
                || f.isList()
                || !e.mayBeHidden(f.coreItemType())
                // A lazy one too: a search that fetches it reads it with its holder.
                || (SpecFactory.domainModel() && !ofAValue && DddReferenceRules.crossesBoundary(e, f))
                || f.hasDslAny("manytomany", "embedded", "joinby", "joinfield", "join", "id", "pk")
                || JpaEntityAnnotationRules.inverseOneToOne(e, f) != null) return Collections.emptyList();
        for (String line : f.nativeAnnotationLines()) if (line.contains("Join")) return Collections.emptyList();
        List<FieldSpec> keys = MembersByKey.keyOf(e, f.coreItemType(), true);
        if (keys.isEmpty() && SpecFactory.domainModel()) keys = relationKeyToAnEnumeration(e, f.coreItemType());
        return keys;
    }

    /**
     * A row keyed by one relation to a row keyed by an enumeration: in ddd and hexagonal IdReferences keeps such a key
     * a relation, and its key class names it after the relation with the type of that key. The column of its key is the
     * join column of the relation, the relation's name and the key's column: seatKind on seat_kind.
     */
    private static List<FieldSpec> relationKeyToAnEnumeration(EntitySpec e, String type) {
        List<FieldSpec> key = MembersByKey.keyFields(e, type);
        if (key.size() != 1 || !key.get(0).isEntityRef() || key.get(0).isList()) return Collections.emptyList();
        FieldSpec relation = key.get(0);
        List<FieldSpec> target = MembersByKey.keyFields(e, relation.coreItemType());
        if (target.size() != 1 || target.get(0).isEntityRef() || target.get(0).isList()) return Collections.emptyList();
        FieldSpec pk = target.get(0);
        String name = relation.name() + MARK + pk.name();
        String column = StringUtils.camelToSnake(relation.name()) + "_" + columnOf(pk);
        Map<String, Annotation> named = new LinkedHashMap<String, Annotation>();
        named.put(Field.NAMED_COLUMN, Annotation.create(Field.NAMED_COLUMN, column));
        Field made = Field.builder()
                .name(name)
                .type(pk.typeName())
                .annotationMap(named)
                .build();
        made.getTypeInfo();
        return Collections.singletonList(e.specOf(made));
    }

    /** A value object, or a class one extends. */
    private static boolean isOfAValue(EntitySpec e) {
        return e.hasMeta("embeddable") || (e.hasMeta("abstract") && e.isAboveValue());
    }

    /** The same of a reference in a value object the entity, or another value, holds: the attributes as it reaches them. */
    static Map<String, FieldSpec> keysIn(EntitySpec e, ValuePart part) {
        Map<String, FieldSpec> out = new LinkedHashMap<String, FieldSpec>();
        FieldSpec f = part.in(e);
        String to = part.path.substring(0, part.path.length() - f.name().length());
        for (FieldSpec key : keysOf(e, f, true)) out.put(to + attribute(f, key), key);
        return out;
    }

    /**
     * Whether another field has the key of the reference: by @joinBy, or in ddd and hexagonal the one made for it (held
     * beside heldCardId). A lazy one too: Hibernate reads it with its holder where a search fetches it, and where it makes no
     * proxy of the class, in Kotlin of one with a reference of its own.
     */
    static boolean isHeldByAnother(EntitySpec e, FieldSpec f) {
        return f != null && f.hasDslAny("joinby", "joinfield") && e.mayBeHidden(f.coreItemType());
    }

    /** The reference to an entity with a row filter whose key the field holds (@joinBy), or null. */
    static FieldSpec heldBy(EntitySpec e, FieldSpec field) {
        for (FieldSpec f : e.allFields()) {
            if (!isHeldByAnother(e, f) || !field.name().equals(f.dslValueAny("joinby", "joinfield"))) continue;
            List<FieldSpec> key = MembersByKey.keyOf(e, f.coreItemType());
            if (key.size() == 1 && key.get(0).typeName().equals(field.typeName())) return f;
        }
        return null;
    }

    /**
     * Where a search reads the key of a row that may be hidden (@ref(card.cardId)): the holder's own attribute of that
     * column, card$cardId, or the field @joinBy names. Hibernate 7.4 (Spring Boot 4.2) reads card.cardId from the row
     * of the card, and finds no holder of a hidden one. Any other path is as given.
     *
     * @return the attribute of the entity, and the path from there: empty for the attribute itself
     */
    static String[] searched(EntitySpec e, String field, String child) {
        String[] asGiven = {field, child};
        if (child == null || child.isEmpty()) return asGiven;
        FieldSpec f = null;
        for (FieldSpec one : e.allFields()) if (field.equals(one.name())) f = one;
        if (f == null) return asGiven;
        // A value object is a reference to an entity too, as the spec says it.
        for (ValuePart part : e.allValueParts(f.coreItemType())) {
            if (!child.startsWith(part.path + ".")) continue;
            String rest = child.substring(part.path.length() + 1);
            for (Map.Entry<String, FieldSpec> key : keysIn(e, part).entrySet()) {
                if (isAt(key.getValue(), rest)) return new String[] {field, key.getKey()};
            }
        }
        if (!f.isEntityRef()) return asGiven;
        for (FieldSpec key : keysOf(e, f)) if (isAt(key, child)) return new String[] {attribute(f, key), ""};
        for (FieldSpec own : e.allFields()) {
            FieldSpec to = heldBy(e, own);
            if (to == null || !to.name().equals(field)) continue;
            List<FieldSpec> key = MembersByKey.keyOf(e, f.coreItemType());
            if (isAt(key.get(0), child)) return new String[] {own.name(), ""};
        }
        return asGiven;
    }

    /** Whether the path leads to the key: cardId, or seat.kind for seat$kind. */
    private static boolean isAt(FieldSpec key, String path) {
        return key.name().replace(MARK, ".").equals(path);
    }

    /**
     * Whether NOT NULL is said by the column of the key and not by the reference: Hibernate does not find a row whose
     * required reference names a hidden one.
     */
    public static boolean isSaidByItsKey(EntitySpec e, FieldSpec f) {
        return keepsItsKey(e, f) || isHeldByAnother(e, f);
    }

    /** The same of a reference in a value object. */
    static boolean isSaidByItsKeyInAValue(EntitySpec e, FieldSpec f) {
        return !keysOf(e, f, true).isEmpty() || isHeldByAnother(e, f);
    }

    /**
     * Whether the value object, or one in it, may name a hidden row: by any reference, since an eager one is given the proxy
     * a lazy one of the same row has made; or by one whose key the value keeps.
     */
    static boolean mayNameHidden(EntitySpec e, String value, boolean kept) {
        for (ValuePart part : e.allValueParts(value)) {
            FieldSpec f = part.in(e);
            if (!f.isEntityRef() || !e.mayBeHidden(f.coreItemType())) continue;
            if (!kept || !keysOf(e, f, true).isEmpty()) return true;
        }
        return false;
    }

    /**
     * Says that a value of ddd and hexagonal takes its row away where its required reference names a hidden one. The value
     * has no key beside it, so the mapping keeps NOT NULL: without it the row is read, and an update that changes a part
     * of the value writes none for the key. Not in a list, which is read apart from its row. One that has
     * the key says nothing.
     */
    static void sayUnreadable(EntitySpec e, FieldSpec holder, ValuePart part) {
        FieldSpec f = part.in(e);
        if (!SpecFactory.domainModel()
                || e.hasMeta("embeddable")
                || holder.isList()
                || !f.isEntityRef()
                || !f.required()
                || !e.mayBeHidden(f.coreItemType())
                || isSaidByItsKeyInAValue(e, f)) return;
        SourceCode.dslWarnOnce(String.format(
                "[%s] %s.%s: %s has a row filter, and the value object has no field for"
                        + " the key of a hidden one: a row whose value names it cannot be read, and a search page with"
                        + " such a row fails. Put the reference on the entity that holds the value.",
                e.domainClassName(), part.declaredBy, f.name(), f.coreItemType()));
    }

    /** card$cardId, whose name no field of a model has. */
    static String attribute(FieldSpec reference, FieldSpec key) {
        return reference.name() + MARK + key.name();
    }

    /**
     * The column of the reference, as Hibernate names it before the project's naming strategy is asked: that makes one
     * column of the two, whatever it is. Hibernate takes no column by two such names, so the reference says it as well
     * where the name it would give itself is another (saysItsColumn).
     */
    static String column(FieldSpec reference, FieldSpec key, boolean alone) {
        String named = alone ? reference.dslValueAny("column", "col", "db") : null;
        return named != null && !named.isEmpty() ? named : reference.name() + "_" + columnOf(key);
    }

    /**
     * Whether the place that holds the value says that column, and the value does not: from orm.xml Hibernate 7 (Spring
     * Boot 4) lets no entity name the column of its place where the value's mapping has a join-column.
     */
    static boolean isSaidByTheHolder(EntitySpec e) {
        return "xml".equalsIgnoreCase(e.config("mapping")) && RulesConfig.springBootMajor() >= 4;
    }

    /** The same of a reference in the value object itself, one inside it apart: that one's holder is a value. */
    static boolean isSaidByTheHolder(EntitySpec e, ValuePart part) {
        FieldSpec f = part.in(e);
        return part.path.equals(f.name())
                && f.isEntityRef()
                && saysItsColumn(f, keysOf(e, f, true))
                && isSaidByTheHolder(e);
    }

    /** The column of a key; an enumeration says none, and has its name. */
    static String columnOf(FieldSpec key) {
        return key.dbColumnName() == null ? key.name() : key.dbColumnName();
    }

    /** Whether the reference has to say its column: firstTag_tag_code, which Hibernate knows as first_tag_tag_code. */
    static boolean saysItsColumn(FieldSpec reference, List<FieldSpec> keys) {
        if (keys.isEmpty() || reference.dslValueAny("column", "col", "db") != null) return false;
        for (FieldSpec key : keys) {
            String column = column(reference, key, false);
            if (!column.equals(StringUtils.camelToSnake(column))) return true;
        }
        return false;
    }
}
