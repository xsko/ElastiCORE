package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code @searchFlag(<property>, <condition>)}: a yes-or-no property of the search DTO that asks a question of a
 * field without a value - is it empty, is it set, is it true, does the collection hold anything.
 *
 * <pre>
 *   returnedDate: date @search(between) @searchFlag(notReturned, isNull)
 *   memo: string(200) @searchFlag(hasMemo, isNotNull)
 *   overdue: boolean @searchFlag(onlyOverdue, isTrue)
 *   items: List&lt;LoanItem&gt; @searchFlag(noItems, isEmpty)
 * </pre>
 *
 * The property is a Boolean: absent searches by nothing, true asks the condition, false its pair (isNull and
 * isNotNull, isTrue and isFalse, isEmpty and isNotEmpty). The search DTO declares it (SearchDtoBaseRules), and the
 * JPA toSpec (MapperSpecRules), the MyBatis WHERE clause and the MongoDB Criteria (MyBatisSearchRules) read it -
 * all from the flags this class finds, so they agree. The 3.0 code only: the 2.x-compatible output and the 2.x
 * generator say it is not written there.
 *
 * A flag that cannot be asked of its field is said as a DSL warning and left out; the build goes on.
 */
public final class SearchFlags {

    /** The annotation, as the loader keys it. */
    public static final String ANNOTATION = "searchflag";

    public static final String IS_NULL = "isNull";
    public static final String IS_NOT_NULL = "isNotNull";
    public static final String IS_TRUE = "isTrue";
    public static final String IS_FALSE = "isFalse";
    public static final String IS_EMPTY = "isEmpty";
    public static final String IS_NOT_EMPTY = "isNotEmpty";

    /** Each condition and the one a false value asks. */
    private static final Map<String, String> PAIRS = pairs();

