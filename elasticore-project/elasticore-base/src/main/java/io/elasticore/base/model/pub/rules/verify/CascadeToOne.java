package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.mongo.MongoDocs;
import java.util.Map;

/**
 * {@code @cascade}, or {@code @ManyToOne(cascade = ...)}, on a reference to one row: it counts on {@code @OneToOne} only. A row many refer to is a row of its
 * own, so on {@code @ManyToOne} a save goes on to nothing. The exception is a member of the entity's own aggregate,
 * which the ddd and hexagonal rules save with the row that holds it, whatever the relation says.
 */
final class CascadeToOne {

    private CascadeToOne() {}

    /** Whether the field has a cascade its relation does not read. */
    static boolean unread(Field f) {
        boolean said = f.hasAnnotation("cascade")
                || !SpecFactory.property(f, "manytoone", "cascade").trim().isEmpty();
        if (!said || f.getTypeInfo() == null || f.getTypeInfo().isList()) return false;
        if (f.hasAnnotation("onetoone", "manytomany", "embedded")) return false;
        if (f.getAnnotationMap() == null) return true;
        for (Map.Entry<String, Annotation> line : f.getAnnotationMap().entrySet()) {
            // @jpa:ManyToOne(cascade = ...) is written as it is, and read by JPA.
            if (line.getKey().contains("jpa:")
                    && String.valueOf(line.getValue()).matches("(?s).*(One|Many)To(One|Many)\\b.*")) return false;
        }
        return true;
    }

    /**
     * Whether the row is a member of the holder's aggregate, saved with it by the ddd and hexagonal rules. Not the root
     * itself, which a member points back at and a root of its own kind refers to.
     */
    static boolean member(String holder, String row, ECoreModel model) {
        String root = SpecFactory.aggregateOfModel(row, model);
        if (root == null) return false;
        String holders = SpecFactory.aggregateOfModel(holder, model);
        return root.equals(holders == null ? holder : holders);
    }

    /** Says of each such {@code @cascade} of the domain that nothing is saved by it. */
    static void sayUnread(ECoreModel model, boolean aggregates) {
        boolean mongo = RulesConfig.mongo(String.valueOf(model.getConfig("mode")));
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            if (entity.getItems() == null) continue;
            String name = entity.getIdentity().getName();
            boolean value = entity.getMetaInfo().hasMetaAnnotation("embeddable");
            ModelComponentItems<Field> fields = entity.getItems();
            for (int j = 0; j < fields.size(); j++) {
                Field f = fields.get(j);
                if (!unread(f) || f.getTypeInfo().isBaseType() || f.hasAnnotation("transient")) continue;
                Entity row = SpecFactory.globalEntity(f.getTypeInfo().getCoreItemType());
                if (row == null || row.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
                String type = row.getIdentity().getName();
                if (aggregates && !value && member(name, type, model)) continue;
                // A document keeps a row without a collection of its own inside itself.
                if (mongo && !MongoDocs.ownCollection(type)) continue;
                SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s: @cascade counts on @OneToOne only; on @ManyToOne nothing is cascaded: send the key of"
                                + " a stored row, or model it @OneToOne.",
                        model.getInternalDomainName(), name, f.getName()));
            }
        }
    }
}
