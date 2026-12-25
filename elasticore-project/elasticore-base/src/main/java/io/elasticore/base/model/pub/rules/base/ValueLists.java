package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.ValuePart;
import io.elasticore.base.model.pub.rules.mongo.MongoDocs;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import io.elasticore.base.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The tables of the lists a value object holds, over JPA. A list is a table of its own, and Hibernate names it after the
 * entity and the list: two values of one entity share it, and so do a value and the entity where both have a list of the
 * name. Each then reads the rows of both, and each save writes them again. So a list of references gets a table for each
 * place the value is in, as its columns are there under a prefix, and a list JPA cannot name a table for stops the build.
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
    }

    /**
     * The join tables of the lists of references in the value a field holds, each as an override of the relation:
     * those that would be one table with another list of the entity, and those the naming dictionary names.
     */
    static List<AnnoCode> joinTables(EntitySpec e, FieldSpec by) {
        return joinTables(e, by, "");
    }

    /** {@code before}: what stands before the path where the override is said on the class, the field and a dot. */
    private static List<AnnoCode> joinTables(EntitySpec e, FieldSpec by, String before) {
        List<AnnoCode> out = new ArrayList<AnnoCode>();
        if (!hasRows(e) || by.isList()) return out;
        List<Held> all = lists(e);
        for (Held held : all) {
            if (held.part == null || !held.by.name().equals(by.name()) || !held.list.isEntityRef()) continue;
            if (e.isEmbeddableType(held.list.coreItemType())) continue;
            AnnoCode table = joinTable(e, held, all);
            if (table == null) continue;
            out.add(AnnoCode.of(JPA, "AssociationOverride")
                    .val("name", before + held.part.path)
                    .val("joinTable", table));
        }
        return out;
    }

    private static AnnoCode joinTable(EntitySpec e, Held held, List<Held> all) {
        String named = held.by.dslProperty(Field.PHYSICAL_TABLE, held.part.path + ".name");
        if (named != null) {
            return AnnoCode.of(JPA, "JoinTable")
                    .val("name", named)
                    .val("joinColumns", column(held.by.dslProperty(Field.PHYSICAL_TABLE, held.part.path + ".owner")))
                    .val(
                            "inverseJoinColumns",
                            column(held.by.dslProperty(Field.PHYSICAL_TABLE, held.part.path + ".target")));
        }
        String own = nameOf(e, held, all);
        return own == null ? null : AnnoCode.of(JPA, "JoinTable").val("name", own);
    }

    private static AnnoCode.AnnoList column(String name) {
        return AnnoCode.AnnoList.of(AnnoCode.of(JPA, "JoinColumn").val("name", name));
    }

    /**
     * The name of the list's table where JPA's would be another list's too, else null. The one value without a prefix
     * keeps JPA's, as its columns keep their own names - unless the entity itself has a list of the name.
     */
    private static String nameOf(EntitySpec e, Held held, List<Held> all) {
        // The entity above names its own; it does not know of this one.
        if (held.part == null || e.ofEntityAbove(held.field())) return null;
        boolean shared = false;
        boolean first = true;
        for (Held other : all) {
            if (other == held || !sameName(other, held)) continue;
            shared = true;
            // Before it, or one no prefix can come before: the entity's own.
            if (other.prefixed() == null && (other.part == null || all.indexOf(other) < all.indexOf(held)))
                first = false;
        }
        if (!shared) return null;
        String prefixed = held.prefixed();
        if (prefixed == null && first) return null;
        return table(e) + "_"
                + (prefixed != null
                        ? prefixed
                        : StringUtils.camelToSnake(held.path().replace('.', '_')));
    }

    private static boolean sameName(Held a, Held b) {
        return !isValues(a.list) && !isValues(b.list) && a.list.name().equalsIgnoreCase(b.list.name());
    }

    /** Says once which tables the lists have, where an earlier release had one table for them. */
    private static void sayTables(EntitySpec e, List<Held> all) {
        Set<String> said = new HashSet<String>();
        for (Held held : all) {
            if (nameOf(e, held, all) == null || !said.add(held.list.name().toLowerCase(Locale.ROOT))) continue;
            if (held.by.dslProperty(Field.PHYSICAL_TABLE, held.part.path + ".name") != null) continue;
            List<String> lists = new ArrayList<String>();
            List<String> tables = new ArrayList<String>();
            for (Held other : all) {
                if (other != held && !sameName(other, held)) continue;
                lists.add(other.path());
                String own = nameOf(e, other, all);
                if (own != null) tables.add(other.path() + " is in the table " + own);
            }
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s: %s. JPA would give %s one table, and each would have the rows of the others too. Rows an"
                            + " earlier release wrote into that one have to be moved by hand"
                            + " (elasticore-migration-guide.md, 3.0 -> 3.1).",
                    e.domainClassName(), e.getName(), String.join(", ", tables), String.join(" and ", lists)));
        }
    }

    /** The table without the schema a name may have. */
    private static String table(EntitySpec e) {
        String name = e.tableOf() == null ? e.tableName() : StringUtils.camelToSnake(e.getName());
        return name.substring(name.lastIndexOf('.') + 1);
    }

    /**
     * Stops the build where a list of codes, plain values or value objects in a value would be one table with another:
     * JPA has no word that names such a table for each place the value is in. A list a column of the other table keeps
     * (@jpa:JoinColumn) is as one of these: the column is one for each place.
     */
    static void check(EntitySpec e) {
        if (!hasRows(e)) return;
        List<Held> all = lists(e);
        sayTables(e, all);
        Set<String> said = new HashSet<String>();
        for (Held held : all) {
            if (held.part == null || !isValues(held.list) || e.ofEntityAbove(held.field())) continue;
            List<String> places = new ArrayList<String>();
            for (Held other : all) if (sameTable(held, other)) places.add(other.path());
            if (places.size() < 2 || !said.add(held.list.name().toLowerCase(Locale.ROOT))) continue;
            ModelCheck.fail(String.format(
                    "[%s] %s: %s would be one table, where each reads the rows of the others and writes them again with every"
                            + " save: JPA names the table of a list of values once, wherever the value object is. Embed the"
                            + " value once, or write the lists on %s itself, each by a name of its own.",
                    e.domainClassName(), e.getName(), String.join(" and ", places), e.getName()));
        }
        for (FieldSpec f : e.allFields()) {
            if (!f.isList() || !e.isEmbeddableType(f.coreItemType())) continue;
            if (f.isTransient() || e.ofEntityAbove(f.name())) continue;
            for (ValuePart part : e.valueParts(f.coreItemType())) {
                if (!hasTable(e, part.in(e))) continue;
                ModelCheck.fail(String.format(
                        "[%s] %s.%s is a list of %s, which holds the list %s itself: JPA keeps no list in the entries of a"
                                + " list of values. Make %s an entity (@OneToMany), or take the list out of it.",
                        e.domainClassName(), e.getName(), f.name(), f.coreItemType(), part.path, f.coreItemType()));
            }
        }
    }

    /** Two lists of values by one name, each named after the entity or, one of codes, after the class that declares it. */
    private static boolean sameTable(Held a, Held b) {
        if (a == b) return true;
        if (!isValues(b.list) || !a.list.name().equalsIgnoreCase(b.list.name())) return false;
        // JPA names the table after the entity that has the list, also where another lies in its table.
        EntitySpec e = a.list.entity();
        return e.ofEntityAbove(a.field()) == e.ofEntityAbove(b.field())
                && tableOwner(a).equals(tableOwner(b));
    }

    private static String tableOwner(Held held) {
        EntitySpec e = held.list.entity();
        String named = held.part == null ? held.list.dslProperty(Field.PHYSICAL_TABLE, "name") : null;
        if (named != null) return "table " + named;
        if (!e.isKnownEnum(held.list.coreItemType())) return "";
        // Named after the class that declares it, unless the rows of several entities have the class.
        String by = held.part != null ? held.part.declaredBy : held.list.declaringAbstract() ? e.parentName() : null;
        return by == null || e.inSeveralTables(by) ? "" : by;
    }

    /** The lists of the entity's row: its own and those of its values, and of an entity above whose table it lies in. */
    private static List<Held> lists(EntitySpec e) {
        List<Held> out = new ArrayList<Held>();
        boolean oneTable = e.tableOf() != null || e.hasMeta("rollup");
        for (FieldSpec f : e.allFields().isEmpty() ? e.fields() : e.allFields()) {
            if (f.isTransient() || !oneTable && e.ofEntityAbove(f.name())) continue;
            if (hasTable(e, f)) {
                out.add(new Held(null, null, f));
            } else if (!f.isList() && e.isEmbeddableType(f.coreItemType())) {
                for (ValuePart part : e.valueParts(f.coreItemType())) {
                    FieldSpec list = part.in(e);
                    if (hasTable(e, list)) out.add(new Held(f, part, list));
                }
            }
        }
        return out;
    }

    /** Whether the field is a list JPA keeps in a table of its own. */
    private static boolean hasTable(EntitySpec e, FieldSpec f) {
        if (!f.isList() || f.isTransient()) return false;
        if (isValues(f)) return true;
        return f.isEntityRef()
                && f.dslProperty("onetomany", "mappedBy") == null
                && f.dslProperty("manytomany", "mappedBy") == null;
    }

    /** A list no override names a table for: of codes, of plain values, of value objects, or without a join table. */
    private static boolean isValues(FieldSpec f) {
        EntitySpec e = f.entity();
        return e.isKnownEnum(f.coreItemType())
                || e.isEmbeddableType(f.coreItemType())
                || f.isBaseItemType() && JpaEntityBaseRules.says(f, "ElementCollection")
                || f.isEntityRef() && JpaEntityBaseRules.says(f, "JoinColumn");
    }

    /** An entity with a table, over JPA: a frame and a value object have their lists where the entity is. */
    private static boolean hasRows(EntitySpec e) {
        return !e.hasMeta("embeddable") && !e.isMappedSuperclass() && !MyBatisSql.applies(e) && !MongoDocs.applies(e);
    }

    /** The overrides an entity says on its class, for the values an @abstract class it extends holds. */
    static List<AnnoCode> inherited(EntitySpec e) {
        if (!hasRows(e)) return Collections.emptyList();
        Set<String> own = new HashSet<String>();
        for (FieldSpec f : e.fields()) own.add(f.name());
        List<AnnoCode> out = new ArrayList<AnnoCode>();
        for (FieldSpec by : e.allFields()) {
            if (own.contains(by.name()) || e.ofEntityAbove(by.name()) || by.isBaseType()) continue;
            if (!e.isEmbeddableType(by.coreItemType())) continue;
            out.addAll(joinTables(e, by, by.name() + "."));
        }
        return out;
    }
}
