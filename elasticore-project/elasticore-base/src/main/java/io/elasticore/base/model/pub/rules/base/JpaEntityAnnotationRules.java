package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.ClassLines;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.util.StringUtils;

import java.util.List;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The class-level persistence annotations of an entity: what makes it a
 * table, how it inherits, whether it is audited, which listener it carries.
 *
 * These say nothing about the language the class is written in - an
 * annotation reads the same in Java and Kotlin - so they are a set of their
 * own, composed by whichever file rule renders the shell around them. The
 * Java-only parts, Lombok accessors and the Java class declaration, stay
 * with that file rule.
 */
public class JpaEntityAnnotationRules implements CodeRules {

    /**
     * What belongs to the class JPA maps to a table and not to a mapped
     * superclass - moved to the concrete class when an entity is split
     * (ddd-behavior). @Audited is not here: envers wants it on both.
     */
    public static final java.util.List<String> TABLE_LEVEL =
            java.util.Collections.unmodifiableList(java.util.Arrays.asList(
                    "jakarta.persistence.Entity", "jakarta.persistence.Table",
                    "jakarta.persistence.Inheritance", "jakarta.persistence.DiscriminatorColumn",
                    "jakarta.persistence.DiscriminatorValue", "jakarta.persistence.IdClass",
                    "org.hibernate.annotations.Immutable", "org.hibernate.annotations.DynamicUpdate",
                    "org.hibernate.annotations.DynamicInsert", "org.hibernate.annotations.SQLDelete"));

    /** The class annotations of an entity, into the current artifact - for a rule writing that class elsewhere. */
    public static void persistenceAnnotations(EntitySpec e) {
        new JpaEntityAnnotationRules().classAnnotations(e);
    }

    /** The entities whose @table was said to be unused: a split entity's annotations are written twice. */
    private static final java.util.Set<String> SAID_TABLE =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** Forgets what was said, for the next run of a JVM. */
    public static void resetWarnings() {
        SAID_TABLE.clear();
    }

