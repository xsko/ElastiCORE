package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.UpgradeNotes;
import io.elasticore.base.model.pub.rules.ValuePart;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import io.elasticore.base.model.pub.rules.schema.ColumnRename;
import io.elasticore.base.util.ConsoleLog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The column @column (@col, @db) names on a field whose type is none of the DSL's own - an enumeration above all. The
 * code 2.x generates reads that name on the DSL's own types only and keeps an enumeration in the column of the field's
 * name, and until 3.1 the 3.0 code over JPA did too; over MyBatis it read @column and @col, and not @db. The 3.0 code
 * reads all three, on every field that is kept in one column. It is said here once, on the field (Field.NAMED_COLUMN),
 * so that whoever asks the field its column is told the same.
 *
 * An @Index that calls such a column by its field calls it by its name. What it was called before is known here too: a
 * migration renames it (SchemaDiff), elcoreMigrationCheck lists it, and the build that changes it says so (changedSince).
 */
final class NamedColumns {

    /** A field whose column is called otherwise since 3.1, both names in lower case. */
    private static final class Renamed {
        final String place;
        final Entity declaredIn;
        final String was;
        final String now;

        /** The entities whose rows have the column, each with its model. */
        final Map<String, ECoreModel> holders = new LinkedHashMap<String, ECoreModel>();

        /** Those whose rows had it in 3.0 as well: what a value object inherits was not stored there. */
        final Map<String, ECoreModel> hadIt = new LinkedHashMap<String, ECoreModel>();

        /** The field as schema.yml lists it, {@code Entity.field}: where it is declared, and in each heir. */
        final Set<String> listed = new HashSet<String>();

        final Field field;
        final ECoreModel model;

        /** The entities that have the field, own, inherited or a value object's, each with those whose table its rows lie in. */
        final Map<String, Set<String>> having = new LinkedHashMap<String, Set<String>>();

        /** What has to go before it by hand; null for nothing. */
        String hint;

        /** For the lists (UpgradeSection.renamedColumns). */
        String said() {
            return was + "\t" + now + (hint == null ? "" : "\t" + hint);
        }

        Renamed(String place, ECoreModel model, Entity declaredIn, Field field, String was, String now) {
            this.model = model;
            this.field = field;
            this.place = place;
            this.declaredIn = declaredIn;
            this.was = was;
            this.now = now;
        }
    }

    private final List<Renamed> renamed = new ArrayList<Renamed>();

    private final IdentityHashMap<Field, Renamed> before = new IdentityHashMap<Field, Renamed>();

    /** The fields kept in a column of another name than theirs, and the column of theirs: since 3.1 or, over MyBatis, before. */
    private final IdentityHashMap<Field, String> byField = new IdentityHashMap<Field, String>();

    /** The columns the schema.yml of the last build had, by Entity.field; empty without one. */
    private Map<String, String> last = new HashMap<String, String>();

    /**
     * Whether the column by the field's name was another field's of the entity in the last build, which did not have this
     * one. One that has neither is only an older file: a project may keep schema.yml out of version control.
     */
    private boolean fresh(Renamed r) {
        boolean taken = false;
        for (String field : r.listed) {
            if (last.containsKey(field)) return false;
            String entity = field.substring(0, field.indexOf('.') + 1);
            for (Map.Entry<String, String> had : last.entrySet())
                taken |= had.getKey().startsWith(entity) && had.getValue().equals(r.was);
        }
        return taken;
    }

    /**
     * Reads the names of every model, then the indexes: an entity's column may come from another model's entity.
     *
     * @param schemaYml what the last build wrote, or null
     */
    static NamedColumns read(List<ECoreModel> models, String schemaYml) {
        NamedColumns out = new NamedColumns();
        if (schemaYml != null) out.last = columnsOf(schemaYml);
        for (ECoreModel m : models) {
            BaseECoreModelContext.workOn(m);
            for (Entity e : entitiesOf(m)) for (Field f : fieldsOf(e)) out.name(m, e, f);
        }
        if (out.byField.isEmpty()) return out;
        for (ECoreModel m : models) {
            BaseECoreModelContext.workOn(m);
            for (Entity e : entitiesOf(m)) {
                out.index(e);
                out.hold(e, m);
            }
        }
        out.order();
        for (Renamed r : out.renamed) {
            // A value object's part under a prefix is called as it was.
            if (!r.hadIt.isEmpty()) UpgradeNotes.record(UpgradeNotes.Kind.NAMED_COLUMN, r.place, r.said());
        }
        return out;
    }

