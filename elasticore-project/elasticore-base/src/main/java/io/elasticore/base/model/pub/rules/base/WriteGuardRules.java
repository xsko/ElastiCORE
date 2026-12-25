package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The fields the persistence layer writes, kept out of the request's reach.
 *
 * The optimistic-lock version and Spring Data's auditing columns are read out
 * to the DTO - a client needs the version to send it back - but never written
 * from one. A request that could set them could forge who changed a row and
 * when, and a version copied onto a loaded row is ignored by Hibernate, so the
 * lock the entity declares would not be taken; the service compares it
 * explicitly instead (VersionCheck).
 *
 * A field the DSL marks @readonly (alias @noinput) is kept out the same way:
 * the server sets it - a service's beforeSave, a root's own method - and the
 * response shows it. Jackson already drops the value a request sends; the
 * mapper now also drops one that server code put on the DTO before a save,
 * so the field is never taken from a DTO. The mark counts on either side: on
 * the entity's field (every DTO of the entity) or on the DTO's own field
 * (that DTO only).
 *
 * In every v3 bundle, Java and Kotlin, DDD or not. Not in jpa-springboot,
 * whose mapper is 2.x's byte for byte.
 */
public class WriteGuardRules implements CodeRules {

    /**
     * The mapper's reverse direction skips them. Before mapper-fields (20),
     * and before ddd-behavior-mapper (12): the reverse pass asks this first,
     * so a sealed field of a split root that is also @readonly is not written
     * through the creation writer either.
     */
    @Rule(value = "v3-mapper-system-managed", target = "mapper", order = 11)
    void mapperSkipsThem(EntitySpec e) {
        SourceCode c = ctx(e);
        for (FieldSpec f : e.allFields()) {
            if (f.systemManaged() || serverSet(f)) c.systemManaged(f.name());
            // The row a relation points at is said by its key: the id field beside it (idref), or the DTO's flattened
            // one. A field the model joins it on (@joinBy) says itself whether a request writes it.
            if (!f.isBaseType() && !f.isList() && saidByTheServer(e, f)) {
                c.writtenByRoot(f.name());
                if (f.dslValue("idref") != null) c.systemManaged(f.dslValue("idref"));
            }
        }
        for (FieldSpec f : e.dtoFields()) {
            if (serverSet(f)) c.systemManaged(f.name());
        }
    }

    /**
     * A field of a related row a DTO shows ({@code buyerTitle @ref(buyer.title)}) is written back where a request may
     * set it through the row's own DTO, and nowhere else (taken): what its JSON takes, by FieldAccess, and its mapping
     * writes, so @jsonignore, @updatable(false), a lifecycle's state and "--" hold on this way too. A part of a value
     * object of the DTO's own row goes as the value sent whole goes, whether or not the value's DTO has it: this DTO
     * is the one that says how the row is sent. Before mapper-fields (20).
     */
    @Rule(value = "v3-mapper-ref-own-mapping", target = "mapper", order = 10)
    void refsWriteWhatTheRowTakes(EntitySpec e) {
        SourceCode c = ctx(e);
        for (FieldSpec f : e.dtoFields()) {
            if (MapperBaseRules.endsInItsDto(e, f)) c.refReadOnly(f.name());
            java.util.List<io.elasticore.base.model.entity.Entity> through = ServiceAccessRules.refThrough(e, f);
            String[] path = String.valueOf(f.dslValue("ref")).split("\\.", -1);
            boolean related = false;
            if (!through.isEmpty() && holderIsClosed(e, f, through.get(0))) c.refReadOnly(f.name());
            for (int i = 0; i < through.size(); i++) {
                io.elasticore.base.model.entity.Entity at = through.get(i);
                related |= !at.getMetaInfo().hasMetaAnnotation("embeddable");
                SourceCode own = e.ownMappingOf(at.getIdentity().getName());
                if (own == null) continue;
                String next = path[i + 1].trim();
                boolean leftOut = related && own.getEntity().leftOutOfDto(next);
                if (leftOut || !own.takes(next, related)) c.refReadOnly(f.name());
                else if (!own.takes(next, true)) c.refOnce(f.name());
            }
        }
    }

    /**
     * Whether the first step of a @ref is kept from requests by its own marks: a value object no request sets, a relation
     * no answer shows. Then a field the DTO shows of it under a name of its own is no way to write it either.
     */
    private static boolean holderIsClosed(EntitySpec e, FieldSpec f, io.elasticore.base.model.entity.Entity first) {
        String name = MapperBaseRules.refRelation(e, f, false);
        for (FieldSpec holder : e.allFields()) {
            if (!holder.name().equals(name)) continue;
            FieldAccess access = FieldAccess.of(holder, JsonViews.of(e, holder));
            return first.getMetaInfo().hasMetaAnnotation("embeddable") ? !access.set : !access.shown;
        }
        return false;
    }

