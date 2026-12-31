package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * JPA Specification generation for the domain mapper, ported 1:1 from
 * MapperSrcPublisher#makeSpecificationCode / makeSpecificationFieldCode.
 *
 * Produces the "spec" line block:
 *
 *   public static Specification&lt;E&gt; toSpec(ESrchDTO searchDTO){...}
 *   public static Specification&lt;E&gt; toSpec(ESrchDTO searchDTO, Specification&lt;E&gt; sp){...}
 *
 * The spec fed to this rule set is the SEARCH DTO: only fields carrying a
 * search annotation (@search), or a condition the search DTO rule derived
 * for them (FieldSpec.derivedSearch), take part, and that value selects the
 * condition. Deriving it from the entity is the search-DTO rule's job,
 * upstream of emission.
 *
 * Conditions, exactly as 2.x resolves them:
 *   (no value) auto   sp=setSpec(sp, "f", searchDTO.getF())
 *   >= <= &gt; &lt;      greaterThanOrEqualTo / lessThanOrEqualTo / greaterThan / lessThan
 *   like %_% %%       like with "%" + trim(v) + "%"
 *   %__%              like, both sides lower-cased
 *   __= =__           equal, both sides lower-cased
 *   %xxx  xxx%        prefix / suffix like, with __ marking ignore-case
 *   in                r.get("f").in(v), or a join for a collection field
 *   between ~         From/To pair, three branches, +1 day for LocalDate
 *   isnull            Boolean xEmpty: true isNull, false isNotNull (not in
 *                     the 2.x-compatible output, which reads it as equal)
 *   (anything else)   equal
 *
 * A collection field with an eq condition joins on a single item instead.
 */
public class MapperSpecRules implements CodeRules {

    /** The block the shell rules open and close around these conditions. */
    public static final String SPEC_BLOCK = "spec";

    private static final String BLOCK = "spec";

    private static final String I2 = "        ";       // method body
    private static final String I3 = "            ";   // inside an if block

    /** What toSpec calls its parameter, the conditions it gathers and the parameters of their lambdas. */
    private static final java.util.List<String> OWN = java.util.Arrays.asList("searchDTO", "sp", "r", "q", "c");

    /** What a joined list's condition has beside them. */
    private static final java.util.List<String> OWN_JOINED =
            java.util.Arrays.asList("root", "query", "criteriaBuilder", "join");

    /** The local that holds the value searched for (RuleText.local). */
    private static String local(EntitySpec e, String property) {
        if (ctx(e).compatible()) return property;
        java.util.Set<String> taken = new java.util.HashSet<String>(OWN);
        for (FieldSpec f : e.ownFields()) {
            if (f.isList()) taken.addAll(OWN_JOINED);
            String ref = f.dslValue("ref");
            if (ref != null && ref.indexOf('.') > 0) {
                int dot = ref.indexOf('.');
                if (askedByMembers(ctx(e)) && throughAList(e, ref.substring(0, dot), ref.substring(dot + 1)))
                    taken.add(Through.MEMBER);
            }
        }
        return RuleText.local(e, property, taken);
    }

