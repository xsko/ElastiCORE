package io.elasticore.base.model.core;

import io.elasticore.base.ModelDomain;
import io.elasticore.base.model.DataModelComponent;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.MetaInfo;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.dto.DataTransferAnnotation;
import io.elasticore.base.model.dto.TemplateList;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.port.Port;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.repo.Method;
import io.elasticore.base.model.repo.Repository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The domain written before a type: {@code grade: xyz:Grade}. A type name is unique across domains, and the domain is
 * dropped (TypeInfo.simpleNamed). Where more than one domain declares the name, a domain that has none of its own says
 * with it which one it means - everywhere it names the type, since the code of a domain imports one of them.
 */
public final class WrittenDomains {

    /** A type with a domain before it, as the DSL has it in a type and in the brackets of @extend and @template. */
    private static final Pattern NAMED =
            Pattern.compile("(?<![\\w.$:])(?:([A-Za-z_][\\w-]*):\\s*)?([A-Za-z_]\\w*)(?![\\w.:])");

    /** One place that names a type. */
    private static final class Use {
        final String at;
        final String domain;
        /** Whether a table has what is stored by it: a field of an entity, or its parent. */
        final boolean stored;
        /** Whether a @template names it: the DTO copies that domain's model (BaseECoreModelContext.namedFrom). */
        final boolean template;

        Use(String at, String domain, boolean stored, boolean template) {
            this.at = at;
            this.domain = domain;
            this.stored = stored;
            this.template = template;
        }
    }

    private WrittenDomains() {}

    /** The names a domain has a choice for, and the domain it wrote before them; without the ones it contradicts. */
    static Map<String, String> choicesOf(ECoreModel own, Map<String, ModelDomain> domains, Set<String> declaredTwice) {
        Map<String, String> out = new HashMap<String, String>();
        for (Map.Entry<String, List<Use>> e : usesOf(own).entrySet()) {
            if (!declaredTwice.contains(e.getKey()) || own.findModelByName(e.getKey()) != null) continue;
            Set<String> written = declaring(e.getKey(), e.getValue(), domains);
            if (written.size() == 1) out.put(e.getKey(), written.iterator().next());
        }
        // A DTO and the type it is made from are of one domain: the mapper copies one to the other.
        for (Map.Entry<String, ModelDomain> each : domains.entrySet()) {
            ECoreModel model = each.getValue().getModel();
            if (model == null || model.getDataTransferModels() == null) continue;
            ModelComponentItems<DataTransfer> dtos =
                    model.getDataTransferModels().getItems();
            for (int i = 0; i < dtos.size(); i++) {
                Map<String, List<Use>> made = new HashMap<String, List<Use>>();
                named(made, "", dtos.get(i).getMetaInfo(), false, DataTransferAnnotation.META_TEMPLATE);
                named(made, "", dtos.get(i).getMetaInfo(), false, DataTransferAnnotation.META_SEARCHABLE_NAME);
                String dto = dtos.get(i).getIdentity().getName();
                for (String of : made.keySet()) {
                    together(own, declaredTwice, out, of, dto, each.getKey());
                    together(own, declaredTwice, out, dto, of, each.getKey());
                }
            }
        }
        return out;
    }

    /** Where a domain is chosen for one of the two, it is for the other, unless that one has a domain of its own. */
    private static void together(
            ECoreModel own,
            Set<String> declaredTwice,
            Map<String, String> out,
            String one,
            String other,
            String domain) {
        if (domain.equals(out.get(one))
                && !out.containsKey(other)
                && declaredTwice.contains(other)
                && own.findModelByName(other) == null) {
            out.put(other, domain);
        }
    }

    /**
     * The domains written before a name that declare it. A @template reads the domain it writes, whatever the others
     * write (BaseECoreModelContext.namedFrom): where two are written, those of the templates are no contradiction.
     */
    private static Set<String> declaring(String name, List<Use> uses, Map<String, ModelDomain> domains) {
        Set<String> all = new TreeSet<String>();
        Set<String> types = new TreeSet<String>();
        for (Use use : uses) {
            if (use.domain == null || !declares(domains.get(use.domain), name)) continue;
            all.add(use.domain);
            if (!use.template) types.add(use.domain);
        }
        return all.size() > 1 ? types : all;
    }

    private static boolean declares(ModelDomain domain, String name) {
        return domain != null && domain.getModel() != null && domain.getModel().findModelByName(name) != null;
    }

