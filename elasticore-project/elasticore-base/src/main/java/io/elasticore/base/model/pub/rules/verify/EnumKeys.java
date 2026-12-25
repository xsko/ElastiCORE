package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.EnumKeyCodes;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The keys of a project that hold the number of a constant, since the class was generated before 3.1 and the key is an
 * enumeration (EnumKeyCodes): the build that changes it, and elcoreMigrationCheck, say what to run first.
 */
final class EnumKeys {

    private EnumKeys() {}

    /** What the database keeps for the constants of each enumeration that says it, by the name of its class. */
    static Map<String, List<String>> codes(List<ECoreModel> models) {
        Map<String, List<String>> out = new HashMap<String, List<String>>();
        for (ECoreModel m : models) {
            if (m.getEnumModels() == null) continue;
            ModelComponentItems<EnumModel> all = m.getEnumModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                List<String> codes = SpecFactory.fromEnum(all.get(i), m).dbValues();
                if (codes != null) out.put(all.get(i).getFullName(), codes);
            }
        }
        return out;
    }

    /**
     * The keys, {@code Topic.kind}, asked before a file is written: those whose class, or the one the entity has the key from,
     * is there and says nothing of the code. In a key of several fields only the annotations of a Java class gave it.
     */
    static Set<String> keptByNumber(
            List<ECoreModel> models, Map<String, List<String>> codes, Supplier<Map<File, String>> sources) {
        Set<String> out = new LinkedHashSet<String>();
        Map<File, String> read = null;
        for (ECoreModel m : models) {
            BaseECoreModelContext.workOn(m);
            if (m.getEntityModels() == null
                    || RulesConfig.persistenceOfMode(m.getConfig("mode", "jpa")) != RulesConfig.Persistence.JPA)
                continue;
            ModelComponentItems<Entity> all = m.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                Entity e = all.get(i);
                List<Field> key = new ArrayList<Field>();
                ListMap<String, Field> fields = e.getAllFieldListMap();
                for (Field f : fields.getList()) if (f.isPrimaryKey() || f.hasAnnotation("pk")) key.add(f);
                for (Field f : key) {
                    EnumModel type = f.getTypeInfo() == null
                            ? null
                            : BaseECoreModelContext.getContext()
                                    .findModelComponent(f.getTypeInfo().getCoreItemType(), EnumModel.class);
                    if (type == null || !codes.containsKey(type.getFullName())) continue;
                    if (read == null) read = sources.get();
                    if (byNumber(f, classesOf(e, m), key.size() > 1, read))
                        out.add(e.getIdentity().getName() + "." + f.getName());
                }
            }
        }
        return out;
    }

    /** Whether a class of the domain keeps its key's annotations with mapping: xml (OrmMapping): an enumeration with a code. */
    static boolean keptOnTheClass(ECoreModel model) {
        ECoreModelContext context = BaseECoreModelContext.getContext();
        if (context == null
                || RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa")) != RulesConfig.Persistence.JPA)
            return false;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            ListMap<String, Field> fields = all.get(i).getAllFieldListMap();
            for (Field f : fields.getList()) {
                if ((!f.isPrimaryKey() && !f.hasAnnotation("pk")) || f.getTypeInfo() == null) continue;
                EnumModel type = context.findModelComponent(f.getTypeInfo().getCoreItemType(), EnumModel.class);
                if (type != null && type.getMetaInfo().hasMetaAnnotation("db")) return true;
            }
        }
        return false;
    }

    /** The classes that may declare an entity's key: its own and its parents', and the generated half of each. */
    private static Set<String> classesOf(Entity e, ECoreModel model) {
        Set<String> out = new LinkedHashSet<String>();
        ECoreModelContext all = BaseECoreModelContext.getContext();
        Entity at = e;
        while (at != null && out.add(at.getIdentity().getName())) {
            out.add(at.getIdentity().getName() + "Base");
            String parent = SpecFactory.parentOf(at, model);
            at = all == null || parent == null ? null : all.findModelComponent(parent, Entity.class);
        }
        return out;
    }

    /** Whether one of the classes has the field and leaves it to Hibernate: private Kind kind, var kind: Kind. */
    private static boolean byNumber(Field key, Set<String> classes, boolean several, Map<File, String> sources) {
        String type = Pattern.quote(key.getTypeInfo().getCoreItemType());
        String name = Pattern.quote(key.getName());
        // The annotations above it, a line each: none in a class mapped by orm.xml.
        Pattern declared = Pattern.compile("(?m)((?:^[ \\t]*@[^\\n]*\\n)*)^[ \\t]*(?:(?:private|protected) +" + type
                + " +" + name + "\\b|(?:\\w+ )*var `?" + name + "`?: " + type + "\\b)");
        for (Map.Entry<File, String> source : sources.entrySet()) {
            String file = source.getKey().getName();
            if (!classes.contains(file.substring(0, file.lastIndexOf('.')))) continue;
            Matcher found = declared.matcher(source.getValue());
            while (found.find()) {
                String above = found.group(1);
                boolean coded = above.contains("EnumKeyType")
                        || (several && file.endsWith(".java") && above.contains("EntityConverter"));
                if (!coded) return true;
            }
        }
        return false;
    }

    /** What to run, for each database and each of the two forms a table can have. */
    static String statements(EnumKeyCodes keys, Collection<Database> databases, int oracleVersion) {
        StringBuilder b = new StringBuilder();
        b.append("-- Whether there is anything to do: ")
                .append(keys.look())
                .append(" - a constant's number (0, 1, ...) is a row to change, a code is not.\n");
        if (keys.onceOnly()) b.append("-- Run them once only: a code is the number of another constant.\n");
        for (Database db : databases) {
            b.append("-- ")
                    .append(db.title(oracleVersion))
                    .append(", the column is a number; it fits a text with the number in it too\n");
            List<String> replaced = keys.numbersReplaced(db, oracleVersion);
            for (String s : replaced) b.append(s).append(";\n");
            List<String> inPlace = keys.numbersInPlace(db);
            if (inPlace.isEmpty() || inPlace.equals(replaced)) continue;
            b.append("-- ")
                    .append(db.title(oracleVersion))
                    .append(", the column is a text with the number in it, and the foreign keys are called fk_...\n");
            for (String s : inPlace) b.append(s).append(";\n");
        }
        return b.toString();
    }

    /** The databases the statements are for: those of the DDL, or PostgreSQL's words where the project names none. */
    static Collection<Database> databases(Collection<DdlRun.Part> parts) {
        Set<Database> out = new LinkedHashSet<Database>();
        for (DdlRun.Part p : parts) if (p.config.enabled()) out.addAll(p.config.databases);
        if (out.isEmpty()) out.add(Database.POSTGRESQL);
        return new ArrayList<Database>(out);
    }
}
