package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.Table;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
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
        return out;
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
