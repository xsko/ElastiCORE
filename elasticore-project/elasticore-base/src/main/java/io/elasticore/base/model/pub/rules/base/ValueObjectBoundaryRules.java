package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;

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

    /** A value held by a DTO is validated with it. */
    @Rule(value = "value-object-valid", target = "dto", order = 22)
    void cascade(EntitySpec e, FieldSpec f) {
        if (ctx(e).compatible() || f.isBaseType()) return;
        String type = f.coreItemType();
        if (type == null || !e.isEmbeddableType(type)) return;
        ctx(e).field(f).ensure(AnnoCode.of("jakarta.validation.Valid"));
    }
}
