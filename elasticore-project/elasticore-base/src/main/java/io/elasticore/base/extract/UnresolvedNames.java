package io.elasticore.base.extract;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.ModelDomain;
import io.elasticore.base.model.DataModelComponent;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.MetaInfo;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.dto.DataTransferAnnotation;
import io.elasticore.base.model.dto.TemplateList;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.loader.DslKeys;
import io.elasticore.base.model.repo.Repository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The names a model writes that name nothing: "repository: Ordr:" beside the entity Order lost its queries without a
 * word, "@template(Ordr)" its fields. What a field's type, @extend and @searchable name is said by others.
 *
 * Once every domain is loaded, for the rule engine: the 2.x generator fails a build on any DSL warning. A name with a
 * dot or a domain in front (a.b.Order, shop:Order) is not looked up, as for a field's type.
 */
public final class UnresolvedNames {

    /** What IdReferences leaves of a @joinBy that names no field: not a word of the DSL. */
    private static final String MISSING_JOIN = "joinbymissing";

    /** The names of the entities of all domains, each with a domain that has it, and those of the DTOs. */
    private final Map<String, String> entities = new LinkedHashMap<String, String>();

    private final Set<String> dtos = new LinkedHashSet<String>();
    private final List<String> said = new ArrayList<String>();

    private UnresolvedNames() {}

    /**
     * The warnings, each naming the declaration it is about. Asked once the references are shaped: ddd and hexagonal hold
     * another root by its id, and customerId is a field there.
     */
    public static List<String> of(List<ECoreModelContext> contexts) {
        UnresolvedNames names = new UnresolvedNames();
        Map<String, ECoreModel> models = new LinkedHashMap<String, ECoreModel>();
        for (ECoreModelContext context : contexts) {
            String[] all = context.getInternalDomainNames();
            for (String name : all == null ? new String[0] : all) {
                ModelDomain domain = context.getDomain(name);
                if (domain != null && domain.getModel() != null) models.put(name, domain.getModel());
            }
        }
        for (Map.Entry<String, ECoreModel> e : models.entrySet()) names.register(e.getKey(), e.getValue());
        for (Map.Entry<String, ECoreModel> e : models.entrySet()) names.look(e.getKey(), e.getValue());
        return names.said;
    }

    private void register(String domain, ECoreModel model) {
        for (Entity e : listed(
                model.getEntityModels() == null ? null : model.getEntityModels().getItems())) {
            entities.put(e.getIdentity().getName(), domain);
        }
        for (DataTransfer d : listed(
                model.getDataTransferModels() == null
                        ? null
                        : model.getDataTransferModels().getItems())) {
            dtos.add(d.getIdentity().getName());
        }
    }

    /** The entity a domain means by a name: its own, else another's; null where that is none. */
    private static Entity entity(String domain, String name) {
        DataModelComponent found = name == null ? null : BaseECoreModelContext.findFrom(domain, name.trim());
        return found instanceof Entity ? (Entity) found : null;
    }

    private void look(String domain, ECoreModel model) {
        if (model.getRepositoryModels() != null) {
            for (Repository r : listed(model.getRepositoryModels().getItems())) repository(domain, model, r);
        }
        for (Entity e : listed(
                model.getEntityModels() == null ? null : model.getEntityModels().getItems())) {
            entity(domain, e);
        }
        for (DataTransfer d : listed(
                model.getDataTransferModels() == null
                        ? null
                        : model.getDataTransferModels().getItems())) {
            dto(domain, d);
        }
        for (EnumModel e : listed(
                model.getEnumModels() == null ? null : model.getEnumModels().getItems())) {
            for (String word : new String[] {"db", "json"}) {
                String field = e.getMetaInfo() == null ? null : e.getMetaInfo().getMetaAnnotationValue(word);
                if (isName(field)) field(domain, e.getIdentity().getName() + " @" + word + "(" + field + ")", e, field);
            }
        }
    }

