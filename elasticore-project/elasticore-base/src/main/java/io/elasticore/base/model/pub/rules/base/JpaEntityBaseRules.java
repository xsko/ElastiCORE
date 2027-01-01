package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldCode;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.ValuePart;
import io.elasticore.base.util.StringUtils;

import java.util.Locale;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * Base JPA field emission, ported 1:1 from EntitySrcFilePublisher.
 *
 * Rule order mirrors the call order of loadFieldInfo so the emitted lines
 * appear exactly where 2.x puts them:
 *
 *   setFieldDesc            -> jpa-field-desc        (5)
 *   setFieldPkInfo          -> jpa-id                (10)
 *   setFieldLabel           -> jpa-comment           (15)
 *   setRelationInfo         -> jpa-relation          (20)
 *                              jpa-join-column       (25)
 *   setFieldColumnAnnotation-> jpa-column            (30)
 *   setJdbcTypeAnnotation   -> jpa-jdbc-type         (35)
 *   setEnumListAnnotation   -> jpa-enum-list         (40)
 *   @NotAudited             -> jpa-not-audited       (45)
 *   setJoinColumnAnnotation -> jpa-join-definition   (50)
 *   setNativeAnnotation     -> jpa-native-annotation (55)
 *   setConvertAnnotation    -> jpa-enum-convert      (60)
 *   getDefaultValueSetup    -> jpa-default-value     (70)
 *
 * Emitted text is always built with format arguments, never concatenation.
 */
public class JpaEntityBaseRules implements CodeRules {

    private static final String JPA = "jakarta.persistence.%s";
    private static final String HIB = "org.hibernate.annotations.%s";

    /** The generator a non-PK @sequence field declares and then refers to. */
    private static final String SEQ_GENERATOR = "seq_gen";
    private static final String SEQUENCE_STYLE_GENERATOR =
            "org.hibernate.id.enhanced.SequenceStyleGenerator";

    // ---- 5. setFieldDesc: description block and calcRequired marker ----

    @Rule(value = "jpa-field-desc", order = 5)
    void fieldDesc(EntitySpec e, FieldSpec f) {
        String desc = f.label();
        if (desc != null) {
            ctx(e).field(f)
                  .before("/*")
                  .before("  %s", desc)
                  .before("*/");
        }
        // 2.x also emits a "// calcRequired:" marker here, but that path is
        // unreachable: EntityAnnotation.CALCULATION_REQUIRED is {"calcRequired"}
        // while Field.getAnnotation does a plain map lookup and the annotation
        // keys are stored lowercase, so the name never matches. Reproduced as
        // is - the compatibility mode must not gain a line 2.x never emits.
        // See JpaEntityGapCoverageTest#calcRequired_isUnreachableIn2x.
    }

    // ---- 10. setFieldPkInfo: @Id, @GeneratedValue, @GenericGenerator ----

    @Rule(value = "jpa-id", order = 10)
    void id(EntitySpec e, FieldSpec f) {
        boolean isId = f.hasDsl("id") || f.hasDsl("pk");
        boolean isSequence = f.hasDsl("sequence");

        if (isId) {
            ctx(e).field(f).ensure(AnnoCode.of(JPA, "Id"));

            if (isSequence) {
                String type = f.dslValue("sequence");
                if (type == null || type.isEmpty()) {
                    type = "IDENTITY";
                }
                ctx(e).addImport(JPA, "GenerationType");
                ctx(e).field(f).ensure(AnnoCode.of(JPA, "GeneratedValue")
                        .valRaw("strategy", "GenerationType.%s", type.toUpperCase(Locale.ROOT)));
            }
        } else if (isSequence) {
            // Non-PK @sequence: Hibernate SequenceStyleGenerator, named seq_gen.
            ctx(e).addImport(JPA, "GenerationType");
            ctx(e).addImport(HIB, "Parameter");
            ctx(e).field(f)
                  .ensure(AnnoCode.of(JPA, "GeneratedValue")
                          .valRaw("strategy", "GenerationType.SEQUENCE")
                          .val("generator", SEQ_GENERATOR))
                  .ensure(sequenceGenerator(String.format("%s_%s_seq", e.getName(), f.name())));
        }

        String generationType = f.generationType();
        if (generationType != null) {
            ctx(e).addImport(JPA, "GenerationType");
            // 2.x emits this line without a closing parenthesis; reproduced verbatim.
            ctx(e).field(f).add(AnnoCode.raw(String.format(JPA, "GeneratedValue"),
                    "@GeneratedValue(strategy = GenerationType.%s", generationType));
        }

        if (isId && f.hasDsl("genid")) {
            String generator = resolveIdGenerator(f);
            if (generator != null) {
                // A body, not a declaration - so it goes through the language
                // seam. 2.x's indentation inside the block is reproduced as
                // written, since the compatibility mode is compared byte for
                // byte against it.
                Syntax syntax = ctx(e).syntax();
                ctx(e).addImport(JPA, "PrePersist");
                ctx(e).field(f)
                      .after("@PrePersist")
                      .after("%s {", syntax.methodSignature("public", null, "prePersist", ""))
                      .after("  if (%s == null)", f.name())
                      .after("        %s", syntax.statement(
                              String.format("%s = %s", f.name(), generator)))
                      .after("}");
            }
        }
    }

    /**
     * The @GenericGenerator 2.x writes for a non-PK @sequence field: its
     * attributes one per line, and the parameters as a braced list of nested
     * @Parameter annotations.
     */
    private AnnoCode sequenceGenerator(String sequenceName) {
        return AnnoCode.of(HIB, "GenericGenerator")
                .block("  ")
                .val("name", SEQ_GENERATOR)
                .val("strategy", SEQUENCE_STYLE_GENERATOR)
                .val("parameters", AnnoCode.AnnoList.of(
                                sequenceParameter("sequence_name", sequenceName),
                                sequenceParameter("initial_value", "1"),
                                sequenceParameter("increment_size", "1"))
                        .itemIndent("    "));
    }

    /** One @Parameter(name = ..., value = ...) entry of a @GenericGenerator. */
    private AnnoCode sequenceParameter(String name, String value) {
        return AnnoCode.of(HIB, "Parameter").val("name", name).val("value", value);
    }

    private String resolveIdGenerator(FieldSpec f) {
        String generator = f.dslValue("genid");
        if (generator == null) {
            if (!f.isStringType()) return null;
            int fieldSize = f.rawLength();
            if (fieldSize > 1) {
                return String.format("io.elasticore.springboot3.util.IdUtils.newId(%d)", fieldSize);
            }
            return "java.util.UUID.randomUUID().toString()";
        }
        if (generator.lastIndexOf("()") < 0) {
            return String.format("%s()", generator);
        }
        return generator;
    }

    // ---- 15. setFieldLabel: @Comment ----

    @Rule(value = "jpa-comment", order = 15)
    void comment(EntitySpec e, FieldSpec f) {
        // A formula has no column to comment on; Hibernate fails on @Comment there.
        if (f.hasDsl("formula")) return;
        String label = f.dslLabel();
        if (label != null && !label.isEmpty()) {
            ctx(e).field(f).ensure(AnnoCode.of(HIB, "Comment").value(label));
        }
    }

