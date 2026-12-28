package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.MetaInfo;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The words the domain-model rules read and layered does not: what a root promises (@invariant, @factory, @event), what
 * its methods alone change (@behavior), and what holds a relation together (@cascade on a @ManyToOne). The guides say "Not
 * in: layered"; the build says it too, once for each declaration, as it does of commands: and states:.
 */
final class LayeredWords {

    private static final String[] META = {"invariant", "factory", "event"};

    private LayeredWords() {}

    /** The warnings for a domain whose rules are layered's alone. */
    static List<String> unread(ECoreModel model, boolean jpa) {
        List<String> out = new ArrayList<String>();
        ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
        for (int i = 0; i < entities.size(); i++) {
            Entity entity = entities.get(i);
            List<String> words = new ArrayList<String>();
            for (String word : META) if (entity.getMetaInfo().hasMetaAnnotation(word)) words.add("@" + word);
            add(words, "@behavior", named(entity.getItems(), field -> field.hasAnnotation("behavior")));
            // The search DTO an entity gets leaves its relations out; one the model declares takes them.
            if (!searchDeclared(model, entity.getIdentity().getName())) {
                Map<String, List<String>> searched = new LinkedHashMap<String, List<String>>();
                ModelComponentItems<Field> fields = entity.getItems();
                for (int j = 0; fields != null && j < fields.size(); j++) {
                    Field field = fields.get(j);
                    if (!isToOne(model, field) || !isSearched(field)) continue;
                    String written = writtenSearch(field);
                    List<String> names = searched.get(written);
                    if (names == null) {
                        names = new ArrayList<String>();
                        searched.put(written, names);
                    }
                    names.add(field.getName());
                }
                for (Map.Entry<String, List<String>> each : searched.entrySet()) {
                    add(words, each.getKey(), each.getValue());
                }
            }
            add(
                    words,
                    "@cascade without @OneToOne",
                    named(
                            entity.getItems(),
                            field -> isToOne(model, field)
                                    && field.hasAnnotation(EntityAnnotation.CASCADE)
                                    && !field.hasAnnotation(EntityAnnotation.ONE_TO_ONE)));
            String name = entity.getIdentity().getName();
            // MyBatis and MongoDB say it of a row that has no service, or refuse it. A field of a parent is checked by
            // the service of what extends it; of a value object and of a member others say who may write it.
            boolean served =
                    entity.getMetaInfo().hasMetaAnnotation("expose", "service", "abstract", "embeddable", "aggregate")
                            || isExtended(model, name);
            List<String> guarded = served || !jpa
                    ? new ArrayList<String>()
                    : named(entity.getItems(), field -> "admin"
                            .equalsIgnoreCase(String.valueOf(field.getAnnotationValue("access"))
                                    .trim()));
            if (!guarded.isEmpty()) {
                out.add(String.format(
                        "[%s] %s.%s: @access(admin) is checked by the entity's service, and %s has none (@expose, @service)",
                        model.getInternalDomainName(), name, String.join(", ", guarded), name));
            }
            if (!words.isEmpty()) out.add(said(model, name, words));
            List<String> sizes = named(
                    entity.getItems(),
                    field -> isCollection(model, field)
                            && field.hasAnnotation("minsize", "maxsize")
                            && !field.hasAnnotation(EntityAnnotation.DTO_TYPE));
            if (!sizes.isEmpty()) {
                out.add(String.format(
                        "[%s] %s.%s: @minsize and @maxsize are checked in layered where a DTO carries the rows, as with"
                                + " @dtype(List<LineDTO>)",
                        model.getInternalDomainName(), name, String.join(", ", sizes)));
            }
        }
        ModelComponentItems<DataTransfer> dtos = model.getDataTransferModels().getItems();
        for (int i = 0; i < dtos.size(); i++) {
            DataTransfer dto = dtos.get(i);
            // One made from an entity's line has the entity's words.
            if (dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.AUTOGENERATED)) continue;
            List<String> words = new ArrayList<String>();
            add(words, "@compute", named(dto.getItems(), field -> field.hasAnnotation("compute")));
            add(
                    words,
                    "@behavior",
                    named(
                            dto.getItems(),
                            field -> field.hasAnnotation("behavior")
                                    && dto.getMetaInfo().hasMetaAnnotation("template")));
            if (!words.isEmpty()) out.add(said(model, dto.getIdentity().getName(), words));
        }
        return out;
    }

    /** Whether another entity, of this domain or one that has none of the name itself, extends it. */
    private static boolean isExtended(ECoreModel model, String name) {
        Entity entity = model.getEntityModels().findByName(name);
        for (String domain : BaseECoreModelContext.getContext().getAllDomainNames()) {
            ECoreModel each =
                    BaseECoreModelContext.getContext().getDomain(domain).getModel();
            ModelComponentItems<Entity> all = each == null || each.getEntityModels() == null
                    ? null
                    : each.getEntityModels().getItems();
            for (int i = 0; all != null && i < all.size(); i++) {
                String parent = all.get(i).getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXTEND);
                if (parent != null && entity.equals(BaseECoreModelContext.findFrom(domain, parent.trim()))) return true;
            }
        }
        return false;
    }

    private static String said(ECoreModel model, String name, List<String> words) {
        return String.format(
                "[%s] %s: %s %s read by architecture = 'ddd' and 'hexagonal' only",
                model.getInternalDomainName(), name, String.join(", ", words), words.size() == 1 ? "is" : "are");
    }

    private interface Test {
        boolean of(Field field);
    }

    private static List<String> named(ModelComponentItems<Field> fields, Test test) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; fields != null && i < fields.size(); i++) {
            if (test.of(fields.get(i))) out.add(fields.get(i).getName());
        }
        return out;
    }

    private static void add(List<String> words, String word, List<String> fields) {
        if (!fields.isEmpty()) words.add(word + " (" + String.join(", ", fields) + ")");
    }

    private static boolean isSearched(Field field) {
        // The loader gives each field of an entity with @dto a @searchable of its own (autosearch).
        return field.hasAnnotation(EntityAnnotation.SEARCH) && !field.hasAnnotation(EntityAnnotation.AUTOSEARCH);
    }

    /** The spelling of @search the field is written with: the canonical one the loader adds is left out. */
    private static String writtenSearch(Field field) {
        for (String word : EntityAnnotation.SEARCH) {
            if (!"search".equals(word) && field.hasAnnotation(word)) return "@" + word;
        }
        return "@search";
    }

    private static boolean searchDeclared(ECoreModel model, String entity) {
        if (model.getDataTransferModels() == null) return false;
        ModelComponentItems<DataTransfer> dtos = model.getDataTransferModels().getItems();
        for (int i = 0; i < dtos.size(); i++) {
            MetaInfo meta = dtos.get(i).getMetaInfo();
            if (meta.hasMetaAnnotation(EntityAnnotation.AUTOGENERATED)) continue;
            if (entity.equals(meta.getMetaAnnotationValue("searchable.entity"))
                    || entity.equals(meta.getMetaAnnotationValue("searchable"))) return true;
        }
        return false;
    }

    private static boolean isToOne(ECoreModel model, Field field) {
        return isEntity(model, field) && !field.getTypeInfo().isList();
    }

    private static boolean isCollection(ECoreModel model, Field field) {
        return isEntity(model, field) && field.getTypeInfo().isList();
    }

    private static boolean isEntity(ECoreModel model, Field field) {
        if (field.getTypeInfo() == null) return false;
        String type = field.getTypeInfo().isList()
                ? field.getTypeInfo().getTypeParameterName()
                : field.getTypeInfo().getBaseTypeName();
        Entity target = type == null ? null : model.getEntityModels().findByName(type);
        return target != null && !target.getMetaInfo().hasMetaAnnotation("embeddable");
    }
}