    // ---- each kind ----------------------------------------------------------------------

    /** Queries are an entity's, of its own domain: a repository is written where its entity is. */
    private void repository(String domain, ECoreModel model, Repository repository) {
        if (repository.getItems() == null || repository.getItems().size() == 0) return;
        String name = repository.getIdentity().getName();
        if (model.getEntityModels() != null && model.getEntityModels().findByName(name) != null) return;
        if (entities.containsKey(name)) {
            say(
                    domain,
                    "repository " + name + ": " + name + " is an entity of " + entities.get(name)
                            + " - declare its queries there; these are written nowhere");
        } else if (dtos.contains(name)) {
            say(domain, name + ": methods: are read on an entity, not on a DTO; they are written nowhere");
        } else {
            say(
                    domain,
                    "repository " + name + ": no entity has the name" + meant(name, entities.keySet())
                            + "; its queries are written nowhere");
        }
    }

    private void entity(String domain, Entity entity) {
        String name = entity.getIdentity().getName();
        MetaInfo meta = entity.getMetaInfo();
        entityNamed(domain, name + " @aggregate(", meta.getMetaAnnotationValue("aggregate"));
        String parent = meta.getMetaAnnotationValue("rollup.entity");
        entityNamed(domain, name + " @rollup(entity=", parent == null ? null : parent);
        for (Field f : listed(entity.getItems())) {
            String at = name + "." + f.getName() + " ";
            if (f.hasAnnotation("disable")) continue;
            Entity target = target(domain, f);
            String mappedBy = property(f, "onetomany", "mappedBy");
            if (target != null && isName(mappedBy)) {
                field(domain, at + "@OneToMany(mappedBy=\"" + mappedBy + "\")", target, mappedBy);
            }
            // One that names no field is read as if it were not there by now (IdReferences.withoutMissingJoins).
            String joinBy = f.getAnnotationValue(MISSING_JOIN, "joinby", "joinfield");
            if (isName(joinBy)) field(domain, at + "@joinBy(" + joinBy + ")", entity, joinBy);
            if (f.hasAnnotation(MISSING_JOIN) && entity.getAllFieldListMap().containsKey(joinBy)) {
                say(
                        domain,
                        at + "@joinBy(" + joinBy + "): " + joinBy
                                + " is a relation or a list, and holds no key to join on"
                                + " - name a value field that does; without one the relation has a key column of its"
                                + " own");
            }
            for (String word : new String[] {"fk", "foreignkey"}) {
                String to = f.getAnnotationValue(word);
                if (to == null || to.indexOf(':') >= 0) continue;
                // @fk(Board.tenantId, boardFk): the second is the name of a key of several fields.
                String[] parts = to.split(",", 2)[0].trim().split("\\.", -1);
                String quoted = at + "@" + word + "(" + to.trim() + ")";
                Entity other = entity(domain, parts[0]);
                if (other == null) entityNamed(domain, quoted, parts[0], "");
                else if (parts.length == 2) field(domain, quoted, other, parts[1]);
            }
            path(domain, at, entity, f, "ref", EntityAnnotation.REFERENCE);
            path(domain, at, entity, f, "snapshot", new String[] {"snapshot"});
        }
    }

    /** The field at the end of @ref(customer.name): the relation at its start is another warning's. */
    private void path(String domain, String at, Entity entity, Field f, String word, String[] names) {
        String path = f.getAnnotationValue(names);
        if (path == null || path.indexOf('.') < 0) return;
        String[] parts = path.trim().split("\\.", -1);
        Entity here = entity;
        for (int i = 0; i < parts.length; i++) {
            Field step = (Field) here.getAllFieldListMap().get(parts[i]);
            if (step == null) {
                if (i > 0) field(domain, at + "@" + word + "(" + path.trim() + ")", here, parts[i]);
                return;
            }
            Entity next = target(here.getIdentity().getDomainId(), step);
            if (next == null) return;
            here = next;
        }
    }

