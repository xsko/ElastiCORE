package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.loader.DslLocations;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisTables;
import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.Database;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Two fields of an entity in one column. A relation read through a field (@joinBy) is such a pair: the field writes the
 * column, and what the two lines say of it differently is said here. Two that both write it are never stored: Hibernate
 * does not start on them, and over MyBatis every INSERT and UPDATE names the column twice.
 */
final class TwoFieldsOneColumn {

    private TwoFieldsOneColumn() {}

    static void check(List<EntitySpec> entities, boolean mybatis, boolean kotlin) {
        for (EntitySpec e : entities) {
            if (e.hasMeta("embeddable")) continue;
            // Seen to fail in Java; what a Kotlin application does with it is not known.
            if (!kotlin) writers(e, mybatis);
            for (FieldSpec f : MyBatisSql.fields(e)) {
                FieldSpec by = MyBatisSql.joinedBy(e, f);
                // The key a reference is held by is not a line of the model's (IdReferences), and says what the
                // relation does.
                if (by != null && !by.hasDsl("idof")) contradiction(e, f, by);
            }
        }
    }

    /** The fields that write each column: one alone may. */
    private static void writers(EntitySpec e, boolean mybatis) {
        Map<String, FieldSpec> writes = new LinkedHashMap<String, FieldSpec>();
        for (FieldSpec f : MyBatisSql.fields(e)) {
            if (saysItsColumnItself(f)) continue;
            if (MyBatisSql.isValue(e, f)) {
                one(e, writes, MyBatisSql.column(f), f, mybatis);
            } else if (MyBatisSql.isEmbedded(e, f)) {
                for (MyBatisSql.Part p : MyBatisSql.parts(e, f)) {
                    if (saysItsColumnItself(p.field)) continue;
                    if (MyBatisSql.isValue(e, p.field)) one(e, writes, p.column, f, mybatis);
                    // With @embedded(prefix) the column is not the reference's own.
                    else if (p.column.equals(MyBatisSql.column(p.field)))
                        reference(e, e.related(f.coreItemType()), writes, p.field, f, mybatis);
                }
            } else {
                reference(e, e, writes, f, f, mybatis);
            }
        }
    }

    /** The key a reference stores: a field of the entity, or of the value object it is in. */
    private static void reference(
            EntitySpec e,
            EntitySpec holder,
            Map<String, FieldSpec> writes,
            FieldSpec reference,
            FieldSpec in,
            boolean mybatis) {
        if (!MyBatisSql.isToOne(holder, reference)) return;
        EntitySpec target = holder.related(reference.coreItemType());
        if (target == null || target.pkFields().size() != 1) return;
        one(e, writes, MyBatisSql.foreignKey(reference, target), in, mybatis);
    }

    /** One the database writes, or whose column a JPA annotation of the model's own names. */
    private static boolean saysItsColumnItself(FieldSpec f) {
        return f.hasDsl("discriminator")
                || f.hasDsl("deleted")
                || says(f, "column")
                || says(f, "joincolumn")
                || says(f, "joincolumns")
                || says(f, "mapsid")
                || says(f, "attributeoverride")
                || says(f, "attributeoverrides")
                || says(f, "associationoverride")
                || says(f, "associationoverrides");
    }

    /** By its short name, or as {@code @jpa:jakarta.persistence.JoinColumn}. */
    private static boolean says(FieldSpec f, String annotation) {
        return f.hasDsl("jpa:" + annotation) || f.hasDsl("jpa:jakarta.persistence." + annotation);
    }

    private static void one(EntitySpec e, Map<String, FieldSpec> writes, String column, FieldSpec f, boolean mybatis) {
        FieldSpec first = writes.get(column);
        if (first == null) {
            writes.put(column, f);
            return;
        }
        if (first == f) return;
        // Where the names come from a dictionary, it has said so of the two already (PhysicalNames.settle).
        String named = String.format(
                "[%s] %s.%s and %s.%s are both the column ",
                e.domainName(), e.getName(), first.name(), e.getName(), f.name());
        for (String said : ModelCheck.failures()) if (said.contains(named)) return;
        String text = String.format(
                "[%s] %s.%s is stored in the column %s, and so is %s%s: ",
                e.domainName(), e.getName(), f.name(), column, first.name(), place(e, first));
        String todo = MyBatisSql.isToOne(e, f) && MyBatisSql.isValue(e, first)
                ? " - @joinBy(" + first.name() + ") reads the relation through " + first.name()
                : " - name another column with @column, or leave one of the two out";
        if (mybatis) {
            SourceCode.dslWarnOnce(text + "every create and update fails with \"Duplicate column name\"" + todo);
        } else {
            ModelCheck.fail(text + "the application does not start on two fields that write one column" + todo);
        }
    }

    private static void contradiction(EntitySpec e, FieldSpec relation, FieldSpec by) {
        EntitySpec target = e.related(relation.coreItemType());
        if (target == null || target.pkFields().size() != 1) return;
        FieldSpec key = target.pkField();
        if (key == null || !MyBatisSql.isValue(target, key)) return;
        String of = String.format(
                "[%s] %s.%s holds the key of %s%s, ",
                e.domainName(), e.getName(), by.name(), relation.name(), place(e, relation));
        Column held;
        Column keyed;
        try {
            held = MyBatisTables.column(e, by, "held");
            keyed = MyBatisTables.column(target, key, "held");
        } catch (IllegalArgumentException noColumnType) {
            return;
        }
        if (!held.sameStorage(keyed)) {
            java.util.List<String> without = new java.util.ArrayList<String>();
            for (Database db : Database.values()) if (!db.takes(held, keyed, 0)) without.add(db.title);
            SourceCode.dslWarnOnce(String.format(
                    "%sand %s.%s is not of its type: %s here, %s there. The column is as %s says; write %s: %s, as the key%s",
                    of,
                    target.getName(),
                    key.name(),
                    said(by),
                    said(key),
                    by.name(),
                    by.name(),
                    said(key),
                    without.isEmpty()
                            ? ""
                            : " - the DDL has no foreign key between the two for " + String.join(", ", without)));
        }
        if (relation.required() && !by.required() && by != e.pkField()) {
            SourceCode.dslWarnOnce(String.format(
                    "%swhich is required while %s may be empty. The column is as %s says; write %s: %s!",
                    of, by.name(), by.name(), by.name(), said(by)));
        }
    }

    /** The type as the DSL has it: string(12). */
    static String said(FieldSpec f) {
        String info = String.valueOf(f.raw().getTypeInfo().getInitTypeInfo()).trim();
        if (info.endsWith("!")) info = info.substring(0, info.length() - 1).trim();
        if (info.contains("(")) return info;
        if (f.hasPrecisionScale()) return info + "(" + f.precision() + "," + f.scale() + ")";
        return f.rawLength() > 0 ? info + "(" + f.rawLength() + ")" : info;
    }

    private static String place(EntitySpec e, FieldSpec f) {
        String place = DslLocations.fieldPlace(e.domainName(), e.getName(), f.name());
        return place == null ? "" : " (" + place + ")";
    }
}