    /**
     * In an order a hand can make them in: a name goes from one column to another only once it is free, and two that
     * change places go over a name in between. The migrations find their own for each table (ColumnRename.steps).
     */
    private void order() {
        for (Renamed r : renamed) {
            Set<String> others = new java.util.TreeSet<String>();
            for (String e : r.having.keySet()) others.addAll(keeping(r.was, e));
            if (!others.isEmpty())
                r.hint = "`" + r.was + "` stays for " + String.join(", ", others) + ": add `" + r.now
                        + "` and copy the values of the other rows into it";
        }
        List<Renamed> left = new ArrayList<Renamed>(renamed);
        renamed.clear();
        while (!left.isEmpty()) {
            Renamed next = null;
            for (Renamed r : left) if (next == null && holderOf(r.now, r, left) == null) next = r;
            // Round in a circle: the first goes over a name in between.
            if (next == null) {
                next = left.get(0);
                next.hint = "`" + next.now
                        + "` is the name of another until then: rename that one to a name in between first";
            } else if (next.hint == null && holderOf(next.now, next, renamed) != null) {
                next.hint = "once `" + next.now + "` is free";
            }
            left.remove(next);
            renamed.add(next);
        }
    }

    /** The one of these that was called so in the rows of an entity the other is in. */
    private static Renamed holderOf(String name, Renamed other, List<Renamed> of) {
        for (Renamed r : of) {
            if (r != other
                    && r.was.equals(name)
                    && !java.util.Collections.disjoint(r.holders.keySet(), other.holders.keySet())) return r;
        }
        return null;
    }

    /** The names of the columns of each entity that is called the same as ever, and the entities its rows lie in. */
    private final Map<String, Set<String>> kept = new LinkedHashMap<String, Set<String>>();

    private final Map<String, Set<String>> tables = new HashMap<String, Set<String>>();

    /**
     * For the migrations: each field in the tables of the entities that have it, and the fields of other entities of the
     * same table that keep a column of one of the names - its values are theirs as well.
     */
    List<ColumnRename> renames() {
        List<ColumnRename> out = new ArrayList<ColumnRename>();
        List<ColumnRename> beside = new ArrayList<ColumnRename>();
        for (Renamed r : renamed) {
            for (Map.Entry<String, Set<String>> e : r.having.entrySet()) {
                ColumnRename one = new ColumnRename(e.getKey(), r.field.getName(), r.was, r.now, e.getValue());
                out.add(fresh(r) ? one.fresh() : one);
                for (String name : new String[] {r.was, r.now}) {
                    for (String other : keeping(name, e.getKey()))
                        beside.add(new ColumnRename(other, name, name, name, tables.get(other)));
                }
            }
        }
        out.addAll(beside);
        return out;
    }

    /** The other entities whose rows lie in a table with those of this one and keep a column of the name. */
    private List<String> keeping(String name, String entity) {
        List<String> out = new ArrayList<String>();
        Set<String> mine = tables.get(entity);
        for (Map.Entry<String, Set<String>> other : kept.entrySet()) {
            Set<String> its = tables.get(other.getKey());
            // One above or below it has the column in the same row: that is no other's.
            if (!other.getValue().contains(name) || mine.contains(other.getKey()) || its.contains(entity)) continue;
            if (!java.util.Collections.disjoint(mine, its)) out.add(other.getKey());
        }
        return out;
    }

    private static final Pattern SCHEMA_ENTITY = Pattern.compile("  (\\w+):\\s*");
    private static final Pattern SCHEMA_COLUMN = Pattern.compile("      (\\w+): .*?@Column\\(name = \"([^\"]+)\".*");

    /** The columns a schema.yml has, by Entity.field, as Spring writes them. */
    private static Map<String, String> columnsOf(String schemaYml) {
        Map<String, String> columns = new HashMap<String, String>();
        String entity = null;
        for (String line : schemaYml.split("\\r?\\n", -1)) {
            Matcher m = SCHEMA_ENTITY.matcher(line);
            if (m.matches()) entity = m.group(1);
            m = SCHEMA_COLUMN.matcher(line);
            if (m.matches())
                columns.put(
                        entity + "." + m.group(1),
                        MyBatisSql.springName(m.group(2)).toLowerCase(Locale.ROOT));
        }
        return columns;
    }

