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
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import io.elasticore.base.util.ConsoleLog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * The column @column (@col, @db) names on a field whose type is none of the DSL's own - an enumeration above all. The
 * code 2.x generates reads that name on the DSL's own types only and keeps an enumeration in the column of the field's
 * name, and until 3.1 the 3.0 code over JPA did too; over MyBatis it read @column and @col, and not @db. The 3.0 code
 * reads all three, on every field that is kept in one column. It is said here once, on the field (Field.NAMED_COLUMN),
 * so that whoever asks the field its column is told the same.
 *
 * What such a column was called before is known here too: a migration renames it (SchemaDiff), an @Index that says the
 * old name says the new one, and elcoreMigrationCheck lists it.
 */
final class NamedColumns {

    /** The columns called otherwise since 3.1, in lower case: {name, name before}. */
    private final List<String[]> renamed = new ArrayList<String[]>();

    private final IdentityHashMap<Field, String> before = new IdentityHashMap<Field, String>();

    /** Reads the names of every model, then the indexes: an entity's column may come from another model's entity. */
    static NamedColumns read(List<ECoreModel> models) {
        NamedColumns out = new NamedColumns();
        for (ECoreModel m : models) for (Entity e : entitiesOf(m)) for (Field f : fieldsOf(e)) out.name(m, e, f);
        if (out.before.isEmpty()) return out;
        for (ECoreModel m : models) for (Entity e : entitiesOf(m)) out.index(e);
        return out;
    }

    List<String[]> renamed() {
        return renamed;
    }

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

        String now = MyBatisSql.springName(column).toLowerCase(Locale.ROOT);
        String was = MyBatisSql.springName(f.getName()).toLowerCase(Locale.ROOT);
        if (read || store == RulesConfig.Persistence.MONGO || now.equals(was)) return;
        renamed.add(new String[] {now, was});
        before.put(f, was);
        UpgradeNotes.record(
                UpgradeNotes.Kind.NAMED_COLUMN,
                "[" + model.getInternalDomainName() + "] " + e.getIdentity().getName() + "." + f.getName(),
                was + "\t" + now);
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
            // The parts of a value object without a prefix lie in the row under their own names.
            Entity value = component(f.getTypeInfo().getCoreItemType(), Entity.class);
            if (value == null
                    || !value.getMetaInfo().hasMetaAnnotation("embeddable")
                    || f.getAnnotationValue(EntityAnnotation.EMBEDDED_PREFIX) != null) continue;
            for (Field part : fieldsOf(value)) called(part, now);
        }
        // A name another field's column has now is that column's.
        for (Field f : all.getList()) {
            if (f.getDbColumnName() != null) now.remove(f.getDbColumnName().toLowerCase(Locale.ROOT));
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
        String was = before.get(f);
        if (was == null) return;
        now.put(was, f.getDbColumnName());
        now.put(f.getName().toLowerCase(Locale.ROOT), f.getDbColumnName());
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