    // ---- 20. setRelationInfo ----

    @Rule(value = "jpa-relation", order = 20)
    void relation(EntitySpec e, FieldSpec f) {
        if (!f.isEntityRef()) {
            // A list of plain values the DSL makes a table of (@jpa:ElementCollection).
            if (f.isList() && f.isBaseItemType() && !ctx(e).compatible()) collectionTable(e, f);
            return;
        }

        if (f.hasDsl("embedded") || e.isEmbeddableType(f.coreItemType())) {
            ctx(e).field(f).ensure(AnnoCode.of(JPA, "Embedded"));
            // A list of values is a table of its own, which JPA asks to be told.
            if (f.isList() && !ctx(e).compatible()) {
                if (!says(f, "ElementCollection")) ctx(e).field(f).ensure(AnnoCode.of(JPA, "ElementCollection"));
                collectionTable(e, f);
            }
            attributeOverrides(e, f);
            return;
        }

        String fetch = f.dslValue("fetch");

        if (f.isList()) {
            String relationType = f.hasDsl("manytomany") ? "ManyToMany" : "OneToMany";
            fetch = (fetch == null) ? "LAZY" : fetch.toUpperCase(Locale.ROOT);

            String ext = "";
            if (f.hasDsl("cascade")) {
                String cascade = f.dslValue("cascade");
                cascade = (cascade == null) ? "ALL, orphanRemoval = true"
                                            : cascade.toUpperCase(Locale.ROOT);
                // Kotlin needs a named array parameter written as an array,
                // where Java accepts the single element.
                ext = ctx(e).syntax() == Syntax.KOTLIN
                        ? String.format(",cascade = [CascadeType.%s]", cascade)
                                .replace(", orphanRemoval = true]", "], orphanRemoval = true")
                        : String.format(",cascade = CascadeType.%s", cascade);
                ctx(e).addImport(JPA, "CascadeType");
            }
            String mappedBy = f.dslProperty("onetomany", "mappedBy");
            if (mappedBy == null) mappedBy = f.dslProperty("manytomany", "mappedBy");
            if (mappedBy != null) {
                ext = String.format("%s,mappedBy=%s", ext, RuleText.quote(mappedBy));
            }
            // 2.x emits "@X(fetch = FetchType.%s %s)" including the irregular spacing.
            ctx(e).addImport(JPA, "FetchType");
            ctx(e).field(f).ensure(AnnoCode.raw(String.format(JPA, relationType),
                    "@%s(fetch = FetchType.%s %s)", relationType, fetch, ext));
            joinTable(e, f);
            return;
        }

        String relationType = "ManyToOne";
        if (f.hasDsl("onetoone")) relationType = "OneToOne";
        else if (f.hasDsl("manytomany")) relationType = "ManyToMany";

        // getCascadeInfo: only OneToOne relations honor @cascade.
        if ("OneToOne".equals(relationType) && f.hasDsl("cascade")) {
            String cascade = f.dslValue("cascade");
            if (cascade == null) cascade = "ALL";
            ctx(e).addImport(JPA, "CascadeType");
            AnnoCode relation = AnnoCode.of(JPA, "OneToOne")
                    .valRaw(
                            "cascade",
                            ctx(e).syntax() == Syntax.KOTLIN ? "[CascadeType.%s]" : "CascadeType.%s",
                            cascade.toUpperCase(Locale.ROOT));
            if (f.hasDsl("readlate")) {
                ctx(e).addImport(JPA, "FetchType");
                relation.valRaw("fetch", "FetchType.LAZY");
            }
            ctx(e).field(f).ensure(relation);
        } else if (fetch != null) {
            ctx(e).addImport(JPA, "FetchType");
            ctx(e).field(f).ensure(AnnoCode.of(JPA, relationType)
                    .valRaw("fetch", "FetchType.%s", fetch.toUpperCase(Locale.ROOT)));
        } else {
            ctx(e).field(f).ensure(AnnoCode.of(JPA, relationType));
        }
    }

    /** Whether the DSL writes JPA's own annotation of that name, as @jpa:ElementCollection does. */
    static boolean says(FieldSpec f, String annotation) {
        for (String line : f.nativeAnnotationLines())
            if (line.matches("(?s)@?(?:[\\w.]*\\.)?" + annotation + "\\b.*")) return true;
        return false;
    }

    /** The join table as the naming dictionary names it (PhysicalNames); without one Hibernate names it. */
    private void joinTable(EntitySpec e, FieldSpec f) {
        String name = f.dslProperty(Field.PHYSICAL_TABLE, "name");
        if (name == null) return;
        String owner = f.dslProperty(Field.PHYSICAL_TABLE, "owner");
        String item = f.dslProperty(Field.PHYSICAL_TABLE, "target");
        ctx(e).addImport(JPA, "JoinColumn");
        ctx(e).field(f)
                .ensure(AnnoCode.of(JPA, "JoinTable")
                        .val("name", name)
                        .val("joinColumns", AnnoCode.AnnoList.of(joinColumn(owner)))
                        .val("inverseJoinColumns", AnnoCode.AnnoList.of(joinColumn(item))));
    }

    /** The table of a list of values as the naming dictionary names it; without one Hibernate names it. */
    private void collectionTable(EntitySpec e, FieldSpec f) {
        String name = f.dslProperty(Field.PHYSICAL_TABLE, "name");
        if (name == null) return;
        ctx(e).addImport(JPA, "JoinColumn");
        ctx(e).field(f)
                .ensure(AnnoCode.of(JPA, "CollectionTable")
                        .val("name", name)
                        .val(
                                "joinColumns",
                                AnnoCode.AnnoList.of(joinColumn(f.dslProperty(Field.PHYSICAL_TABLE, "owner")))));
    }

    private static AnnoCode joinColumn(String name) {
        return AnnoCode.of(JPA, "JoinColumn").val("name", name);
    }

