package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.ValueReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Finds the references in the value objects of an entity, whose rows have to be there when it is saved.
 *
 * <p>Not one that is written with the entity ({@code cascade}, which a @ManyToOne does not read), nor one the other side
 * writes ({@code mappedBy}). One joined on a field of the value ({@code @joinBy}) is there by that field, over JPA. A
 * store without an EntityManager finds a row of another aggregate of the same
 * domain, by a key of one field, as it does for a reference of the entity itself ({@link IdReferences}).
 */
final class ValueReferences {

    private static final int DEPTH = 5;

    private final ECoreModel model;
    private final boolean jpa;
    private final List<ValueReference> found = new ArrayList<ValueReference>();

    private ValueReferences(ECoreModel model) {
        this.model = model;
        this.jpa = RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa")) == RulesConfig.Persistence.JPA;
    }

    /** Those the entity's field holds: none where it is no value object. */
    static List<ValueReference> of(Field f, ECoreModel model) {
        ValueReferences references = new ValueReferences(model);
        references.read(f, new ArrayList<ValueReference.Step>(), null);
        return references.found;
    }

    /** The entity's own reference to one row, held as an object and not written with the entity; or null. */
    static ValueReference ofRow(Field f, ECoreModel model) {
        if (f.getTypeInfo() == null
                || f.getTypeInfo().isBaseType()
                || f.getTypeInfo().isList()) return null;
        if (f.isPrimaryKey()
                || f.hasAnnotation("pk", "embedded", "transient", "joinby", "joinfield")
                || writtenElsewhere(f)) return null;
        Entity type = SpecFactory.globalEntity(f.getTypeInfo().getCoreItemType());
        if (type == null || type.getMetaInfo().hasMetaAnnotation("embeddable")) return null;
        ValueReferences references = new ValueReferences(model);
        references.refer(f, type, new ArrayList<ValueReference.Step>(), null);
        return references.found.isEmpty() ? null : references.found.get(0);
    }

    private void read(Field f, List<ValueReference.Step> way, Entity holder) {
        if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType() || f.hasAnnotation("transient")) return;
        Entity type = SpecFactory.globalEntity(f.getTypeInfo().getCoreItemType());
        if (type == null) return;
        if (!type.getMetaInfo().hasMetaAnnotation("embeddable")) {
            if (!way.isEmpty() && !writtenElsewhere(f)) refer(f, type, way, holder);
            return;
        }
        if (way.size() == DEPTH) return;
        List<ValueReference.Step> on = new ArrayList<ValueReference.Step>(way);
        on.add(new ValueReference.Step(
                f.getName(), className(type), f.getTypeInfo().isList()));
        for (Field part : SpecFactory.fieldsOf(type)) read(part, on, type);
    }

    private void refer(Field f, Entity row, List<ValueReference.Step> way, Entity holder) {
        List<String> keys = new ArrayList<String>();
        for (Field key : SpecFactory.fieldsOf(row)) {
            if (!key.isPrimaryKey() && !key.hasAnnotation("pk")) continue;
            // A key that is a relation is in no answer, and the reference is refused for it (ReferenceInValue).
            if (SpecFactory.globalEntity(key.getTypeInfo().getCoreItemType()) != null) return;
            keys.add(key.getName());
        }
        String keyClass = SpecFactory.keyClassNamed(row);
        if (keys.isEmpty() || (keys.size() > 1 && keyClass == null)) return;
        String name = row.getIdentity().getName();
        if (!jpa
                && (keys.size() > 1
                        || model.getEntityModels().findByName(name) == null
                        || SpecFactory.aggregateOfModel(name, model) != null)) return;
        ValueReference reference = new ValueReference(way, f.getName(), className(row), keys, keyClass);
        if (!f.hasAnnotation("joinby", "joinfield")) {
            found.add(reference);
            return;
        }
        Field held = null;
        Field key = null;
        for (Field part : SpecFactory.fieldsOf(holder)) {
            if (part.getName().equals(f.getAnnotationValue("joinby", "joinfield"))) held = part;
        }
        for (Field part : SpecFactory.fieldsOf(row)) if (part.getName().equals(keys.get(0))) key = part;
        if (!jpa || held == null || keys.size() > 1 || !IdReferences.sameType(key, held)) return;
        found.add(reference.heldBy(held.getName()));
    }

    private static boolean writtenElsewhere(Field f) {
        if (SpecFactory.cascades(f) && !CascadeToOne.unread(f)) return true;
        for (String relation : new String[] {"onetomany", "manytomany", "onetoone"}) {
            if (!SpecFactory.property(f, relation, "mappedBy").trim().isEmpty()) return true;
        }
        if (f.getAnnotationMap() == null) return false;
        for (Map.Entry<String, Annotation> said : f.getAnnotationMap().entrySet()) {
            String line = String.valueOf(said.getValue());
            if (said.getKey().contains("jpa:") && (line.contains("cascade") || line.contains("mappedBy"))) return true;
        }
        return false;
    }

    private static String className(Entity entity) {
        String name = entity.getIdentity().getName();
        ECoreModel its = SpecFactory.modelOf(name);
        String in = its == null ? null : its.getNamespace("entity");
        return in == null || in.isEmpty() ? name : in + "." + name;
    }
}