    /**
     * The columns that change with this build, by field ({@code was TAB now}): those the schema.yml the last build
     * wrote still calls by the old name. A model whose migrations rename them is left out.
     */
    Map<String, String> changedSince(
            String schemaYml, Predicate<ECoreModel> migrated, Predicate<ECoreModel> generated) {
        Map<String, String> columns = columnsOf(schemaYml);
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Renamed r : renamed) {
            boolean old = false;
            for (String field : r.listed) old |= r.was.equals(columns.get(field));
            if (!old) continue;
            if (!generated.test(r.model)) {
                waiting.add(r);
                continue;
            }
            for (ECoreModel holder : r.hadIt.values()) {
                if (!migrated.test(holder)) out.put(r.place, r.said());
            }
        }
        return out;
    }

    /** The fields whose code this run did not write: it calls the column as before, and a later run says that it changes. */
    private final List<Renamed> waiting = new ArrayList<Renamed>();

    /** Writes schema.yml with those columns as the code there has them. */
    void asTheCodeIs(Runnable write) {
        for (Renamed r : waiting) r.field.getAnnotationMap().remove(Field.NAMED_COLUMN);
        try {
            write.run();
        } finally {
            for (Renamed r : waiting)
                r.field
                        .getAnnotationMap()
                        .put(Field.NAMED_COLUMN, Annotation.create(Field.NAMED_COLUMN, named.get(r.field)));
        }
    }

    private final IdentityHashMap<Field, String> named = new IdentityHashMap<Field, String>();

    private void name(ECoreModel model, Entity e, Field f) {
        sayUnread(e, f);
        if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType() || !inOneColumn(f)) return;
        RulesConfig.Persistence store = RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa"));
        String column = trimmed(f.getAnnotationValue("column", "col"));
        boolean read = store == RulesConfig.Persistence.MYBATIS && column != null;
        // A document keeps a field under the name @column or @col gives it, and does not read @db (MongoDocs).
        if (column == null && store != RulesConfig.Persistence.MONGO) {
            column = trimmed(f.getAnnotationValue(EntityAnnotation.COLUMN_NAME));
        }
        if (column == null) return;
        f.getAnnotationMap().put(Field.NAMED_COLUMN, Annotation.create(Field.NAMED_COLUMN, column));
        named.put(f, column);

        String now = MyBatisSql.springName(column).toLowerCase(Locale.ROOT);
        String was = MyBatisSql.springName(f.getName()).toLowerCase(Locale.ROOT);
        if (store == RulesConfig.Persistence.MONGO || now.equals(was)) return;
        byField.put(f, was);
        if (read) return;
        String place =
                "[" + model.getInternalDomainName() + "] " + e.getIdentity().getName() + "." + f.getName();
        Renamed r = new Renamed(place, model, e, f, was, now);
        renamed.add(r);
        before.put(f, r);
    }

    /** The renamed columns in the rows of an entity: of its own and inherited fields, and of its value objects'. */
    private void hold(Entity e, ECoreModel model) {
        boolean rows = !isValue(e) && !isFrame(e);
        boolean myBatis = RulesConfig.mybatis(model.getConfig("mode"));
        ListMap<String, Field> all = e.getAllFieldListMap();
        String name = e.getIdentity().getName();
        if (rows) {
            tables.put(name, tablesOf(e, model));
            kept.put(name, new HashSet<String>());
        }
        for (Field f : all.getList()) {
            if (rows) keep(f, name);
            Renamed own = before.get(f);
            if (own != null) {
                own.listed.add(e.getIdentity().getName() + "." + f.getName());
                if (rows) inRowsOf(e, model, own, true);
            }
            if (!rows) continue;
            for (ValuePart part : partsOf(f)) {
                keep(part.field, name);
                Renamed r = before.get(part.field);
                if (r == null) continue;
                // 3.0 stored what a value object inherits over JPA alone, and there from an @abstract parent alone.
                Field last = part.through.isEmpty() ? f : part.through.get(part.through.size() - 1);
                boolean inherited = !r.declaredIn
                        .getIdentity()
                        .getName()
                        .equals(valueOf(last).getIdentity().getName());
                inRowsOf(e, model, r, !inherited || (!myBatis && !isValue(r.declaredIn)));
            }
        }
    }

    /** An entity's rows, and those of the entities above it whose table they lie in too. */
    private static void inRowsOf(Entity e, ECoreModel model, Renamed r, boolean before) {
        Set<String> of = tablesOf(e, model);
        r.having.put(e.getIdentity().getName(), of);
        for (String name : of) {
            r.holders.put(name, model);
            if (before) r.hadIt.put(name, model);
        }
    }

    /** The entity and those above it whose table its rows lie in too. */
    private static Set<String> tablesOf(Entity e, ECoreModel model) {
        Set<String> seen = new java.util.LinkedHashSet<String>();
        Entity at = e;
        while (at != null && seen.add(at.getIdentity().getName())) at = parent(at, model);
        return seen;
    }

    /** Notes the column of a field that is called as ever, in the rows of the entity. */
    private void keep(Field f, String entity) {
        if (before.containsKey(f) || f.getTypeInfo() == null || !inOneColumn(f)) return;
        String column = f.getDbColumnName() == null ? f.getName() : f.getDbColumnName();
        kept.get(entity).add(MyBatisSql.springName(column).toLowerCase(Locale.ROOT));
    }

    /** The parts of a value object that lie in the row under their own names: no prefix stands before them. */
    private static List<ValuePart> partsOf(Field f) {
        List<ValuePart> out = new ArrayList<ValuePart>();
        Entity value = valueOf(f);
        if (value == null) return out;
        String prefix = f.getAnnotationValue(EntityAnnotation.EMBEDDED_PREFIX);
        for (ValuePart part : ValuePart.of(value, name -> component(name, Entity.class))) {
            if (part.prefixed(prefix) == null) out.add(part);
        }
        return out;
    }

    /** The value object the field holds, one or a list of them; null for any other type. */
    private static Entity valueOf(Field f) {
        Entity value =
                f.getTypeInfo() == null ? null : component(f.getTypeInfo().getCoreItemType(), Entity.class);
        return value != null && isValue(value) ? value : null;
    }

    private static boolean isValue(Entity e) {
        return e.getMetaInfo().hasMetaAnnotation("embeddable");
    }

    /** Plain {@code @abstract}: its fields lie in the rows of those that extend it; {@code @abstract(entity)} has rows. */
    private static boolean isFrame(Entity e) {
        return e.getMetaInfo().hasMetaAnnotation("abstract")
                && !"entity"
                        .equalsIgnoreCase(String.valueOf(e.getMetaInfo().getMetaAnnotationValue("abstract"))
                                .trim());
    }

    /** The entity whose table a subclass's rows lie in too: its parent, unless each class has a table of its own. */
    private static Entity parent(Entity e, ECoreModel model) {
        Entity parent = component(SpecFactory.parentOf(e, model), Entity.class);
        if (parent == null || parent.getMetaInfo().getMetaAnnotationMap() == null) return parent;
        for (Map.Entry<String, Annotation> en :
                parent.getMetaInfo().getMetaAnnotationMap().entrySet()) {
            String said = en.getKey().contains("jpa:") || en.getKey().contains("entity:")
                    ? String.valueOf(en.getValue())
                    : "";
            if (said.contains("JOINED") || said.contains("TABLE_PER_CLASS")) return null;
        }
        return parent;
    }

    /** {@code @col(unique=true)}: the word gives the name alone, so a column it means to be unique is not. */
    private static void sayUnread(Entity e, Field f) {
        for (String word : EntityAnnotation.COLUMN_NAME) {
            Properties given =
                    f.getAnnotation(word) == null ? null : f.getAnnotation(word).getProperties();
            if (given == null) continue;
            Map<String, String> instead = new LinkedHashMap<String, String>();
            String length = given.getProperty("length");
            if (length != null && !length.trim().equals(String.valueOf(f.getLength())))
                instead.put("length=" + length, "string(" + length + ")");
            if ("true".equals(given.getProperty("unique")) && !f.hasAnnotation("unique"))
                instead.put("unique=true", "@unique");
            if ("false".equals(given.getProperty("nullable")) && !f.hasAnnotation(EntityAnnotation.NOT_NULL))
                instead.put("nullable=false", "! after the type");
            for (Map.Entry<String, String> en : instead.entrySet()) {
                ConsoleLog.storeLog(
                        "DSL_WARN",
                        String.format(
                                "[%s] %s.%s: @%s(%s) is not read - the word gives the column's name only; write %s",
                                e.getIdentity().getDomainId(),
                                e.getIdentity().getName(),
                                f.getName(),
                                word,
                                en.getKey(),
                                en.getValue()));
            }
        }
    }

    /** Whether the value lies in a column of the row: neither a relation or a value object nor a list of codes. */
    private static boolean inOneColumn(Field f) {
        String type = f.getTypeInfo().getCoreItemType();
        return !f.hasAnnotation("transient", "formula")
                && component(type, Entity.class) == null
                && !(f.getTypeInfo().isList() && component(type, EnumModel.class) != null);
    }

    /** An @Index that calls a column by the name it had, or by its field, calls it by the one it has now. */
    private void index(Entity e) {
        Annotation index = e.getMetaInfo().getMetaAnnotation("index");
        if (index == null) return;
        Map<String, String> now = new HashMap<String, String>();
        ListMap<String, Field> all = e.getAllFieldListMap();
        for (Field f : all.getList()) {
            called(f, now);
            // A list of values has a table of its own.
            if (f.getTypeInfo() == null || f.getTypeInfo().isList()) continue;
            for (ValuePart part : partsOf(f)) called(part.field, now);
        }
        // A name another column of the row has is that column's.
        for (Field f : all.getList()) {
            taken(f, now);
            if (f.getTypeInfo() == null || f.getTypeInfo().isList()) continue;
            for (ValuePart part : partsOf(f)) taken(part.field, now);
        }
        if (now.isEmpty()) return;
        for (Annotation one : index.getSiblings()) {
            String list =
                    one.getProperties() == null ? null : one.getProperties().getProperty("columnList");
            if (list == null) continue;
            List<String> columns = new ArrayList<String>();
            for (String part : list.split(",", -1)) {
                // A column, and the order it may be followed by.
                String[] words = part.trim().split("\\s+", 2);
                String column = now.get(words[0].toLowerCase(Locale.ROOT));
                columns.add(column == null ? part : words.length > 1 ? column + " " + words[1] : column);
            }
            one.getProperties().setProperty("columnList", String.join(",", columns));
        }
    }

    private void called(Field f, Map<String, String> now) {
        String was = byField.get(f);
        if (was == null) return;
        now.put(was, f.getDbColumnName());
        now.put(f.getName().toLowerCase(Locale.ROOT), f.getDbColumnName());
    }

    private static void taken(Field f, Map<String, String> now) {
        if (f.getTypeInfo() == null || !inOneColumn(f)) return;
        String column = f.getDbColumnName() == null ? f.getName() : f.getDbColumnName();
        // Both ways an index may spell it: gradeCode, and the grade_code it is in the table.
        for (String spelled : new String[] {column, MyBatisSql.springName(column)}) {
            String key = spelled.toLowerCase(Locale.ROOT);
            // Its own column under another spelling is no other's: gradeCode @column(GRADECODE).
            if (!column.equals(now.get(key))) now.remove(key);
        }
    }

    private static <T> T component(String type, Class<T> kind) {
        ECoreModelContext all = BaseECoreModelContext.getContext();
        return all == null || type == null ? null : all.findModelComponent(type, kind);
    }

    private static List<Entity> entitiesOf(ECoreModel model) {
        List<Entity> out = new ArrayList<Entity>();
        if (model == null || model.getEntityModels() == null) return out;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) out.add(all.get(i));
        return out;
    }

    private static List<Field> fieldsOf(Entity e) {
        List<Field> out = new ArrayList<Field>();
        ModelComponentItems<Field> all = e.getItems();
        for (int i = 0; all != null && i < all.size(); i++) out.add(all.get(i));
        return out;
    }

    private static String trimmed(String name) {
        return name == null || name.trim().isEmpty() ? null : name.trim();
    }
}