    /** The entity a field is, or holds a list of; null for a value. */
    private static Entity target(String domain, Field f) {
        if (f.getTypeInfo() == null) return null;
        String type = f.getTypeInfo().isList()
                ? f.getTypeInfo().getTypeParameterName()
                : f.getTypeInfo().getBaseTypeName();
        return entity(domain, type);
    }

    private void dto(String domain, DataTransfer dto) {
        String name = dto.getIdentity().getName();
        MetaInfo meta = dto.getMetaInfo();
        // One the entity's line makes names what is there.
        if (meta == null || meta.hasMetaAnnotation(EntityAnnotation.AUTOGENERATED)) return;
        if (!TemplateList.of(meta).hasLists()) {
            String made = meta.getMetaAnnotationValue("template");
            for (String each : made == null ? new String[0] : made.split(",")) {
                String model = each.trim();
                if (!isName(model) || entities.containsKey(model) || dtos.contains(model)) continue;
                Set<String> known = new LinkedHashSet<String>(entities.keySet());
                known.addAll(dtos);
                say(
                        domain,
                        name + " @template(" + model + "): no domain has a model " + model + meant(model, known)
                                + "; the DTO has the fields of its own alone");
            }
        }
        entityNamed(
                domain,
                name + " @searchResult(",
                meta.getMetaAnnotationValue(DataTransferAnnotation.META_SEARCH_RESULT_NAME));
        String searched = meta.getMetaAnnotationValue(DataTransferAnnotation.META_SEARCHABLE_NAME);
        Entity of = searched == null ? null : entity(domain, searched);
        for (Field f : of == null ? new ArrayList<Field>() : listed(dto.getItems())) {
            String condition = f.getAnnotationValue("search");
            boolean looked = f.hasAnnotation("search") && !f.hasAnnotation(EntityAnnotation.REFERENCE);
            // A search box names its fields itself (words:), and says which it does not find.
            if (!looked || (condition != null && condition.startsWith("words"))) continue;
            if (of.getAllFieldListMap().get(f.getName()) == null) {
                field(domain, name + "." + f.getName() + " @search", of, f.getName());
            }
        }
    }

    // ---- the sentences --------------------------------------------------------------------

    private void entityNamed(String domain, String quoted, String entity) {
        if (entity != null) entityNamed(domain, quoted + entity.trim() + ")", entity.trim(), "");
    }

    private void entityNamed(String domain, String quoted, String entity, String then) {
        if (!isName(entity) || entities.containsKey(entity)) return;
        say(domain, quoted + ": no domain declares an entity " + entity + meant(entity, entities.keySet()) + then);
    }

    private void field(String domain, String quoted, DataModelComponent model, String field) {
        Map<String, Field> fields = model.getAllFieldListMap();
        if (fields.containsKey(field)) return;
        say(
                domain,
                quoted + ": " + model.getIdentity().getName() + " has no field " + field
                        + meant(field, fields.keySet()));
    }

    private void say(String domain, String text) {
        said.add("[" + domain + "] " + text);
    }

    private static String meant(String name, Collection<String> known) {
        String close = DslKeys.closest(name, known);
        return close == null ? "" : " - did you mean " + close + "?";
    }

    /** A plain name: not one written in full, of a named domain, or no name at all. */
    private static boolean isName(String text) {
        return text != null && text.trim().matches("[A-Za-z_$][\\w$]*");
    }

    private static String property(Field f, String word, String name) {
        Annotation a = f.getAnnotation(word);
        if (a == null || a.getProperties() == null) return null;
        String value = a.getProperties().getProperty(name);
        return value == null ? null : value.replace("\"", "").trim();
    }

    private static <T> List<T> listed(ModelComponentItems<T> items) {
        List<T> out = new ArrayList<T>();
        for (int i = 0; items != null && i < items.size(); i++) if (items.get(i) != null) out.add(items.get(i));
        return out;
    }
}