    /** What the build says of them, each as "[domain] Type.field: ...". */
    static List<String> warnings(
            String domain,
            ECoreModel own,
            Map<String, ModelDomain> domains,
            Set<String> declaredTwice,
            List<String> loaded) {
        List<String> out = new ArrayList<String>();
        copied(out, domain, own, declaredTwice);
        inherited(out, domain, own, declaredTwice);
        for (Map.Entry<String, List<Use>> e : usesOf(own).entrySet()) {
            String name = e.getKey();
            List<Use> uses = e.getValue();
            String now = BaseECoreModelContext.homeOf(own, name);
            // A name nobody declares is said as an unresolved type is.
            if (now == null) continue;
            boolean has = own.findModelByName(name) != null;
            for (Use use : uses) {
                if (use.domain == null || use.domain.equals(domain)) continue;
                // A @template that names a domain reads that domain's model, also where this one has a type of the
                // name.
                if (use.template && declares(domains.get(use.domain), name)) continue;
                String of = "[" + domain + "] " + use.at + ": " + use.domain + ":" + name + " - ";
                if (!declares(domains.get(use.domain), name)) {
                    out.add(of
                            + (domains.containsKey(use.domain)
                                    ? use.domain + " has no " + name
                                    : "there is no domain " + use.domain)
                            + ", so the domain is not read, and " + name + " is the one of " + now);
                } else if (has) {
                    out.add(of + domain + " has a " + name
                            + " of its own, which its code is written with, so the domain is not"
                            + " read: rename one of the two");
                }
            }
            if (has || !declaredTwice.contains(name) || own.writtenDomain(name) != null) continue;
            Set<String> written = declaring(name, uses, domains);
            if (written.size() > 1) {
                List<String> at = new ArrayList<String>();
                for (Use use : uses)
                    if (use.domain != null && !use.template && written.contains(use.domain))
                        at.add(use.at + " (" + use.domain + ":" + name + ")");
                out.add("[" + domain + "] " + uses.get(0).at + ": the code of a domain has one " + name
                        + ", and two are written: " + String.join(", ", at) + "; neither is read, and " + name
                        + " is the one of " + now);
            }
            String before = BaseECoreModelContext.tookBefore(name);
            if (before == null || before.equals(now)) continue;
            // The places whose columns hold what was written with it; where there are none, the others.
            List<String> places = new ArrayList<String>();
            for (Use use : uses) if (use.stored) places.add(use.at);
            boolean stored = !places.isEmpty();
            if (!stored) for (Use use : uses) places.add(use.at);
            out.add("[" + domain + "] " + places.get(0) + ": " + name + " is the one of " + now
                    + " since 3.1.0-rc6, and 3.1.0-rc5 took the one of " + before + " here"
                    + (places.size() > 1 ? " and in " + String.join(", ", places.subList(1, places.size())) : "")
                    + (stored ? ": what is stored there was written with that one" : "")
                    + "." + columns(name, uses, now, before, own, domains, loaded)
                    + " To keep it, write " + before + ":" + name + "; " + now + ":" + name
                    + " takes the other one and ends this warning");
        }
        return out;
    }

    /**
     * The fields a DTO copies from a model of another domain, whose type both domains declare: the DTO's class has this
     * domain's, and the values are the other's.
     */
    private static void copied(List<String> out, String domain, ECoreModel own, Set<String> declaredTwice) {
        if (own.getDataTransferModels() == null) return;
        ModelComponentItems<DataTransfer> dtos = own.getDataTransferModels().getItems();
        for (int i = 0; i < dtos.size(); i++) {
            DataTransfer dto = dtos.get(i);
            TemplateList list = TemplateList.of(dto.getMetaInfo());
            String names = list.names();
            for (String each : names == null ? new String[0] : names.split(",", -1)) {
                DataModelComponent model = BaseECoreModelContext.namedFrom(domain, each.trim());
                String from = model == null ? domain : model.getIdentity().getDomainId();
                if (domain.equals(from)) continue;
                List<String> only = list.fieldsOf(each);
                for (Object one : model.getAllFieldListMap().getList()) {
                    Field f = (Field) one;
                    if (f.getTypeInfo() == null || (only != null && !only.contains(f.getName()))) continue;
                    // One the DTO declares itself, or takes out (--), is not copied.
                    if (dto.getItems().findByName(f.getName()) != null) continue;
                    String type = f.getTypeInfo().getCoreItemType();
                    if (!declaredTwice.contains(type)) continue;
                    String here = BaseECoreModelContext.homeOf(own, type);
                    DataModelComponent theirs = BaseECoreModelContext.findFrom(from, type);
                    if (here == null
                            || theirs == null
                            || here.equals(theirs.getIdentity().getDomainId())) continue;
                    out.add("[" + domain + "] " + dto.getIdentity().getName() + "." + f.getName() + ": copied from "
                            + from + ":" + model.getIdentity().getName() + ", whose " + type + " is the one of "
                            + theirs.getIdentity().getDomainId() + ", and " + type + " is the one of " + here
                            + " here - rename one of the two, or take the field out (" + f.getName() + ": --)");
                }
            }
        }
    }