    @Rule(value = "mapper-spec-field", target = "mapper", order = 110)
    void field(EntitySpec e, FieldSpec f) {
        // A condition the search DTO rule derived counts as declared.
        String derived = f.derivedSearch();
        if (!f.hasDsl("search") && !f.hasDslAny("searchable", "s", "srch", "filter") && derived == null) return;

        SourceCode c = ctx(e);
        // The search DTO dropped it; the identity field carries the condition.
        if (SearchDtoBaseRules.searchedByItsFlattenedId(f)) return;
        if (SearchDtoBaseRules.searchedByTheIdentity(e, f)) return;
        if (c.compatible() && SearchDtoBaseRules.leftOutBy2x(e, f)) return;
        if (!c.compatible() && SearchDtoBaseRules.keyOfAHiddenRelation(f)) return;
        // A member's own list, which its entity's @dto marks for the search too: no property carries it.
        if (!c.compatible() && SearchDtoBaseRules.listOfRows(e, f)) return;
        // A @ref path that does not start at a field of the entity as written (issue 479): the 3.0 code
        // searches through the field a capital first letter names, or by the entity's column of the
        // field's own name, as the mapper reads them, and says so. Neither, the condition stays as 2.x
        // writes it: it fails when a request uses it, where one left out would match more rows than
        // asked - and widen an update by condition.
        MapperBaseRules.sayRefStart(c, e, f, e.searchDtoClassName());
        boolean ownColumn = MapperBaseRules.refIgnoredForOwnColumn(e, f, c.compatible());

        String type = f.typeName();
        String fieldNm = f.name();

        java.util.List<String> words = SearchDtoBaseRules.wordsOf(f);
        if (words != null) {
            words(c, e, f, words);
            return;
        }

        String raw = f.dslValueAny("searchable", "search", "s", "srch", "filter");
        if (raw == null && derived != null) raw = derived;
        String condition;
        if (raw == null) {
            condition = "auto";
        } else {
            String[] items = raw.split(",");
            condition = items[0].trim();
            if (items.length > 1 && !items[1].trim().isEmpty()) {
                fieldNm = items[1].trim();
            }
        }
        condition = SearchDtoBaseRules.effectiveCondition(c, f, condition);
        sayCondition(c, e, f, condition);

        String capFieldNm = capitalize(fieldNm);
        String entityFieldNm = fieldNm;

        // @ref(a.b) searches through a relation or a value object: r.get("a").get("b"), and on through a value inside
        // it.
        String childField = "";
        boolean isListEntityField = f.isList();
        String ref = ownColumn ? null : f.dslValue("ref");
        if (ref != null) {
            String[] parts = ref.split("\\.");
            if (parts.length == 2 || (parts.length > 2 && !c.compatible())) {
                String relation = c.compatible() ? null : MapperBaseRules.refRelation(e, f, false);
                entityFieldNm = relation != null ? relation : parts[0];
                childField = ref.substring(ref.indexOf('.') + 1);
            } else {
                entityFieldNm = ref;
            }
            isListEntityField = false;
        } else if (isListEntityField) {
            // A list of values searched against one column of the entity - an
            // enum, a code - is that column's in(...); only a collection of the
            // entity is joined.
            FieldSpec column = entityField(e, entityFieldNm);
            // A to-one relation (customer: Customer) is not a column of values: it joins as before.
            if (column != null && !column.isList() && !column.isEntityRef()) isListEntityField = false;
        }

        // An encrypted column is compared by its blind index (EncryptRules).
        FieldSpec encrypted =
                c.compatible() || !childField.isEmpty() ? null : EncryptRules.encryptedTarget(e, f, entityFieldNm);
        if (encrypted != null) {
            byIndex(c, e, f, encrypted, condition, fieldNm, type);
            return;
        }

        if (!c.compatible() && !childField.isEmpty()) {
            String[] read = HiddenReference.searched(e, entityFieldNm, childField);
            entityFieldNm = literal(c, read[0]);
            childField = literal(c, read[1]);
        }

        // Clean output only, as the search DTO declares it: the 2.x
        // publisher reads isnull as an equality.
        if (SearchDtoBaseRules.isNullCheck(condition) && !c.compatible()) {
            emitNullCheck(c, e, entityFieldNm, childField, fieldNm, type);
            return;
        }

        // A bare @search is a pattern of a text alone (setSpec): a number, a date or an enum is compared as it is, and
        // a
        // list of them holds the column's.
        boolean text = c.compatible() ? "String".equals(type) : SearchDtoBaseRules.isText(f);
        if ("auto".equals(condition) && !text) {
            condition = f.isList() ? "in" : "eq";
        }

        boolean isBetween = "between".equals(condition) || "~".equals(condition);
        boolean isEq = "eq".equals(condition) || "=".equals(condition);
        boolean joinSingle = f.isList() && isEq;

        String joinItemNm = null;
        if (joinSingle) {
            joinItemNm = String.format("%sItem", fieldNm);
            c.line(BLOCK, "%s%s", I2, c.syntax().localVar(f.coreItemType(), joinItemNm,
                            c.syntax().getter("searchDTO", String.format("%sItem", fieldNm))))
             .line(BLOCK, "%sif(hasValue(%s)){", I2, joinItemNm);
        }

        boolean isAuto = "auto".equals(condition);
        if (isAuto && !childField.isEmpty() && !c.compatible() && f.isStringType()) {
            emitAuto(c, e, entityFieldNm, childField, fieldNm, type);
        } else if (isAuto) {
            c.line(BLOCK, "%s%s", I2, c.syntax().statement(String.format(
                    "sp=setSpec(sp, %s, %s)", RuleText.quote(entityFieldNm),
                    c.syntax().getter("searchDTO", fieldNm))));
        } else if (!joinSingle && !isBetween) {
            String value = local(e, fieldNm);
            c.line(
                            BLOCK,
                            "%s%s",
                            I2,
                            c.syntax().localVar(type, value, c.syntax().getter("searchDTO", fieldNm)))
                    .line(BLOCK, "%sif(hasValue(%s)){", I2, value);
            fieldNm = value;
        }

        if (isAuto) {
            return;
        }

        emitCondition(c, e, f, condition, entityFieldNm, childField, fieldNm,
                type, isListEntityField, joinSingle, joinItemNm);

        if (!isBetween) {
            c.line(BLOCK, "%s}", I2);
        }
    }