    /** Persistence class annotations by entity kind (entity/abstract/embeddable). */
    @Rule(value = "v3-class-annotations", order = 5)
    void classAnnotations(EntitySpec e) {
        SourceCode c = ctx(e);

        if (e.hasMeta("embeddable")) {
            // JPA reads what a class inherits off a mapped superclass alone: while both were @Embeddable, the fields
            // of a value another value extends were stored nowhere, and Hibernate 6.6 gave an entity embedding the
            // parent the child's columns and a discriminator. The @Embedded on the field is enough to embed the
            // parent itself.
            c.ensureClassAnnotation(
                    AnnoCode.of("jakarta.persistence." + (e.isExtendedValue() ? "MappedSuperclass" : "Embeddable")));
            SoftDelete.check(e);
            return;
        }
        if (e.isMappedSuperclass()) {
            c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.MappedSuperclass"));
            return;
        }

        // A @discriminator field turns the entity into a single-table hierarchy.
        // The enums the two annotations' values name are imported as well: a
        // file imports the types of its annotations, not what their values say.
        for (FieldSpec f : e.rowFields()) {
            if (!f.hasDsl("discriminator")) continue;
            String type = f.typeName().toUpperCase(java.util.Locale.ROOT);
            if (!java.util.Arrays.asList("STRING", "INTEGER").contains(type)) {
                io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                        "[%s] %s.%s: @discriminator is for a string or an int, and the field is %s - JPA tells the rows of a table"
                                + " apart by a text or a whole number. Write it as string(20), and the value of each child with"
                                + " @rollup(discriminator=...)",
                        e.domainClassName(), e.getName(), f.name(), f.typeName()));
                break;
            }
            c.ensureClassAnnotation(AnnoCode.raw("jakarta.persistence.Inheritance",
                    "@Inheritance(strategy = InheritanceType.SINGLE_TABLE)"));
            c.addImport("jakarta.persistence.InheritanceType");
            c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.DiscriminatorColumn")
                    .val("name", f.dbColumnName())
                    .valRaw("discriminatorType", "DiscriminatorType.%s", type));
            c.addImport("jakarta.persistence.DiscriminatorType");
            String value = f.dslValue("discriminator");
            if (value != null) {
                c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.DiscriminatorValue")
                        .value(value));
            }
            break;
        }

        if (e.hasMeta("audited")) {
            c.ensureClassAnnotation(AnnoCode.of("org.hibernate.envers.Audited"));
        }

        c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.Entity"));

        // @rollup: the subclass's columns are in its parent's table (single
        // table, JPA's default), told apart by the discriminator value - as
        // the 2.x output does it. It has no table of its own. The value is
        // 2.x's too: the discriminator, else the target, else the entity's
        // name - never @rollup(X)'s own value, which is no discriminator.
        if (e.hasMeta("rollup")) {
            String value = e.metaValue("rollup.discriminator");
            if (value == null) value = e.metaValue("rolluptarget");
            if (value == null || value.trim().isEmpty()) value = e.getName();
            c.ensureClassAnnotation(AnnoCode.of("jakarta.persistence.DiscriminatorValue").value(value.trim()));
        } else if (e.tableOf() == null) {
            classTable(c, e);
        } else if (e.metaValue("table") != null && SAID_TABLE.add(e.domainClassName() + "." + e.getName())) {
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] %s: @table(%s) is not used - the rows of an entity that extends %s lie in %s's table. Take it"
                                    + " out, or give each a table of its own with"
                                    + " @jpa:Inheritance(strategy=InheritanceType.JOINED) on %s",
                            e.domainClassName(),
                            e.getName(),
                            e.metaValue("table"),
                            e.tableOf(),
                            e.tableOf(),
                            e.tableOf()));
        }

        // The values of an @abstract class: a table for each entity that extends it is said on the entity.
        ValueLists.check(e);
        java.util.List<AnnoCode> lists = ValueLists.inherited(e);
        if (!lists.isEmpty()) c.ensureClassAnnotation(JpaEntityBaseRules.associationOverrides(e, lists));

        if (e.hasMeta("immutable")) {
            c.ensureClassAnnotation(AnnoCode.of("org.hibernate.annotations.Immutable"));
        } else if (!"false".equals(e.metaValue("dynamicupdate"))) {
            c.ensureClassAnnotation(AnnoCode.of("org.hibernate.annotations.DynamicUpdate"));
        }
        if (e.hasMeta("dynamicinsert")) {
            c.ensureClassAnnotation(AnnoCode.of("org.hibernate.annotations.DynamicInsert"));
        }
        // A key of several fields taken from an @abstract parent is said here too: that one is no entity, and Spring
        // Data
        // starts no repository of an entity whose key class nothing names. A parent with rows of its own says it
        // itself.
        boolean inherited = !c.compatible()
                && e.pkCount() == 0
                && e.entityAbove() == null
                && e.pkFieldsOrInherited().size() > 1;
        if (e.pkCount() > 1 || inherited) {
            String keyClass = inherited ? e.identityClassName() : e.getName() + "Identity";
            c.ensureClassAnnotation(AnnoCode.raw(
                    "jakarta.persistence.IdClass", "@IdClass(%s)", c.syntax().classLiteral(keyClass)));
        }
        softDelete(c, e);
    }

    /**
     * With {@code @deleted}, JPA's remove writes the time instead of deleting the row -
     * every listener that guards a delete still runs. The reads that leave
     * the row out are the repository's and the mapper's (not Hibernate's
     * {@code @SQLRestriction}, which would also hide it from every row that names
     * it). Not for MyBatis, whose mapper says it in its own statements.
     */
    private static void softDelete(SourceCode c, EntitySpec e) {
        SoftDelete.check(e);
        if (!SoftDelete.applies(e) || io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)) return;
        String sql = SoftDelete.jpaDelete(e);
        if (sql != null) c.ensureClassAnnotation(AnnoCode.of(SQL_DELETE).val("sql", sql));
    }

    /** Hibernate's annotation for @deleted, on the class that has the table. */
    public static final String SQL_DELETE = "org.hibernate.annotations.SQLDelete";

    /**
     * The packages 2.x's entity template imports on demand. A line the DSL
     * hands to the class as written - "@jpa:Where(clause = ...)",
     * "@jpa:Inheritance(strategy = InheritanceType.JOINED)" - is opaque text
     * written against them, with no telling which of their names it uses.
     */
    public static final java.util.List<String> NATIVE_LINE_PACKAGES = java.util.Collections.unmodifiableList(
            java.util.Arrays.asList("jakarta.persistence", "org.hibernate.annotations"));

    /**
     * Annotations the DSL hands to the class as written - "@jpa:..." and the
     * env.yml "@entity:..." mappings - after the rule-made ones, as the
     * compatibility shell writes them too (JpaEntityClassRules). Left out,
     * a soft-delete filter went away without a word. A split entity's that
     * belong to its table are on the other half (entityLines) - a row filter
     * of its own on both: Hibernate 7 reads one off the superclass too, so it
     * holds there whatever the developer's half has.
     */
    @Rule(value = "v3-class-native-annotations", order = 7)
    void nativeAnnotations(EntitySpec e) {
        boolean split = io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules.splits(e);
        for (String line : e.writtenClassLines()) {
            boolean ownFilter =
                    ClassLines.isFilter(line) && e.nativeEntityAnnotationLines().contains(line);
            if (split && belongsToTheTable(e, line) && !ownFilter) continue;
            nativeLine(e, line);
        }
    }

    /** A line of the DSL stands for the one a rule has written of the same annotation: twice does not compile. */
    private static void nativeLine(EntitySpec e, String line) {
        SourceCode c = ctx(e);
        if (ClassLines.nameOf(line).equals("SQLDelete") && SoftDelete.applies(e)) {
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s @jpa:SQLDelete: @deleted has the statement a delete runs, and this one is not written.",
                    e.domainClassName(), e.getName()));
            return;
        }
        for (String fqcn : TABLE_LEVEL) {
            if (fqcn.endsWith("." + ClassLines.nameOf(line))) c.removeClassAnnotation(fqcn);
        }
        c.ensureClassAnnotation(AnnoCode.raw(String.format("native:%s", line), "%s", line));
        for (String type : ClassLines.importsBesideThePackages(line)) c.addImport(type);
    }

    /**
     * Whether a line of the DSL's goes to the class of a split entity that has the table, as what is read off an entity
     * alone does (ClassLines): on the mapped superclass Hibernate 6.5 and later do not start with @Inheritance, and take
     * the others for nothing. A project that runs has its rows told apart without a discriminator: it goes along only
     * where the hierarchy says @Inheritance as well, and stays where it was in any other (discriminatorsNotRead says so).
     */
    private static boolean belongsToTheTable(EntitySpec e, String line) {
        return ClassLines.onTheEntity(line)
                && (!ClassLines.nameOf(line).startsWith("Discriminator")
                        || (e.hierarchySaysInheritance() && inHierarchy(e)));
    }

    private static boolean inHierarchy(EntitySpec e) {
        return e.isExtendedEntity() || e.entityAbove() != null;
    }

    /** The name="..." or the one value of an annotation. */
    private static final java.util.regex.Pattern NAMED =
            java.util.regex.Pattern.compile("\\(\\s*(?:\"([^\"]+)\"|(?:.*?\\b(?:name|value)\\s*=\\s*\"([^\"]+)\"))");

    /** What @DiscriminatorColumn or @DiscriminatorValue of the entity says, or null. */
    private static String said(EntitySpec e, String annotation) {
        for (String line : e.nativeEntityAnnotationLines()) {
            if (!line.trim().matches("@(jakarta\\.persistence\\.)?" + annotation + "\\b.*")) continue;
            java.util.regex.Matcher m = NAMED.matcher(line);
            if (m.find()) return m.group(1) != null ? m.group(1) : m.group(2);
        }
        return null;
    }

    /**
     * The DSL warning of a split root whose discriminator is where JPA does not read it, or null: where its rows are,
     * and what gives them the names of the DSL.
     *
     * @param below the entities that extend it
     */
    public static String discriminatorsNotRead(EntitySpec root, java.util.List<EntitySpec> below) {
        if (root.hierarchySaysInheritance() || !root.isExtendedEntity()) return null;
        java.util.List<String> sql = rowsRenamed(root, below);
        if (sql.isEmpty()) return null;
        return String.format(
                "[%s] %s: @jpa:DiscriminatorColumn and @jpa:DiscriminatorValue are not read where the code has them, on"
                        + " %2$sBase, which has no table: the rows are told apart by the column dtype, under the name of the"
                        + " entity. To have the names of the DSL, write @jpa:Inheritance(strategy ="
                        + " InheritanceType.SINGLE_TABLE) beside them, and change the rows before the application starts: %s",
                root.domainClassName(), root.getName(), String.join("; ", sql));
    }

    /**
     * What the rows made before need once, or null, where the discriminator goes to the entity in this run.
     *
     * @param superclass the root's mapped superclass as the last run left it
     */
    public static String rowsToldApartAnew(EntitySpec root, String superclass, java.util.List<EntitySpec> below) {
        if (!root.hierarchySaysInheritance() || !root.isExtendedEntity()) return null;
        String now = String.join(" ", root.nativeEntityAnnotationLines());
        boolean joined = now.contains("InheritanceType.JOINED");
        // Another strategy than before is another table, which no rename makes.
        if (now.contains("TABLE_PER_CLASS")
                || superclass.contains("TABLE_PER_CLASS")
                || joined != superclass.contains("InheritanceType.JOINED")) return null;
        java.util.List<String> sql = joined ? rowsGivenAColumn(root, below) : rowsRenamed(root, below);
        if (sql.isEmpty()) return null;
        return String.format(
                "[elcore3] %s.%s: @DiscriminatorColumn and @DiscriminatorValue are on %2$s now, where JPA reads them; on"
                        + " %2$sBase it did not. Change the rows made before, before the application starts: %s",
                root.domainClassName(), root.getName(), String.join("; ", sql));
    }

    /** One table for all: dtype gets the name of the DSL, and each value that was the entity's name. */
    private static java.util.List<String> rowsRenamed(EntitySpec root, java.util.List<EntitySpec> below) {
        java.util.List<String> sql = new java.util.ArrayList<String>();
        String column = "dtype";
        String named = said(root, "DiscriminatorColumn");
        if (named != null && !named.equalsIgnoreCase(column)) {
            sql.add(String.format("ALTER TABLE %s RENAME COLUMN %s TO %s", root.tableName(), column, named));
            column = named;
        }
        java.util.List<String> values = new java.util.ArrayList<String>();
        java.util.List<String> cases = new java.util.ArrayList<String>();
        java.util.List<EntitySpec> all = new java.util.ArrayList<EntitySpec>(below);
        all.add(0, root);
        for (EntitySpec e : all) {
            String value = said(e, "DiscriminatorValue");
            // The value of one without a behaviour class stands on its own class, and was read.
            if (value == null
                    || value.equals(e.getName())
                    || !io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules.splits(e)) continue;
            values.add("'" + e.getName() + "'");
            cases.add("WHEN '" + e.getName() + "' THEN '" + value + "'");
        }
        if (cases.size() == 1) {
            String change = cases.get(0);
            sql.add(String.format(
                    "UPDATE %s SET %s = %s WHERE %2$s = %4$s",
                    root.tableName(), column, change.substring(change.indexOf(" THEN ") + 6), values.get(0)));
        } else if (cases.size() > 1) {
            sql.add(String.format(
                    "UPDATE %s SET %s = CASE %2$s %s END WHERE %2$s IN (%s)",
                    root.tableName(), column, String.join(" ", cases), String.join(", ", values)));
        }
        return sql;
    }

    /** A table for each (JOINED): there was no such column, and what a row is, the tables below say. */
    private static java.util.List<String> rowsGivenAColumn(EntitySpec root, java.util.List<EntitySpec> below) {
        java.util.List<String> sql = new java.util.ArrayList<String>();
        String column = said(root, "DiscriminatorColumn");
        FieldSpec key = root.servedKeyField();
        if (column == null || key == null) return sql;
        String id = key.dbColumnName() != null
                ? key.dbColumnName()
                : io.elasticore.base.util.StringUtils.camelToSnake(key.name());
        sql.add(String.format("ALTER TABLE %s ADD %s VARCHAR(255)", root.tableName(), column));
        String value = said(root, "DiscriminatorValue");
        sql.add(String.format(
                "UPDATE %s SET %s = '%s'", root.tableName(), column, value == null ? root.getName() : value));
        for (EntitySpec e : below) {
            value = said(e, "DiscriminatorValue");
            sql.add(String.format(
                    "UPDATE %s SET %s = '%s' WHERE %s IN (SELECT %4$s FROM %s)",
                    root.tableName(), column, value == null ? e.getName() : value, id, e.tableName()));
        }
        return sql;
    }

    /** The lines of the DSL that JPA and Hibernate read off the entity alone, for the half of a split one that is it. */
    public static void entityLines(EntitySpec e) {
        for (String line : e.writtenClassLines()) {
            if (!belongsToTheTable(e, line)) continue;
            nativeLine(e, line);
            for (String type : ClassLines.imports(line)) ctx(e).addImport(type);
        }
    }

    /**
     * The import lines a class carrying native annotation lines needs: the
     * packages they are written against, on demand. Empty for any other
     * class, whose import block stays the types it uses: one of MyBatis or
     * MongoDB, off which the lines are taken again, has neither package.
     */
    public static String nativeLineImports(EntitySpec e, Syntax syntax) {
        if (e.writtenClassLines().isEmpty() || !ctx(e).hasClassAnnotation("jakarta.persistence.")) return "";
        StringBuilder sb = new StringBuilder();
        for (String pkg : NATIVE_LINE_PACKAGES) {
            sb.append(syntax.importLine(pkg + ".*")).append('\n');
        }
        return sb.toString();
    }

    private void classTable(SourceCode c, EntitySpec e) {
        AnnoCode table = AnnoCode.of("jakarta.persistence.Table").val("name", tableName(e));
        if (e.schema() != null && !e.schema().isEmpty()) {
            table.val("schema", e.schema());
        }
        if (!e.indexes().isEmpty() || !e.subclassIndexes().isEmpty()) {
            // A named array parameter: braced in Java, bracketed in Kotlin.
            boolean kt = ctx(e).syntax() == Syntax.KOTLIN;
            table.valRaw("indexes", kt ? "[%s]" : "{%s}", renderIndexes(e));
            c.addImport("jakarta.persistence.Index");
        }
        c.ensureClassAnnotation(table);
    }

    /** Index list for the clean mode: simple names, one entry per line. */
    private String renderIndexes(EntitySpec e) {
        StringBuilder sb = new StringBuilder();
        List<EntitySpec.IndexSpec> list = new java.util.ArrayList<EntitySpec.IndexSpec>(e.indexes());
        list.addAll(e.subclassIndexes());
        for (int i = 0; i < list.size(); i++) {
            EntitySpec.IndexSpec idx = list.get(i);
            StringBuilder attrs = new StringBuilder();
            if (idx.name() != null && !idx.name().isEmpty()) {
                attrs.append(String.format("name = %s", RuleText.quote(idx.name())));
            }
            if (idx.columnList() != null && !idx.columnList().isEmpty()) {
                if (attrs.length() > 0) attrs.append(", ");
                attrs.append(String.format("columnList = %s", RuleText.quote(idx.columnList())));
            }
            if (idx.unique() != null && !idx.unique().isEmpty()) {
                if (attrs.length() > 0) attrs.append(", ");
                attrs.append(String.format("unique = %s", idx.unique()));
            }
            if (i > 0) sb.append(", ");
            // Nested inside another annotation's argument, Kotlin names the
            // annotation as a constructor call and drops the @.
            String at = ctx(e).syntax() == Syntax.KOTLIN ? "" : "@";
            sb.append(String.format("%sIndex(%s)", at, attrs));
        }
        return sb.toString();
    }

    /** Lombok accessors - suppress("v3-lombok") drops annotations AND imports. */

    /** Spring auditing listener for persistent classes. */
    @Rule(value = "v3-auditing-listener", order = 7)
    void auditingListener(EntitySpec e) {
        if (e.hasMeta("embeddable")) return;
        ctx(e).addEntityListener("AuditingEntityListener")
              .addImport("org.springframework.data.jpa.domain.support.AuditingEntityListener");
    }

    /** The table an entity maps to: the prefix, then what @table names or its snake-cased name. */
    private String tableName(EntitySpec e) {
        return e.tableName();
    }

    // ---- the inverse side of a one-to-one (@OneToOne(mappedBy="...")) ----

    /**
     * The side of a one-to-one that the other side holds: mapped by it, with
     * no column of its own - as MyBatis, MongoDB and schema.yml read the
     * line. After the relation (20), its join column (25) and @join (50),
     * which the shared field rules write for every to-one, the 2.x way. A
     * mappedBy that names no to-one of the other entity back to this one is
     * said, and the field stays as it was.
     */
    @Rule(value = "v3-onetoone-mapped-by", order = 51)
    void oneToOneMappedBy(EntitySpec e, FieldSpec f) {
        String written = writtenMappedBy(f);
        if (written == null) return;
        String problem = backReferenceProblem(e.getName(), f.coreItemType(), written);
        if (problem != null) {
            warnMappedBy(e, f, written, problem);
            return;
        }
        if (f.required() && WARNED_MAPPED_BY.add(e.domainClassName() + "." + e.getName() + "." + f.name() + "!")) {
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] %s.%s: a required (!) @OneToOne(mappedBy=\"%s\") is not enforced - this side has no"
                                    + " column, the key is %s.%s's. Drop the !, or make %s.%s required.",
                            e.domainClassName(),
                            e.getName(),
                            f.name(),
                            written,
                            f.coreItemType(),
                            written,
                            f.coreItemType(),
                            written));
        }
        ctx(e).field(f)
                .merge(AnnoCode.of("jakarta.persistence.OneToOne").val("mappedBy", written))
                .removeAnnotation("jakarta.persistence.JoinColumn");
    }

    /**
     * The mappedBy of a to-one this entity does not hold, when it names a
     * to-one of the other entity that points back here and holds the key;
     * null for any other field, and for a mappedBy that names none (the
     * entity rule says that one, once).
     */
    public static String inverseOneToOne(EntitySpec e, FieldSpec f) {
        String written = writtenMappedBy(f);
        if (written == null) return null;
        return backReferenceProblem(e.getName(), f.coreItemType(), written) == null ? written : null;
    }

    /** The mappedBy written on a to-one @OneToOne, trimmed; null when there is none. */
    private static String writtenMappedBy(FieldSpec f) {
        if (!f.isEntityRef() || f.isList() || !f.hasDsl("onetoone") || f.hasDsl("embedded")) return null;
        String mappedBy = f.dslProperty("onetoone", "mappedBy");
        if (mappedBy == null || mappedBy.trim().isEmpty()) return null;
        return mappedBy.trim();
    }

    private static void warnMappedBy(EntitySpec e, FieldSpec f, String mappedBy, String problem) {
        if (WARNED_MAPPED_BY.add(e.domainClassName() + "." + e.getName() + "." + f.name() + "=" + mappedBy)) {
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] %s.%s: @OneToOne(mappedBy=\"%s\") %s; the field keeps a column of its own. Name the"
                                    + " %s field that holds the key (%s: %s @OneToOne).",
                            e.domainClassName(),
                            e.getName(),
                            f.name(),
                            mappedBy,
                            problem,
                            f.coreItemType(),
                            mappedBy,
                            e.getName()));
        }
    }

    private static final java.util.Set<String> WARNED_MAPPED_BY =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** Why mappedBy names no to-one of the target back to the entity, or null when it does. */
    private static String backReferenceProblem(String entityName, String targetName, String mappedBy) {
        io.elasticore.base.model.entity.Entity target;
        try {
            io.elasticore.base.ECoreModelContext mc = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            target = mc == null || targetName == null
                    ? null
                    : mc.findModelComponent(targetName, io.elasticore.base.model.entity.Entity.class);
        } catch (RuntimeException ex) {
            target = null;
        }
        if (target == null) return "points at " + targetName + ", which is not an entity of the model";
        Object found = target.getAllFieldListMap().get(mappedBy);
        io.elasticore.base.model.entity.Field back = found instanceof io.elasticore.base.model.entity.Field
                ? (io.elasticore.base.model.entity.Field) found
                : null;
        if (back == null) return "names no field of " + targetName;
        io.elasticore.base.model.core.Annotation o2o = back.getAnnotation("onetoone");
        if (back.getTypeInfo() == null
                || back.getTypeInfo().isList()
                || !entityName.equals(back.getTypeInfo().getBaseTypeName())) {
            return "names " + targetName + "." + mappedBy + ", which is no to-one relation to " + entityName;
        }
        if ((o2o != null && o2o.getProperties() != null && o2o.getProperties().getProperty("mappedBy") != null)
                || back.hasAnnotation("joinby")
                || back.hasAnnotation("joinfield")
                || back.hasAnnotation("embedded")) {
            return "names " + targetName + "." + mappedBy + ", which holds no key column either";
        }
        return null;
    }
}
