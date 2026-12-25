package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldCode;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.util.StringUtils;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * Base rules for the search DTO, ported from SearchDtoSrcFilePublisher.
 *
 * A searchable field becomes one property of the search DTO, documented with
 * what its condition means. A between condition needs two ends, so it becomes
 * a From/To pair; an equality on a list searches for one element, so it
 * becomes a single item of the element's type.
 *
 * A @searchable DTO with no @search annotations searches every field: text by
 * pattern, temporal by range, everything else by equality.
 */
public class SearchDtoBaseRules implements CodeRules {

    /**
     * A field that names its DTO type is declared with that type: a relation
     * appears as the counterpart's DTO, not as the entity. 2.x declares every
     * search property with the model's type (SearchDtoSrcFilePublisher), and
     * so does the 2.x-compatible output (issue 475).
     */
    @Rule(value = "srchdto-type", target = "srchdto", order = 1)
    void dtoType(EntitySpec e, FieldSpec f) {
        if (ctx(e).compatible()) return;
        String declared = f.dtoTypeName();
        if (inheritedKeepsTheModelType(e, f)) return;
        if (searchedByTheModelType(e, f)) return;
        if (readByToSpecAsTheModelType(e, f)) return;
        if (declared != null && !declared.isEmpty()) {
            ctx(e).field(f).type(declared);
        }
    }

    /**
     * Whether a field the entity inherits keeps the model's type in the search DTO (issue
     * 483) - through @extend, or from X of a @rollup(entity=X) without @extend
     * (EntitySpec.parentName): role: Role @dtype(RoleDTO) of the parent is private Role role
     * in the child's search DTO, as 2.x writes it, because the mapper's toSpec reads every
     * compared property with the model's type (MapperSpecRules). The parent's own search DTO
     * searches such a relation by its flattened key (roleRoleId), which the child's fields
     * never got: they come with the parent's entity fields, not through the DTO's own. A
     * field the search DTO declares itself is not inherited. Over JPA a bare @search is typed
     * as one of the entity's own is (searchedByTheModelType, readByToSpecAsTheModelType):
     * toSpec hands it to setSpec(sp, name, String), and with the model's type (status:
     * CompanyStatus @dtype(String) @search) the mapper did not compile. The Java and Kotlin
     * code only: the TypeScript client sends a relation by its key and has no interface for
     * an embedded value of its own - it keeps the value's DTO. The 2.x-compatible output,
     * which declares the model's type for every field, never asks (srchdto-type returns first).
     */
    static boolean inheritedKeepsTheModelType(EntitySpec e, FieldSpec f) {
        SourceCode c = ctx(e);
        if (c.syntax() == Syntax.TYPESCRIPT) return false;
        if (e.parentName() == null || f.declaredInDto()) return false;
        String declaring = f.declaringName();
        if (declaring == null || declaring.equals(e.getName())) return false;
        return !handedToSetSpec(e, decide(c, e, f).properties);
    }

    /**
     * Whether the JPA mapper's toSpec hands a field's value to setSpec(sp, name, String) - a bare @search ("auto") -
     * rather than reading it into a local of the model's type (MapperSpecRules): the search DTO keeps the type
     * setSpec takes. MyBatis and MongoDB write no toSpec.
     */
    private static boolean handedToSetSpec(EntitySpec e, java.util.List<SearchProperty> properties) {
        return RulesConfig.persistenceOfMode(e.config("mode")) == RulesConfig.Persistence.JPA
                && !properties.isEmpty()
                && "auto".equals(properties.get(0).op());
    }

    /**
     * Whether a field of the entity's own keeps the model's type in the search DTO because the JPA mapper's
     * toSpec reads it with that type: status: OrderStatus @dtype(String) is read as OrderStatus status =
     * searchDTO.getStatus(); (MapperSpecRules), and the search DTO declared String - the Java mapper did not
     * compile. 2.x declares every search property with the model's type (SearchDtoSrcFilePublisher). Kept as
     * declared: a bare @search ("auto"), which toSpec hands to setSpec(sp, name, String); an emptiness check (a
     * Boolean); a plain property, which toSpec does not read; a field a search DTO the developer wrote declares
     * itself, with the type it was written with (issue 483); and a @dtype toSpec already took - the model's own
     * type spelled out in full, or its primitive (int for Integer). The Java and Kotlin code over JPA, so one
     * model gives one search API in both languages - the Kotlin toSpec reads the property into an untyped local
     * and compiled either way, but declared String where Java declares OrderStatus. MyBatis and MongoDB read the
     * property as it is declared, and the TypeScript client describes the JSON with its own types. The
     * 2.x-compatible output, which declares the model's type for every field, never asks (srchdto-type returns
     * first).
     */
    static boolean readByToSpecAsTheModelType(EntitySpec e, FieldSpec f) {
        SourceCode c = ctx(e);
        if (c.syntax() == Syntax.TYPESCRIPT) return false;
        if (sameTypeAsTheModel(f.dtoTypeName(), f.typeName())) return false;
        // The search DTO an entity gets (@expose, entity @dto) holds the entity's non-base fields as its own
        // items, so only a search DTO the developer wrote declares fields of its own.
        if (f.declaredInDto() && !e.hasMeta(EntityAnnotation.AUTOGENERATED)) return false;
        if (RulesConfig.persistenceOfMode(e.config("mode")) != RulesConfig.Persistence.JPA) return false;
        java.util.List<SearchProperty> properties = decide(c, e, f).properties;
        if (properties.isEmpty()) return false;
        // Every property but a plain one, an emptiness check (a Boolean) and a bare @search (setSpec takes a String).
        SearchProperty.Kind kind = properties.get(0).kind();
        return kind != SearchProperty.Kind.PLAIN
                && kind != SearchProperty.Kind.EMPTY
                && !handedToSetSpec(e, properties);
    }