    /**
     * A prefix, @embedded(prefix), renames every column of the embedded type. Without one the columns are the value's own,
     * but for a part an optional value takes over from an @abstract class (requiredAbove).
     */
    private void attributeOverrides(EntitySpec e, FieldSpec f) {
        String prefix = f.dslValueAny("embedded.prefix", "embedded");
        boolean renamed = prefix != null && !prefix.isEmpty();
        if (!renamed && ctx(e).compatible()) return;
        java.util.List<AnnoCode> relations = new java.util.ArrayList<AnnoCode>();
        if (!ctx(e).compatible()) relations.addAll(ValueLists.joinTables(e, f));

        // 2.x names the value's own fields alone, and says nothing of them but the name.
        java.util.List<ValuePart> parts =
                ctx(e).compatible() ? java.util.Collections.<ValuePart>emptyList() : e.valueParts(f.coreItemType());
        java.util.List<String> names =
                parts.isEmpty() ? e.embeddableFieldNames(f.coreItemType()) : java.util.Collections.<String>emptyList();
        if (names.isEmpty() && parts.isEmpty()) return;

        java.util.List<AnnoCode> overrides = new java.util.ArrayList<AnnoCode>();
        for (ValuePart part : parts) {
            boolean lifted = requiredAbove(e, f, part);
            HiddenReference.sayUnreadable(e, f, part);
            if (!renamed && !lifted && !HiddenReference.isSaidByTheHolder(e, part)) continue;
            if (part.in(e).isEntityRef()) {
                AnnoCode relation = associationOverride(e, part, parts, prefix, lifted, overrides);
                if (relation != null) relations.add(relation);
                continue;
            }
            // Said, for the generated DDL to be told apart from a required value: NOT NULL there, as in the class.
            AnnoCode column = columnBehind(e, part, prefix);
            overrides.add(attributeOverride(part.path, lifted ? column.valRaw("nullable", "true") : column));
            if (renamed) sayFormula(e, f, part, parts, prefix);
        }
        for (String name : names) {
            String column = String.format("%s_%s", prefix, e.embeddedColumn(f.coreItemType(), name));
            overrides.add(attributeOverride(name, compatibleColumn(e, f.coreItemType(), name, column)));
        }

        // 2.x writes the separating comma ahead of the next entry rather than
        // after the previous one - a genuine layout quirk, kept as is.
        if (!overrides.isEmpty()) {
            ctx(e).addImport(JPA, "AttributeOverride");
            ctx(e).addImport(JPA, "Column");
            ctx(e).field(f)
                    .ensure(AnnoCode.of(JPA, "AttributeOverrides")
                            .value(AnnoCode.AnnoList.of(overrides)
                                    .itemIndent(" ")
                                    .commaLeads()));
        }
        if (!relations.isEmpty()) ctx(e).field(f).ensure(associationOverrides(e, relations));
    }

    /**
     * The column of a prefixed value's field in the 2.x-compatible output: its name, and with env.yml
     * table.fullEmbeddedColumns what the field's own @Column says besides (EntitySrcFilePublisher.embeddedColumn).
     */
    private AnnoCode compatibleColumn(EntitySpec e, String value, String field, String name) {
        AnnoCode named = AnnoCode.of(JPA, "Column").val("name", name);
        if (!"true".equals(String.valueOf(e.config("table.fullEmbeddedColumns")))) return named;
        for (ValuePart part : e.allValueParts(value)) {
            if (!part.path.equals(field)) continue;
            FieldSpec f = part.in(e);
            if (f.hasDsl("formula") || f.isEntityRef()) return named;
            AnnoCode full = column(e, f, name, false, f.unique());
            // As the field's own: the length of an enumeration's code where nothing else is said of the column.
            if (column(e, f, f.dbColumnName(), f.required(), f.unique()).isEmpty()
                    && !f.isList()
                    && e.isKnownEnum(f.coreItemType())
                    && !e.enumDbLength(f.coreItemType()).isEmpty()) {
                full.valRaw("length", "%s", e.enumDbLength(f.coreItemType()));
            }
            return full;
        }
        return named;
    }

    /** The overrides of a value's relations, with the types they name imported. */
    static AnnoCode associationOverrides(EntitySpec e, java.util.List<AnnoCode> relations) {
        ctx(e).addImport(JPA, "AssociationOverride");
        for (String named : new String[] {"JoinColumn", "JoinTable"}) {
            for (AnnoCode relation : relations) {
                if (relation.render().contains(named + "(")) ctx(e).addImport(JPA, named);
            }
        }
        return AnnoCode.of(JPA, "AssociationOverrides")
                .value(AnnoCode.AnnoList.of(relations).itemIndent(" ").commaLeads());
    }

    /**
     * Whether the row of an optional value would be refused without the value: the part is required, and its column is
     * the @abstract class's, NOT NULL for the entities that extend that class too. A value class's own column is
     * nullable where the value is optional (column); this one is where the value is embedded.
     */
    private static boolean requiredAbove(EntitySpec e, FieldSpec f, ValuePart part) {
        FieldSpec p = part.in(e);
        if (!p.required() || !p.declaringAbstract() || requiredAndFiltered(e, p, true)) return false;
        // The entries of a list are values that are there.
        boolean optional = !f.required() && !f.isList();
        for (FieldSpec inside : part.throughIn(e)) optional |= !inside.required();
        return optional;
    }

    /**
     * The key column of a value's relation behind the prefix. JPA renames it by an override of the relation: one of an
     * attribute says nothing of it, so that Hibernate went on reading clerk_clerk_id where the schema had home_clerk, and
     * a value embedded twice had one column for two relations. Null for a relation the value holds no key of: a
     * collection, and the inverse side of a one-to-one. The key the value has once more (jpa-hidden-key) is the same
     * column, and is renamed with it among the attributes.
     */
    private AnnoCode associationOverride(
            EntitySpec e,
            ValuePart part,
            java.util.List<ValuePart> parts,
            String prefix,
            boolean lifted,
            java.util.List<AnnoCode> attributes) {
        FieldSpec f = part.in(e);
        String mappedBy = f.dslProperty("onetoone", "mappedBy");
        if (f.isList() || (mappedBy != null && !mappedBy.trim().isEmpty())) return null;
        java.util.List<AnnoCode> columns = new java.util.ArrayList<AnnoCode>();
        java.util.List<String> keys = keyColumns(e, f.coreItemType(), 0);
        String name = part.prefixed(prefix);
        // Without a prefix it is the relation's own: the one @column names, or the field's name and the key's.
        if (name == null) name = f.dslValueAny("column", "col", "db");
        if (name == null || name.isEmpty()) {
            name = part.field.getEmbeddedColumn();
            if (keys.size() == 1) name = String.format("%s_%s", name, keys.get(0));
        }
        // @joinBy(clerkId): read through the column of that field, which has the prefix too.
        String by = f.dslValueAny("joinby", "joinfield");
        if (by != null && !by.isEmpty()) {
            String beside = part.path.substring(0, part.path.length() - f.name().length()) + by.trim();
            for (ValuePart other : parts) if (other.path.equals(beside)) name = other.prefixed(prefix);
            columns.add(joinColumn(name).valRaw("insertable", "false").valRaw("updatable", "false"));
        } else if (keys.size() > 1) {
            for (String key : keys) {
                columns.add(joinColumn(String.format("%s_%s", name, key)).val("referencedColumnName", key));
            }
        } else {
            columns.add(joinColumn(name));
        }
        // Set with the value: not updated, as the column of any other of its fields (columnBehind).
        if ((by == null || by.isEmpty()) && !ctx(e).compatible() && "false".equals(f.dslValue("updatable"))) {
            for (AnnoCode column : columns) column.valRaw("updatable", "false");
        }
        // The override replaces the relation's own @JoinColumn, and what it says.
        if (lifted) for (AnnoCode column : columns) column.valRaw("nullable", "true");
        else if (requiredAndFiltered(e, f, true)) for (AnnoCode column : columns) column.valRaw("nullable", "false");
        for (java.util.Map.Entry<String, FieldSpec> once :
                HiddenReference.keysIn(e, part).entrySet()) {
            FieldSpec key = once.getValue();
            String column = keys.size() > 1 ? String.format("%s_%s", name, HiddenReference.columnOf(key)) : name;
            attributes.add(attributeOverride(
                    RuleText.inLiteral(once.getKey(), ctx(e).syntax() == Syntax.KOTLIN),
                    readOnly(column(e, key, column, false, false))));
        }
        return AnnoCode.of(JPA, "AssociationOverride")
                .val("name", part.path)
                .val("joinColumns", AnnoCode.AnnoList.of(columns));
    }

