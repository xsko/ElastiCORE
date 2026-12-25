package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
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

    /**
     * A list as the classes have it: its table, whether an annotation names it or JPA does, the table of the entity, the
     * columns of the entity's key in it, and those of the other end with the entity there - none for a list of values.
     */
    static final class Read {
        final String table;
        final boolean said;
        final String owner;
        final List<String> key;
        final List<String> other;
        final String target;

        Read(String table, boolean said, String owner, List<String> key, List<String> other, String target) {
            this.table = table;
            this.said = said;
            this.owner = owner;
            this.key = key;
            this.other = other;
            this.target = target;
        }

        /** Whether the two are the same columns seen from their two ends, one_id to other_id and other_id to one_id. */
        boolean theOtherWayRoundOf(Read that) {
            return !other.isEmpty() && !key.equals(other) && key.equals(that.other) && other.equals(that.key);
        }

        /** The columns of the other's a row of this list leaves empty, each NOT NULL; the column of a value is not. */
        List<String> leavesOut(Read that) {
            List<String> out = new ArrayList<String>(that.key);
            out.addAll(that.other);
            out.removeAll(key);
            out.removeAll(other);
            return out;
        }
    }

    /** Whether a model over JPA has a list in a value object or an @abstract class: the ones whose table may be renamed. */
    static boolean any(List<ECoreModel> models) {
        return any(models, "embeddable", "abstract");
    }

    /** Whether a class of the models over JPA has a list, one that says one of the words where some are given. */
    private static boolean any(List<ECoreModel> models, String... words) {
        for (ECoreModel m : models) {
            if (m == null || m.getEntityModels() == null) continue;
            if (RulesConfig.persistenceOfMode(m.getConfig("mode", "jpa")) != RulesConfig.Persistence.JPA) continue;
            ModelComponentItems<Entity> all = m.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                Entity e = all.get(i);
                if (words.length > 0 && !e.getMetaInfo().hasMetaAnnotation(words)) continue;
                ModelComponentItems<Field> fields = e.getItems();
                for (int k = 0; fields != null && k < fields.size(); k++) {
                    if (fields.get(k).getTypeInfo() != null
                            && fields.get(k).getTypeInfo().isList()) return true;
                }
            }
        }
        return false;
    }

    private static JpaSchemaReader reader(Collection<String> roots) {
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
        return reader;
    }

    /** The tables by the entity and the path of the list, {@code shop.Store home.helpers}. */
    static Map<String, Table> of(Collection<String> roots) {
        JpaSchemaReader reader = reader(roots);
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

    /**
     * Asks the classes the build wrote, which is what Hibernate reads, whether two lists are in one table: each reads the
     * rows of the other, and writes them again with every save. So no form of a model is left to what the rules expect of
     * it. Where the names the generator gives bring two lists together the build stops: nobody asked for it. Where the
     * model names the table itself, as {@code @jpa:JoinTable} does, it goes on and says so, for that built before.
     *
     * <p>Two lists are apart where they are one relation seen from its two ends, as friends and friendOf are, where the one
     * is the other, of an entity further down, and where the rows of two entities lie in one table. A condition tells their
     * rows apart, if a row of each can be stored at all.
     *
     * @param written the models of this run: another's classes are not its to refuse
     */
    static void check(Collection<String> roots, List<ECoreModel> models, Collection<ECoreModel> written) {
        if (!any(new ArrayList<ECoreModel>(models), new String[0])) return;
        JpaSchemaReader reader = reader(roots);
        reader.schema(reader.entityClasses());
        Map<String, Entity> entities = byName(models);
        Collection<String> ours = byName(written).keySet();
        Map<String, List<String>> inTable = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<String, Read> read : reader.listsRead().entrySet()) {
            String list = read.getKey();
            if (!ours.contains(entityOf(list))) continue;
            List<String> before = inTable.get(read.getValue().table);
            if (before == null) {
                before = new ArrayList<String>();
                inTable.put(read.getValue().table, before);
            }
            for (String other : before) {
                if (!apart(other, list, reader.listsRead(), entities))
                    refuse(other, list, reader.listsRead(), entities);
            }
            before.add(list);
        }
    }

    private static Map<String, Entity> byName(Collection<ECoreModel> models) {
        Map<String, Entity> out = new LinkedHashMap<String, Entity>();
        for (ECoreModel m : models) {
            if (m == null || m.getEntityModels() == null) continue;
            ModelComponentItems<Entity> all = m.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++)
                out.put(all.get(i).getIdentity().getName(), all.get(i));
        }
        return out;
    }

    /** Store of Store.home.helpers. */
    private static String entityOf(String list) {
        return list.substring(0, list.indexOf('.'));
    }

    private static boolean apart(String one, String other, Map<String, Read> lists, Map<String, Entity> entities) {
        Read a = lists.get(one);
        Read b = lists.get(other);
        String of = entityOf(one);
        String beside = entityOf(other);
        if (!of.equals(beside)) {
            // A row is of a class and of those above it: of two beside one another in one table it is the one's alone.
            boolean above = isAbove(of, beside, entities) || isAbove(beside, of, entities);
            boolean taken = one.substring(of.length()).equals(other.substring(beside.length()));
            if (above ? taken : a.owner.equals(b.owner)) return true;
        }
        return a.theOtherWayRoundOf(b) && isAbove(a.target, beside, entities) && isAbove(b.target, of, entities);
    }

    /** Two lists in one table: where the model asked for it, a warning of what comes of it; else the build stops. */
    private static void refuse(String one, String other, Map<String, Read> lists, Map<String, Entity> entities) {
        Read a = lists.get(one);
        Read b = lists.get(other);
        String entity = entityOf(other);
        boolean sameEntity = entity.equals(entityOf(one));
        Declared first = Declared.of(one, entities);
        Declared second = Declared.of(other, entities);
        String noRow = noRow(one, a, other, b);
        boolean condition = first.says(CONDITION) || second.says(CONDITION);
        if (condition && noRow == null) return;
        String domain = SpecFactory.domainClassNameOf(
                SpecFactory.modelOf(entity), entities.get(entity).getIdentity().getDomainId());
        // One list of a value held twice is one name, for two places.
        boolean twoLists = !sameEntity || !first.isTheFieldOf(second);
        boolean asked = (first.says(TABLE) || second.says(TABLE)) && first.knows(a) && second.knows(b);
        String own = aTableOfItsOwn(one, first, other, second, lists);
        if (condition || (twoLists && asked)) {
            // A row of each names a row of this entity and one of the target: with the same columns one table does.
            boolean alike = sameEntity && a.target != null && a.target.equals(b.target);
            SourceCode.dslWarnOnce(
                    noRow == null
                            ? String.format(
                                    "[%s] %s and %s are the same rows of table %s: give one a"
                                            + " @jpa:org.hibernate.annotations.%s(\"...\") or a table of its own",
                                    domain,
                                    one,
                                    other,
                                    b.table,
                                    b.other.isEmpty() ? "SQLRestriction" : "SQLJoinTableRestriction")
                            : String.format(
                                    "[%s] %s and %s both write table %s, and %s. %s%s",
                                    domain,
                                    one,
                                    other,
                                    b.table,
                                    noRow,
                                    own,
                                    alike ? ", or both the same columns (joinColumns, inverseJoinColumns)" : ""));
            return;
        }
        ModelCheck.fail(String.format(
                "[%s] %s: %s is in the table %s, and so is %s - %s. %s.",
                domain,
                entity,
                other.substring(entity.length() + 1),
                b.table,
                sameEntity ? one.substring(entity.length() + 1) : one,
                noRow == null ? "each would read the rows of the other and write them again with every save" : noRow,
                own));
    }

    /** What keeps a row out of the one list or of both: a column of the other's it leaves empty. Null where nothing does. */
    private static String noRow(String one, Read a, String other, Read b) {
        List<String> ofTheFirst = b.leavesOut(a);
        List<String> ofTheSecond = a.leavesOut(b);
        if (ofTheFirst.isEmpty() && ofTheSecond.isEmpty()) return null;
        boolean both = !ofTheFirst.isEmpty() && !ofTheSecond.isEmpty();
        List<String> columns = new ArrayList<String>(ofTheFirst);
        columns.addAll(ofTheSecond);
        return (both ? "each" : ofTheFirst.isEmpty() ? one : other)
                + " leaves out a column of the other that is NOT NULL (" + String.join(", ", columns)
                + "), so no row can be stored in " + (both ? "either" : "it");
    }

    /** What to write: on the list an entity declares itself, for elsewhere the name is every place's, or on the one named. */
    private static String aTableOfItsOwn(
            String one, Declared first, String other, Declared second, Map<String, Read> lists) {
        String named = second.isTheEntitys() ? other : first.isTheEntitys() ? one : null;
        if (named == null && !first.isTheFieldOf(second))
            named = second.says(TABLE) ? other : first.says(TABLE) ? one : null;
        if (named == null) {
            return "Hold the list on " + entityOf(other) + " itself, "
                    + (first.inAValue || second.inAValue
                            ? "or give each place a value type of its own"
                            : "in a table of its own");
        }
        return String.format(
                "Give %s a table of its own: @jpa:%s(name=\"...\")",
                named, lists.get(named).other.isEmpty() ? "CollectionTable" : "JoinTable");
    }

    /** Whether the one is the other or a class above it: a list it takes over is the same one, in the same table. */
    private static boolean isAbove(String one, String other, Map<String, Entity> entities) {
        Entity x = entities.get(other);
        for (int i = 0; x != null && i < 50; i++) {
            if (x.getIdentity().getName().equals(one)) return true;
            x = SpecFactory.entityAbove(x);
        }
        return false;
    }

    /** Hibernate's annotations of the rows a list has of its table. */
    private static final String CONDITION =
            "(?:sql(?:join(?:table)?)?restriction|where(?:jointable)?|filter(?:jointable)?s?)";

    /** JPA's annotations that name the table of a list. */
    private static final String TABLE = "(?:collection|join)table";

    /** The field of the model a list is, and the class it is declared in; no field where the model has none of the name. */
    private static final class Declared {
        final Entity by;
        final Field field;
        final boolean inAValue;

        private Declared(Entity by, Field field, boolean inAValue) {
            this.by = by;
            this.field = field;
            this.inAValue = inAValue;
        }

        /** By the path from the entity: the list {@code Store.home.helpers} is a field of Place. */
        static Declared of(String list, Map<String, Entity> entities) {
            String[] path = list.split("\\.", -1);
            Entity at = entities.get(path[0]);
            for (int i = 1; at != null && i < path.length; i++) {
                Entity by = at;
                Field field = named(by, path[i]);
                for (int k = 0; field == null && k < 50; k++) {
                    by = SpecFactory.entityAbove(by);
                    if (by == null) break;
                    field = named(by, path[i]);
                }
                if (field == null) break;
                if (i == path.length - 1) return new Declared(by, field, i > 1);
                at = SpecFactory.globalEntity(field.getTypeInfo().getCoreItemType());
            }
            return new Declared(null, null, true);
        }

        private static Field named(Entity e, String name) {
            return e.getItems() == null ? null : e.getItems().findByName(name);
        }

        boolean isTheFieldOf(Declared that) {
            return field != null
                    && that.field != null
                    && field.getName().equals(that.field.getName())
                    && by.getIdentity().getName().equals(that.by.getIdentity().getName());
        }

        /** Whether the model writes such an annotation on it, as {@code @jpa:JoinTable}. */
        boolean says(String annotation) {
            if (field == null || field.getAnnotationMap() == null) return false;
            for (String word : field.getAnnotationMap().keySet()) {
                if (word.toLowerCase(Locale.ROOT).matches("(?:jpa|entity):(?:[\\w.]*\\.)?" + annotation)) return true;
            }
            return false;
        }

        /**
         * Whether the model knows the table's name: it says it, or the table has the name JPA gives it, as in every
         * release. The one a further place of a value or of an @abstract class has is the generator's (ValueLists).
         */
        boolean knows(Read list) {
            return says(TABLE) || isTheEntitys() || !list.said;
        }

        /** Whether an entity declares it itself: no other place takes over what is said on it. */
        boolean isTheEntitys() {
            return field != null && !inAValue && !SpecFactory.isFrame(by);
        }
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