    /**
     * Whether a field whose @dtype names another base type (BaseTypeDtype) is searched by the model's type, honoured
     * in the DTO or not: qty: int @dtype(Long) @search(between) is Integer qtyFrom and Integer qtyTo. That is the
     * type the JPA toSpec, the MyBatis SQL and the MongoDB query compare with the column; with the @dtype, MyBatis and
     * MongoDB called trim() on code: string(20) @dtype(Integer), and the two ends of a range differed, in Java and
     * Kotlin alike. Kept: a bare @search over JPA whose @dtype is String, which toSpec hands to setSpec(sp, name,
     * String). The 3.0 code, and a TypeScript client of it, only.
     */
    static boolean searchedByTheModelType(EntitySpec e, FieldSpec f) {
        SourceCode c = ctx(e);
        if (!BaseTypeDtype.applies(c) || !BaseTypeDtype.namesAnotherBaseType(f)) return false;
        if (RulesConfig.persistenceOfMode(e.config("mode")) != RulesConfig.Persistence.JPA) return true;
        if (!"String".equals(BaseTypeDtype.baseType(f.dtoTypeName()))) return true;
        java.util.List<SearchProperty> properties = decide(c, e, f).properties;
        return properties.isEmpty() || !"auto".equals(properties.get(0).op());
    }

    /** The wrapper each primitive boxes to: a @dtype(int) on an Integer is the model's own type. */
    private static final java.util.Map<String, String> BOXED = boxed();

    private static java.util.Map<String, String> boxed() {
        java.util.Map<String, String> m = new java.util.HashMap<String, String>();
        m.put("int", "Integer");
        m.put("long", "Long");
        m.put("short", "Short");
        m.put("byte", "Byte");
        m.put("double", "Double");
        m.put("float", "Float");
        m.put("boolean", "Boolean");
        m.put("char", "Character");
        return m;
    }

    /**
     * Whether a @dtype names the model's type itself, which toSpec reads already: none at all, the same name,
     * written in full (java.lang.Integer, com.acme.OrderStatus), or the primitive its wrapper boxes (int).
     */
    private static boolean sameTypeAsTheModel(String declared, String model) {
        if (declared == null) return true;
        String d = simpleTypeName(declared.trim());
        String boxed = BOXED.get(d);
        return (boxed == null ? d : boxed).equals(simpleTypeName(model.trim()));
    }

    /** Whether the search DTO declares the property of a bare @search as a String, by its own type or by @dtype. */
    static boolean isText(FieldSpec f) {
        String declared = f.dtoTypeName();
        return "String".equals(simpleTypeName((declared == null ? f.typeName() : declared).trim()));
    }

    /** com.acme.OrderStatus is OrderStatus; a generic type is left as written. */
    private static String simpleTypeName(String type) {
        if (type.indexOf('<') >= 0) return type;
        return type.substring(type.lastIndexOf('.') + 1);
    }

    /** The prose above the declaration, as the DTO and entity artifacts do. */
    @Rule(value = "srchdto-field-desc", target = "srchdto", order = 5)
    void fieldDesc(EntitySpec e, FieldSpec f) {
        String desc = f.label();
        if (desc == null) return;
        ctx(e).field(f)
              .before("/*")
              .before("  %s", desc)
              .before("*/");
    }

    /**
     * A search value is no longer than the column it is compared with: the
     * length declared (string(200), or the DTO field's own string(50)) is its
     * {@code @Size}, as in the DTO; the search body is validated already (@Valid).
     * After every other rule - a project's own @Size (rule dev guide, a like
     * needs 2 or more characters) stays as it wrote it - and only on a field
     * still a String of its own. Clean output only (issue 169).
     */
    @Rule(value = "srchdto-size", target = "srchdto", order = 1, phase = Rule.Phase.TAIL)
    void size(EntitySpec e) {
        if (ctx(e).compatible()) return;
        for (FieldSpec f : e.ownFields()) {
            if (f.isList()) {
                listSize(e, f);
                continue;
            }
            if (!f.isStringType() || f.maxLength() <= 0) continue;
            io.elasticore.base.model.pub.rules.FieldCode code = ctx(e).field(f);
            if (code == null || code.isRemoved()) continue;
            // A field another rule turned into something else - a yes or no for isnull, a list - is no text.
            String declared = code.declaredType();
            if (declared != null && !"String".equals(declared) && !"java.lang.String".equals(declared)) continue;
            code.ensure(AnnoCode.raw("jakarta.validation.constraints.Size", "@Size(max=%d)", f.maxLength()));
        }
    }

