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
     * search property with the model's type (MapperSpecRules). The parent's own search DTO
     * searches such a relation by its flattened key (roleRoleId), which the child's fields
     * never got: they come with the parent's entity fields, not through the DTO's own. A
     * field the search DTO declares itself is not inherited. The 3.0 Java and Kotlin code
     * only: the 2.x-compatible output is left as it was, and so is the TypeScript client,
     * which sends a relation by its key and has no interface for an embedded value of its
     * own - it keeps the value's DTO.
     */
    static boolean inheritedKeepsTheModelType(EntitySpec e, FieldSpec f) {
        SourceCode c = ctx(e);
        if (c.compatible() || c.syntax() == Syntax.TYPESCRIPT) return false;
        if (e.parentName() == null || f.declaredInDto()) return false;
        String declaring = f.declaringName();
        return declaring != null && !declaring.equals(e.getName());
    }

    /**
     * Whether a field of the entity's own keeps the model's type in the search DTO because the JPA mapper's
     * toSpec reads it with that type: status: OrderStatus @dtype(String) is read as OrderStatus status =
     * searchDTO.getStatus(); (MapperSpecRules), and the search DTO declared String - the Java mapper did not
     * compile. 2.x declares every search property with the model's type (SearchDtoSrcFilePublisher). Kept as
     * declared: a bare @search ("auto"), which toSpec hands to setSpec(sp, name, String); an emptiness check (a
     * Boolean); a plain property, which toSpec does not read; a field a search DTO the developer wrote declares
     * itself, with the type it was written with (issue 483); and a @dtype toSpec already took - the model's own
     * type spelled out in full, or its primitive (int for Integer). The Java code over JPA only: MyBatis and
     * MongoDB read the property as it is declared, the TypeScript client describes the JSON with its own types,
     * the 2.x-compatible output is left as it was, and so is the Kotlin code, whose toSpec reads the property
     * into an untyped local that equal and in take whatever its type.
     */
    static boolean readByToSpecAsTheModelType(EntitySpec e, FieldSpec f) {
        SourceCode c = ctx(e);
        if (c.compatible() || c.syntax() != Syntax.JAVA) return false;
        if (sameTypeAsTheModel(f.dtoTypeName(), f.typeName())) return false;
        // The search DTO an entity gets (@expose, entity @dto) holds the entity's non-base fields as its own
        // items, so only a search DTO the developer wrote declares fields of its own.
        if (f.declaredInDto() && !e.hasMeta(EntityAnnotation.AUTOGENERATED)) return false;
        if (RulesConfig.persistenceOfMode(e.config("mode")) != RulesConfig.Persistence.JPA) return false;
        // What srchdto-field makes of the field, asked without writing the derived condition into it. A field
        // srchdto-field takes out (a flattened relation, a list of entities) is not written, whatever this says.
        String condition = conditionOf(e, f, false);
        if (condition == null) return false;
        if (wordsOf(f) != null) return true;
        String[] parts = splitCondition(f.searchValue());
        String op = effectiveCondition(c, f, parts[0].isEmpty() ? condition : parts[0]);
        // Every property but an emptiness check (a Boolean) and a bare @search (setSpec takes a String).
        return !isNullCheck(op) && !"auto".equals(op);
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
        String condition = conditionOf(e, f, false);
        if (condition == null) return true;
        String[] parts = splitCondition(f.searchValue());
        return !"auto".equals(effectiveCondition(c, f, parts[0].isEmpty() ? condition : parts[0]));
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
        for (FieldSpec f : e.fields()) {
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

    @Rule(value = "srchdto-field", target = "srchdto", order = 10)
    void field(EntitySpec e, FieldSpec f) {
        if (searchedByItsFlattenedId(f)) {
            ctx(e).removeField(f);
            return;
        }

        // The same relation searched twice: customerCustomerId through the
        // join and customerId on the root's own column. The identity the DDD
        // reference wrote is kept and the flattening dropped. Only a DDD run
        // writes @idof, so the 2.x output never reaches this.
        if (flattensAReferenceById(e, f)) {
            ctx(e).removeField(f);
            return;
        }

        // Nor is a collection of them. A list is searchable when its items
        // are values - a base type, or an enum of the model - and a list of
        // entities is a relation the other side owns.
        if (f.isList()
                && !f.isBaseItemType()
                && !e.isKnownEnum(f.coreItemType())) {
            ctx(e).removeField(f);
            return;
        }

        String condition = conditionOf(e, f, true);
        if (condition == null) {
            // A field the DTO's own body declares stays, as a plain property
            // without a condition; one the referenced entity carried in was
            // only worth keeping for its condition.
            if (f.declaredInDto()) {
                plainProperty(e, f);
            } else {
                ctx(e).removeField(f);
            }
            return;
        }

        // "@search(words: a, b)": the text of one search box, looked for in those fields.
        java.util.List<String> words = wordsOf(f);
        if (words != null && ctx(e).compatible()) {
            // Not searched there (the mapper says so): a property a client could send to no effect is left out.
            ctx(e).removeField(f);
            return;
        }
        if (words != null) {
            ctx(e).field(f)
                    .ensure(AnnoCode.raw(
                            "io.swagger.v3.oas.annotations.media.Schema",
                            String.format(
                                    "@Schema(description = %s  )",
                                    RuleText.quote(conditionText(
                                            f, "every word (the first five) in any of " + String.join(", ", words))))));
            return;
        }

        // "@search(like,alias)" renames the property it produces.
        String[] parts = splitCondition(f.searchValue());
        String name = parts.length == 2 ? parts[1] : f.name();
        String conditionCode = effectiveCondition(ctx(e), f, parts[0].isEmpty() ? condition : parts[0]);

        // "@search(isnull)" asks whether the column is empty, so the caller
        // sends a yes or no rather than a value of the field's own type.
        // Clean output only: the 2.x publisher reads it as an equality.
        if (isNullCheck(conditionCode) && !ctx(e).compatible()) {
            // Written as before; @searchFlag says the same with a name of the developer's choosing. A notice, not a
            // warning: a project that passes -Pstrict today must keep passing.
            SourceCode.dslNoticeOnce(isnullNotice(e, f, name));
            nullCheckProperty(e, f, name);
            return;
        }

        ctx(e).field(f).ensure(AnnoCode.raw(
                "io.swagger.v3.oas.annotations.media.Schema", schemaLine(e, f, conditionCode)));

        String pattern = FieldDoc.formatPattern(f);
        if (pattern != null) {
            ctx(e).field(f)
                    .ensure(AnnoCode.of("org.springframework.format.annotation.DateTimeFormat")
                            .qualified().val("pattern", pattern))
                    .ensure(AnnoCode.of("com.fasterxml.jackson.annotation.JsonFormat")
                            .qualified().val("pattern", pattern));
        }

        if (isRange(conditionCode)) {
            rangeProperty(e, f, name, pattern);
            return;
        }

        if (f.isList() && isEquality(conditionCode)) {
            // One element of the list is what the caller searches for.
            ctx(e).field(f).type(f.coreItemType()).rename(String.format("%sItem", name));
            return;
        }

        if (!name.equals(f.name())) ctx(e).field(f).rename(name);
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
    private void rangeProperty(EntitySpec e, FieldSpec f, String name, String pattern) {
        FieldCode from = ctx(e).field(f).rename(String.format("%sFrom", name));

        if (pattern != null) {
            from.after("@org.springframework.format.annotation.DateTimeFormat(pattern = %s)", RuleText.quote(pattern))
                .after("@com.fasterxml.jackson.annotation.JsonFormat(pattern = %s)", RuleText.quote(pattern));
        }
        // The upper end is a second property this rule writes itself rather
        // than one the model declared, so it goes through the language seam -
        // written as Java text it lands verbatim in a Kotlin file.
        Syntax syntax = ctx(e).syntax();
        from.after("%s", syntax.declaration(syntax.fieldModifier(), f.typeName(),
                String.format("%sTo", name), "", false));
    }

    /**
     * The three states of an emptiness check: absent searches by nothing,
     * true finds the rows whose column is empty, false the ones where it is
     * set. The field's own type, its date format and its example describe a
     * value the caller no longer sends, so none of them is carried over.
     */
    private void nullCheckProperty(EntitySpec e, FieldSpec f, String name) {
        ctx(e).field(f)
              .ensure(AnnoCode.raw("io.swagger.v3.oas.annotations.media.Schema",
                      String.format("@Schema(description = %s  )", RuleText.quote(conditionText(f,
                              StringUtils.getOperatorDescription("isnull", true))))))
              .type("Boolean")
              .rename(String.format("%sEmpty", name));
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
     * {@code @searchFlag} property must not be named. Asks what srchdto-field makes of each field without writing it.
     */
    static java.util.Set<String> searchPropertyNames(EntitySpec e) {
        java.util.Set<String> out = new java.util.HashSet<String>(java.util.Arrays.asList(
                "sortCode", "pageNumber", "pageSize", "sortColumn", "sortAscending", "maxPageSize"));
        SourceCode c = ctx(e);
        for (FieldSpec f : e.fields()) {
            if (searchedByItsFlattenedId(f) || flattensAReferenceById(e, f)) continue;
            if (f.isList() && !f.isBaseItemType() && !e.isKnownEnum(f.coreItemType())) continue;
            String condition = conditionOf(e, f, false);
            if (condition == null) {
                if (f.declaredInDto()) out.add(f.name());
                continue;
            }
            if (wordsOf(f) != null) {
                out.add(f.name());
                continue;
            }
            String[] parts = splitCondition(f.searchValue());
            String name = parts.length == 2 ? parts[1] : f.name();
            String code = effectiveCondition(c, f, parts[0].isEmpty() ? condition : parts[0]);
            if (isNullCheck(code) && !c.compatible()) {
                out.add(name + "Empty");
            } else if (isRange(code)) {
                out.add(name + "From");
                out.add(name + "To");
            } else if (f.isList() && isEquality(code)) {
                out.add(name + "Item");
            } else {
                out.add(name);
            }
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

    /** The identity field that holds the key a field flattens (see flattensAReferenceById), or null. */
    public static FieldSpec identityOfReference(EntitySpec e, FieldSpec f) {
        String ref = f.dslValue("ref");
        if (ref == null || ref.indexOf('.') < 0) return null;
        String relation = ref.substring(0, ref.indexOf('.'));
        String child = ref.substring(ref.indexOf('.') + 1);
        if (child.isEmpty() || child.indexOf('.') >= 0) return null;
        String flattened = relation + Character.toUpperCase(child.charAt(0)) + child.substring(1);
        for (FieldSpec other : e.fields()) {
            if (other == f || !relation.equals(other.dslValue("idof"))) continue;
            // The identity field is named for the key it holds.
            if (other.name().equals(child) || other.name().equals(flattened)) return other;
        }
        return null;
    }

    /**
     * The condition a field searches by, or null when it is not searchable.
     *
     * Which fields reach this rule is decided when the search DTO's model is
     * built, not here: an @searchable(entity=X) DTO carries the fields worth
     * searching plus whatever it declares itself. What is decided here is how
     * each of them searches - an @expose DTO derives a condition from the
     * field's type, so text matches by pattern, temporal by range, and
     * everything else by equality. Only the search DTO rule writes a derived
     * condition into the field (write); srchdto-type asks without writing it.
     */
    private static String conditionOf(EntitySpec e, FieldSpec f, boolean write) {
        String declared = f.searchValue();
        if (declared != null && !declared.isEmpty()) return declared;
        if (f.hasSearch()) return "auto";

        if (!e.hasMeta("expose")) return null;

        // A value no reply shows is not one to search by either: a derived
        // "like" on a password let anyone read its hash one prefix at a time.
        // An explicit @search above still wins. Clean output only.
        if (!ctx(e).compatible() && f.hasDslAny("writeonly", "nooutput", "password")) return null;
        // When a row was deleted: a search never finds a deleted row (SoftDelete).
        if (!ctx(e).compatible() && f.hasDsl(SoftDelete.DELETED)) return null;

        String derived;
        if (f.isStringType()) derived = "auto";
        else if (f.isDate() || f.isDateTime()) derived = "between";
        else derived = "eq";

        // 2.x writes the derived condition into the field's annotation map,
        // and inherited audit fields are shared objects: once one @expose DTO
        // derives their conditions, every later search DTO sees them declared.
        // Reproduced as is - order-dependent, but the order is load order.
        if (write) {
            f.raw()
                    .getAnnotationMap()
                    .put("search", io.elasticore.base.model.core.Annotation.create("search", derived));
        }
        return derived;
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
     */
    public static String effectiveCondition(SourceCode c, FieldSpec f, String condition) {
        if (c.compatible()) return condition;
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
