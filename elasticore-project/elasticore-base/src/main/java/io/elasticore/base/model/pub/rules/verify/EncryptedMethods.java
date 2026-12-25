package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.base.EncryptRules;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisQueries;
import io.elasticore.base.model.repo.Method;
import io.elasticore.base.model.repo.Repository;
import io.elasticore.base.util.ConsoleLog;
import io.elasticore.base.util.StringUtils;
import java.util.Arrays;
import java.util.List;

/**
 * A repository method read by its name (findByPhone, existsByPhone) whose condition or order is on an @encrypt field: a
 * DSL warning. Such a value is stored as another text each time it is written, so the condition holds for no row and
 * nothing said so - existsByPhone, asked before a row is added, is false for every phone. A method with a query of its
 * own is the developer's, and MongoDB keeps no column encrypted.
 */
final class EncryptedMethods {

    private EncryptedMethods() {}

    static void check(List<ECoreModel> models) {
        for (ECoreModel model : models) {
            BaseECoreModelContext.workOn(model);
            if (model == null
                    || model.getRepositoryModels() == null
                    || RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa")) == RulesConfig.Persistence.MONGO)
                continue;
            ModelComponentItems<Repository> all = model.getRepositoryModels().getItems();
            for (int i = 0; all != null && i < all.size(); i++) {
                Repository r = all.get(i);
                Entity e = entity(r.getIdentity().getName());
                ModelComponentItems<Method> methods = e == null ? null : r.getItems();
                for (int j = 0; methods != null && j < methods.size(); j++) check(model, e, methods.get(j));
            }
        }
    }

    private static void check(ECoreModel model, Entity e, Method m) {
        if (!m.isEnable() || (m.getQuery() != null && !m.getQuery().trim().isEmpty())) return;
        List<String[]> parts = MyBatisQueries.parts(m.getName());
        int conditions = 0;
        for (String[] part : parts) if (!"order".equals(part[1])) conditions++;
        for (String[] part : parts) {
            String op = part[1];
            Found found = find(e, part[0], "", 0);
            if (found == null && op == null) {
                String[] split = MyBatisQueries.withoutOperator(part[0]);
                if (split == null) continue;
                op = split[1];
                found = find(e, split[0], "", 0);
            }
            if (found == null || !found.field.hasAnnotation(EncryptRules.ENCRYPT)) continue;
            if (op == null) op = "eq";
            // Whether there is a value is seen in the column as it is.
            if ("null".equals(op) || "notnull".equals(op)) continue;
            ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] repository %s.%s: %s is encrypted, stored as another text each time it is written - %s; %s",
                            model.getInternalDomainName(),
                            e.getIdentity().getName(),
                            m.getName(),
                            found.path,
                            what(m.getName(), op, conditions),
                            instead(found, op)));
        }
    }

    /** What the method does for it, as run on H2 over JPA and MyBatis. */
    private static String what(String name, String op, int conditions) {
        if ("order".equals(op)) return "the rows are sorted by that text, not by the value";
        if (Arrays.asList("ne", "notlike", "notcontains", "notin").contains(op))
            return "the condition holds for every row that has a value";
        if (conditions > 1) return "the condition holds for no row";
        if (name.startsWith("exists")) return "the method is always false";
        if (name.startsWith("count")) return "the method is always 0";
        if (name.startsWith("delete") || name.startsWith("remove")) return "the method deletes nothing";
        return "the method finds nothing";
    }

    private static String instead(Found found, String op) {
        if ("order".equals(op)) return "sort by another field";
        if (found.inValue)
            return "a value object's encrypted field is not searched: keep it on the entity, with @search(eq), and use the search";
        String by = found.path.indexOf('.') < 0 ? "" : " of its own entity";
        if (!"eq".equals(op))
            return "an encrypted field is found by equality alone, with @search(eq) and the search" + by;
        return (found.field.hasAnnotation(EntityAnnotation.SEARCH) ? "use" : "give it @search(eq) and use")
                + " the search" + by + " (findBySearch), which reads its blind index";
    }

    /** The field a property names, its path, and whether a value object holds it. */
    private static final class Found {
        final Field field;
        final String path;
        final boolean inValue;

        Found(Field field, String path, boolean inValue) {
            this.field = field;
            this.path = path;
            this.inValue = inValue;
        }
    }

    /** CustomerPhone is customer.phone where the entity has no customerPhone; own and inherited fields. */
    private static Found find(Entity e, String camel, String before, int depth) {
        ListMap<String, Field> all = e.getAllFieldListMap();
        for (Field f : all.getList()) {
            if (StringUtils.capitalize(f.getName()).equals(camel))
                return new Found(f, before + f.getName(), e.getMetaInfo().hasMetaAnnotation("embeddable"));
        }
        for (Field f : all.getList()) {
            String name = StringUtils.capitalize(f.getName());
            if (depth > 4
                    || !camel.startsWith(name)
                    || camel.length() == name.length()
                    || !Character.isUpperCase(camel.charAt(name.length()))
                    || f.getTypeInfo() == null) continue;
            Entity inside = entity(f.getTypeInfo().getCoreItemType());
            Found found = inside == null
                    ? null
                    : find(inside, camel.substring(name.length()), before + f.getName() + ".", depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    private static Entity entity(String name) {
        ECoreModelContext all = BaseECoreModelContext.getContext();
        return all == null || name == null ? null : all.findModelComponent(name, Entity.class);
    }
}
