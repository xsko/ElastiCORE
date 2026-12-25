package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import java.util.ArrayList;
import java.util.List;

/**
 * Who gives a DTO field its @default in the 3.0 code.
 *
 * A DTO that starts with the value sends it back on every update, whether the
 * caller named the field or not: a PUT of a product's name set its stock back
 * to 0. So the DTO of an entity starts without it, and the value is given where
 * a row is made - by the entity, which starts with it and which a create's
 * skip-null mapping leaves alone, or by the mapper (createDefaults) where the
 * default is the DTO's own. A create may therefore leave the field out, so the
 * DTO does not demand it either (mayBeLeftOut).
 *
 * The DTO keeps the value where no update can store it by accident: a DTO no
 * entity stands behind (a port's), a field the entity has no counterpart of, a
 * key, which names the row rather than changing it, a field no request writes -
 * and with @forceupdate, which writes a field that comes without a value. The
 * 2.x-compatible output keeps every one, as 2.x does.
 *
 * A @primitive field no update reads (@view) is no primitive in the DTO, which
 * would hand on 0 on every update. What a primitive starts with is then given
 * here, as a default is.
 */
public final class DtoDefaults {

    private DtoDefaults() {}

    private enum Giver {
        /** No default, or one no DTO can write out (a date's). */
        NOBODY,
        DTO,
        ENTITY,
        MAPPER,
        /** A password only the DTO has a default of: given by nobody, and said. */
        PASSWORD,
        /** A field of the row a relation points at: given by nobody, and said. */
        OTHER_ROW
    }

    /** Whether the DTO declares the field with its default. Says so where the default is nobody's to give. */
    static boolean dtoStartsWithIt(EntitySpec e, FieldSpec f, boolean compatible) {
        Giver giver = giver(e, f, compatible);
        String why = unused(e, f, giver);
        if (why != null) {
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s @default is not used: %s.", e.domainClassName(), e.dtoClassName(), f.name(), why));
        }
        return giver == Giver.DTO;
    }

    /** Why a default is given by nobody, or null. */
    private static String unused(EntitySpec e, FieldSpec f, Giver giver) {
        if (giver == Giver.PASSWORD) {
            return String.format(
                    "a password is hashed before the DTO's own defaults are given, so this one would be kept as written."
                            + " Declare it on %s.%s, or leave it out",
                    e.getName(), f.name());
        }
        if (giver == Giver.OTHER_ROW) {
            return String.format(
                    "@ref(%s) is a value of another row, not one this DTO's row stores. Leave it out",
                    f.dslValue("ref"));
        }
        return null;
    }

    /** Whether a create may leave the field out, '!' or not: its row is given the default elsewhere. */
    public static boolean mayBeLeftOut(EntitySpec e, FieldSpec f, boolean compatible) {
        Giver giver = giver(e, f, compatible);
        return giver == Giver.ENTITY || giver == Giver.MAPPER;
    }

    /** Whether a create need not send the field for its row to have a value: it has a @default somebody gives. */
    public static boolean given(EntitySpec e, FieldSpec f) {
        Giver giver = giver(e, f, false);
        return giver == Giver.DTO || giver == Giver.ENTITY || giver == Giver.MAPPER;
    }

    private static Giver giver(EntitySpec e, FieldSpec f, boolean compatible) {
        String value = valueOf(e, f, compatible);
        if (value == null) return Giver.NOBODY;
        String literal = DefaultValueLiteral.forDto(e, f, value);
        Giver dto = literal == null ? Giver.NOBODY : Giver.DTO;
        if (compatible || !e.knowsEntityFields() || f.hasDslAny("id", "pk") || MapperBaseRules.forced(e, f)) return dto;

        FieldSpec own = entityField(e, f.name());
        String given = own == null ? null : own.dslValue("default");
        if (given != null && (literal == null || literal.equals(DefaultValueLiteral.forDto(e, own, given)))) {
            return Giver.ENTITY;
        }
        if (literal == null) return Giver.NOBODY;
        // Written as the entity's field of the name, or through the relation its path starts at.
        String relation = own != null ? null : MapperBaseRules.refRelation(e, f, false);
        if (own == null && relation == null) return Giver.DTO;
        if (WriteGuardRules.serverSet(f) || (own != null && WriteGuardRules.serverSet(own))) return Giver.DTO;
        if (relation != null && !namesTheKey(e, relation, f.dslValue("ref"))) return Giver.OTHER_ROW;
        // The service hashes what the DTO holds before the mapper runs: one the mapper gave would be kept as written.
        if (f.hasDsl("password") || (own != null && own.hasDsl("password"))) return Giver.PASSWORD;
        return Giver.MAPPER;
    }

