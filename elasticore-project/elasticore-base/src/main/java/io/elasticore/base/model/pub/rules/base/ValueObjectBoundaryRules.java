package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinEntityFileRules;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * An @embeddable crosses the API boundary as itself.
 *
 * A DTO holds an embedded value - a delivery address, a credit card - as
 * the embeddable class, not as a DTO of it. So whatever a DTO field would
 * say about a request and a reply has to be said on the embeddable's own
 * fields, or it is said nowhere:
 *
 *  - @writeonly on a card number kept it out of no reply at all, and every
 *    order read back carried the number it was paid with;
 *  - "street1: string(50)!" was a NOT NULL column and nothing else, so a
 *    missing street reached the database and came back as a constraint
 *    failure rather than as the 400 its DTO neighbours give.
 *
 * The field annotations are the DTO's, from the same rules, and the DTO
 * field holding the value is marked @Valid so they are checked with it.
 * A reference to an entity says which of its fields go along
 * ({@link ReferenceInValue}).
 *
 * Clean output only: the compatible bundle writes what 2.x wrote.
 */
public class ValueObjectBoundaryRules implements CodeRules {

    private final DtoBaseRules dto = new DtoBaseRules();

    /** What the DSL says about a value's field in a request, on the field. */
    @Rule(value = "value-object-boundary", target = "entity", order = 21)
    void boundary(EntitySpec e, FieldSpec f) {
        if (!e.hasMeta("embeddable") || ctx(e).compatible()) return;
        dto.validation(e, f);
        dto.json(e, f);
        AnnoCode included = ReferenceInValue.included(e, f, ctx(e).syntax());
        if (included != null) ctx(e).field(f).ensure(included);
        // A value inside the value is checked with it, as the value is with the DTO.
        cascade(e, f);
    }

    /**
     * The parts a value takes over from an @abstract class. That class is also the entities' that extend it: a DTO checks
     * their requests, and the row itself is never sent, so it says no rule of either. The value does, on the property it
     * overrides - each part as it would say it of a field of its own.
     */
    @Rule(value = "value-object-inherited", target = "entity", order = 88, phase = Rule.Phase.TAIL)
    void inheritedImports(EntitySpec e) {
        // Before the file shell, which writes the imports.
        for (FieldSpec f : fromAbstract(e)) {
            if (rulesOf(e, f).isEmpty()) continue;
            RuleText.registerFieldTypeImport(ctx(e), e, f, e.pkg("entity"));
        }
        // Kotlin overrides what is open alone, and only a JPA build opens the classes itself.
        if (ctx(e).syntax() != Syntax.KOTLIN || ctx(e).compatible()) return;
        if (e.hasMeta("abstract") && e.isAboveValue()) {
            for (FieldSpec f : e.ownFields()) ctx(e).field(f).modifier("open var");
        }
    }

    @Rule(value = "value-object-inherited-parts", target = "entity", order = 96, phase = Rule.Phase.TAIL)
    void inheritedParts(EntitySpec e) {
        SourceCode c = ctx(e);
        for (FieldSpec f : fromAbstract(e)) {
            List<String> rules = rulesOf(e, f);
            if (rules.isEmpty()) continue;
            // Jackson takes the name of a part no answer shows from what it sets, and forgets the getter with its own.
            FieldAccess access = FieldAccess.of(f, JsonViews.of(e, f));
            String named = access.shown || !access.set ? null : FieldAccess.nameOf(f);
            c.varLine("fieldList", "");
            if (c.syntax() == Syntax.KOTLIN) {
                for (String rule : rules) {
                    // One for an accessor is the getter's here, which has the field's.
                    if (!rule.startsWith("@get:") && !rule.startsWith("@set:"))
                        c.varLine("fieldList", "@get:%s", rule.substring(1));
                }
                if (named != null) c.varLine("fieldList", "@set:JsonProperty(%s)", named);
                boolean set = f.required() && f.dslValue("default") != null;
                // A var is overridden by the type the class above gives it (KotlinEntityFileRules).
                String type = f.isList() && f.isEntityRef()
                        ? KotlinEntityFileRules.listType(f)
                        : c.syntax().typeName(f.typeName());
                c.varLine("fieldList", "override var %s: %s%s", f.name(), type, set ? "" : "?")
                        .varLine("fieldList", "    get() = super.%s", f.name())
                        .varLine("fieldList", "    set(value) {")
                        .varLine("fieldList", "        super.%s = value", f.name())
                        .varLine("fieldList", "    }");
                continue;
            }
            RuleText.registerFieldTypeImport(c, e, f, e.pkg("entity"));
            c.varLine("fieldList", "@Override");
            for (String rule : rules) c.varLine("fieldList", "%s", rule);
            c.varLine(
                            "fieldList",
                            "public %s %s {",
                            f.typeName(),
                            c.syntax().getter("", f.name()).substring(1))
                    .varLine("fieldList", "    return %s;", c.syntax().getter("super", f.name()))
                    .varLine("fieldList", "}");
            if (named == null) continue;
            c.varLine("fieldList", "")
                    .varLine("fieldList", "@Override")
                    .varLine("fieldList", "@JsonProperty(%s)", named)
                    .varLine(
                            "fieldList",
                            "public void %s {",
                            c.syntax()
                                    .setter("", f.name(), f.typeName() + " " + f.name())
                                    .substring(1))
                    .varLine(
                            "fieldList",
                            "    %s",
                            c.syntax().statement(c.syntax().setter("super", f.name(), f.name())))
                    .varLine("fieldList", "}");
        }
    }

