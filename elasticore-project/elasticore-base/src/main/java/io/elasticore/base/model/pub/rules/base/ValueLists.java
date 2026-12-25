package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.ValuePart;
import io.elasticore.base.model.pub.rules.mongo.MongoDocs;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import io.elasticore.base.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The tables of the lists a value object holds, over JPA. A list is a table of its own, and Hibernate names it after the
 * entity and the list: two values of one entity share it, and so do a value and the entity where both have a list of the
 * name. Each then reads the rows of both, and each save writes them again. So a list gets a table for each place the value
 * is in, as its columns are there under a prefix: an override of the value names it, for a list of references and for one
 * of codes, plain values or value objects alike (Hibernate reads the join table of an override for both).
 */
final class ValueLists {

    private static final String JPA = "jakarta.persistence.%s";

    private ValueLists() {}

    /** A list in the row of an entity: the entity's own, or one of a value its field {@code by} holds. */
    private static final class Held {
        final FieldSpec by;
        final ValuePart part;
        final FieldSpec list;

        Held(FieldSpec by, ValuePart part, FieldSpec list) {
            this.by = by;
            this.part = part;
            this.list = list;
        }

        /** The entity's field that is the list, or holds it. */
        String field() {
            return (part == null ? list : by).name();
        }

        String path() {
            return part == null ? list.name() : by.name() + "." + part.path;
        }

        /** What tells its table from another's: home_helpers under a prefix, null without one. */
        String prefixed() {
            return part == null ? null : part.prefixed(by.dslValueAny("embedded.prefix", "embedded"));
        }

        /** The table's name, or that of its columns, as the naming dictionary gives it on the field that holds the value. */
        String named(String what) {
            return part == null ? null : by.dslProperty(Field.PHYSICAL_TABLE, part.path + "." + what);
        }
    }

    /** The tables of the lists in the value a field holds, each as an override on the field. */
    static List<AnnoCode> joinTables(EntitySpec e, FieldSpec by) {
        if (!hasRows(e) || by.isList()) return Collections.emptyList();
        List<Held> all = lists(e);
        List<Held> held = new ArrayList<Held>();
        for (Held one : all) if (one.part != null && one.by.name().equals(by.name())) held.add(one);
        return overrides(e, held, all, false);
    }

    /** Those an entity says on its class, for the values an @abstract class it extends holds. */
    static List<AnnoCode> inherited(EntitySpec e) {
        if (!hasRows(e)) return Collections.emptyList();
        Set<String> own = new HashSet<String>();
        for (FieldSpec f : e.fields()) own.add(f.name());
        List<Held> all = lists(e);
        List<Held> held = new ArrayList<Held>();
        for (Held one : all) {
            if (one.part != null && !own.contains(one.field()) && !e.ofEntityAbove(one.field())) held.add(one);
        }
        return overrides(e, held, all, true);
    }

    private static List<AnnoCode> overrides(EntitySpec e, List<Held> held, List<Held> all, boolean onTheClass) {
        List<Held> needed = new ArrayList<Held>();
        List<Held> named = new ArrayList<Held>();
        for (Held one : held) {
            if (nameOf(e, one, all) != null) needed.add(one);
            else if (one.named("name") != null) named.add(one);
        }
        if (needed.size() + named.size() > 1 && oneTableAlone(e)) {
            // The names of the dictionary alone give way: without them the tables are JPA's, each still its own.
            if (needed.size() > 1) sayOneTableAlone(e, needed);
            named.clear();
        }
        List<AnnoCode> out = new ArrayList<AnnoCode>();
        for (Held one : held) {
            if (!needed.contains(one) && !named.contains(one)) continue;
            out.add(AnnoCode.of(JPA, "AssociationOverride")
                    .val("name", onTheClass ? one.path() : one.part.path)
                    .val("joinTable", joinTable(one, nameOf(e, one, all))));
        }
        return out;
    }

    private static AnnoCode joinTable(Held held, String own) {
        if (held.named("name") == null) return AnnoCode.of(JPA, "JoinTable").val("name", own);
        return AnnoCode.of(JPA, "JoinTable")
                .val("name", held.named("name"))
                .val("joinColumns", column(held.named("owner")))
                .val("inverseJoinColumns", column(held.named("target")));
    }