    /** The field's @default, or what a primitive starts with where the DTO's is none for its views. */
    private static String valueOf(EntitySpec e, FieldSpec f, boolean compatible) {
        String value = f.dslValue("default");
        if (value != null || compatible || !f.hasDslAny("primitive", "prim")) return value;
        if (JsonViews.in(JsonViews.UPDATE, e, f)) return null;
        String type = f.initTypeName();
        if ("boolean".equals(type)) return "false";
        return "int".equals(type) || "long".equals(type) || "float".equals(type) || "double".equals(type) ? "0" : null;
    }

    /** Whether a @ref names the key of the row the relation points at - which row it is, not a value of it. */
    private static boolean namesTheKey(EntitySpec e, String relation, String ref) {
        FieldSpec field = entityField(e, relation);
        if (field == null) return false;
        String key = e.pkFieldOf(field.typeName());
        if (key == null) key = MapperBaseRules.globalPkOf(field.typeName());
        return ref.substring(ref.indexOf('.') + 1).equals(key);
    }

    private static FieldSpec entityField(EntitySpec e, String name) {
        for (FieldSpec own : e.allFields()) {
            if (own.name().equals(name)) return own;
        }
        return null;
    }

    /** The fields whose default the mapper gives a new row: the DTO's own, one the entity does not start with. */
    private static List<FieldSpec> givenByTheMapper(EntitySpec e) {
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (FieldSpec f : e.dtoFields()) {
            if (giver(e, f, false) == Giver.MAPPER) out.add(f);
        }
        return out;
    }

    /** The mapper's createDefaults for this DTO, into the block; nothing where the entity gives every default. */
    public static void createDefaults(SourceCode code, EntitySpec e, String block) {
        List<FieldSpec> given = code.compatible() ? new ArrayList<FieldSpec>() : givenByTheMapper(e);
        if (given.isEmpty()) return;
        Syntax syntax = code.syntax();
        String dto = e.dtoClassName();
        code.line(
                block,
                "    /** What %s's own @default gives a new %s for a field left out; an update keeps what is stored. */",
                dto,
                e.getName());
        // A value object may be another domain's, whose mapper asks for it where it makes one.
        boolean asked = MapperBaseRules.embeddable(e, e.getName());
        if (syntax == Syntax.KOTLIN) {
            code.line(block, "    %sfun createDefaults(from: %s) {", asked ? "" : "private ", dto);
        } else {
            code.line(block, "    %s static void createDefaults(%s from){", asked ? "public" : "private", dto);
        }
        for (FieldSpec f : given) {
            code.line(
                    block,
                    "        if(%s == null) %s",
                    syntax.getter("from", f.name()),
                    syntax.statement(
                            syntax.setter("from", f.name(), DefaultValueLiteral.forDto(e, f, valueOf(e, f, false)))));
        }
        code.line(block, "    }").line(block, "    ").line(block, "    ");
    }

    /** Whether the mapper has a createDefaults for the DTO this spec is of. */
    public static boolean hasCreateDefaults(SourceCode code, EntitySpec e) {
        return !code.compatible() && !givenByTheMapper(e).isEmpty();
    }

    /**
     * The same of a member's DTO, which the root's mapping makes members from
     * without its toEntity: asked by name, since the spec at hand is the root's.
     */
    public static boolean hasCreateDefaults(String dtoName, String entityName) {
        ListMap<String, Field> sent;
        ListMap<String, Field> stored;
        EntitySpec spec = new EntitySpec(entityName);
        try {
            io.elasticore.base.ECoreModelContext context =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            DataTransfer dto = context.findModelComponent(dtoName, DataTransfer.class);
            sent = dto.getAllFieldListMap();
            stored = context.findModelComponent(entityName, Entity.class).getAllFieldListMap();
            io.elasticore.base.model.ECoreModel model =
                    context.getDomain(dto.getIdentity().getDomainId()).getModel();
            spec.viewed(JsonViews.mode(dto, model), true, JsonViews.entityFields(dto, model));
        } catch (RuntimeException notInTheModel) {
            return false;
        }
        if (sent == null || stored == null) return false;
        for (Field f : sent.getList()) spec.addDtoField(f);
        for (Field f : stored.getList()) spec.addAllField(f);
        return !givenByTheMapper(spec).isEmpty();
    }
}