    /**
     * Says that a request writes the field, and whether an update does: not one the row is made with
     * (@updatable(false), @view(create,read), a field of a split root), and not an html one, which only the service of
     * the row cleans before it is stored. A value object a DTO carries as it is is read whole by both.
     */
    static void taken(SourceCode c, EntitySpec e, FieldSpec f) {
        boolean whole =
                e.hasMeta("embeddable") && io.elasticore.base.model.pub.rules.verify.SpecFactory.valueObjectsInDto();
        boolean set = FieldAccess.of(f, null).set;
        boolean create = whole && set;
        boolean update = whole && set;
        for (FieldSpec d : e.dtoFields()) {
            if (!d.name().equals(f.name()) || !FieldAccess.of(d, null).set) continue;
            create |= JsonViews.in(JsonViews.CREATE, e, d);
            update |= JsonViews.in(JsonViews.UPDATE, e, d);
        }
        if (!create && !update) return;
        c.taken(
                f.name(),
                update
                        && "to".equals(c.mapperTarget(f.name()))
                        && !"false".equals(f.dslValue("updatable"))
                        && !f.hasDsl(HtmlRules.HTML));
    }

    /**
     * Whether the DSL says the server, not a request, sets this field:
     * @readonly or @noinput on a field that is not the identity. The identity
     * keeps its write: "@id @genid @readonly" only hides a generated key from
     * input, a create already resets one the database generates, and a DTO
     * turned into an entity is told apart from a new row by its key.
     */
    public static boolean serverSet(FieldSpec f) {
        return f.hasDslAny("readonly", "noinput") && !f.hasDslAny("id", "pk");
    }

    /** Whether a request changes a field that no rule of the domain closes: the JSON takes it, and the column is updated. */
    public static boolean requestsSet(FieldSpec f) {
        return FieldAccess.of(f, null).set && !"false".equals(f.dslValue("updatable"));
    }

    /** Whether no request says which row a relation points at. */
    private static boolean saidByTheServer(EntitySpec e, FieldSpec relation) {
        String joined = relation.dslValue("idref") != null ? null : relation.dslValueAny("joinby", "joinfield");
        if (joined == null || joined.trim().isEmpty()) return serverSet(relation);
        for (FieldSpec f : e.allFields()) {
            if (f.name().equals(joined.trim())) return serverSet(f);
        }
        return serverSet(relation);
    }

    /** Whether the server sets the field, by its own mark or by the one of the relation it is the key of (idof). */
    static boolean setByTheServer(EntitySpec e, FieldSpec f) {
        return serverSet(f) || (f.dslValue("idof") != null && keyOfAServersRelation(e, f));
    }

    /** Whether the DTO's field is the key of a relation the server sets. */
    private static boolean keyOfAServersRelation(EntitySpec e, FieldSpec f) {
        String relation = f.dslValue("idof") != null ? f.dslValue("idof") : MapperBaseRules.refRelation(e, f, false);
        for (FieldSpec r : e.allFields()) {
            if (!r.name().equals(relation) || r.isBaseType() || r.isList()) continue;
            String key = e.keyFieldOf(r.coreItemType());
            if (key == null) key = MapperBaseRules.globalPkOf(r.typeName());
            boolean named = f.dslValue("idof") != null || MapperBaseRules.readsTheKey(f.dslValue("ref"), key);
            return named && saidByTheServer(e, r);
        }
        return false;
    }

    /**
     * And the DTO does not demand them: a declared-required createdBy would
     * otherwise refuse a create for leaving out the one value the mapper is
     * about to throw away. A required @readonly field likewise: a request
     * cannot send it, so a @NotNull or @NotBlank on it would refuse every
     * create. The column stays NOT NULL; the server fills it. After
     * dto-validation (20).
     */
    @Rule(value = "v3-dto-system-managed", target = "dto", order = 21)
    void dtoDoesNotRequireThem(EntitySpec e, FieldSpec f) {
        if (f.systemManaged()) {
            ctx(e).field(f).removeAnnotation("jakarta.validation.constraints.NotNull");
        }
        if (serverSet(f) || keyOfAServersRelation(e, f)) {
            ctx(e).field(f).removeAnnotation("jakarta.validation.constraints.NotNull")
                    .removeAnnotation("jakarta.validation.constraints.NotBlank");
        }
    }
}