    private static AnnoCode.AnnoList column(String name) {
        return AnnoCode.AnnoList.of(AnnoCode.of(JPA, "JoinColumn").val("name", name));
    }

    /**
     * Whether Hibernate reads one join table alone of the overrides on a field or on a class: from orm.xml Hibernate 7
     * (Spring Boot 4) gives them all the last one's. The annotations, and Hibernate 6, are read as they are written.
     */
    private static boolean oneTableAlone(EntitySpec e) {
        return "xml".equalsIgnoreCase(e.config("mapping")) && RulesConfig.springBootMajor() >= 4;
    }

    private static void sayOneTableAlone(EntitySpec e, List<Held> lists) {
        List<String> paths = new ArrayList<String>();
        for (Held list : lists) paths.add(list.path());
        ModelCheck.fail(String.format(
                "[%s] %s: %s need a table each, and Hibernate 7 (Spring Boot 4) reads one alone from orm.xml, so all would be"
                        + " in the last. Write the mapping as annotations (without mapping: xml), or hold the lists on %s"
                        + " itself.",
                e.domainClassName(), e.getName(), String.join(" and ", paths), e.getName()));
    }

    /**
     * The name of the list's table where JPA's would be another list's too, else null. The one value without a prefix
     * keeps JPA's, as its columns keep their own names - unless the entity itself has a list of the name.
     */
    private static String nameOf(EntitySpec e, Held held, List<Held> all) {
        // The entity above names its own; it does not know of this one.
        if (held.part == null || e.ofEntityAbove(held.field()) || namesItself(held.list)) return null;
        boolean shared = false;
        boolean first = true;
        for (Held other : all) {
            if (other == held || !sameTable(other, held)) continue;
            shared = true;
            // Before it, or one no prefix can come before: the entity's own.
            if (other.prefixed() == null && (other.part == null || all.indexOf(other) < all.indexOf(held)))
                first = false;
        }
        String prefixed = held.prefixed();
        if (!shared || (prefixed == null && first)) return null;
        return table(e) + "_"
                + (prefixed != null
                        ? prefixed
                        : StringUtils.camelToSnake(held.path().replace('.', '_')));
    }

    /** The table without the schema a name may have. */
    private static String table(EntitySpec e) {
        String name = e.tableOf() == null ? e.tableName() : StringUtils.camelToSnake(e.getName());
        return name.substring(name.lastIndexOf('.') + 1);
    }

    /** Whether JPA gives two lists one table: two of one name, unless a class or the dictionary names one of them. */
    private static boolean sameTable(Held a, Held b) {
        if (!a.list.name().equalsIgnoreCase(b.list.name()) || !namedBy(a).equals(namedBy(b))) return false;
        // The table of a list of values is named after the entity that has it, also where another lies in its table.
        EntitySpec e = a.list.entity();
        return (!isValues(a.list) && !isValues(b.list)) || e.ofEntityAbove(a.field()) == e.ofEntityAbove(b.field());
    }

    /** What the table is named after beside the entity: "" for nothing else. */
    private static String namedBy(Held held) {
        EntitySpec e = held.list.entity();
        String named = held.part == null ? held.list.dslProperty(Field.PHYSICAL_TABLE, "name") : null;
        if (named != null) return "table " + named;
        String by = held.part != null ? held.part.declaredBy : held.list.declaringAbstract() ? e.parentName() : null;
        if (namesItself(held.list)) return "own " + by;
        // The table of a list of codes is named after the class that declares it, unless that is in several places.
        return by == null || !e.isKnownEnum(held.list.coreItemType()) || e.inSeveralPlaces(by) ? "" : by;
    }

    /** Says once which tables the lists have, and stops the build where two are one and no override names them. */
    static void check(EntitySpec e) {
        if (!hasRows(e)) return;
        List<Held> all = lists(e);
        Set<Held> said = new HashSet<Held>();
        for (Held held : all) {
            if (held.part == null || e.ofEntityAbove(held.field()) || said.contains(held)) continue;
            List<String> lists = new ArrayList<String>();
            List<String> tables = new ArrayList<String>();
            for (Held other : all) {
                if (other != held && !sameTable(other, held)) continue;
                said.add(other);
                lists.add(other.path());
                String own = nameOf(e, other, all);
                if (own != null && other.named("name") == null) tables.add(other.path() + " is in the table " + own);
            }
            if (lists.size() < 2) continue;
            if (namesItself(held.list)) sayOne(e, held, lists);
            else if (!tables.isEmpty()) sayTables(e, lists, tables);
        }
        for (FieldSpec f : e.allFields()) if (!f.isTransient() && !e.ofEntityAbove(f.name())) checkEntries(e, f);
    }