    private static Map<String, String> pairs() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put(IS_NULL, IS_NOT_NULL);
        m.put(IS_NOT_NULL, IS_NULL);
        m.put(IS_TRUE, IS_FALSE);
        m.put(IS_FALSE, IS_TRUE);
        m.put(IS_EMPTY, IS_NOT_EMPTY);
        m.put(IS_NOT_EMPTY, IS_EMPTY);
        return m;
    }

    /** The conditions as the guide writes them, for a warning. */
    private static final String CONDITIONS = "isNull, isNotNull, isTrue, isFalse, isEmpty or isNotEmpty";

    /** A Java and Kotlin property name, and a TypeScript one. */
    private static final java.util.regex.Pattern PROPERTY = java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /**
     * The words a property cannot be: a Java or Kotlin keyword (the search DTO's field, toSpec's local), an OGNL
     * operator (the MyBatis XML reads s.name), and the names the generated code declares or calls beside it - toSpec's
     * searchDTO, sp, b and the lambda's r, q, c, its helpers, and the MongoDB Criteria's s and and.
     */
    private static final Set<String> RESERVED = new HashSet<String>(java.util.Arrays.asList(
            // Java
            "abstract",
            "assert",
            "boolean",
            "break",
            "byte",
            "case",
            "catch",
            "char",
            "class",
            "const",
            "continue",
            "default",
            "do",
            "double",
            "else",
            "enum",
            "extends",
            "final",
            "finally",
            "float",
            "for",
            "goto",
            "if",
            "implements",
            "import",
            "instanceof",
            "int",
            "interface",
            "long",
            "native",
            "new",
            "package",
            "private",
            "protected",
            "public",
            "return",
            "short",
            "static",
            "strictfp",
            "super",
            "switch",
            "synchronized",
            "this",
            "throw",
            "throws",
            "transient",
            "try",
            "void",
            "volatile",
            "while",
            "true",
            "false",
            "null",
            "var",
            "yield",
            "record",
            "sealed",
            "permits",
            "_",
            // Kotlin
            "as",
            "fun",
            "in",
            "is",
            "object",
            "typealias",
            "typeof",
            "val",
            "when",
            // OGNL
            "and",
            "or",
            "not",
            "eq",
            "neq",
            "lt",
            "lte",
            "gt",
            "gte",
            "shl",
            "shr",
            "ushr",
            "band",
            "bor",
            "xor",
            // the generated code
            "searchDTO",
            "sp",
            "b",
            "r",
            "q",
            "c",
            "s",
            "hasValue",
            "setSpec",
            "setVal",
            "isSkip",
            "likeText",
            "trim",
            "toSpec"));

    private SearchFlags() {}

    /** One flag: the field it asks about, the property a request sends, and the condition true asks. */
    public static final class Flag {
        public final FieldSpec field;
        public final String property;
        public final String condition;

        Flag(FieldSpec field, String property, String condition) {
            this.field = field;
            this.property = property;
            this.condition = condition;
        }

        /** The condition false asks: isNull for isNotNull, and so on. */
        public String pair() {
            return PAIRS.get(condition);
        }

        /** isNull or isNotNull. */
        public boolean asksNull() {
            return IS_NULL.equals(condition) || IS_NOT_NULL.equals(condition);
        }

        /** isTrue or isFalse. */
        public boolean asksTruth() {
            return IS_TRUE.equals(condition) || IS_FALSE.equals(condition);
        }

        /** isEmpty or isNotEmpty: of a collection. */
        public boolean asksEmpty() {
            return IS_EMPTY.equals(condition) || IS_NOT_EMPTY.equals(condition);
        }
    }

    /** The condition as the guide writes it - isnull, ISNULL and isNull alike - or null for none of them. */
    public static String condition(String written) {
        if (written == null) return null;
        String w = written.trim();
        for (String known : PAIRS.keySet()) {
            if (known.equalsIgnoreCase(w)) return known;
        }
        return null;
    }

    /** The condition false asks, for a condition as condition() names it. */
    public static String pairOf(String condition) {
        return PAIRS.get(condition);
    }

    /** Whether any field of the search DTO's spec - or of its entity - declares a flag. */
    public static boolean declared(EntitySpec e) {
        for (FieldSpec f : candidates(e)) {
            if (f.raw().getAnnotation(ANNOTATION) != null) return true;
        }
        return false;
    }

    /**
     * The flags of a search DTO, in field order, each one a request can send: what cannot be asked of its field,
     * or by the mode's query (askedByTheQuery), is said as a DSL warning (once a run) and left out. Every reader calls this with the same spec, so the search
     * DTO declares exactly the properties the mapper, the XML and the Criteria read.
     */
    public static List<Flag> of(EntitySpec e) {
        List<Flag> out = new ArrayList<Flag>();
        // Most search DTOs declare none: their property names need not be worked out.
        if (!declared(e)) return out;
        Set<String> taken = new HashSet<String>(SearchDtoBaseRules.searchPropertyNames(e));
        for (FieldSpec f : candidates(e)) {
            Annotation first = f.raw().getAnnotation(ANNOTATION);
            if (first == null) continue;
            for (Annotation a : first.getSiblings()) {
                Flag flag = parse(e, f, a);
                if (flag == null || !askedByTheQuery(e, flag)) continue;
                if (!taken.add(flag.property)) {
                    warn(
                            e,
                            f,
                            a,
                            String.format(
                                    "%s is already a property of %s - name the flag differently",
                                    flag.property, e.searchDtoClassName()));
                    continue;
                }
                out.add(flag);
            }
        }
        return out;
    }

    /**
     * Whether the mode's query can ask the flag: under MyBatis the mapper XML, under MongoDB the repository's
     * Criteria - each says why when it cannot. One it cannot ask is left out of the search DTO, the TypeScript client
     * and GET /schema/info too: declared there, a request that sends it would search, update or delete by fewer
     * conditions than it named. Asked of the entity the runner hands the search DTO's spec (searchedEntity); JPA's
     * toSpec asks every flag the parse took, and a spec without that entity keeps them all.
     */
    private static boolean askedByTheQuery(EntitySpec e, Flag flag) {
        EntitySpec entity = e.searchedEntity();
        if (entity == null) return true;
        String path = dottedPath(e, flag.field);
        if (io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(entity)) {
            return io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.asksFlag(
                    entity, flag.condition, path, flag.property);
        }
        if (io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(entity)) {
            return io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.asksFlag(
                    entity, flag.condition, path, flag.property);
        }
        return true;
    }

    /**
     * The fields a flag may be declared on: the search DTO's own, then the entity's that the search DTO leaves out
     * of its fields - a relation, which it carries by its flattened key, and a collection of entities - but a flag
     * still asks about.
     */
    private static List<FieldSpec> candidates(EntitySpec e) {
        List<FieldSpec> out = new ArrayList<FieldSpec>(e.ownFields());
        Set<String> names = new HashSet<String>();
        for (FieldSpec f : e.ownFields()) names.add(f.name());
        for (FieldSpec f : e.allFields()) {
            if (names.add(f.name())) out.add(f);
        }
        return out;
    }

    /** One @searchFlag as written, or null - said - when it cannot be asked of its field. */
    private static Flag parse(EntitySpec e, FieldSpec f, Annotation a) {
        String value = a.getValue();
        String[] parts = value == null ? new String[0] : value.split(",", -1);
        if (parts.length != 2 || parts[0].trim().isEmpty() || parts[1].trim().isEmpty()) {
            warn(e, f, a, "it takes a property name and a condition - @searchFlag(<name>, isNull)");
            return null;
        }
        String property = parts[0].trim();
        String condition = condition(parts[1]);
        if (PROPERTY.matcher(property).matches() && condition == null) {
            warn(e, f, a, String.format("%s is not a condition - say %s", parts[1].trim(), CONDITIONS));
            return null;
        }
        String why = refusal(e, f, property, condition);
        if (why != null) {
            warn(e, f, a, why);
            return null;
        }
        return new Flag(f, property, condition);
    }

    /**
     * Why a flag of this property and condition cannot be asked of the field, or null when it can - said by
     * nothing: the parse says it, and the deprecation of @search(isnull) asks it before it advises a flag.
     */
    public static String refusal(EntitySpec e, FieldSpec f, String property, String condition) {
        if (!PROPERTY.matcher(property).matches()) {
            return String.format(
                    "%s is not a property name - letters, digits and _, not starting with a digit", property);
        }
        if (Character.isUpperCase(property.charAt(0))) {
            return String.format("%s starts with a capital - a property name starts with a small letter", property);
        }
        if (RESERVED.contains(property)) {
            return String.format(
                    "%s is a word Java, Kotlin, MyBatis or the generated search code keeps for itself"
                            + " - name the flag differently",
                    property);
        }
        if (condition == null) return String.format("it names no condition - say %s", CONDITIONS);
        if (IS_NULL.equals(condition) || IS_NOT_NULL.equals(condition)) {
            if (f.hasDsl("id") || f.hasDsl("pk")) return String.format("%s is the key, which is never empty", f.name());
            if (f.required()) return String.format("%s is required (!), so it is never empty", f.name());
            if (f.isList()) {
                return toMany(e, f)
                        ? String.format(
                                "%s is a collection, which is empty rather than null - say isEmpty or" + " isNotEmpty",
                                f.name())
                        : String.format(
                                "%s is a list of values, which is never null - a flag does not ask it", f.name());
            }
            String mappedBy = f.dslProperty("onetoone", "mappedBy");
            if (mappedBy != null && !mappedBy.trim().isEmpty()) {
                // JPA would join the other table for it, MyBatis and MongoDB have no column of this row to ask.
                return String.format(
                        "%s is a relation whose key the other table holds (mappedBy=\"%s\"), so this row has"
                                + " no column to ask - put the flag on %s.%s instead",
                        f.name(), mappedBy.trim(), f.coreItemType(), mappedBy.trim());
            }
            return null;
        }
        if (IS_TRUE.equals(condition) || IS_FALSE.equals(condition)) {
            return f.isList() || !"boolean".equalsIgnoreCase(simpleName(f.typeName()))
                    ? String.format("%s is not a boolean - isTrue and isFalse ask a boolean field", f.name())
                    : null;
        }
        return toMany(e, f)
                ? null
                : String.format(
                        "%s is not a collection of entities - isEmpty and isNotEmpty ask a to-many relation", f.name());
    }

    /**
     * A collection of entities: List&lt;LoanItem&gt;, not a list of values, of enums or of an embedded value. Asked
     * by the item type, as the search DTO leaves such a list out: the search DTO's own spec need not know the
     * entities of the model.
     */
    static boolean toMany(EntitySpec e, FieldSpec f) {
        if (!f.isList() || f.isBaseItemType()) return false;
        String item = f.coreItemType();
        return item != null && !e.isKnownEnum(item) && !e.isEmbeddableType(item);
    }

    private static void warn(EntitySpec e, FieldSpec f, Annotation a, String why) {
        SourceCode.dslWarnOnce(String.format(
                "[%s] %s.%s: @searchFlag(%s) is left out - %s.",
                e.domainClassName(),
                e.getName(),
                f.name(),
                a.getValue() == null ? "" : a.getValue().trim(),
                why));
    }

    /**
     * Says, once, that the 2.x-compatible output writes no flag: the same words for every field, as the 2.x
     * generator's (AbstractModelLoader) says it.
     */
    public static void sayNotInCompatible(EntitySpec e) {
        for (FieldSpec f : candidates(e)) {
            if (f.raw().getAnnotation(ANNOTATION) == null) continue;
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s: @searchFlag is written by the 3.0 code only - the"
                            + " 2.x-compatible output (output = 'v2') leaves it out; generate with output = 'v3'.",
                    e.domainClassName(), e.getName(), f.name()));
        }
    }

    /**
     * Says, once, that a flag of an entity without a search DTO - neither @expose nor a @searchable DTO of it - is
     * left out: no request could send it.
     */
    public static void sayNoSearchDto(EntitySpec e) {
        for (FieldSpec f : e.allFields()) {
            Annotation a = f.raw().getAnnotation(ANNOTATION);
            if (a == null) continue;
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s: @searchFlag(%s) is left out - %s has no search DTO (no @expose, no"
                            + " @searchable(entity=%s) DTO), so no request could send it.",
                    e.domainClassName(),
                    e.getName(),
                    f.name(),
                    a.getValue() == null ? "" : a.getValue().trim(),
                    e.getName(),
                    e.getName()));
        }
    }

    /**
     * The entity path a flag asks about, as the mapper reads a search field: the field itself, or through the
     * relation or the value object its @ref names - {"customer", "name"} for customer.name, {"box", "pin.tel"} for
     * box.pin.tel, {"memo", null} for memo.
     */
    public static String[] entityPath(EntitySpec e, FieldSpec f) {
        boolean ownColumn = MapperBaseRules.refIgnoredForOwnColumn(e, f, false);
        String ref = ownColumn ? null : f.dslValue("ref");
        if (ref == null || ref.isEmpty()) return new String[] {f.name(), null};
        int dot = ref.indexOf('.');
        if (dot < 0 || dot == ref.length() - 1) return new String[] {ref, null};
        String relation = MapperBaseRules.refRelation(e, f, false);
        return new String[] {relation != null ? relation : ref.substring(0, dot), ref.substring(dot + 1)};
    }

    /** The dotted form of entityPath: customer.name. */
    public static String dottedPath(EntitySpec e, FieldSpec f) {
        String[] p = entityPath(e, f);
        return p[1] == null ? p[0] : p[0] + "." + p[1];
    }

    /** What the search DTO's property says about itself, after the field's own description. */
    public static String meaning(String condition) {
        if (IS_NULL.equals(condition)) return "Field is empty (true) or set (false).";
        if (IS_NOT_NULL.equals(condition)) return "Field is set (true) or empty (false).";
        if (IS_TRUE.equals(condition)) return "Field is true (true) or false (false).";
        if (IS_FALSE.equals(condition)) return "Field is false (true) or true (false).";
        if (IS_EMPTY.equals(condition)) return "Field has no items (true) or has some (false).";
        return "Field has items (true) or has none (false).";
    }

    private static String simpleName(String type) {
        if (type == null) return "";
        String t = type.trim();
        return t.substring(t.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }
}