    /**
     * {@code @search(words: title, body, author.nickname)}: every word of the text, each in any of the
     * fields - the runtime's Words, a contains ignoring case with the word escaped, a relation joined
     * LEFT. Not in the 2.x-compatible output, whose mapper has no runtime to call (issue 182).
     */
    private void words(SourceCode c, EntitySpec e, FieldSpec f, java.util.List<String> paths) {
        if (c.compatible()) {
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s: @search(words: ...) is not searched in the"
                            + " 2.x-compatible output - the 3.0 code (output = 'v3') searches by it.",
                    e.domainClassName(), e.getName(), f.name()));
            return;
        }
        if (paths.isEmpty()) return;
        StringBuilder quoted = new StringBuilder();
        for (String path : paths) quoted.append(", ").append(RuleText.quote(path));
        String name = local(e, f.name());
        c.line(
                        BLOCK,
                        "%s%s",
                        I2,
                        c.syntax().localVar(f.typeName(), name, c.syntax().getter("searchDTO", f.name())))
                .line(BLOCK, "%sif(hasValue(%s)){", I2, name);
        and(c, e.getName(), "io.elasticore.springboot3.mapper.Words.match(r, q, c, %s%s)", nn(c, name), quoted);
        c.line(BLOCK, "%s}", I2);
    }

    /**
     * An encrypted column searched by equality: its blind index compared with the index of the value - the column
     * itself holds a different text for the same value each time. Any other condition, or a field without an index,
     * is refused: a search that compared the encrypted column would find nothing.
     */
    private void byIndex(
            SourceCode c,
            EntitySpec e,
            FieldSpec f,
            FieldSpec encrypted,
            String condition,
            String fieldNm,
            String type) {
        // The entity's own @search was checked with the model (SpecFactory.prepareEncrypt).
        boolean own = f.hasDsl(EncryptRules.ENCRYPT);
        String at = String.format("[%s] %s.%s", e.domainClassName(), e.searchDtoClassName(), f.name());
        if (!EncryptRules.equality(condition)) {
            if (!own) {
                String said = f.dslValueAny("searchable", "search", "s", "srch", "filter");
                io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": @search(" + (said == null ? condition : said)
                        + ") on "
                        + encrypted.name() + ", which is encrypted - an encrypted column is searched by equality only"
                        + " (@search(eq))");
            }
            return;
        }
        FieldSpec index = EncryptRules.indexOf(e, encrypted.name());
        if (index == null) {
            if (!own) {
                io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": " + encrypted.name() + " is encrypted and"
                        + " has no blind index to search by - mark it @search(eq) on the entity");
            }
            return;
        }
        String value = local(e, fieldNm);
        c.line(BLOCK, "%s%s", I2, c.syntax().localVar(type, value, c.syntax().getter("searchDTO", fieldNm)))
                .line(BLOCK, "%sif(hasValue(%s)){", I2, value);
        and(
                c,
                e.getName(),
                "c.equal(%s,%s(%s))",
                path(c.syntax(), index.name(), "", "String"),
                EncryptRules.bidxCall(index),
                nn(c, value));
        c.line(BLOCK, "%s}", I2);
    }

    // ------------------------------------------------------------------

    /** Says of a condition that is none, or reads another way than it looks, what the search does; in every store. */
    public static void sayCondition(SourceCode c, EntitySpec e, FieldSpec f, String condition) {
        if (c.compatible()) return;
        if ("%".equals(condition)) {
            // A lone % reads as a leading one: the value ends the column.
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s @search(%%) searches by the end of the value (like '%%' + value) - say %%_ for"
                            + " that, _%% for the start or %%_%% for any part.",
                    e.domainClassName(), e.getName(), f.name()));
        } else if (!knownCondition(condition)) {
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s @search(%s) is not a search condition, so it searches by equality - say eq, like,"
                            + " %%_%%, %%__%%, __=, _%%, %%_, >, >=, <, <=, != (or gt, gte/ge, lt, lte/le, ne/neq), in, between or isnull.",
                    e.domainClassName(), e.getName(), f.name(), condition));
        }
    }

    private void emitCondition(SourceCode c, EntitySpec e, FieldSpec f, String condition,
                               String entityFieldNm, String childField, String fieldNm,
                               String type, boolean isListEntityField,
                               boolean joinSingle, String joinItemNm) {

        Object path = at(c, e, entityFieldNm, childField, type);

        if (">=".equals(condition)) {
            and(c, e.getName(), "c.greaterThanOrEqualTo(%s,%s)", path, nn(c, fieldNm));
        } else if ("<=".equals(condition)) {
            and(c, e.getName(), "c.lessThanOrEqualTo(%s,%s)", path, nn(c, fieldNm));
        } else if (">".equals(condition)) {
            and(c, e.getName(), "c.greaterThan(%s,%s)", path, nn(c, fieldNm));
        } else if ("<".equals(condition)) {
            and(c, e.getName(), "c.lessThan(%s,%s)", path, nn(c, fieldNm));
        } else if ("!=".equals(condition) && !c.compatible()) {
            // Clean output only: 2.x read != as an equality.
            and(c, e.getName(), "c.notEqual(%s,%s)", path, nn(c, fieldNm));
        } else if ("like".equals(condition) || "%_%".equals(condition) || "%%".equals(condition)) {
            and(c, e.getName(), "c.like(%s,\"%%\" +%s+ \"%%\"%s)", path, text(c, "trim(" + fieldNm + ")"), esc(c));
        } else if ("%__%".equals(condition)) {
            and(
                    c,
                    e.getName(),
                    "c.like(c.lower(%s),\"%%\" +%s+ \"%%\"%s)",
                    path,
                    text(c, lowered(c, fieldNm, true)),
                    esc(c));
        } else if ("__=".equals(condition) || "=__".equals(condition)) {
            and(c, e.getName(), "c.equal(c.lower(%s),%s)", path, lowered(c, fieldNm, false));
        } else if (condition.startsWith("%")) {
            if (condition.endsWith("__")) {
                and(
                        c,
                        e.getName(),
                        "c.like(c.lower(%s),\"%%\" +%s%s)",
                        path,
                        text(c, lowered(c, fieldNm, true)),
                        esc(c));
            } else {
                and(c, e.getName(), "c.like(%s,\"%%\" +%s%s)", path, text(c, "trim(" + fieldNm + ")"), esc(c));
            }
        } else if (condition.endsWith("%")) {
            if (condition.startsWith("__")) {
                and(
                        c,
                        e.getName(),
                        "c.like(c.lower(%s),%s+ \"%%\"%s)",
                        path,
                        text(c, lowered(c, fieldNm, true)),
                        esc(c));
            } else {
                and(c, e.getName(), "c.like(%s,%s+ \"%%\"%s)", path, text(c, "trim(" + fieldNm + ")"), esc(c));
            }
        } else if ("in".equals(condition)) {
            emitIn(c, e, f, entityFieldNm, childField, fieldNm, isListEntityField);
        } else if ("between".equals(condition) || "~".equals(condition)) {
            emitBetween(c, e, entityFieldNm, childField, fieldNm, type);
        } else if (joinSingle && !isListEntityField && childField.isEmpty() && f.dslValue("ref") == null) {
            // One value searched against one column of the entity - an enum, a
            // code - is that column's equality; only a collection is joined.
            and(c, e.getName(), "c.equal(%s,%s)", path(c.syntax(), entityFieldNm, "", "Any"), nn(c, joinItemNm));
        } else if (joinSingle && askedByMembers(c)) {
            String member = childField.isEmpty() ? "" : "." + childField;
            and(c, e.getName(), MEMBERS + "equal(r, q, c, %s, %s)", RuleText.quote(entityFieldNm + member), joinItemNm);
        } else if (joinSingle) {
            Syntax sx = c.syntax();
            String sp = String.format("Specification<%s>", e.getName());
            // @ref(a.b): the item is compared with b of the joined a, not with a itself.
            String joined = within(sx, "join", childField, "Any");
            c.line(BLOCK, "%ssp = sp.and(%s", I3, sx.samBlockOpen(sp, "root, query, criteriaBuilder"))
                    .line(
                            BLOCK,
                            "%s  %s",
                            I3,
                            sx.localVar(
                                    String.format("Join<%s, %s>", e.getName(), f.coreItemType()),
                                    "join",
                                    joinCall(sx, e, f, entityFieldNm)))
                    .line(
                            BLOCK,
                            "%s  %s",
                            I3,
                            sx.lambdaReturn(String.format("criteriaBuilder.equal(%s, %s)", joined, joinItemNm)))
                    .line(BLOCK, "%s%s", I3, sx.samBlockClose());
        } else {
            and(c, e.getName(), "c.equal(%s,%s)", path, nn(c, fieldNm));
        }
    }

    private static final String MEMBERS = "io.elasticore.springboot3.mapper.Members.";

    /** A field of the members of a list, which the condition reads as {@code member} within Members.and. */
    private static final class Through {
        static final String MEMBER = "member";

        private final Syntax syntax;
        private final String path;
        private final String type;

        Through(Syntax syntax, String path, String type) {
            this.syntax = syntax;
            this.path = path;
            this.type = type;
        }

        String quoted() {
            return RuleText.quote(path);
        }

        /** The search with the condition more: what it asks of one list is asked of one member. */
        String ask(String entityName, String predicate) {
            return syntax == Syntax.KOTLIN
                    ? String.format(
                            "sp = %sand<%s, %s>(sp, %s) { c, %s -> %s }",
                            MEMBERS, entityName, type, quoted(), MEMBER, predicate)
                    : String.format(
                            "sp = %s<%s, %s>and(sp, %s, (c, %s) -> %s)",
                            MEMBERS, entityName, type, quoted(), MEMBER, predicate);
        }

        @Override
        public String toString() {
            return MEMBER;
        }
    }

    /** The name as a text of the language has it: Kotlin reads a $ in one. */
    private static String literal(SourceCode c, String name) {
        return RuleText.inLiteral(name, c.syntax() == Syntax.KOTLIN);
    }

    /** What a condition reads: the path from the row, or the member of a list on the way. */
    private static Object at(SourceCode c, EntitySpec e, String entityFieldNm, String childField, String type) {
        if (!childField.isEmpty() && askedByMembers(c) && throughAList(e, entityFieldNm, childField)) {
            return new Through(
                    c.syntax(),
                    entityFieldNm + "." + childField,
                    c.syntax() == Syntax.KOTLIN ? c.syntax().typeName(type) : boxed(type));
        }
        return path(c.syntax(), entityFieldNm, childField, type);
    }

    private static String boxed(String type) {
        String object = type.matches("\\w+") ? MapperBaseRules.boxed(type) : type;
        return "Any".equals(object) ? "Object" : "Collection<*>".equals(object) ? "java.util.Collection<?>" : object;
    }

    /** Whether a list stands on the way of {@code @ref(field.child)}: a get through it gives the row once for each member. */
    private static boolean throughAList(EntitySpec e, String field, String child) {
        FieldSpec first = entityField(e, field);
        if (first == null) return false;
        if (first.isList()) return true;
        String type = first.coreItemType();
        String[] parts = child.split("\\.", -1);
        for (int i = 0; i < parts.length - 1; i++) {
            Entity held = JsonViews.loaded() == null ? null : JsonViews.loaded().findModelComponent(type, Entity.class);
            Object next = held == null || held.getAllFieldListMap() == null
                    ? null
                    : held.getAllFieldListMap().get(parts[i]);
            if (!(next instanceof Field) || ((Field) next).getTypeInfo() == null) return false;
            if (((Field) next).getTypeInfo().isList()) return true;
            type = ((Field) next).getTypeInfo().getCoreItemType();
        }
        return false;
    }

    /**
     * A condition on a list of the entity's is asked with EXISTS, by the runtime's Members: a join gives a row once for each
     * member that matches, and counts it as often. The 2.x-compatible output joins.
     */
    private static boolean askedByMembers(SourceCode c) {
        return !c.compatible();
    }

    /**
     * root.join("tags"), joining a collection of the entity. Java infers both of Join's types from the
     * declaration; Kotlin is told them, and From.join has two - root.join&lt;Order, String&gt;("tags"). With
     * one, root.join&lt;String&gt;("tags"), the Kotlin mapper did not compile.
     */
    private static String joinCall(Syntax sx, EntitySpec e, FieldSpec f, String entityFieldNm) {
        return sx.genericCall(
                "root",
                "join",
                String.format("%s, %s", e.getName(), sx.typeName(f.coreItemType())),
                RuleText.quote(entityFieldNm));
    }

    /** The entity's own field of that name - the search DTO's spec carries them as allFields - or null. */
    private static FieldSpec entityField(EntitySpec e, String name) {
        for (FieldSpec column : e.allFields()) {
            if (name.equals(column.name())) return column;
        }
        return null;
    }

    /**
     * The Criteria path a condition reads - the root's own column, or the one
     * reached through a relation or a value object when the search field
     * flattens one - with its type stated. Java reads the type off the method
     * it is handed to; Kotlin infers only from the arguments, and a path names
     * its column with a string.
     */
    private static String path(Syntax syntax, String entityFieldNm, String childField, String leafType) {
        String root = childField.isEmpty() ? leafType : "Any";
        return within(
                syntax, syntax.genericCall("r", "get", root, RuleText.quote(entityFieldNm)), childField, leafType);
    }

    /** The path from there on, a get for each part of it (pin.tel); there itself for an empty one. */
    private static String within(Syntax syntax, String from, String path, String leafType) {
        if (path.isEmpty()) return from;
        int dot = path.indexOf('.');
        if (dot < 0) return syntax.genericCall(from, "get", leafType, RuleText.quote(path));
        String first = syntax.genericCall(from, "get", "Any", RuleText.quote(path.substring(0, dot)));
        return within(syntax, first, path.substring(dot + 1), leafType);
    }

    private void emitIn(SourceCode c, EntitySpec e, FieldSpec f, String entityFieldNm,
                        String childField, String fieldNm, boolean isListEntityField) {
        Syntax syntax = c.syntax();
        String spec = String.format("Specification<%s>", e.getName());
        if (isListEntityField && askedByMembers(c)) {
            and(
                    c,
                    e.getName(),
                    MEMBERS + "%s(r, q, c, %s, %s)",
                    syntax.escapeName("in"),
                    RuleText.quote(entityFieldNm),
                    fieldNm);
        } else if (isListEntityField) {
            c.line(BLOCK, "%ssp = sp.and(%s", I3, syntax.samBlockOpen(spec, "root, query, criteriaBuilder"))
                    .line(
                            BLOCK,
                            "%s    %s",
                            I3,
                            syntax.localVar(
                                    String.format("Join<%s, %s>", e.getName(), f.coreItemType()),
                                    "join",
                                    joinCall(syntax, e, f, entityFieldNm)))
                    .line(
                            BLOCK,
                            "%s    %s",
                            I3,
                            syntax.lambdaReturn(String.format("join.%s(%s)", syntax.escapeName("in"), fieldNm)))
                    .line(BLOCK, "%s%s", I3, syntax.samBlockClose());
        } else if (at(c, e, entityFieldNm, childField, "Any") instanceof Through) {
            and(
                    c,
                    e.getName(),
                    "%s.%s(%s)",
                    at(c, e, entityFieldNm, childField, "Any"),
                    syntax.escapeName("in"),
                    fieldNm);
        } else if (!childField.isEmpty()) {
            c.line(BLOCK, "%s%s", I3, syntax.statement(String.format("sp = sp.and(%s)",
                    syntax.sam(spec, "r,q,c", String.format("%s.%s(%s)",
                            path(syntax, entityFieldNm, childField, "Any"),
                            syntax.escapeName("in"), fieldNm)))));
        } else {
            // The spacing of this lambda differs from the one above, as in 2.x.
            c.line(BLOCK, "%s%s", I3, syntax.statement(String.format("sp = sp.and(%s)",
                    syntax.sam(spec, "r, q, c", String.format("%s.%s(%s)",
                            path(syntax, entityFieldNm, "", "Any"),
                            syntax.escapeName("in"), fieldNm)))));
        }
    }

    /**
     * A bare {@code @search} through a @ref, as the mapper's setSpec does it for a field of the row: a pattern when the
     * value has a % at an end, an equality otherwise. setSpec takes one name, and compared the text with the relation or
     * the value object itself, which Hibernate refuses on every request.
     */
    private void emitAuto(
            SourceCode c, EntitySpec e, String entityFieldNm, String childField, String fieldNm, String type) {
        Syntax syntax = c.syntax();
        String entityName = e.getName();
        Object path = at(c, e, entityFieldNm, childField, type);
        String value = nn(syntax, fieldNm);
        c.line(BLOCK, "%s%s", I2, syntax.localVar(type, fieldNm, syntax.getter("searchDTO", fieldNm)))
                .line(BLOCK, "%sif(hasValue(%s)){", I2, fieldNm)
                .line(BLOCK, "%sif(%s.startsWith(\"%%\") || %s.endsWith(\"%%\")){", I3, value, value)
                .line(BLOCK, "%s    %s", I3, and(syntax, entityName, "c.like(%s,%s)", path, value))
                .line(BLOCK, "%s}else{", I3)
                .line(BLOCK, "%s    %s", I3, and(syntax, entityName, "c.equal(%s,%s)", path, value))
                .line(BLOCK, "%s}", I3)
                .line(BLOCK, "%s}", I2);
    }

    /**
     * An emptiness check reads the three-state xEmpty property: absent
     * searches by nothing, true finds an empty column, false a set one.
     */
    private void emitNullCheck(
            SourceCode c, EntitySpec e, String entityFieldNm, String childField, String fieldNm, String type) {
        String entityName = e.getName();
        String nm = String.format("%sEmpty", fieldNm);
        Syntax syntax = c.syntax();
        Object path = at(c, e, entityFieldNm, childField, type);

        c.line(BLOCK, "%s%s", I2, syntax.localVar("Boolean", nm, syntax.getter("searchDTO", nm)))
         .line(BLOCK, "%sif(hasValue(%s)){", I2, nm)
         .line(BLOCK, "%sif(%s){", I3, nn(syntax, nm))
         .line(BLOCK, "%s    %s", I3, and(syntax, entityName, "c.isNull(%s)", path))
         .line(BLOCK, "%s}else{", I3)
         .line(BLOCK, "%s    %s", I3, and(syntax, entityName, "c.isNotNull(%s)", path))
         .line(BLOCK, "%s}", I3)
         .line(BLOCK, "%s}", I2);
    }

    /**
     * {@code @searchFlag(<property>, <condition>)}: the Boolean the search DTO declares (SearchFlags) - absent
     * searches by nothing, true asks the condition, false its pair. CriteriaBuilder names every one of them:
     * isNull, isNotNull, isTrue, isFalse, isEmpty, isNotEmpty. After the field conditions, before the shell
     * closes toSpec. Not in the 2.x-compatible output (the search DTO says so).
     */
    @Rule(value = "mapper-spec-flag", target = "mapper", order = 115, phase = Rule.Phase.TAIL)
    void flags(EntitySpec e) {
        SourceCode c = ctx(e);
        if (c.compatible()) return;
        Syntax syntax = c.syntax();
        for (SearchFlags.Flag flag : SearchFlags.of(e)) {
            String[] at = SearchFlags.entityPath(e, flag.field);
            at = HiddenReference.searched(e, at[0], at[1] == null ? "" : at[1]);
            at[0] = literal(c, at[0]);
            String child = literal(c, at[1]);
            String type = flag.asksTruth() ? "Boolean" : flag.asksEmpty() ? "Collection<*>" : flag.field.typeName();
            Object path = at(c, e, at[0], child, type);
            String nm = flag.property;
            c.line(BLOCK, "%s%s", I2, syntax.localVar("Boolean", nm, syntax.getter("searchDTO", nm)))
                    .line(BLOCK, "%sif(hasValue(%s)){", I2, nm)
                    .line(BLOCK, "%sif(%s){", I3, nn(syntax, nm))
                    .line(BLOCK, "%s    %s", I3, and(syntax, e.getName(), "c.%s(%s)", flag.condition, path))
                    .line(BLOCK, "%s}else{", I3)
                    .line(BLOCK, "%s    %s", I3, and(syntax, e.getName(), "c.%s(%s)", flag.pair(), path))
                    .line(BLOCK, "%s}", I3)
                    .line(BLOCK, "%s}", I2);
        }
    }

    /**
     * From/To pair with three branches. A LocalDate's upper bound is "before the day after", which is the whole last day
     * whatever the column keeps of the time. 2.x writes that day into BETWEEN, which takes its end in: a range answered
     * the day after it as well, so only its output has it.
     */
    private void emitBetween(
            SourceCode c, EntitySpec e, String entityFieldNm, String childField, String fieldNm, String type) {
        String entityName = e.getName();
        String fromNm = String.format("%sFrom", fieldNm);
        String toNm = String.format("%sTo", fieldNm);
        boolean isLocalDate = "java.time.LocalDate".equals(type);

        Syntax syntax = c.syntax();
        c.line(BLOCK, "%s%s", I2, syntax.localVar(type, fromNm, syntax.getter("searchDTO", fromNm)))
         .line(BLOCK, "%s%s", I2, syntax.localVar(type, toNm, syntax.getter("searchDTO", toNm)))
         .line(BLOCK, "%sif(hasValue(%s) && hasValue(%s)){", I2, fromNm, toNm);
        Object path = at(c, e, entityFieldNm, childField, type);

        if (isLocalDate) {
            c.line(
                    BLOCK,
                    "%s%s",
                    I3,
                    syntax.localVar(
                            type, String.format("%s_2", toNm), String.format("%s.plusDays(1)", nn(syntax, toNm))));
            if (c.compatible()) {
                c.line(
                        BLOCK,
                        "%s%s",
                        I3,
                        and(syntax, entityName, "c.between(%s,%s,%s_2)", path, nn(syntax, fromNm), toNm));
            } else {
                c.line(
                                BLOCK,
                                "%s%s",
                                I3,
                                and(syntax, entityName, "c.greaterThanOrEqualTo(%s,%s)", path, nn(syntax, fromNm)))
                        .line(BLOCK, "%s%s", I3, and(syntax, entityName, "c.lessThan(%s,%s_2)", path, toNm));
            }
        } else {
            c.line(BLOCK, "%s%s", I3, and(syntax, entityName, "c.between(%s,%s,%s)", path, nn(syntax, fromNm), nn(syntax, toNm)));
        }
        c.line(BLOCK, "%s}", I2)
         .line(BLOCK, "%selse if(hasValue(%s)){", I2, fromNm)
         .line(BLOCK, "%s%s", I3, and(syntax, entityName, "c.greaterThanOrEqualTo(%s,%s)", path, nn(syntax, fromNm)))
         .line(BLOCK, "%s}", I2)
         .line(BLOCK, "%selse if(hasValue(%s)){", I2, toNm);
        if (isLocalDate) {
            c.line(BLOCK, "%s%s", I3, syntax.localVar(type, String.format("%s_2", toNm),
                            String.format("%s.plusDays(1)", nn(syntax, toNm))))
             .line(BLOCK, "%s%s", I3, and(syntax, entityName, "c.lessThan(%s,%s_2)", path, toNm));
        } else {
            c.line(BLOCK, "%s%s", I3, and(syntax, entityName, "c.lessThanOrEqualTo(%s,%s)", path, nn(syntax, toNm)));
        }
        c.line(BLOCK, "%s}", I2);
    }

    private void and(SourceCode c, String entityName, String predicate, Object... args) {
        c.line(BLOCK, "%s%s", I3, and(c.syntax(), entityName, predicate, args));
    }

    /**
     * With {@code @deleted}, every search leaves the deleted rows out, whatever it is
     * given - the last condition of toSpec. Null when the rows are deleted
     * outright, and in the 2.x-compatible output.
     */
    public static String softDeleteCondition(SourceCode c, EntitySpec e) {
        String field = e.softDeleteField();
        if (field == null || c.compatible()) return null;
        return and(c.syntax(), e.getName(), "c.isNull(%s)", path(c.syntax(), field, "", "Any"));
    }

    /**
     * One accumulated condition. Java writes a bare lambda and reads its type
     * off Specification.and; Kotlin converts a lambda to a Java interface only
     * where it can name it, so the interface is named.
     */
    private static String and(Syntax syntax, String entityName, String predicate, Object... args) {
        String said = String.format(predicate, args);
        if (args.length > 0 && args[0] instanceof Through)
            return syntax.statement(((Through) args[0]).ask(entityName, said));
        return syntax.statement(String.format(
                "sp = sp.and(%s)", syntax.sam(String.format("Specification<%s>", entityName), "r,q,c", said)));
    }

    /**
     * The value an ignore-case condition compares, in lower case. 2.x's text
     * as it was; the clean output lowers through the language (Kotlin's
     * toLowerCase() does not compile from Kotlin 2.1 on), in every locale
     * the same, and trims as like does.
     */
    private static String lowered(SourceCode c, String value, boolean trim) {
        if (c.compatible()) return nn(c, value) + ".toLowerCase()";
        return c.syntax().lowerCase(nn(c, trim ? "trim(" + value + ")" : value));
    }

    /**
     * The searched value of a like: matched as written - its own %, _ and the
     * escape character escaped (the mapper's likeText) - so a contains search
     * for "100%" finds "100%", not every row with 100 in it. 2.x's text as it
     * was: the value as a pattern. auto keeps the value as a pattern too: it
     * is a like only when the value holds a % (issue 159).
     */
    private static String text(SourceCode c, String value) {
        return c.compatible() ? value : "likeText(" + value + ")";
    }

    /** The escape character the clean output's like passes with likeText's value; 2.x passes none. */
    private static String esc(SourceCode c) {
        return c.compatible() ? "" : ",'!'";
    }

    /** The conditions emitCondition reads; anything else falls through to an equality. */
    static boolean knownCondition(String condition) {
        if (condition == null) return false;
        String[] known = {"", "auto", "eq", "=", "like", "%_%", "%%", "%__%", "__=", "=__", ">", ">=", "<", "<=",
                "!=", "in", "between", "~"};
        for (String k : known) {
            if (k.equals(condition)) return true;
        }
        if (SearchDtoBaseRules.isNullCheck(condition)) return true;
        return condition.length() > 1 && (condition.startsWith("%") || condition.endsWith("%"));
    }

    /** A value the surrounding hasValue guard has already established. */
    private static String nn(SourceCode c, String expression) {
        return c.syntax().notNull(expression);
    }

    private static String nn(Syntax syntax, String expression) {
        return syntax.notNull(expression);
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
