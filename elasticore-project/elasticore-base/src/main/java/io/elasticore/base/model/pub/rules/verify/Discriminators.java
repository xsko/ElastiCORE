package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.base.JpaEntityAnnotationRules;
import io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** What a build says of the discriminators a root with a behaviour class has by @jpa: (JpaEntityAnnotationRules). */
final class Discriminators {

    private Discriminators() {}

    /**
     * Says of a root with a behaviour class that a discriminator the DSL gives it by @jpa: is not read, or - once, where it
     * goes to the class JPA reads in this run - what the rows made before need (JpaEntityAnnotationRules). The second is
     * told by the files as they are before this run writes one: the superclass with the line, and a class that extends
     * its entity.
     *
     * @param onDisk the text of a class of the entities' package, or null where it is not there
     * @return what the rows need, for the run's notes
     */
    static List<String> said(ECoreModel model, Function<String, String> onDisk) {
        List<String> out = new ArrayList<String>();
        if (model.getNamespace("entity") == null || !saysDiscriminator(model)) return out;
        List<EntitySpec> specs = new ArrayList<EntitySpec>();
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            specs.add(SpecFactory.fromEntity(all.get(i), model, model.getInternalDomainName()));
        }
        for (EntitySpec root : specs) {
            if (!DddBehaviorRules.splits(root) || root.entityAbove() != null) continue;
            List<EntitySpec> below = new ArrayList<EntitySpec>();
            boolean there = false;
            boolean stood = false;
            for (EntitySpec e : specs) {
                boolean extending = root.getName().equals(rootAbove(e));
                if (!extending && e != root) continue;
                if (extending) below.add(e);
                there |= extending && onDisk.apply(e.getName()) != null;
                String superclass = onDisk.apply(DddBehaviorRules.baseName(e));
                stood |= superclass != null && superclass.contains("@Discriminator");
            }
            String warning = JpaEntityAnnotationRules.discriminatorsNotRead(root, below);
            if (warning != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(warning);
            String superclass = onDisk.apply(DddBehaviorRules.baseName(root));
            String rows = !there || !stood || superclass == null
                    ? null
                    : JpaEntityAnnotationRules.rowsToldApartAnew(root, superclass, below);
            if (rows == null) continue;
            io.elasticore.base.util.ConsoleLog.printWarn(rows);
            out.add(rows);
        }
        return out;
    }

    /** Whether an entity of the domain says @jpa:DiscriminatorColumn or @jpa:DiscriminatorValue. */
    private static boolean saysDiscriminator(ECoreModel model) {
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            java.util.Map<String, io.elasticore.base.model.core.Annotation> meta =
                    all.get(i).getMetaInfo().getMetaAnnotationMap();
            if (meta == null) continue;
            for (String name : meta.keySet()) {
                if (name.toLowerCase(java.util.Locale.ROOT).contains(":discriminator")) return true;
            }
        }
        return false;
    }

    /** The entity at the top of those with rows of their own above one, or null for none. */
    private static String rootAbove(EntitySpec e) {
        String root = null;
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (String above = e.entityAbove(); above != null && seen.add(above); above = e.entityAbove(above))
            root = above;
        return root;
    }
}
