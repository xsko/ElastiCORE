package io.elasticore.base.model.core;

import io.elasticore.base.ModelDomain;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.MetaInfo;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.dto.DataTransferAnnotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.port.Port;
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

        Use(String at, String domain, boolean stored) {
            this.at = at;
            this.domain = domain;
            this.stored = stored;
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
        return out;
    }

    /** The domains written before a name that declare it. */
    private static Set<String> declaring(String name, List<Use> uses, Map<String, ModelDomain> domains) {
        Set<String> out = new TreeSet<String>();
        for (Use use : uses) if (use.domain != null && declares(domains.get(use.domain), name)) out.add(use.domain);
        return out;
    }

    private static boolean declares(ModelDomain domain, String name) {
        return domain != null && domain.getModel() != null && domain.getModel().findModelByName(name) != null;
    }

    /** What the build says of them, each as "[domain] Type.field: ...". */
    static List<String> warnings(
            String domain, ECoreModel own, Map<String, ModelDomain> domains, Set<String> declaredTwice) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, List<Use>> e : usesOf(own).entrySet()) {
            String name = e.getKey();
            List<Use> uses = e.getValue();
            String now = BaseECoreModelContext.homeOf(own, name);
            // A name nobody declares is said as an unresolved type is.
            if (now == null) continue;
            boolean has = own.findModelByName(name) != null;
            for (Use use : uses) {
                if (use.domain == null || use.domain.equals(domain)) continue;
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
            if (has || !declaredTwice.contains(name)) continue;
            Set<String> written = declaring(name, uses, domains);
            if (written.size() == 1) continue;
            if (written.size() > 1) {
                List<String> at = new ArrayList<String>();
                for (Use use : uses)
                    if (written.contains(use.domain)) at.add(use.at + " (" + use.domain + ":" + name + ")");
                out.add("[" + domain + "] " + uses.get(0).at + ": the code of a domain has one " + name
                        + ", and two are written: " + String.join(", ", at) + "; neither is read, and " + name
                        + " is the one of " + now);
            }
            String before = BaseECoreModelContext.tookBefore(name);
            if (before == null || before.equals(now)) continue;
            List<String> stored = new ArrayList<String>();
            List<String> all = new ArrayList<String>();
            for (Use use : uses) {
                all.add(use.at);
                if (use.stored) stored.add(use.at);
            }
            out.add("[" + domain + "] " + uses.get(0).at + ": " + name + " is the one of " + now
                    + " since 3.1.0-rc6, and 3.1.0-rc5 took the one of " + before + " here"
                    + (all.size() > 1 ? " and in " + String.join(", ", all.subList(1, all.size())) : "")
                    + (stored.isEmpty()
                            ? ""
                            : ": what is stored for " + String.join(", ", stored) + " was written with that one")
                    + ". To keep it, write " + before + ":" + name + "; " + now + ":" + name
                    + " takes the other one and ends this warning");
        }
        return out;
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
                fields(out, at, e.getItems(), true);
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
                fields(out, at, d.getItems(), false);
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
            type(out, at + "." + m.getName(), m.returnType, false);
            for (int j = 0; m.params != null && j < m.params.getItemList().size(); j++) {
                Field f = m.params.getItemList().get(j);
                if (f.getTypeInfo() != null)
                    type(out, at + "." + m.getName(), f.getTypeInfo().getWritten(), false);
            }
        }
    }

    private static void fields(
            Map<String, List<Use>> out, String of, ModelComponentItems<Field> fields, boolean stored) {
        for (int i = 0; fields != null && i < fields.size(); i++) {
            Field f = fields.get(i);
            if (f.getTypeInfo() == null || f.hasAnnotation("disable")) continue;
            type(
                    out,
                    of + "." + f.getName(),
                    f.getTypeInfo().getWritten(),
                    stored && !f.hasAnnotation("transient") && !f.getTypeInfo().isList());
        }
    }

    /** What the brackets of an annotation name: without the fields a @template lists, "Order[id, name]". */
    private static void named(
            Map<String, List<Use>> out, String at, MetaInfo meta, boolean stored, String... annotation) {
        String value = meta == null ? null : meta.getMetaAnnotationValue(annotation);
        if (value != null) type(out, at, value.replaceAll("\\[[^\\]]*\\]", " "), stored);
    }

    private static void type(Map<String, List<Use>> out, String at, String written, boolean stored) {
        if (written == null) return;
        Matcher m = NAMED.matcher(written);
        while (m.find()) {
            List<Use> uses = out.get(m.group(2));
            if (uses == null) out.put(m.group(2), uses = new ArrayList<Use>());
            uses.add(new Use(at, m.group(1), stored));
        }
    }
}