    /**
     * A required reference to an entity with a row filter. Of a nullable column Hibernate reads a row the filter hides
     * as no reference, and the next change of the value stores that over the key; of one that is not, it does not find
     * the row that names it. So the column stays as it is declared, in an optional value too.
     */
    private static boolean requiredAndFiltered(EntitySpec e, FieldSpec f, boolean inAValue) {
        return f.required()
                && f.isEntityRef()
                && e.mayBeHidden(f.coreItemType())
                && !(inAValue ? HiddenReference.isSaidByItsKeyInAValue(e, f) : HiddenReference.isSaidByItsKey(e, f));
    }

    /**
     * The column of a value's field behind the prefix. It replaces the field's own @Column, so it says what that one
     * says: by the name alone Hibernate made a decimal(12.5) numeric(38,2), which rounds what is stored, and an
     * encrypted column 255 characters long. Not that it is required, which no prefixed column has been: NOT NULL would
     * refuse a row without the value. A formula has no such column.
     */
    private AnnoCode columnBehind(EntitySpec e, ValuePart part, String prefix) {
        FieldSpec f = part.in(e);
        String name = part.prefixed(prefix);
        if (name == null) name = f.dbColumnName() == null ? part.field.getEmbeddedColumn() : f.dbColumnName();
        if (f.hasDsl("formula")) return AnnoCode.of(JPA, "Column").val("name", name);
        if (f.isList() && e.isKnownEnum(f.coreItemType())) return codeColumn(e, f, name);
        return column(e, f, name, false, f.unique());
    }

    /** A word of SQL that names no column of another table (o.city) and is not inside a text ('city'). */
    private static final java.util.regex.Pattern SQL_WORD =
            java.util.regex.Pattern.compile("'(?:[^']|'')*'|(?<![\\w.])([A-Za-z_]\\w*)(?![\\w.(])");