    private static void sayTables(EntitySpec e, List<String> lists, List<String> tables) {
        SourceCode.dslWarnOnce(String.format(
                "[%s] %s: %s. JPA would give %s one table, and each would have the rows of the others too. Rows an earlier"
                        + " release wrote into that one have to be moved by hand (elasticore-migration-guide.md, 3.0 ->"
                        + " 3.1).",
                e.domainClassName(), e.getName(), String.join(", ", tables), String.join(" and ", lists)));
    }

    private static void sayOne(EntitySpec e, Held held, List<String> lists) {
        ModelCheck.fail(String.format(
                "[%s] %s: %s would be one table, where each reads the rows of the others and writes them again with every"
                        + " save: the DSL names it on %s.%s, once for every place the value is in. Take the @jpa: annotation"
                        + " out, and each has a table of its own.",
                e.domainClassName(), e.getName(), String.join(" and ", lists), held.part.declaredBy, held.list.name()));
    }

    private static void checkEntries(EntitySpec e, FieldSpec f) {
        if (!f.isList() || !e.isEmbeddableType(f.coreItemType())) return;
        for (ValuePart part : e.valueParts(f.coreItemType())) {
            if (!hasTable(part.in(e))) continue;
            ModelCheck.fail(String.format(
                    "[%s] %s.%s is a list of %s, which holds the list %s itself: JPA keeps no list in the entries of a list"
                            + " of values. Make %s an entity (@OneToMany), or take the list out of it.",
                    e.domainClassName(), e.getName(), f.name(), f.coreItemType(), part.path, f.coreItemType()));
        }
    }

    /** The lists of the entity's row: its own and those of its values, and of an entity above whose table it lies in. */
    private static List<Held> lists(EntitySpec e) {
        List<Held> out = new ArrayList<Held>();
        boolean oneTable = e.tableOf() != null || e.hasMeta("rollup");
        for (FieldSpec f : e.allFields().isEmpty() ? e.fields() : e.allFields()) {
            if (f.isTransient() || (!oneTable && e.ofEntityAbove(f.name()))) continue;
            if (hasTable(f)) {
                out.add(new Held(null, null, f));
            } else if (!f.isList() && e.isEmbeddableType(f.coreItemType())) {
                for (ValuePart part : e.valueParts(f.coreItemType())) {
                    FieldSpec list = part.in(e);
                    if (hasTable(list)) out.add(new Held(f, part, list));
                }
            }
        }
        return out;
    }

    /** Whether the field is a list JPA keeps in a table of its own. */
    private static boolean hasTable(FieldSpec f) {
        if (!f.isList() || f.isTransient()) return false;
        if (isValues(f)) return true;
        return f.isEntityRef()
                && f.dslProperty("onetomany", "mappedBy") == null
                && f.dslProperty("manytomany", "mappedBy") == null;
    }

    /** A list of codes, of plain values or of value objects: the values are in the table, not a reference to a row. */
    private static boolean isValues(FieldSpec f) {
        EntitySpec e = f.entity();
        return e.isKnownEnum(f.coreItemType())
                || e.isEmbeddableType(f.coreItemType())
                || (f.isBaseItemType() && JpaEntityBaseRules.says(f, "ElementCollection"));
    }

    /** Whether the DSL names the table, or the column of the other table, on the list: Hibernate asks no override then. */
    private static boolean namesItself(FieldSpec f) {
        return JpaEntityBaseRules.says(f, "CollectionTable") || JpaEntityBaseRules.says(f, "JoinColumn");
    }

    /** An entity with a table, over JPA: a frame and a value object have their lists where the entity is. */
    private static boolean hasRows(EntitySpec e) {
        return !e.hasMeta("embeddable") && !e.isMappedSuperclass() && !MyBatisSql.applies(e) && !MongoDocs.applies(e);
    }
}
