package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSchemaRules;
import io.elasticore.base.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * What a JPA entity cannot be generated as, or cannot be created as, said
 * before its code is written - rather than found by the compiler or by the
 * database at the first start.
 */
public final class EntityChecks {

    private EntityChecks() {}

    /**
     * Why the key of an entity with @expose, @service or @repository cannot hold a relation, or null. The controller
     * takes each key field as a path variable, and the service a row's key as the DTO has it: a relation there is the
     * related entity itself, or its DTO, and the code does not compile. Nor does Spring Data start a repository of an
     * entity whose only key is a relation; one of a composite key it does.
     */
    public static String relationInServedKey(EntitySpec e, String word) {
        List<String> relations = new ArrayList<String>();
        for (FieldSpec f : e.servedKey()) {
            if (f.isEntityRef()) relations.add(f.name() + ": " + f.coreItemType());
        }
        if (relations.isEmpty()) return null;
        boolean single = e.servedKey().size() == 1;
        if (!single && "repository".equals(word)) return null;
        if (single || !"expose".equals(word)) {
            return String.format(
                    "[elcore3] %s.%s: its %s the relation %s, and @%s finds a row by its key's value, which a relation"
                            + " is not - key it by the related key's value (%s), or take @%s off",
                    e.domainClassName(),
                    e.getName(),
                    single ? "key is" : "composite key holds",
                    String.join(", ", relations),
                    word,
                    example(e),
                    word);
        }
        return String.format(
                "[elcore3] %s.%s: its composite key holds the relation %s, and an exposed entity's controller takes"
                        + " each key field in the path, which a relation cannot be - key it by the related key's value"
                        + " (%s), or do not expose it",
                e.domainClassName(), e.getName(), String.join(", ", relations), example(e));
    }

    /** The key by value a relation in the key would be written as: ledgerId: long @id. */
    private static String example(EntitySpec e) {
        for (FieldSpec f : e.servedKey()) {
            if (!f.isEntityRef()) continue;
            String type = e.isRelatedKey(f) ? e.keyTypeName(f) : "Long";
            if (type.endsWith("Identity")) return "the fields of " + type + ", each @id";
            type = "Integer".equals(type)
                    ? "int"
                    : "Long".equals(type) ? "long" : "String".equals(type) ? "string" : type;
            return StringUtils.uncapitalize(f.coreItemType()) + "Id: " + type + " @id";
        }
        return "";
    }

    /**
     * The table and the columns of a JPA entity that a database of the four
     * reserves, as MyBatis says them: Hibernate quotes nothing by default, so
     * CREATE TABLE "order" or a column "group" is refused there.
     */
    public static String reservedNames(EntitySpec e) {
        if (e.hasMeta("embeddable")) return null;
        List<String[]> found = new ArrayList<String[]>();
        // A plain @abstract is a frame with no table of its own; @abstract(entity) has one.
        if (!e.hasMeta("abstract") || e.isAbstractEntity()) {
            String table = tableName(e);
            String bare = table.indexOf('.') >= 0 ? table.substring(table.lastIndexOf('.') + 1) : table;
            if (MyBatisSchemaRules.RESERVED.contains(bare.toLowerCase(java.util.Locale.ROOT))) {
                found.add(new String[] {"table", bare});
            }
        }
        for (FieldSpec f : e.ownFields()) {
            if (!isOneColumn(e, f)) continue;
            String column = f.dbColumnName() != null ? f.dbColumnName() : StringUtils.camelToSnake(f.name());
            if (MyBatisSchemaRules.RESERVED.contains(column.toLowerCase(java.util.Locale.ROOT))) {
                found.add(new String[] {"column", column});
            }
        }
        if (found.isEmpty()) return null;
        // Named with the databases that refuse each name, of those the domain writes for (issue 168).
        return io.elasticore.base.model.pub.rules.schema.ReservedWords.warning(e.domainClassName(), e.getName(), found);
    }

    /**
     * A field written as one column of the entity's own table, named by its
     * {@code @column} or by its own name: a value of a DSL type or an enum. A
     * relation, a collection, a value type (embedded, Money) or a formula is not.
     */
    private static boolean isOneColumn(EntitySpec e, FieldSpec f) {
        if (f.isList() || f.isMoney() || f.isQuantity() || f.hasDsl("formula") || f.hasDsl("transient")) return false;
        return !"UNKNOWN".equals(f.baseTypeName()) || e.isKnownEnum(f.coreItemType());
    }

    /** The table the entity maps to, as JpaEntityAnnotationRules writes it. */
    private static String tableName(EntitySpec e) {
        return e.tableName();
    }

    /**
     * An @table name that already starts with the table.prefix: the prefix is
     * put before it all the same (as 2.x did), so the table is el_el_note -
     * the table a 2.x database has, or a slip in a model written for el_note.
     * For the migration check to list; the build says nothing.
     */
    public static String prefixTwice(EntitySpec e) {
        String explicit = e.metaValue("table");
        String prefix = e.tablePrefix();
        if (explicit == null || prefix == null || prefix.isEmpty()) return null;
        if (!explicit.toLowerCase(java.util.Locale.ROOT).startsWith(prefix.toLowerCase(java.util.Locale.ROOT))) {
            return null;
        }
        return String.format(
                "[%s] %s: @table(%s) with table.prefix %s maps to the table %s, as in 2.x - nothing to do if the"
                        + " database has that table. If it has %s instead, write @table(%s).",
                e.domainClassName(),
                e.getName(),
                explicit,
                prefix,
                e.tableName(),
                explicit,
                explicit.substring(prefix.length()));
    }

    /** Why nothing serves an entity with @expose or @service that has no key, its own or an inherited one; else null. */
    public static String servedWithoutKey(EntitySpec e, String word) {
        if (!e.pkFieldsOrInherited().isEmpty()) return null;
        return String.format(
                "[%s] %s: @%s gives it no repository, service or controller: it has no key (@id)",
                e.domainClassName(), e.getName(), word);
    }
}
