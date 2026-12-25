package io.elasticore.base.model.pub.rules;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.pub.rules.verify.SpecFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Which table holds an entity's rows, as JPA decides it: its own, or - in a hierarchy of one table, which @rollup and
 * an @extend of an entity that is no frame make - that of the entity the hierarchy starts with. What describes the
 * tables outside the code (the Ossie export, schema.yml) asks here, as the DDL reads it off the generated classes.
 */
public final class EntityTable {

    private EntityTable() {}

    /** The entity whose table holds this one's rows: itself, unless its hierarchy is kept in one table. */
    public static Entity of(Entity entity, ECoreModel model, ECoreModelContext ctx) {
        // A value object has no table, and a document of MongoDB is no row: its collection is its own where it has a
        // repository.
        if (entity.getMetaInfo().hasMetaAnnotation("embeddable") || RulesConfig.mongo(model.getConfig("mode", "jpa")))
            return entity;
        Entity root = root(entity, model, ctx);
        return strategy(root).equals("SINGLE_TABLE") ? root : entity;
    }

    /** The topmost entity of its hierarchy; itself when it has none above it. */
    public static Entity root(Entity entity, ECoreModel model, ECoreModelContext ctx) {
        Entity root = entity;
        for (Entity above : above(entity, model, ctx)) if (!isFrame(above)) root = above;
        return root;
    }

    /** What it extends (@extend, or the target of a @rollup without a key of its own), the nearest first. */
    public static List<Entity> above(Entity entity, ECoreModel model, ECoreModelContext ctx) {
        List<Entity> above = new ArrayList<Entity>();
        Entity at = entity;
        // A @rollup of its own name would go round for ever.
        while (at != null && !above.contains(at)) {
            if (!at.equals(entity)) above.add(at);
            String parent = SpecFactory.parentOf(at, model);
            at = parent == null || parent.isEmpty() ? null : ctx.findModelComponent(parent, Entity.class);
            if (entity.equals(at)) break;
        }
        return above;
    }

    /** A plain @abstract: a frame with no table, whose columns are in the table of what extends it. */
    public static boolean isFrame(Entity entity) {
        String kind = entity.getMetaInfo().getMetaAnnotationValue("abstract");
        return entity.getMetaInfo().hasMetaAnnotation("abstract")
                && !(kind != null && "entity".equalsIgnoreCase(kind.trim()));
    }

    /** How the hierarchy an entity starts is kept, by its @jpa:Inheritance; one table where it says nothing. */
    public static String strategy(Entity root) {
        Map<String, Annotation> meta = root.getMetaInfo().getMetaAnnotationMap();
        if (meta != null) {
            for (Map.Entry<String, Annotation> en : meta.entrySet()) {
                if (!en.getKey().contains("jpa:")) continue;
                for (String strategy : new String[] {"JOINED", "TABLE_PER_CLASS"}) {
                    if (String.valueOf(en.getValue()).contains(strategy)) return strategy;
                }
            }
        }
        return "SINGLE_TABLE";
    }
}