    /**
     * The fields an entity inherits from a parent of another domain, whose type both domains declare: the parent's
     * class holds the other's, and the DTO and the mapper of this domain are written with its own.
     */
    private static void inherited(List<String> out, String domain, ECoreModel own, Set<String> declaredTwice) {
        if (own.getEntityModels() == null) return;
        ModelComponentItems<Entity> items = own.getEntityModels().getItems();
        for (int i = 0; i < items.size(); i++) {
            Entity e = items.get(i);
            Set<String> seen = new TreeSet<String>();
            String from = domain;
            String name = e.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXTEND);
            while (name != null && !name.trim().isEmpty() && seen.add(from + ":" + name.trim())) {
                DataModelComponent parent = BaseECoreModelContext.namedFrom(from, name.trim());
                if (!(parent instanceof Entity)) break;
                from = parent.getIdentity().getDomainId();
                if (!domain.equals(from)) {
                    ModelComponentItems<Field> fields = ((Entity) parent).getItems();
                    for (int j = 0; j < fields.size(); j++) {
                        Field f = fields.get(j);
                        String type =
                                f.getTypeInfo() == null ? null : f.getTypeInfo().getCoreItemType();
                        if (type == null || !declaredTwice.contains(type)) continue;
                        String here = BaseECoreModelContext.homeOf(own, type);
                        DataModelComponent theirs = BaseECoreModelContext.findFrom(from, type);
                        if (here == null
                                || theirs == null
                                || here.equals(theirs.getIdentity().getDomainId())) continue;
                        out.add("[" + domain + "] " + e.getIdentity().getName() + "." + f.getName()
                                + ": inherited from " + from + ":"
                                + parent.getIdentity().getName() + ", whose "
                                + type + " is the one of "
                                + theirs.getIdentity().getDomainId() + ", and " + type
                                + " is the one of " + here + " here: the DTO and the mapper of "
                                + e.getIdentity().getName() + " do not compile - rename one of the two " + type);
                    }
                }
                name = ((Entity) parent).getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXTEND);
            }
        }
    }

    /**
     * What becomes of the columns 3.1.0-rc5 made of the type. The length of an enumeration's was that of the domain loaded
     * last which declares it, whichever one the values were of. The columns of a value object, a parent and a relation were
     * of the type taken, over MyBatis of the first domain loaded.
     */
    private static String columns(
            String name,
            List<Use> uses,
            String now,
            String before,
            ECoreModel own,
            Map<String, ModelDomain> domains,
            List<String> loaded) {
        boolean stored = false;
        for (Use use : uses) stored |= use.stored;
        RulesConfig.Persistence store = RulesConfig.persistenceOfMode(own.getConfig("mode", "jpa"));
        if (!stored || store == RulesConfig.Persistence.MONGO) return "";
        List<String> declaring = new ArrayList<String>();
        for (String each : loaded) if (declares(domains.get(each), name)) declaring.add(each);
        if (declaring.isEmpty()) return "";
        String had = lengthOf(domains.get(declaring.get(declaring.size() - 1)), name);
        if (had != null) {
            String kept = lengthOf(domains.get(before), name);
            String other = lengthOf(domains.get(now), name);
            if (had.equals(kept) && had.equals(other)) return "";
            return " The column was " + had + " long: the migration makes it " + kept + " with " + before + ":" + name
                    + ", " + other + " with " + now + ":" + name + ".";
        }
        String of = store == RulesConfig.Persistence.MYBATIS ? declaring.get(0) : before;
        List<String> changing = new ArrayList<String>();
        for (String each : new String[] {before, now}) if (!each.equals(of)) changing.add(each + ":" + name);
        return " Its columns were made of the one of " + of + ": with " + String.join(" and with ", changing)
                + " the migration changes what differs.";
    }

    /** The length of the codes a column holds, 255 where it holds the names; null for a type that is no enumeration. */
    private static String lengthOf(ModelDomain domain, String name) {
        Object type = domain.getModel().findModelByName(name);
        if (!(type instanceof EnumModel)) return null;
        EnumModel e = (EnumModel) type;
        String code = e.getMetaInfo().getMetaAnnotationValue("db");
        Field field = code == null ? null : e.getFieldItems().findByName(code);
        String length = field == null ? null : field.getAnnotationValue(EntityAnnotation.LENGTH);
        return length == null ? "255" : length.trim();
    }

    // ---- where a model names a type -------------------------------------------------------

    private static Map<String, List<Use>> usesOf(ECoreModel model) {
        Map<String, List<Use>> out = new LinkedHashMap<String, List<Use>>();
        if (model.getEntityModels() != null) {
            ModelComponentItems<Entity> items = model.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                Entity e = items.get(i);
                String at = e.getIdentity().getName();
                named(out, at, e.getMetaInfo(), true, EntityAnnotation.META_EXTEND);
                fields(out, at, e.getItems(), true, null);
            }
        }
        if (model.getDataTransferModels() != null) {
            ModelComponentItems<DataTransfer> items =
                    model.getDataTransferModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                DataTransfer d = items.get(i);
                String at = d.getIdentity().getName();
                named(out, at, d.getMetaInfo(), false, DataTransferAnnotation.META_EXTEND);
                named(out, at, d.getMetaInfo(), false, DataTransferAnnotation.META_TEMPLATE);
                named(out, at, d.getMetaInfo(), false, DataTransferAnnotation.META_SEARCHABLE_NAME);
                named(out, at, d.getMetaInfo(), false, DataTransferAnnotation.META_SEARCH_RESULT_NAME);
                fields(out, at, d.getItems(), false, entityOf(at, model));
            }
        }
        if (model.getRepositoryModels() != null) {
            ModelComponentItems<Repository> items = model.getRepositoryModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                methods(out, items.get(i).getIdentity().getName(), items.get(i).getItems());
            }
        }
        if (model.getPortModels() != null) {
            ModelComponentItems<Port> items = model.getPortModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                methods(out, items.get(i).getIdentity().getName(), items.get(i).getItems());
            }
        }
        return out;
    }

    private static void methods(Map<String, List<Use>> out, String at, ModelComponentItems<Method> methods) {
        for (int i = 0; methods != null && i < methods.size(); i++) {
            Method m = methods.get(i);
            type(out, at + "." + m.getName(), m.returnType, false, false);
            for (int j = 0; m.params != null && j < m.params.getItemList().size(); j++) {
                Field f = m.params.getItemList().get(j);
                if (f.getTypeInfo() != null)
                    type(out, at + "." + m.getName(), f.getTypeInfo().getWritten(), false, false);
            }
        }
    }

    /** The entity a DTO is called after, whose fields one the loader makes repeats: Order for OrderSrchDTO. */
    private static Entity entityOf(String dto, ECoreModel model) {
        if (!dto.endsWith("DTO") || model.getEntityModels() == null) return null;
        String name = dto.substring(0, dto.length() - (dto.endsWith("SrchDTO") ? 7 : 3));
        return model.getEntityModels().findByName(name);
    }

    private static void fields(
            Map<String, List<Use>> out, String of, ModelComponentItems<Field> fields, boolean stored, Entity repeated) {
        for (int i = 0; fields != null && i < fields.size(); i++) {
            Field f = fields.get(i);
            if (f.getTypeInfo() == null || f.hasAnnotation("disable")) continue;
            Field same = repeated == null ? null : repeated.getItems().findByName(f.getName());
            if (same != null
                    && same.getTypeInfo() != null
                    && f.getTypeInfo().getWritten().equals(same.getTypeInfo().getWritten())) continue;
            type(
                    out,
                    of + "." + f.getName(),
                    f.getTypeInfo().getWritten(),
                    stored && !f.hasAnnotation("transient") && !f.getTypeInfo().isList(),
                    false);
        }
    }

    /** What the brackets of an annotation name: without the fields a @template lists, "Order[id, name]". */
    private static void named(
            Map<String, List<Use>> out, String at, MetaInfo meta, boolean stored, String... annotation) {
        String value = meta == null ? null : meta.getMetaAnnotationValue(annotation);
        boolean template = annotation.length > 0 && DataTransferAnnotation.META_TEMPLATE.equals(annotation[0]);
        if (value != null) type(out, at, value.replaceAll("\\[[^\\]]*\\]", " "), stored, template);
    }

    private static void type(Map<String, List<Use>> out, String at, String written, boolean stored, boolean template) {
        if (written == null) return;
        Matcher m = NAMED.matcher(written);
        while (m.find()) {
            List<Use> uses = out.get(m.group(2));
            if (uses == null) {
                uses = new ArrayList<Use>();
                out.put(m.group(2), uses);
            }
            uses.add(new Use(at, m.group(1), stored, template));
        }
    }
}