    /**
     * A @formula is SQL over the columns as the value has them, and the prefix renames those: upper(city) then reads
     * the column city of the row - another value's, or none - and not home_city. Said, not refused: the same word may
     * be a column of a table the formula selects from.
     */
    private static void sayFormula(
            EntitySpec e, FieldSpec f, ValuePart formula, java.util.List<ValuePart> parts, String prefix) {
        String sql = formula.in(e).dslValueAny("formula");
        // MyBatis and MongoDB read no formula at all.
        if (sql == null
                || io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                || io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return;
        java.util.Set<String> words = new java.util.HashSet<String>();
        java.util.regex.Matcher m = SQL_WORD.matcher(sql);
        while (m.find()) if (m.group(1) != null) words.add(m.group(1).toLowerCase(Locale.ROOT));
        for (ValuePart part : parts) {
            FieldSpec column = part.in(e);
            if (column.hasDsl("formula") || column.isEntityRef()) continue;
            String own = column.dbColumnName() == null ? part.field.getEmbeddedColumn() : column.dbColumnName();
            if (!words.contains(own.toLowerCase(Locale.ROOT))) continue;
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s @embedded(%s): the @formula of %s.%s reads the column %s, which is %s here - the formula"
                            + " does not follow the prefix. Put the formula on %s, or embed the value without a prefix.",
                    e.domainClassName(),
                    e.getName(),
                    f.name(),
                    prefix,
                    f.typeName(),
                    formula.path,
                    own,
                    part.prefixed(prefix),
                    e.getName()));
            return;
        }
    }

    /** One @AttributeOverride(name = ..., column = @Column(name = ...)) entry. */
    private static AnnoCode attributeOverride(String path, AnnoCode column) {
        return AnnoCode.of(JPA, "AttributeOverride").val("name", path).val("column", column);
    }

    /** A long text's column type: the one the field names, or TEXT and LONGTEXT as it says. */
    private static void columnDefinition(AnnoCode column, FieldSpec f) {
        String columnDef = f.dslValue("columndef");
        if (columnDef != null && !columnDef.isEmpty()) {
            column.val("columnDefinition", columnDef);
        } else {
            column.valIf(f.hasDsl("text"), "columnDefinition", "TEXT")
                    .valIf(f.hasDsl("longtext"), "columnDefinition", "LONGTEXT");
        }
    }

    // ---- 25. @JoinColumn derived from the relation column name (@db) ----

    @Rule(value = "jpa-join-column", order = 25)
    void joinColumn(EntitySpec e, FieldSpec f) {
        if (!f.isEntityRef() || f.isList() || f.hasDsl("embedded")) return;
        if (isGlobalEmbeddable(f.coreItemType())) return;

        // @column / @col / @db all name the column, as EntityAnnotation says.
        String joinName = f.dslValueAny("column", "col", "db");
        boolean readOnly = false;

        // @joinBy(field): read-only join reusing another field's column.
        String joinBy = f.dslValueAny("joinby", "joinfield");
        if (joinBy != null && !joinBy.isEmpty()) {
            String column = e.columnNameOfField(joinBy);
            if (column != null) {
                joinName = column;
                readOnly = true;
            }
        }

        // An optional value's columns are nullable, a relation's too (column), but to an entity with a row filter.
        boolean required = f.required() && (!optionalValue(e) || requiredAndFiltered(e, f, false));
        // Set when the row is made: the column is not updated, as any other field's (column). Not beside a definition
        // of
        // the developer's own, and a key of several columns has no one to say it on: the mapper keeps those
        // (keepSetOnce).
        boolean once = !readOnly
                && MapperBaseRules.setOnce(ctx(e), e, f)
                && !definesItsColumn(f)
                && keyColumns(e, f.coreItemType(), 0).size() < 2;
        // One @JoinColumn does not say the columns of a key of several fields, and Hibernate does not start with it:
        // they have the names it gives them, and are required by the relation.
        java.util.List<String> key =
                io.elasticore.base.model.pub.rules.verify.SpecFactory.keyFieldsOf(f.coreItemType());
        if (!ctx(e).compatible() && key.size() > 1 && !readOnly) {
            if (joinName != null && !joinName.isEmpty()) {
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s: @column(%s) names one column, and a row of %s is named by %d (%s) - they keep the"
                                + " names of the field and of the key",
                        e.domainClassName(),
                        e.getName(),
                        f.name(),
                        joinName,
                        f.coreItemType(),
                        key.size(),
                        String.join(", ", key)));
            }
            if (required && !saidByItsKey(e, f)) {
                ctx(e).field(f)
                        .merge(AnnoCode.of(JPA, f.hasDsl("onetoone") ? "OneToOne" : "ManyToOne")
                                .valRaw("optional", "false"));
            }
            return;
        }

        if (joinName == null || joinName.isEmpty()) {
            // No named column: 2.x still enforces NOT NULL on the join.
            if (required
                    && !saidByItsKey(e, f)
                    && !ctx(e).compatible()
                    && keyColumns(e, f.coreItemType(), 0).size() > 1) {
                // One @JoinColumn says one column, and Hibernate does not start with it for a key of several: the
                // relation says that they are required, and they have the names Hibernate gives them.
                ctx(e).field(f)
                        .merge(AnnoCode.of(JPA, f.hasDsl("onetoone") ? "OneToOne" : "ManyToOne")
                                .valRaw("optional", "false"));
            } else if ((required && !saidByItsKey(e, f)) || once) {
                AnnoCode join = AnnoCode.of(JPA, "JoinColumn");
                if (required && !saidByItsKey(e, f)) join.valRaw("nullable", "false");
                if (once) join.valRaw("updatable", "false");
                ctx(e).field(f).ensure(join);
            }
            return;
        }

        if (required) {
            AnnoCode join = AnnoCode.of(JPA, "JoinColumn").val("name", joinName);
            if (!saidByItsKey(e, f)) join.valRaw("nullable", "false");
            if (readOnly) join.valRaw("insertable", "false");
            if (readOnly || once) join.valRaw("updatable", "false");
            ctx(e).field(f).ensure(join);
        } else {
            // 2.x's own irregular spacing here - "name = \"x\" ," rather than
            // "name = \"x\", " - is a genuine template quirk, not a typo, so
            // this one stays a raw line rather than AnnoCode's uniform ", " join.
            String extra = readOnly ? ", insertable = false, updatable = false" : once ? ", updatable = false" : "";
            ctx(e).field(f).ensure(AnnoCode.raw(String.format(JPA, "JoinColumn"),
                    "@JoinColumn(name = %s %s)", RuleText.quote(joinName), extra));
        }
    }

    private boolean saidByItsKey(EntitySpec e, FieldSpec f) {
        return !ctx(e).compatible() && HiddenReference.isSaidByItsKey(e, f);
    }

    // ---- 26. the key of a reference once more, where its row may be hidden ----

    @Rule(value = "jpa-hidden-key", order = 26)
    void hiddenKey(EntitySpec e, FieldSpec f) {
        if (ctx(e).compatible()) return;
        java.util.List<FieldSpec> keys = HiddenReference.keysOf(e, f);
        if (HiddenReference.saysItsColumn(f, keys)
                && !(e.hasMeta("embeddable") && HiddenReference.isSaidByTheHolder(e))) {
            java.util.List<AnnoCode> columns = new java.util.ArrayList<AnnoCode>();
            for (FieldSpec key : keys) {
                AnnoCode join = joinColumn(HiddenReference.column(f, key, keys.size() == 1));
                columns.add(keys.size() == 1 ? join : join.val("referencedColumnName", HiddenReference.columnOf(key)));
            }
            ctx(e).addImport(JPA, "JoinColumn");
            ctx(e).field(f)
                    .ensure(
                            keys.size() == 1
                                    ? columns.get(0)
                                    : AnnoCode.of(JPA, "JoinColumns")
                                            .value(AnnoCode.AnnoList.of(columns.toArray(new AnnoCode[0]))));
        }
        for (FieldSpec key : keys) {
            String column = HiddenReference.column(f, key, keys.size() == 1);
            FieldCode code = ctx(e).addProperty(f.name(), HiddenReference.attribute(f, key), key.typeName())
                    .comment(
                            "The key of %s where its row filter hides the row; read-only, and kept by the runtime.",
                            f.name())
                    .ensure(readOnly(column(e, key, column, f.required() && !optionalValue(e), false)));
            if (e.isKnownEnum(key.typeName()) && e.enumHasDb(key.typeName())) code.ensure(convert(e, key.typeName()));
            // Envers maps a column once.
            if (e.hasMeta("audited") || e.inAHistory(e.getName()))
                code.ensure(AnnoCode.of("org.hibernate.envers.NotAudited"));
            if (ctx(e).syntax() == Syntax.KOTLIN) {
                code.modifier("private var").rename("`" + HiddenReference.attribute(f, key) + "`");
            } else {
                ctx(e).addImport("lombok.AccessLevel");
                code.ensure(AnnoCode.raw("lombok.Getter", "@Getter(AccessLevel.NONE)"))
                        .ensure(AnnoCode.raw("lombok.Setter", "@Setter(AccessLevel.NONE)"));
            }
        }
    }

    private static AnnoCode readOnly(AnnoCode column) {
        return column.valRaw("insertable", "false").valRaw("updatable", "false");
    }

    /** Whether the DSL has the join column written as it is: @join(definition), or an annotation of JPA's. */
    private static boolean definesItsColumn(FieldSpec f) {
        boolean defined = f.hasDsl("join");
        for (String line : f.nativeAnnotationLines()) defined |= line.contains("JoinColumn");
        return defined;
    }

    // ---- 30. setFieldColumnAnnotation: @Column and @Formula ----

    @Rule(value = "jpa-column", order = 30)
    void column(EntitySpec e, FieldSpec f) {
        if (f.isEntityRef()) return;

        String formula = f.dslValueAny("formula");

        // A formula is not a column. Hibernate reads @Column first and then
        // ignores @Formula, so a @Column here (from a length, for example)
        // would map a real column instead of the expression.
        if (formula != null && !formula.isEmpty()) {
            ctx(e).field(f).ensure(AnnoCode.of(HIB, "Formula")
                    .valueRaw(StringUtils.quoteString(formula)));
            if (f.hasDsl("lob")) large(e, f);
            return;
        }

        AnnoCode col = column(e, f, f.dbColumnName(), f.required() && !optionalValue(e), f.unique());

        // 2.x emits no @Column at all when it collected no attribute, which is
        // the case for a List<Enum> element collection.
        if (!col.isEmpty()) {
            ctx(e).field(f).merge(col);
        } else if (ctx(e).compatible()
                && !f.isList()
                && e.isKnownEnum(f.coreItemType())
                && !e.enumDbLength(f.coreItemType()).isEmpty()) {
            // 2.x keeps the enum's db length in a second bucket, consulted only
            // when nothing else was said about the column: a required enum, or one
            // with a column name, got the default length 255. The 3.0 code gives
            // the column its length whatever else is said about it.
            ctx(e).field(f).merge(AnnoCode.of(JPA, "Column").valRaw("length", "%s", e.enumDbLength(f.coreItemType())));
        }

        if (f.hasDsl("lob")) large(e, f);
    }

    /**
     * The digits of an enumeration's decimal code: without them the column is Hibernate's numeric(38,2), and a code with
     * more digits behind the point is rounded in it to one no constant has.
     */
    private static void digits(EntitySpec e, FieldSpec f, AnnoCode column) {
        FieldSpec code = ctx(e).compatible() ? null : e.enumCode(f.coreItemType());
        if (code == null || !code.isBigDecimal() || !code.hasPrecisionScale()) return;
        column.val("precision", code.precision());
        column.val("scale", code.scale());
    }

    /**
     * A value type embedded somewhere without being required keeps its columns
     * nullable: its required fields are checked when the value is sent (the DTO),
     * and a NOT NULL column would refuse every row that has no such value.
     */
    private static boolean optionalValue(EntitySpec e) {
        return !ctx(e).compatible() && e.isOptionalValue();
    }

    /** What the DSL says of the field's column, under the name given - its own, or one behind a prefix (columnBehind). */
    private AnnoCode column(EntitySpec e, FieldSpec f, String dbName, boolean notNull, boolean unique) {
        boolean isEnum = !f.isList() && e.isKnownEnum(f.coreItemType());
        AnnoCode col = AnnoCode.of(JPA, "Column");
        if (dbName != null) {
            col.val("name", dbName);
        }

        columnDefinition(col, f);
        col.valIf(notNull, "nullable", false).valIf("false".equals(f.dslValue("updatable")), "updatable", false);

        boolean lengthDefined = false;
        if (f.hasDsl(EncryptRules.ENCRYPT) && !ctx(e).compatible() && f.isStringType()) {
            // The column holds the ciphertext of the declared length, which the DTO still checks.
            if (!EncryptRules.longText(f)) col.val("length", EncryptRules.columnLength(f));
            lengthDefined = true;
        } else if (f.maxLength() > 0 && !f.isBigDecimal() && !f.isMoney()) {
            col.val("length", f.maxLength());
            lengthDefined = true;
        } else if (isEnum) {
            String len = e.enumDbLength(f.coreItemType());
            if (!len.isEmpty() && !ctx(e).compatible()) col.valRaw("length", "%s", len);
            digits(e, f, col);
        }
        if ((f.isBigDecimal() || f.isMoney()) && f.hasPrecisionScale()) {
            col.val("precision", f.precision());
            col.val("scale", f.scale());
        } else if (!lengthDefined && !isEnum) {
            String guessed = lengthByName(f);
            if (guessed != null) col.valRaw("length", "%s", guessed);
        }

        if (unique) {
            col.valRaw("unique", "true");
        }
        if (f.hasDsl("discriminator")) {
            col.valRaw("insertable", "false").valRaw("updatable", "false");
        }
        // @deleted: the database writes it, by the delete (SoftDelete) - never the entity.
        if (f.hasDsl(SoftDelete.DELETED) && !ctx(e).compatible()) {
            col.valRaw("insertable", "false").valRaw("updatable", "false");
        }
        return col;
    }

    /**
     * clob and blob. The 3.0 code maps them to the database's long text and
     * long binary type in the row - text / bytea on PostgreSQL, clob / blob on
     * Oracle, varchar(max) / varbinary(max) on SQL Server, longtext / longblob
     * on MySQL. A @Lob there made PostgreSQL keep the value apart as a large
     * object and the column hold only its number (oid), which SQL cannot read
     * and ddl-auto=validate refuses against a text column. The 2.x-compatible
     * output keeps @Lob.
     */
    private void large(EntitySpec e, FieldSpec f) {
        if (ctx(e).compatible()) {
            ctx(e).field(f).ensure(AnnoCode.of(JPA, "Lob"));
            return;
        }
        if (f.dslValue("jdbctype") != null && !f.dslValue("jdbctype").isEmpty()) return;
        String code = f.isStringType() ? "LONG32VARCHAR" : "LONG32VARBINARY";
        ctx(e).field(f)
                .ensure(AnnoCode.of(HIB, "JdbcTypeCode")
                        .valueRaw(String.format("org.hibernate.type.SqlTypes.%s", code)));
    }

    /**
     * The 2.x name heuristic for a string column without a declared length:
     * makeLengthInfo guesses one from what the field calls itself.
     */
    private String lengthByName(FieldSpec f) {
        if (!f.isStringType()) return null;
        String name = f.name();
        if (name.contains("Addr")) return "256";
        if (name.contains("Type")) return "10";
        if (name.contains("Name") || name.contains("Nm")) return "64";
        if (name.contains("Code")) return "32";
        if (name.contains("Status")) return "10";
        if (name.contains("Date")) return "10";
        if (name.contains("Time")) return "8";
        if (name.contains("Zip")) return "7";
        if (name.contains("Tel")) return "15";
        return null;
    }

    /** Whether the type is an @embeddable entity anywhere in the context. */
    private static boolean isGlobalEmbeddable(String typeName) {
        io.elasticore.base.model.entity.Entity entity = entityOf(typeName);
        return entity != null && entity.getMetaInfo().hasMetaAnnotation("embeddable");
    }

    /**
     * The key columns of an entity anywhere in the context; none for a type that is no entity. A part of the key without a
     * name of its own, as an enumeration is, has the one the class gives it (EntitySpec.columnOf); one that is a relation
     * has a column for each of the key it points at.
     */
    private static java.util.List<String> keyColumns(EntitySpec e, String typeName, int depth) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        io.elasticore.base.model.entity.Entity entity = entityOf(typeName);
        io.elasticore.base.model.core.ListMap<String, Field> fields =
                entity == null ? null : entity.getAllFieldListMap();
        if (fields == null) return out;
        for (Field f : fields.getList()) {
            if (!f.isPrimaryKey()) continue;
            String named = f.getDbColumnName();
            // A relation named by the naming dictionary: its column is the key name, which getDbColumnName leaves out.
            if (named == null && f.getAnnotationValue(Field.PHYSICAL_KEY) != null)
                named = f.getAnnotationValue(Field.PHYSICAL_KEY);
            java.util.List<String> further = named != null || depth > 5
                    ? java.util.Collections.<String>emptyList()
                    : keyColumns(e, f.getTypeInfo().getDefaultTypeName(), depth + 1);
            for (String key : further) out.add(e.columnOf(f) + "_" + key);
            if (further.isEmpty()) out.add(named != null ? named : e.columnOf(f));
        }
        return out;
    }

    /** The entity of that name anywhere in the context, or null. */
    private static io.elasticore.base.model.entity.Entity entityOf(String typeName) {
        if (typeName == null) return null;
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            return ctx == null ? null : ctx.findModelComponent(typeName, io.elasticore.base.model.entity.Entity.class);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---- 35. setJdbcTypeAnnotation ----

    @Rule(value = "jpa-jdbc-type", order = 35)
    void jdbcType(EntitySpec e, FieldSpec f) {
        String resolved = f.dslValue("jdbctype");
        if (resolved == null || resolved.isEmpty()) {
            resolved = inferJdbcType(f.dslValue("columndef"));
        }
        if (resolved != null) {
            ctx(e).field(f).ensure(AnnoCode.of(HIB, "JdbcTypeCode")
                    .valueRaw(String.format("org.hibernate.type.SqlTypes.%s", resolved)));
        }
    }

    private String inferJdbcType(String columnDef) {
        if (columnDef == null) return null;
        String key = columnDef.trim().toLowerCase(Locale.ROOT);
        if ("json".equals(key) || "jsonb".equals(key)) return "JSON";
        if ("xml".equals(key)) return "SQLXML";
        return null;
    }

    // ---- 40. setEnumListAnnotation: List<Enum> as an element collection ----

    @Rule(value = "jpa-enum-list", order = 40)
    void enumList(EntitySpec e, FieldSpec f) {
        if (!f.isList()) return;
        if (!e.isKnownEnum(f.coreItemType())) return;

        String table = String.format("%s_%s",
                StringUtils.camelToSnake(e.getName()), StringUtils.camelToSnake(f.name()));
        String owner = "map_seq";
        // The naming dictionary's names, where the build has one (PhysicalNames).
        String named = f.dslProperty(Field.PHYSICAL_TABLE, "name");
        if (named != null) {
            table = named;
            owner = f.dslProperty(Field.PHYSICAL_TABLE, "owner");
        }

        ctx(e).addImport(JPA, "FetchType");
        String joinColumn = joinColumn(owner).render();
        // joinColumns is an array of annotations. Java takes the one as it is; Kotlin writes the array in
        // brackets and the annotation in it as a constructor call - joinColumns = [JoinColumn(name = "map_seq")].
        // Over JPA only: MyBatis and MongoDB take the jakarta annotations off, and their entities stay as they were.
        if (ctx(e).syntax() == Syntax.KOTLIN
                && RulesConfig.persistenceOfMode(e.config("mode")) == RulesConfig.Persistence.JPA) {
            joinColumn = String.format("[%s]", joinColumn.substring(1));
            // Kotlin writes the field of a List<Color> property as java.util.List<? extends Color> (javap), which
            // Hibernate refuses to map ("declared with a raw type"). @JvmSuppressWildcards writes List<Color>;
            // the property is still a List, so the mapper and code that assign one are unchanged.
            ctx(e).field(f).type(String.format("List<@JvmSuppressWildcards %s>", f.coreItemType()));
        }
        AnnoCode code = codeColumn(e, f, "code");
        // What the DSL writes itself, @jpa:CollectionTable or another of the three, takes the place of the one written
        // here, as on a list of value objects.
        boolean compatible = ctx(e).compatible();
        if (compatible || !says(f, "ElementCollection"))
            ctx(e).field(f)
                    // 2.x's extra space after "(" here is a genuine template quirk;
                    // AnnoCode always renders "(attr" with none, so this one line
                    // stays raw to keep byte-identical output.
                    .ensure(AnnoCode.raw(
                            String.format(JPA, "ElementCollection"), "@ElementCollection( fetch = FetchType.EAGER)"));
        // One table by the name of a class that is in several places would be the table of them all. Without the name
        // JPA gives each entity its own, and ValueLists names one for each place of a value in an entity.
        if (compatible || (!says(f, "CollectionTable") && (named != null || !e.inSeveralPlaces(e.getName())))) {
            ctx(e).addImport(JPA, "JoinColumn");
            ctx(e).field(f)
                    .ensure(AnnoCode.of(JPA, "CollectionTable")
                            .val("name", table)
                            .valRaw("joinColumns", joinColumn));
        }
        if (!compatible && says(f, "Column")) return;
        ctx(e).field(f).ensure(code);
        if (named != null) {
            String column = f.dslProperty(Field.PHYSICAL_TABLE, "target");
            ctx(e).field(f).merge(AnnoCode.of(JPA, "Column").val("name", column));
        }
    }

    /** The column of a list of codes: as long as the code, as that of a single one is; by its name it says no length. */
    private static AnnoCode codeColumn(EntitySpec e, FieldSpec f, String name) {
        AnnoCode code = AnnoCode.of(JPA, "Column").val("name", name);
        String length = e.enumDbLength(f.coreItemType());
        if (!ctx(e).compatible() && !length.isEmpty() && !f.hasDsl("jpa:enumerated"))
            code.valRaw("length", "%s", length);
        if (!f.hasDsl("jpa:enumerated")) digits(e, f, code);
        return code;
    }

    // ---- 45. @NotAudited ----

    @Rule(value = "jpa-not-audited", order = 45)
    void notAudited(EntitySpec e, FieldSpec f) {
        if (f.hasDsl("notaudited")) {
            ctx(e).field(f).ensure(AnnoCode.of("org.hibernate.envers.NotAudited"));
        }
    }

    // ---- 46. @deleted rows out of a collection ----

    /**
     * A collection of rows that are kept when deleted (@deleted) holds only
     * the live ones: a member taken out of its aggregate is kept, and must
     * not come back with the next read. On the collection alone - a row that
     * names a deleted one by a to-one relation still reads it.
     */
    @Rule(value = "jpa-soft-delete-collection", order = 46)
    void keptCollection(EntitySpec e, FieldSpec f) {
        if (ctx(e).compatible() || !f.isList() || io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e))
            return;
        String column = e.softDeleteColumnOf(f.coreItemType());
        if (column == null) return;
        // Hibernate tests a collection's restriction on the element's own table; a JOINED subclass's has no column.
        String root = e.joinedRootOfKept(f.coreItemType());
        if (root != null) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[elcore3] %s.%s: a collection of %s, a subclass of the JOINED @abstract(entity) %s, cannot leave"
                            + " its deleted rows out - the @deleted column is in %s's table. Hold List<%s> instead.",
                    e.getName(), f.name(), f.coreItemType(), root, root, root));
            return;
        }
        ctx(e).field(f)
                .ensure(AnnoCode.of("org.hibernate.annotations.SQLRestriction").value(column + " IS NULL"));
    }

    // ---- 50. setJoinColumnAnnotation: @join(definition) ----

    @Rule(value = "jpa-join-definition", order = 50)
    void joinDefinition(EntitySpec e, FieldSpec f) {
        if (!f.hasDsl("join")) return;
        String definition = f.dslValue("join");
        if (definition == null) return;
        ctx(e).field(f).add(AnnoCode.of(JPA, "JoinColumn").compact()
                .val("columnDefinition", definition));
    }

    // ---- 55. setNativeAnnotation: @jpa:* and env.yml @entity:* mappings ----

    @Rule(value = "jpa-native-annotation", order = 55)
    void nativeAnnotation(EntitySpec e, FieldSpec f) {
        for (String written : f.nativeAnnotationLines()) {
            // What the JSON of a value object says is written once (value-object-boundary).
            if (e.hasMeta("embeddable") && ctx(e).hasRule("value-object-boundary") && FieldAccess.isJacksons(written))
                continue;
            String line = ctx(e).compatible() ? written : enumerated(e, written);
            importNativeAnnotation(e, line);
            ctx(e).field(f).ensure(AnnoCode.raw(String.format("native:%s", line), "%s", line));
        }
    }

    /**
     * {@code @jpa:Enumerated(STRING)}, or EnumType.STRING: 2.x's file imports jakarta.persistence whole, this one the
     * type the value is of.
     */
    private String enumerated(EntitySpec e, String line) {
        if (!line.matches("@Enumerated\\((EnumType\\.)?(STRING|ORDINAL)\\)")) return line;
        ctx(e).addImport(JPA, "EnumType");
        return line.contains(".") ? line : line.replace("(", "(EnumType.");
    }

    /**
     * A native line written as "@Name(...)" or "@Name" names the annotation
     * the way a jakarta.persistence one is written - unqualified, relying on
     * 2.x's own wildcard import. One already written with its own package
     * qualifies itself and needs nothing added; usedImports() has no way to
     * tell the difference on its own, since the whole line is an opaque
     * "native:" identity to it.
     */
    private void importNativeAnnotation(EntitySpec e, String line) {
        if (line == null || line.isEmpty() || line.charAt(0) != '@') return;
        int end = 1;
        while (end < line.length()
                && (Character.isJavaIdentifierPart(line.charAt(end)) || line.charAt(end) == '.')) {
            end++;
        }
        String name = line.substring(1, end);
        if (name.isEmpty() || name.indexOf('.') >= 0) return;
        ctx(e).addImport(JPA, name);
    }

    // ---- 60. setConvertAnnotation: enums with @db get their EntityConverter ----

    /** A value type of the runtime is stored through its own converter. */
    @Rule(value = "jpa-value-type-convert", order = 60)
    void valueTypeConvert(EntitySpec e, FieldSpec f) {
        if (f.isList() || !(f.isMoney() || f.isQuantity())) return;
        String type = f.isMoney() ? "io.elasticore.springboot3.domain.Money" : "io.elasticore.springboot3.domain.Quantity";
        ctx(e).addImport(type);
        ctx(e).field(f).ensure(AnnoCode.of(JPA, "Convert")
                .valRaw("converter", "%s", ctx(e).syntax().classLiteral(
                        String.format("%s.JpaConverter", type.substring(type.lastIndexOf('.') + 1)))));
    }

    @Rule(value = "jpa-enum-convert", order = 60)
    void enumConvert(EntitySpec e, FieldSpec f) {
        if (f.isList()) return;
        String type = f.coreItemType();
        if (e.isKnownEnum(type) && e.enumHasDb(type)) {
            if (!ctx(e).compatible() && f.hasDslAny("id", "pk")) {
                keptByItsCode(e, f, type);
                return;
            }
            ctx(e).field(f).ensure(convert(e, type));
        }
    }

    /** The line that has the enumeration's converter read and write the column. */
    private AnnoCode convert(EntitySpec e, String type) {
        String moved = ctx(e).compatible() ? null : convertedElsewhere(e, type);
        return AnnoCode.of(JPA, "Convert")
                .valRaw(
                        "converter",
                        "%s",
                        ctx(e).syntax()
                                .classLiteral(moved != null ? moved : String.format("%s.EntityConverter", type)));
    }

    /**
     * A key that is an enumeration with a code, in the entity and in its key class. JPA applies no converter to an id, and
     * Hibernate 6 took the ordinal there without a word: a type of the runtime applies it. The enumeration's own is
     * switched off beside it - Hibernate 7 does not start with one on an id, and in a key class either applies it twice.
     */
    public static void keptByItsCode(EntitySpec e, FieldSpec f, String type) {
        ctx(e).field(f).ensure(AnnoCode.of(JPA, "Convert").valRaw("disableConversion", "true"));
        Syntax syntax = ctx(e).syntax();
        String keyType = syntax.classLiteral("io.elasticore.springboot3.entity.EnumKeyType");
        String moved = convertedElsewhere(e, type, true);
        String annotation = "org.hibernate.annotations.Type";
        if (moved == null) {
            ctx(e).field(f).ensure(AnnoCode.raw(annotation, "@%s(%s)", annotation, keyType));
            return;
        }
        String parameter = String.format(
                "%s%s(name = \"converter\", value = \"%s\")",
                syntax == Syntax.KOTLIN ? "" : "@", "org.hibernate.annotations.Parameter", moved);
        ctx(e).field(f)
                .ensure(AnnoCode.raw(
                        annotation,
                        "@%s(value = %s, parameters = %s)",
                        annotation,
                        keyType,
                        syntax == Syntax.KOTLIN ? "[" + parameter + "]" : parameter));
    }

    /**
     * The converter of an enumeration another domain declares with mapping: xml, which has it as a class of its own on
     * its persistence side (OrmMapping.splitEnumConverter); null where it is the enumeration's EntityConverter.
     */
    private static String convertedElsewhere(EntitySpec e, String type) {
        return convertedElsewhere(e, type, false);
    }

    /** The same, for an enumeration of this domain too where asked: OrmMapping moves a @Convert, and no other name. */
    private static String convertedElsewhere(EntitySpec e, String type, boolean ownToo) {
        try {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.enums.EnumModel en =
                    ctx == null ? null : ctx.findModelComponent(type, io.elasticore.base.model.enums.EnumModel.class);
            if (en == null || (!ownToo && en.getIdentity().getDomainId().equals(e.domainName()))) return null;
            io.elasticore.base.model.ECoreModel model =
                    ctx.getDomain(en.getIdentity().getDomainId()).getModel();
            return "xml".equalsIgnoreCase(model.getConfig("mapping", ""))
                    ? QBaseRules.persistencePackage(model) + "." + type + "Converter"
                    : null;
        } catch (RuntimeException notLoaded) {
            return null;
        }
    }

    /**
     * A field in no column: nothing JPA maps it by, and @Transient. 2.x reads no such word and gives the field a column,
     * as the 3.0 code did until 3.1 (elcoreMigrationCheck lists it).
     */
    @Rule(value = "jpa-transient", order = 84, phase = Rule.Phase.TAIL)
    void notStored(EntitySpec e) {
        if (ctx(e).compatible()) return;
        for (FieldSpec f : e.ownFields()) {
            if (!f.isTransient()) continue;
            boolean mongo = io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e);
            boolean mybatis = io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e);
            if (!mybatis) {
                io.elasticore.base.model.pub.rules.UpgradeNotes.record(
                        io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.TRANSIENT,
                        "[" + e.domainClassName() + "] " + e.getName() + "." + f.name(),
                        mongo ? "document" : "table");
            }
            // The other two take JPA's annotations off themselves.
            if (mongo || mybatis) continue;
            ctx(e).removeFieldAnnotations(
                            f, name -> name.startsWith("jakarta.persistence.") || name.startsWith("org.hibernate."));
            ctx(e).field(f).ensure(AnnoCode.of(JPA, "Transient"));
        }
    }

    // ---- 70. getDefaultValueSetup ----

    @Rule(value = "jpa-default-value", order = 70)
    void defaultValue(EntitySpec e, FieldSpec f) {
        if (!f.hasDsl("default")) return;
        String val = f.dslValue("default");
        if (val == null) return;
        importDefaultValueLiteral(e, f, val);
        ctx(e).field(f).initial("%s", DefaultValueLiteral.of(e, f, val));
    }

    /**
     * DefaultValueLiteral.of() writes "BigDecimal.ZERO" or "LocalDate.now()"
     * unqualified, the way 2.x's own template - which always imports them -
     * can afford to. The clean mode has no such blanket import, so the same
     * field-type decision is made again here, just to know the one import
     * the literal it picks costs.
     */
    private void importDefaultValueLiteral(EntitySpec e, FieldSpec f, String val) {
        if (e.isKnownEnum(f.coreItemType())) return;
        if (f.isBigDecimal()) {
            ctx(e).addImport("java.math.BigDecimal");
            return;
        }
        if (f.isMoney() || f.isQuantity()) return;
        if (!"now".equalsIgnoreCase(val)) return;
        String base = f.baseTypeName();
        if ("DATE".equals(base)) ctx(e).addImport("java.time.LocalDate");
        else if ("DATETIME".equals(base)) ctx(e).addImport("java.time.LocalDateTime");
        else if ("TIME".equals(base)) ctx(e).addImport("java.time.LocalTime");
    }
}