    /**
     * A value has no setter to which Lombok would copy what Jackson is told of a field, so where Jackson calls the getter's
     * property otherwise than the field ({@link FieldAccess#ofItsAccessor}) the getter says it itself.
     */
    @Rule(value = "value-object-accessors", target = "entity", order = 95, phase = Rule.Phase.TAIL)
    void accessors(EntitySpec e) {
        SourceCode c = ctx(e);
        if (!e.hasMeta("embeddable") || c.compatible() || c.syntax() == Syntax.KOTLIN) return;
        for (FieldSpec f : e.ownFields()) {
            if (FieldAccess.ofItsAccessor(f.name()) == null) continue;
            c.varLine("fieldList", "");
            for (String rule : rulesOf(e, f)) if (FieldAccess.isJacksons(rule)) c.varLine("fieldList", "%s", rule);
            c.varLine(
                            "fieldList",
                            "public %s %s {",
                            f.typeName(),
                            c.syntax().getter("", f.name()).substring(1))
                    .varLine("fieldList", "    return %s;", f.name())
                    .varLine("fieldList", "}");
        }
    }

    /** The fields of the @abstract classes above a value, up to another value, which says its own. */
    private static List<FieldSpec> fromAbstract(EntitySpec e) {
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        if (!e.hasMeta("embeddable") || ctx(e).compatible() || e.parentName() == null) return out;
        if (e.isEmbeddableType(e.parentName().trim())) return out;
        Set<String> own = new HashSet<String>();
        for (FieldSpec f : e.ownFields()) own.add(f.name());
        for (FieldSpec f : e.allFields()) if (own.add(f.name()) && f.declaringAbstract()) out.add(f);
        return out;
    }

    /** What the value says of the part, as written on it. */
    private List<String> rulesOf(final EntitySpec e, final FieldSpec f) {
        return ctx(e).annotationsOf(f, new Runnable() {
            @Override
            public void run() {
                boundary(e, f);
                format(e, f);
            }
        });
    }

    /**
     * A datetime of a value is written and read as one of the row is, 2026-12-25 10:11:12, and a date by its @format: the
     * class a DTO holds had no format, so its JSON was Java's, with a T, and the form of the row was refused (400).
     */
    @Rule(value = "value-object-format", target = "entity", order = 22)
    void format(EntitySpec e, FieldSpec f) {
        if (!e.hasMeta("embeddable") || ctx(e).compatible()) return;
        String pattern = FieldDoc.formatPattern(f);
        // Java's own form of a date.
        if (pattern == null || (f.isDate() && FieldDoc.DATE.equals(pattern))) return;
        ctx(e).field(f)
                .ensure(AnnoCode.of("com.fasterxml.jackson.annotation.JsonFormat")
                        .qualified()
                        .val("pattern", pattern));
    }

    /**
     * What the DSL masks of a value (@env:maskphone on its phone), on the DTO field that holds it. Not on the value
     * class itself, as the other words are: that class is written where a masked text must not go - in the payload of a
     * domain event, in the request of a port, in what the application itself keeps as JSON. A DTO made for a port alone
     * is a request, so it is not masked either.
     */
    @Rule(value = "value-object-mask", target = "dto", order = 56)
    void masks(EntitySpec e, FieldSpec f) {
        if (ctx(e).compatible() || f.isBaseType() || f.isList() || !e.isEmbeddableType(f.coreItemType())) return;
        // Held as a DTO of the value (@dtype): that one's fields are masked as any DTO's.
        if (f.dtoTypeName() != null && !f.dtoTypeName().isEmpty()) return;
        java.util.List<MaskedFields.Part> parts = MaskedFields.partsOf(f);
        if (parts.isEmpty()) return;
        boolean answers = e.viewedFields() == null || !e.viewedFields().isEmpty();
        if (!answers && !PortRequests.sending(e.dtoClassName()).isEmpty()) return;
        boolean kotlin = ctx(e).syntax() == io.elasticore.base.model.pub.rules.Syntax.KOTLIN;
        for (MaskedFields.Part part : parts) {
            String line = MaskedFields.annotationOf(part);
            if (kotlin) line = DtoBaseRules.kotlinClassLiterals(line);
            ctx(e).field(f).ensure(AnnoCode.raw(String.format("native:%s", line), "%s", line));
        }
        for (String port : PortRequests.sendingThroughSpring(e.dtoClassName())) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] %s sends %s, whose %s.%s the answers show masked - and under httpPort: spring its request is"
                            + " written as they are, masked too. Give the port a DTO of its own.",
                    e.domainClassName(), port, e.dtoClassName(), f.name(), parts.get(0).path));
        }
    }

    /** A value held by a DTO, or by another value, is validated with it. */
    @Rule(value = "value-object-valid", target = "dto", order = 22)
    void cascade(EntitySpec e, FieldSpec f) {
        if (ctx(e).compatible() || f.isBaseType()) return;
        String type = f.coreItemType();
        // A list of them is held as a list of their DTOs, List<PinDTO>.
        String of = f.isList() && type != null ? e.dtoTemplateEntity(type) : null;
        if (of != null && !of.isEmpty()) type = of;
        if (type == null || !(f.isList() ? MapperBaseRules.embeddable(e, type) : e.isEmbeddableType(type))) return;
        ctx(e).field(f).ensure(AnnoCode.of("jakarta.validation.Valid"));
    }
}
