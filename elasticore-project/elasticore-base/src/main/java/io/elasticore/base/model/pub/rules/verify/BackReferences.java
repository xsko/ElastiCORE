package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.SourceCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * A list of entities that does not say by which field they point back: {@code articles: List<Article>}, where Article has
 * {@code board: Board}. The 2.x generator took the first such field for its mappedBy; without one JPA keeps the pairs in a
 * table of its own, beside the column the articles already have.
 */
final class BackReferences {

    private static final String LIST = "onetomany";
    private static final String KEY = "mappedBy";

    private BackReferences() {}

    /** Writes the mappedBy into the model, as if the DSL had it; said once, unless the run writes no server. */
    static void apply(ECoreModel model, boolean say) {
        if (model == null || model.getEntityModels() == null) return;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            ModelComponentItems<Field> fields = entity.getItems();
            for (int j = 0; j < fields.size(); j++) apply(model, entity, fields.get(j), say);
        }
    }

    private static void apply(ECoreModel model, Entity entity, Field list, boolean say) {
        if (list.getTypeInfo() == null || !list.getTypeInfo().isList() || saysItself(list)) return;
        String type = list.getTypeInfo().getCoreItemType();
        Entity target = SpecFactory.globalEntity(type);
        if (target == null || target.getMetaInfo().hasMetaAnnotation("embeddable")) return;
        String name = entity.getIdentity().getName();
        List<String> back = new ArrayList<String>();
        for (Object each : target.getAllFieldListMap().getList()) {
            Field f = (Field) each;
            if (f.getTypeInfo() == null || f.getTypeInfo().isList() || holdsNoKey(f)) continue;
            if (name.equals(f.getTypeInfo().getCoreItemType())) back.add(f.getName());
        }
        if (back.isEmpty()) return;
        write(list, back.get(0));
        if (!say) return;
        SourceCode.dslWarnOnce(String.format(
                "[%s] %s.%s: %s points back by %s, and the list is read by it%s - write @OneToMany(mappedBy=\"%s\")."
                        + " 3.0 and the 3.1.0 candidates before rc6 kept the pairs in a table of their own; to keep that"
                        + " table, write @jpa:JoinTable on the list",
                model.getInternalDomainName(),
                name,
                list.getName(),
                type,
                back.get(0),
                back.size() == 1 ? "" : ", the first of " + String.join(", ", back),
                back.get(0)));
    }

    /** A relation written out, or one with a table or a column the DSL names. */
    private static boolean saysItself(Field list) {
        if (list.hasAnnotation("manytomany", "transient", "disable", "embedded")) return true;
        Annotation relation = list.getAnnotation(LIST);
        if (relation != null
                && relation.getProperties() != null
                && relation.getProperties().getProperty(KEY) != null) return true;
        for (String word : list.getAnnotationMap().keySet())
            if (word.matches("(?i)(jpa|entity):(.*\\.)?(JoinTable|JoinColumns?|OneToMany|ManyToMany|Transient)"))
                return true;
        return false;
    }

    private static boolean holdsNoKey(Field f) {
        Annotation one = f.getAnnotation("onetoone");
        return f.hasAnnotation("transient", "disable")
                || (one != null
                        && one.getProperties() != null
                        && one.getProperties().getProperty(KEY) != null);
    }

    private static void write(Field list, String by) {
        Map<String, Annotation> all = list.getAnnotationMap();
        Properties p = new Properties();
        Annotation written = all.get(LIST);
        if (written != null && written.getProperties() != null) p.putAll(written.getProperties());
        p.setProperty(KEY, by);
        all.put(LIST, Annotation.create(LIST, null, p));
    }
}
