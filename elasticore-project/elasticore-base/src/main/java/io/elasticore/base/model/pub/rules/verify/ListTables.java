package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.Table;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The tables of the lists the entities of a project have, read off its classes before a build and after it. The table of
 * a list in a value object or in an @abstract class is called otherwise once the class is in a second place: a migration
 * renames it (SchemaDiff.lists), and where there is none the build that does it says so.
 */
final class ListTables {

    private ListTables() {}

    /** Whether a model over JPA has such a list: only then are the classes read. */
    static boolean any(List<ECoreModel> models) {
        for (ECoreModel m : models) {
            if (m == null || m.getEntityModels() == null) continue;
            if (RulesConfig.persistenceOfMode(m.getConfig("mode", "jpa")) != RulesConfig.Persistence.JPA) continue;
            ModelComponentItems<Entity> all = m.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                Entity e = all.get(i);
                if (!e.getMetaInfo().hasMetaAnnotation("embeddable", "abstract")) continue;
                ModelComponentItems<Field> fields = e.getItems();
                for (int k = 0; fields != null && k < fields.size(); k++) {
                    if (fields.get(k).getTypeInfo() != null
                            && fields.get(k).getTypeInfo().isList()) return true;
                }
            }
        }
        return false;
    }

    /** The tables by the entity and the path of the list, {@code shop.Store home.helpers}. */
    static Map<String, Table> of(Collection<String> roots) {
        return of(roots, new LinkedHashMap<String, String[]>());
    }

    /** The same, and in {@code lists} each list with its table and the entity's, two in one table as well. */
    static Map<String, Table> of(Collection<String> roots, Map<String, String[]> lists) {
        List<File> sources = new ArrayList<File>();
        List<File> resources = new ArrayList<File>();
        for (String root : roots) {
            sources.add(new File(root, "src/main/java"));
            sources.add(new File(root, "src/main/kotlin"));
            resources.add(new File(root, "src/main/resources"));
        }
        JpaSchemaReader reader =
                new JpaSchemaReader().forOracle(false).readSettings(resources).read(sources);
        for (File dir : resources) reader.readOrmXml(new File(dir, "META-INF/orm.xml"));
        Map<String, Table> out = new LinkedHashMap<String, Table>();
        // Each entity by itself: in a table two of them share, the list is the first one's alone.
        for (String entity : reader.entityClasses()) {
            for (Table t : reader.schema(Collections.singletonList(entity)).tables()) {
                if (t.list() == null || t.list().endsWith(" (audit)")) continue;
                out.put(t.source.substring(0, t.source.lastIndexOf('.')) + " " + t.list(), t);
            }
        }
        lists.putAll(reader.listsRead());
        return out;
    }

    /**
     * Stops the build where the code it wrote has two lists in one table: each would read the rows of the other, and write
     * them again with every save. The rules give each list a table of its own (ValueLists); this asks the classes, which
     * is what Hibernate reads, so that no form of a model is left to what the rules expect of it. What the model says
     * itself stays: a table it names on a list two entities have, a condition that tells the rows of two lists apart, two
     * entities on one table, and one relation seen from its two ends, as friends and friendOf are.
     */
    static void check(Map<String, String[]> lists, List<ECoreModel> models) {
        Map<String, Entity> entities = new LinkedHashMap<String, Entity>();
        for (ECoreModel m : models) {
            if (m == null || m.getEntityModels() == null) continue;
            ModelComponentItems<Entity> all = m.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++)
                entities.put(all.get(i).getIdentity().getName(), all.get(i));
        }
        Map<String, String> first = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String[]> read : lists.entrySet()) {
            String list = read.getKey();
            String table = read.getValue()[0];
            String other = first.get(table);
            if (other == null) {
                first.put(table, list);
                continue;
            }
            String entity = list.substring(0, list.indexOf('.'));
            String beside = other.substring(0, other.indexOf('.'));
            if (!entities.containsKey(entity) || !entities.containsKey(beside)) continue;
            boolean one = entity.equals(beside);
            boolean taken = list.substring(entity.length()).equals(other.substring(beside.length()))
                    && (isAbove(entity, beside, entities) || isAbove(beside, entity, entities));
            String[] a = lists.get(other);
            String[] b = read.getValue();
            boolean sameRows = a[1].equals(b[1]);
            boolean twoEnds = !a[2].isEmpty() && !a[2].equals(a[3]) && a[2].equals(b[3]) && a[3].equals(b[2]);
            if (twoEnds) continue;
            if (!one && (taken || sameRows || says(list, "(?:collection|join)table", entities.values()))) continue;
            if (says(list, CONDITION, entities.values()) || says(other, CONDITION, entities.values())) continue;
            ModelCheck.fail(String.format(
                    "[%s] %s: %s is in the table %s, and so is %s - each would read the rows of the other and write them again"
                            + " with every save. Hold the list on %s itself, or give each place a value type of its own.",
                    SpecFactory.domainClassNameOf(
                            SpecFactory.modelOf(entity),
                            entities.get(entity).getIdentity().getDomainId()),
                    entity,
                    list.substring(entity.length() + 1),
                    table,
                    one ? other.substring(beside.length() + 1) : other,
                    entity));
        }
    }

    /** Whether the one is the other or a class above it: a list it takes over is the same one, in the same table. */
    private static boolean isAbove(String one, String other, Map<String, Entity> entities) {
        Entity x = entities.get(other);
        for (int i = 0; x != null && i < 50; i++) {
            if (one.equals(x.getIdentity().getName())) return true;
            x = SpecFactory.entityAbove(x);
        }
        return false;
    }

    /** Hibernate's annotations of the rows a list has of its table. */
    private static final String CONDITION =
            "(?:sql(?:join(?:table)?)?restriction|where(?:jointable)?|filter(?:jointable)?s?)";

    /** Whether a class of the model has a list of that name with such an annotation, written as {@code @jpa:JoinTable}. */
    private static boolean says(String list, String annotation, Collection<Entity> entities) {
        String name = list.substring(list.lastIndexOf('.') + 1);
        for (Entity e : entities) {
            Field f = e.getItems() == null ? null : e.getItems().findByName(name);
            if (f == null || f.getAnnotationMap() == null) continue;
            for (String word : f.getAnnotationMap().keySet()) {
                if (word.toLowerCase(Locale.ROOT).matches("(?:jpa|entity):(?:[\\w.]*\\.)?" + annotation)) return true;
            }
        }
        return false;
    }

    /** The lists whose table is called otherwise, a sentence each; {@code migrated}: the entities a migration renames for. */
    static List<String> changed(Map<String, Table> before, Map<String, Table> after, Predicate<String> migrated) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, Table> is : after.entrySet()) {
            Table was = before.get(is.getKey());
            String list = simple(is.getKey());
            if (was == null
                    || was.name.equals(is.getValue().name)
                    || migrated.test(list.substring(0, list.indexOf('.')))) continue;
            List<String> beside = new ArrayList<String>();
            for (Map.Entry<String, Table> other : before.entrySet()) {
                if (other.getValue().name.equals(was.name) && !other.getKey().equals(is.getKey()))
                    beside.add(simple(other.getKey()));
            }
            out.add(String.format(
                    "`%s`: `%s` (%s) is now `%s` (%s)%s",
                    list,
                    was.name,
                    columns(was),
                    is.getValue().name,
                    columns(is.getValue()),
                    beside.isEmpty()
                            ? ""
                            : ", and had the rows of `" + String.join("`, `", beside) + "` too: copy each its own"));
        }
        return out;
    }

    /** Store.home.helpers of com.acme.shop.Store home.helpers. */
    private static String simple(String key) {
        return key.substring(key.lastIndexOf('.', key.indexOf(' ')) + 1).replace(' ', '.');
    }

    private static String columns(Table t) {
        List<String> names = new ArrayList<String>();
        for (Column c : t.columns()) names.add(c.name);
        return String.join(", ", names);
    }
}