    /**
     * A list of values searched for (@search(in)) holds what @minsize and @maxsize allow, as the DTO's list does
     * (issue 324): @Size, with the declared message. Without it one request could bind any number of values into
     * one in (...). A list another rule turned into one element (an equality on a list) is no list any more.
     */
    private void listSize(EntitySpec e, FieldSpec f) {
        String min = f.dslValueAny("minsize");
        String max = f.dslValueAny("maxsize");
        if (min == null && max == null) return;
        FieldCode code = ctx(e).field(f);
        if (code == null || code.isRemoved()) return;
        String declared = code.declaredType();
        if (declared != null && !declared.contains("List")) return;
        String[] minBound = min == null ? null : DtoBaseRules.Bound.split(min);
        String[] maxBound = max == null ? null : DtoBaseRules.Bound.split(max);
        StringBuilder sb = new StringBuilder();
        String message = null;
        if (minBound != null) {
            sb.append("min=").append(minBound[0].trim());
            message = minBound[1];
        }
        if (maxBound != null) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("max=").append(maxBound[0].trim());
            if (message == null) message = maxBound[1];
        }
        if (message != null) sb.append(", message=").append(RuleText.quote(message));
        code.ensure(AnnoCode.raw("jakarta.validation.constraints.Size", "@Size(%s)", sb.toString()));
    }

    /**
     * One property of the search DTO: what it is called, the field it
     * searches, the condition it searches by and, for a range, which end it
     * is. The search DTO is rendered from these, so whatever else describes a
     * search (issue 373) reads the same decisions rather than making them again.
     */
    public static final class SearchProperty {

        /** What a property is: how the search DTO declares it. */
        public enum Kind {
            /** A field the DTO declares that searches by nothing: a plain property, op null. */
            PLAIN,
            /** One value compared by the condition, under the field's name or its alias. */
            VALUE,
            /** One end of a range, xFrom or xTo (between, ~). */
            RANGE,
            /** One element searched for in a list (an equality on a list), xItem. */
            ITEM,
            /** Whether the column is empty (isnull, clean output): a yes or no, xEmpty. */
            EMPTY,
            /** The words of one search box, looked for in other fields ({@code @search(words: a, b)}). */
            WORDS
        }

        /** The end of a range a RANGE property is. */
        public static final String FROM = "from";

        public static final String TO = "to";

        private final String name;
        private final FieldSpec field;
        private final String op;
        private final Kind kind;
        private final String end;
        private final String alias;
        private final java.util.List<String> words;

        SearchProperty(
                String name,
                FieldSpec field,
                String op,
                Kind kind,
                String end,
                String alias,
                java.util.List<String> words) {
            this.name = name;
            this.field = field;
            this.op = op;
            this.kind = kind;
            this.end = end;
            this.alias = alias;
            this.words = words;
        }

        /** The property's name, as a request sends it: priceFrom, statusItem, openEmpty, customerName. */
        public String name() {
            return name;
        }

        /** The field it searches. */
        public FieldSpec field() {
            return field;
        }

        /**
         * The condition, as the search applies it (effectiveCondition): eq, %__%, between, >=, isnull, in,
         * auto; "words" for WORDS; null for PLAIN.
         */
        public String op() {
            return op;
        }

        public Kind kind() {
            return kind;
        }

        /** FROM or TO for a RANGE property; null for every other one. */
        public String end() {
            return end;
        }

        /** The name the condition gives the property ({@code @search(like,customerName)}), or null. */
        public String alias() {
            return alias;
        }

        /** The fields a WORDS property looks for each word in; null for every other one. */
        public java.util.List<String> words() {
            return words;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof SearchProperty)) return false;
            SearchProperty p = (SearchProperty) o;
            return name.equals(p.name)
                    && field == p.field
                    && java.util.Objects.equals(op, p.op)
                    && kind == p.kind
                    && java.util.Objects.equals(end, p.end)
                    && java.util.Objects.equals(alias, p.alias)
                    && java.util.Objects.equals(words, p.words);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(name, field.name(), op, kind, end, alias, words);
        }

        @Override
        public String toString() {
            return String.format(
                    "%s(%s %s %s%s%s)",
                    name, field.name(), kind, op, end == null ? "" : " " + end, words == null ? "" : " " + words);
        }
    }

    /**
     * The properties of a search DTO, in the order of its fields: what its
     * srchdto-field rule decided for each - the same decision it renders
     * from, made again from the spec. It writes nothing (not even
     * FieldSpec.derivedSearch).
     *
     * Only inside a rule run of the srchdto target: the decision reads the
     * run's SourceCode, and ctx(e) throws without one. The list is this
     * rule's decision, not necessarily what is written: a search DTO another
     * rule does not make (a DDD member's, DddAggregateRules) has the list but
     * no file, and a later project rule may still rename or remove a field.
     */
    public static java.util.List<SearchProperty> properties(EntitySpec e) {
        SourceCode c = ctx(e);
        java.util.List<SearchProperty> out = new java.util.ArrayList<SearchProperty>();
        for (FieldSpec f : e.ownFields()) out.addAll(decide(c, e, f).properties);
        return java.util.Collections.unmodifiableList(out);
    }

    /** What the rule decides for one field: its properties, and a condition derived for it, or null. */
    private static final class Decision {
        final java.util.List<SearchProperty> properties;
        final String derived;

        Decision(String derived, SearchProperty... properties) {
            this.derived = derived;
            this.properties = java.util.Arrays.asList(properties);
        }
    }

    /**
     * A list is searchable when its items are values - a base type, or an enum of the model - and a list of
     * entities is a relation the other side owns: the search DTO has no property for it, so neither may the
     * mapper's toSpec read one (MapperSpecRules).
     */
    static boolean listOfRows(EntitySpec e, FieldSpec f) {
        return f.isList() && !f.isBaseItemType() && !e.isKnownEnum(f.coreItemType());
    }

    /** Decides one field's properties. Writes nothing: the rule writes what it decides. */
    private static Decision decide(SourceCode c, EntitySpec e, FieldSpec f) {
        if (searchedByItsFlattenedId(f)) return new Decision(null);

        // The same relation searched twice: customerCustomerId through the
        // join and customerId on the root's own column. The identity the DDD
        // reference wrote is kept and the flattening dropped. Only a DDD run
        // writes @idof, so the 2.x output never reaches this.
        if (searchedByTheIdentity(e, f)) return new Decision(null);

        if (!c.compatible() && keyOfAHiddenRelation(f)) return new Decision(null);

        // Nor is a collection of them.
        if (listOfRows(e, f)) return new Decision(null);

        // Nor, where only a column is compared, a whole row or value nobody asked to search by.
        if (wholeNobodyAsked(e, f)) return new Decision(null);

        if (c.compatible() && leftOutBy2x(e, f)) return new Decision(null);

        String declared = declaredCondition(f);
        String derived = declared == null ? derivedCondition(e, f, c.compatible()) : null;
        String condition = declared != null ? declared : derived;
        if (condition == null) {
            // A field the DTO's own body declares stays, as a plain property
            // without a condition; one the referenced entity carried in was
            // only worth keeping for its condition.
            return f.declaredInDto()
                    ? new Decision(
                            null, new SearchProperty(f.name(), f, null, SearchProperty.Kind.PLAIN, null, null, null))
                    : new Decision(null);
        }

        // "@search(words: a, b)": the text of one search box, looked for in those fields.
        java.util.List<String> words = wordsOf(f);
        if (words != null) {
            // Not searched in the 2.x-compatible output (the mapper says so): a property a client
            // could send to no effect is left out.
            if (c.compatible()) return new Decision(derived);
            return new Decision(
                    derived, new SearchProperty(f.name(), f, "words", SearchProperty.Kind.WORDS, null, null, words));
        }

        // "@search(like,alias)" renames the property it produces. A derived condition has neither.
        String[] parts = splitCondition(f.searchValue());
        String alias = parts.length == 2 ? parts[1] : null;
        String name = alias != null ? alias : f.name();
        String op = effectiveCondition(c, f, parts[0].isEmpty() ? condition : parts[0]);

        // "@search(isnull)" asks whether the column is empty, so the caller
        // sends a yes or no rather than a value of the field's own type.
        // Clean output only: the 2.x publisher reads it as an equality.
        if (isNullCheck(op) && !c.compatible()) {
            return new Decision(
                    derived, new SearchProperty(name + "Empty", f, op, SearchProperty.Kind.EMPTY, null, alias, null));
        }
        if (isRange(op)) {
            return new Decision(
                    derived,
                    new SearchProperty(
                            name + "From", f, op, SearchProperty.Kind.RANGE, SearchProperty.FROM, alias, null),
                    new SearchProperty(name + "To", f, op, SearchProperty.Kind.RANGE, SearchProperty.TO, alias, null));
        }
        if (f.isList() && isEquality(op)) {
            // One element of the list is what the caller searches for.
            return new Decision(
                    derived, new SearchProperty(name + "Item", f, op, SearchProperty.Kind.ITEM, null, alias, null));
        }
        return new Decision(derived, new SearchProperty(name, f, op, SearchProperty.Kind.VALUE, null, alias, null));
    }

    @Rule(value = "srchdto-field", target = "srchdto", order = 10)
    void field(EntitySpec e, FieldSpec f) {
        Decision decision = decide(ctx(e), e, f);

        // Kept for the mapper's toSpec and MyBatis's search, not written into
        // the field: inherited fields are objects every extending entity
        // shares, and a condition written there reached only the search DTOs
        // that came after this one (issue 376). Which inherited fields a
        // search DTO that is not @expose takes is shared with the 2.x
        // publisher (AutoSearch, marked by SpecFactory); the condition itself
        // is derived here, from this rule's own type tests (derivedCondition),
        // not from AutoSearch.conditionByType.
        if (decision.derived != null) f.derivedSearch(decision.derived);

        java.util.List<SearchProperty> properties = decision.properties;
        if (properties.isEmpty()) {
            sayWholeValue(e, f);
            ctx(e).removeField(f);
            return;
        }
        SearchProperty p = properties.get(0);
        if (p.kind() == SearchProperty.Kind.PLAIN) {
            plainProperty(e, f);
            return;
        }
        if (saysAConstant(e, f)) return;
        if (p.kind() == SearchProperty.Kind.WORDS) {
            ctx(e).field(f)
                    .ensure(AnnoCode.raw(
                            "io.swagger.v3.oas.annotations.media.Schema",
                            String.format(
                                    "@Schema(description = %s  )",
                                    RuleText.quote(conditionText(
                                            f,
                                            "every word (the first five) in any of "
                                                    + String.join(", ", p.words()))))));
            return;
        }
        if (p.kind() == SearchProperty.Kind.EMPTY) {
            // Written as before; @searchFlag says the same with a name of the developer's choosing. A notice, not a
            // warning: a project that passes -Pstrict today must keep passing.
            SourceCode.dslNoticeOnce(isnullNotice(e, f, p.alias() != null ? p.alias() : f.name()));
            nullCheckProperty(e, f, p.name());
            return;
        }

        ctx(e).field(f).ensure(AnnoCode.raw("io.swagger.v3.oas.annotations.media.Schema", schemaLine(e, f, p.op())));

        String pattern = FieldDoc.formatPattern(f);
        if (pattern != null) {
            ctx(e).field(f)
                    .ensure(AnnoCode.of("org.springframework.format.annotation.DateTimeFormat")
                            .qualified().val("pattern", pattern))
                    .ensure(AnnoCode.of("com.fasterxml.jackson.annotation.JsonFormat")
                            .qualified().val("pattern", pattern));
        }

        if (p.kind() == SearchProperty.Kind.RANGE) {
            rangeProperty(e, f, p.name(), properties.get(1).name(), pattern);
            return;
        }
        if (p.kind() == SearchProperty.Kind.ITEM) {
            ctx(e).field(f).type(f.coreItemType()).rename(p.name());
            return;
        }
        if (!p.name().equals(f.name())) ctx(e).field(f).rename(p.name());
    }

    /**
     * A @search the model writes on a value object (home: Spot @search(eq)): the search DTO an entity is generated with
     * has a relation by its key, and a value object has none, so nothing searched by it and nothing said so.
     */
    private static void sayWholeValue(EntitySpec e, FieldSpec f) {
        if (ctx(e).compatible() || derived(f) || !searchedByItsFlattenedId(f)) return;
        if (!MapperBaseRules.embeddable(e, f.typeName())) return;
        SourceCode.dslWarnOnce(String.format(
                "[%s] %s.%s: @search on a whole value object is left out of the search DTO %s is generated with - declare"
                        + " a search DTO (@searchable(entity=%s)) with a field for a part of it, @search(eq)"
                        + " @ref(%s.<part>).",
                e.domainClassName(), e.getName(), f.name(), e.getName(), e.getName(), f.name()));
    }

    /**
     * Refuses a condition on what a constant of an enumeration says, @ref(member.grade.label): the column holds the
     * constant, so every search that sent it failed.
     */
    private static boolean saysAConstant(EntitySpec e, FieldSpec f) {
        String type = ctx(e).compatible() ? null : enumOfALabel(e, f);
        if (type == null) return false;
        String ref = f.dslValue("ref").trim();
        int last = ref.lastIndexOf('.');
        io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                "[%s] %s.%s @ref(%s): a search cannot compare %s, which a constant of %s says and no column holds - search"
                        + " by the enumeration itself: %s: %s @search(eq) @ref(%s)",
                e.domainClassName(),
                e.searchDtoClassName(),
                f.name(),
                ref,
                ref.substring(last + 1).trim(),
                type,
                f.name(),
                type,
                ref.substring(0, last)));
        return true;
    }

    /**
     * The enumeration whose field a @ref ends in (keeper.rank.label), or null. The search of MyBatis and MongoDB asks
     * too, and leaves to the search DTO what is said of it.
     */
    // A path has no empty part at its end that counts.
    @SuppressWarnings("StringSplitter")
    public static String enumOfALabel(EntitySpec e, FieldSpec f) {
        String ref = f.dslValue("ref");
        if (ref == null) return null;
        String[] path = ref.trim().split("\\.");
        if (path.length < 2) return null;
        String type = null;
        java.util.List<io.elasticore.base.model.entity.Entity> through = ServiceAccessRules.refThrough(e, f);
        if (!through.isEmpty()) {
            if (through.size() >= path.length - 1) return null;
            io.elasticore.base.model.entity.Field held =
                    ServiceAccessRules.fieldOf(through.get(through.size() - 1), path[through.size()].trim());
            if (held != null) type = e.specOf(held).coreItemType();
        } else {
            for (FieldSpec own : e.allFields()) {
                if (own.name().equals(path[0].trim())) type = own.coreItemType();
            }
        }
        return type != null && e.isKnownEnum(type) ? type : null;
    }

    /**
     * The deprecation notice of {@code @search(isnull)}. It advises the flag only where SearchFlags takes it on this
     * field - following it must not end in a DSL warning - and says what the DTO gains with it: without the isnull
     * condition the field searches as any other field does, under @expose by its type (text by pattern, a date by a
     * From/To range, the rest by equality), and as a plain property when the DTO's own body declares it.
     */
    private static String isnullNotice(EntitySpec e, FieldSpec f, String name) {
        String head =
                String.format("[%s] %s.%s: @search(isnull) is deprecated", e.domainClassName(), e.getName(), f.name());
        String flag = name + "Empty";
        String refused = SearchFlags.refusal(e, f, flag, SearchFlags.IS_NULL);
        if (refused != null) {
            return String.format("%s, and @searchFlag(%s, isNull) cannot take its place - %s.", head, flag, refused);
        }
        String kept = keptProperties(e, f);
        String gains;
        if (kept == null) {
            gains = "placed after the other properties";
        } else if (e.hasMeta("expose")) {
            gains = String.format(
                    "placed after %s - under @expose the field then searches by its type as well, so"
                            + " the search DTO gains %s",
                    kept, kept);
        } else {
            gains = String.format("placed after %s - the DTO declares the field, so it keeps %s as well", kept, kept);
        }
        return String.format(
                "%s - write @searchFlag(%s, isNull): the same %s property, searched the same way, %s.",
                head, flag, flag, gains);
    }

    /** The properties the field itself keeps once @search(isnull) is gone, or null for none. */
    private static String keptProperties(EntitySpec e, FieldSpec f) {
        if (e.hasMeta("expose")) {
            if (f.hasDslAny("writeonly", "nooutput", "password") || f.hasDsl(SoftDelete.DELETED)) return null;
            return f.isDate() || f.isDateTime() ? f.name() + "From and " + f.name() + "To" : f.name();
        }
        return f.declaredInDto() ? f.name() : null;
    }

    /**
     * A declared field without a condition: documented like a DTO field -
     * required when not null - and formatted, but searching by nothing.
     */
    private void plainProperty(EntitySpec e, FieldSpec f) {
        String declared = f.dslDescription();
        // 2.x appends the empty condition text after a space, so a labeled
        // field keeps a trailing space inside the quotes.
        String desc = declared == null ? "" : String.format("%s ", declared);
        String req = f.required() ? ", requiredMode=Schema.RequiredMode.REQUIRED " : " ";

        ctx(e).field(f).ensure(AnnoCode.raw(
                "io.swagger.v3.oas.annotations.media.Schema",
                String.format("@Schema(description = %s %s%s)",
                        RuleText.quote(desc), req, FieldDoc.exampleAttribute(e, f))));

        String pattern = FieldDoc.formatPattern(f);
        if (pattern != null) {
            ctx(e).field(f)
                    .ensure(AnnoCode.of("org.springframework.format.annotation.DateTimeFormat")
                            .qualified().val("pattern", pattern))
                    .ensure(AnnoCode.of("com.fasterxml.jackson.annotation.JsonFormat")
                            .qualified().val("pattern", pattern));
        }
    }

    /**
     * The two ends of a range. The second carries the format annotations again
     * but no @Schema, which is how 2.x documents the pair as one thing.
     */
    private void rangeProperty(EntitySpec e, FieldSpec f, String fromName, String toName, String pattern) {
        FieldCode from = ctx(e).field(f).rename(fromName);

        if (pattern != null) {
            from.after("@org.springframework.format.annotation.DateTimeFormat(pattern = %s)", RuleText.quote(pattern))
                .after("@com.fasterxml.jackson.annotation.JsonFormat(pattern = %s)", RuleText.quote(pattern));
        }
        // The upper end is a second property this rule writes itself rather
        // than one the model declared, so it goes through the language seam -
        // written as Java text it lands verbatim in a Kotlin file.
        Syntax syntax = ctx(e).syntax();
        from.after("%s", syntax.declaration(syntax.fieldModifier(), f.typeName(), toName, "", false));
    }

    /**
     * The three states of an emptiness check: absent searches by nothing,
     * true finds the rows whose column is empty, false the ones where it is
     * set. The field's own type, its date format and its example describe a
     * value the caller no longer sends, so none of them is carried over.
     */
    private void nullCheckProperty(EntitySpec e, FieldSpec f, String name) {
        ctx(e).field(f)
                .ensure(AnnoCode.raw(
                        "io.swagger.v3.oas.annotations.media.Schema",
                        String.format(
                                "@Schema(description = %s  )",
                                RuleText.quote(conditionText(f, StringUtils.getOperatorDescription("isnull", true))))))
                .type("Boolean")
                .rename(name);
    }

    /**
     * {@code @searchFlag(notReturned, isNull)}: a Boolean property of its own, after the field it asks about -
     * whether that field is a search property or not (SearchFlags). Documented as an @search(isnull) property is:
     * the field's description, what true and false ask, and the field. Not in the 2.x-compatible output, which
     * says so.
     */
    @Rule(value = "srchdto-flag", target = "srchdto", order = 2, phase = Rule.Phase.TAIL)
    void flags(EntitySpec e) {
        SourceCode c = ctx(e);
        if (c.compatible()) {
            SearchFlags.sayNotInCompatible(e);
            return;
        }
        for (SearchFlags.Flag flag : SearchFlags.of(e)) {
            FieldCode code = c.addProperty(flag.field.name(), flag.property, "Boolean");
            String desc = flag.field.label();
            if (desc != null) code.before("/*").before("  %s", desc).before("*/");
            code.ensure(AnnoCode.raw(
                    "io.swagger.v3.oas.annotations.media.Schema",
                    String.format(
                            "@Schema(description = %s  )",
                            RuleText.quote(conditionText(flag.field, SearchFlags.meaning(flag.condition))))));
        }
    }

    /**
     * The properties the search DTO declares for its fields and for sorting and paging, by name - what a
     * {@code @searchFlag} property must not be named. Asks what srchdto-field decides for each field (decide) without
     * writing it.
     */
    static java.util.Set<String> searchPropertyNames(EntitySpec e) {
        java.util.Set<String> out = new java.util.HashSet<String>(java.util.Arrays.asList(
                "sortCode", "pageNumber", "pageSize", "sortColumn", "sortAscending", "maxPageSize"));
        SourceCode c = ctx(e);
        for (FieldSpec f : e.ownFields()) {
            for (SearchProperty p : decide(c, e, f).properties) out.add(p.name());
        }
        return out;
    }

    /** The @Schema line, whose description says what the condition means. */
    private String schemaLine(EntitySpec e, FieldSpec f, String conditionCode) {
        // A search property is never required: an absent value means "any".
        return String.format("@Schema(description = %s  %s)",
                RuleText.quote(conditionText(f, StringUtils.getOperatorDescription(conditionCode,
                        !ctx(e).compatible()))),
                FieldDoc.exampleAttribute(e, f));
    }

    /** The field's own description followed by what its condition means. */
    private static String conditionText(FieldSpec f, String operatorDescription) {
        String meaning = String.format("%s field:%s", operatorDescription, f.name());

        String declared = f.dslDescription();
        return declared == null ? meaning : String.format("%s %s", declared, meaning);
    }

    /**
     * Whether a field is a relation searched by the identity flattened onto
     * the search DTO - parentCategoryCatId rather than parentCategory - so the
     * relation itself is not a search property. Its flattened field carries
     * the condition, and was added alongside it.
     *
     * Shared by the search DTO, the mapper and MyBatis's search, which must
     * agree: a condition on a property the search DTO does not have reads a
     * getter that is not there.
     */
    public static boolean searchedByItsFlattenedId(FieldSpec f) {
        return f.hasDsl("deferred") && f.isEntityRef();
    }

    /**
     * Whether 2.x leaves a field out of a search DTO the developer declares: one of an entity with @dto that has no
     * search of its own (SrcFilePublisher.isSkipSearchField). The 3.0 code searches by it; the 2.x-compatible output
     * does as 2.x, in the search DTO, its imports and the mapper alike.
     */
    public static boolean leftOutBy2x(EntitySpec e, FieldSpec f) {
        return f.hasDsl(EntityAnnotation.AUTOSEARCH) && !e.hasMeta(EntityAnnotation.AUTOGENERATED);
    }

    /**
     * Whether a field is a whole row (buyer: Buyer) or a whole value object (home: Spot) that the search DTO only took
     * over from its entity, or from what the entity extends, and nobody asked to search by: no @search the model says,
     * not a field the DTO declares. JPA compares a row with a row; MyBatis and MongoDB compare a column or a value of the
     * document, and the condition they cannot write stopped the build. One the model asks for still stops it: a property
     * that narrows nothing would be silent.
     *
     * Shared by the search DTO and MyBatis's search, which must agree.
     */
    public static boolean wholeNobodyAsked(EntitySpec e, FieldSpec f) {
        return !f.declaredInDto()
                && !f.isList()
                && derived(f)
                && f.isEntityRef()
                && RulesConfig.persistenceOfMode(e.config("mode")) != RulesConfig.Persistence.JPA;
    }

    /**
     * Whether a field is the key of a @writeonly relation that carries no @search: what no answer shows is searched by
     * where the model says so (derivedCondition). Shared by the search DTO and what reads it.
     */
    public static boolean keyOfAHiddenRelation(FieldSpec f) {
        return f.flattenedUnsearched() && f.hasDslAny("writeonly", "nooutput");
    }

    /**
     * Whether a field flattens the key of a relation - customerCustomerId,
     * @ref(customer.customerId) - that is also held by its identity, the
     * field a DDD reference wrote and marked @idof(customer). The two carry
     * the same value. A @ref to anything else on the relation - its name -
     * is not this, and stays.
     *
     * Shared by the DTO, the search DTO and the mapper, which must agree.
     */
    public static boolean flattensAReferenceById(EntitySpec e, FieldSpec f) {
        return identityOfReference(e, f) != null;
    }

    /**
     * Whether the search DTO leaves such a field out for the identity. Not one it declares itself with a @search
     * (keeperNo: long @search(eq) @ref(keeper.keeperId)): left out, a request that sent it was answered every row.
     */
    public static boolean searchedByTheIdentity(EntitySpec e, FieldSpec f) {
        return flattensAReferenceById(e, f) && !(f.declaredInDto() && f.hasSearch() && !f.flattenedKey());
    }

    /** The identity field that holds the key a field flattens (see flattensAReferenceById), or null. */
    public static FieldSpec identityOfReference(EntitySpec e, FieldSpec f) {
        String ref = f.dslValue("ref");
        if (ref == null || ref.indexOf('.') < 0) return null;
        String relation = ref.substring(0, ref.indexOf('.'));
        String child = ref.substring(ref.indexOf('.') + 1);
        if (child.isEmpty() || child.indexOf('.') >= 0) return null;
        String flattened = relation + Character.toUpperCase(child.charAt(0)) + child.substring(1);
        for (FieldSpec other : e.ownFields()) {
            if (other == f || !relation.equals(other.dslValue("idof"))) continue;
            // The identity field is named for the key it holds.
            if (other.name().equals(child) || other.name().equals(flattened)) return other;
        }
        return null;
    }

    /**
     * The condition a field declares (@search), "auto" for an @search without
     * one, or null when it declares none.
     */
    private static String declaredCondition(FieldSpec f) {
        String declared = f.searchValue();
        if (declared != null && !declared.isEmpty()) return declared;
        if (f.hasSearch()) return "auto";
        return null;
    }

    /**
     * The condition a search DTO derives for a field without a @search of its own, or null when it
     * derives none: every field of an @expose search DTO, and the inherited fields another search DTO
     * takes (FieldSpec.searchedAsInherited).
     *
     * Which fields reach this rule is decided when the search DTO's model is
     * built, not here: an @searchable(entity=X) DTO carries the fields worth
     * searching plus whatever it declares itself. What is decided here is how
     * each of them searches - text matches by pattern, temporal by range, and
     * everything else by equality.
     */
    private static String derivedCondition(EntitySpec searchDto, FieldSpec f, boolean compatible) {
        if (f.hasSearch()) return null;
        if (!searchDto.hasMeta("expose") && !f.searchedAsInherited()) return null;

        // A value no reply shows is not one to search by either: a derived
        // "like" on a password let anyone read its hash one prefix at a time.
        // An explicit @search above still wins. Clean output only.
        if (!compatible && f.hasDslAny("writeonly", "nooutput", "password")) return null;
        // When a row was deleted: a search never finds a deleted row (SoftDelete).
        if (!compatible && f.hasDsl(SoftDelete.DELETED)) return null;

        if (f.isStringType()) return "auto";
        if (f.isDate() || f.isDateTime()) return "between";
        return "eq";
    }

    /** Whether the field's condition is one the generator chose: derivedCondition, or the loader for an entity's @dto. */
    private static boolean derived(FieldSpec f) {
        return !f.hasSearch() || f.hasDsl(EntityAnnotation.AUTOSEARCH);
    }

    /**
     * The fields {@code @search(words: title, body, author.nickname)} looks for each word in, or null when
     * the field searches some other way (issue 182). Shared by the search DTO, the mapper and MyBatis's
     * search, which must agree.
     */
    public static java.util.List<String> wordsOf(FieldSpec f) {
        String declared = f.searchValue();
        if (declared == null) return null;
        String text = declared.trim();
        if (!text.regionMatches(true, 0, "words:", 0, 6)) return null;
        java.util.List<String> paths = new java.util.ArrayList<String>();
        for (String path : text.substring(6).split(",", -1)) {
            if (!path.trim().isEmpty()) paths.add(path.trim());
        }
        return paths;
    }

    private static boolean isRange(String condition) {
        return "between".equals(condition) || "~".equals(condition);
    }

    private static boolean isEquality(String condition) {
        return "eq".equals(condition) || "=".equals(condition);
    }

    /**
     * The condition a field searches by. In the clean output a string's
     * like is contains-ignoring-case, what %__% means: "search by part of
     * the name" found nothing for "gold" on H2, PostgreSQL and Oracle,
     * whose LIKE keeps case. %_% and %% keep case; 2.x keeps its like.
     *
     * Neither a pattern nor a range nobody asked for is derived for a value no answer shows in full: one masked,
     * left out of the JSON, of the read view or of the DTO. Searched by "010-1%", "010-12%" ... it told the masked
     * digits one by one, as a sort by it told their order (SortablePaths). An equality stays; what @search says wins.
     */
    public static String effectiveCondition(SourceCode c, FieldSpec f, String condition) {
        if (c.compatible()) return condition;
        if (("auto".equals(condition) || isRange(condition)) && f.hiddenInAnswers() && derived(f)) return "eq";
        if (f.isStringType() && "like".equals(condition)) return "%__%";
        return symbolOf(condition);
    }

    /**
     * A comparison keyword as its symbol: gt is >, gte and ge are >=, lt is <,
     * lte and le are <=, ne and neq are !=. Clean output only. The 2.2 site
     * documented the keywords, 2.x read them as an equality, and an agent
     * writes them as often as the symbols - so the clean output reads them as
     * they were meant. The 2.x-compatible output keeps its equality.
     */
    static String symbolOf(String condition) {
        if (condition == null) return null;
        switch (condition.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "gt": return ">";
            case "gte": case "ge": return ">=";
            case "lt": return "<";
            case "lte": case "le": return "<=";
            case "ne": case "neq": return "!=";
            default: return condition;
        }
    }

    /**
     * Whether a condition checks for an empty column. Shared with the mapper,
     * which must read the same property the search DTO declares.
     */
    public static boolean isNullCheck(String condition) {
        return "isnull".equals(condition);
    }

    /** Splits "like,alias" into its condition and the property it names. */
    private static String[] splitCondition(String condition) {
        if (condition == null || condition.isEmpty()) return new String[]{""};
        int comma = condition.indexOf(',');
        if (comma < 0) return new String[]{condition};
        return new String[]{condition.substring(0, comma).trim(),
                condition.substring(comma + 1).trim()};
    }
}
