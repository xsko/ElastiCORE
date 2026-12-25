package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.base.RuleText;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * A field a value object (@embeddable) has in the row that embeds it: one of its own, one it inherits (@extend) or
 * one of a value object inside it - with the path JPA reaches it by, and what stands before its column.
 *
 * <p>One reading for whoever names such a column - the JPA overrides, the naming dictionary, the semantic model - so
 * that none of them leaves out what another one writes.
 */
public final class ValuePart {

    /** The path in the value: {@code city}, or {@code geo.lat} for a field of the value inside it. */
    public final String path;

    public final Field field;

    /** The fields that hold the values inside, on the way to the field: {@code geo} for {@code geo.lat}. */
    public final List<Field> through;

    /** The class that declares the field: the value object, or one it extends. */
    public final String declaredBy;

    private ValuePart(Field field, Deque<Field> through, String declaredBy) {
        this.field = field;
        this.declaredBy = declaredBy;
        this.through = Collections.unmodifiableList(new ArrayList<Field>(through));
        StringBuilder path = new StringBuilder();
        for (Field inside : through) path.append(inside.getName()).append('.');
        this.path = path.append(field.getName()).toString();
    }

    /** The field as the rules read it, for the entity that embeds the value. */
    public FieldSpec in(EntitySpec holder) {
        return new FieldSpec(field, holder);
    }

    /** The fields that hold the values inside, on the way to the field, as the rules read them. */
    public List<FieldSpec> throughIn(EntitySpec holder) {
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (Field inside : through) out.add(new FieldSpec(inside, holder));
        return out;
    }

    /**
     * The column of a value embedded with the prefix, null for none:{@code home_city}, and {@code home_pos_lat} for a
     * field of {@code geo: Geo @embedded(pos)} inside. Null when no prefix stands before it, neither the one given nor
     * one of a value inside: the column is the field's own.
     */
    public String prefixed(String prefix) {
        StringBuilder before = new StringBuilder();
        if (prefix != null && !prefix.isEmpty()) before.append(prefix).append('_');
        for (Field inside : through) {
            String own = inside.getAnnotationValue(EntityAnnotation.EMBEDDED_PREFIX);
            if (own != null && !own.trim().isEmpty()) before.append(own.trim()).append('_');
        }
        return before.length() == 0
                ? null
                : before.append(field.getEmbeddedColumn()).toString();
    }

    /** Whether the row has the field: neither it nor a value on the way to it is @transient. */
    public boolean stored() {
        for (Field inside : through) if (inside.hasAnnotation(FieldSpec.TRANSIENT)) return false;
        return !field.hasAnnotation(FieldSpec.TRANSIENT);
    }

    /** The fields the row has of a value object; {@code entities} finds an entity by name. */
    public static List<ValuePart> of(Entity value, Function<String, Entity> entities) {
        return stored(all(value, entities));
    }

    static List<ValuePart> stored(List<ValuePart> parts) {
        List<ValuePart> out = new ArrayList<ValuePart>();
        for (ValuePart part : parts) if (part.stored()) out.add(part);
        return out;
    }

    /** The fields of a value object, its own first and in the order it declares them, those no row has included. */
    public static List<ValuePart> all(Entity value, Function<String, Entity> entities) {
        List<ValuePart> out = new ArrayList<ValuePart>();
        add(out, value, entities, new ArrayDeque<Field>(), new HashSet<String>());
        return out;
    }

    private static String declaring(Entity value, Field f, Function<String, Entity> entities) {
        Set<String> seen = new HashSet<String>();
        for (Entity x = value; x != null && seen.add(x.getIdentity().getName()); ) {
            for (int i = 0; i < x.getItems().size(); i++) {
                if (x.getItems().get(i).getName().equals(f.getName()))
                    return x.getIdentity().getName();
            }
            String above = RuleText.simpleModelName(x.getMetaInfo().getMetaAnnotationValue("extend"));
            x = above == null ? null : entities.apply(above);
        }
        return value.getIdentity().getName();
    }

    private static void add(
            List<ValuePart> out,
            Entity value,
            Function<String, Entity> entities,
            Deque<Field> through,
            Set<String> around) {
        String name = value.getIdentity().getName();
        // A value inside itself has no end; JPA refuses it.
        if (!around.add(name)) return;
        ListMap<String, Field> fields = value.getAllFieldListMap();
        for (Field f : fields == null ? Collections.<Field>emptyList() : fields.getList()) {
            Entity inner = f.getTypeInfo() == null
                            || f.getTypeInfo().isList()
                            || f.getTypeInfo().isBaseType()
                    ? null
                    : entities.apply(f.getTypeInfo().getCoreItemType());
            if (inner == null || !inner.getMetaInfo().hasMetaAnnotation("embeddable")) {
                out.add(new ValuePart(f, through, declaring(value, f, entities)));
                continue;
            }
            through.addLast(f);
            add(out, inner, entities, through, around);
            through.removeLast();
        }
        around.remove(name);
    }
}
