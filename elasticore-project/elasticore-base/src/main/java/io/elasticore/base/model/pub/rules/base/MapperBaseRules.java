package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.verify.SpecFactory;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * Base rules for the per-entity section of the domain mapper, ported 1:1
 * from MapperSrcPublisher output. Produces two line blocks:
 *
 * "forward" - entity to DTO:
 *   mapping(E,DTO,skip) / mapping(E,DTO,skip,ctx) with per-field body,
 *   2-arg wrappers, toDTO pair, toXDTOList pair, toXDTOList(BiFunction)
 *
 * "reverse" - DTO to entity:
 *   mapping(DTO,E,...) 4 variants, EntityManager variants,
 *   toEntity pair, toEntity(EntityManager) pair,
 *   toXList pair, toXList(EntityManager) pair, toXList(BiFunction)
 *
 * Field handling mirrors 2.x exactly:
 * - each direction walks the fields of the model it writes INTO, so a
 *   template field the DTO dropped with "--" disappears from the reverse
 *   body while the DTO's own @ref fields never reach it
 * - a field converts through another DTO's mapper method, copies straight
 *   across, or drops out entirely when no mapping exists for its type
 * - forward: @ref(a.b) reads through the relation at the field's position;
 *   inherited fields are preceded once by the isSkip(entity, parent) boundary
 * - reverse: @ref fields write back at the END of the method - through the
 *   relation for a plain column, by attaching an instance for the relation's
 *   primary key - and there is no isSkip boundary
 *
 * Method separator lines carry four spaces, as in generated output.
 *
 * Instances keep per-run state: use a fresh instance per RuleEngine.run.
 */
public class MapperBaseRules implements CodeRules {

    public static final String FWD_BODY = "mapper-fwd-body";
    public static final String REV_BODY = "mapper-rev-body";
    public static final String REV_TAIL = "mapper-rev-tail";

    /** Separator between generated methods: two lines of four spaces. */
    private static final String SEP = "    ";

    /** Reverse body and tail again, for the EntityManager overload. */
    public static final String REV_BODY_EM = "mapper-rev-body-em";
    public static final String REV_TAIL_EM = "mapper-rev-tail-em";

    // ------------------------------------------------------------------
    // field walk - collect method bodies
    // ------------------------------------------------------------------

    /**
     * 2.x walks the fields of the model it writes INTO, so the forward pass
     * follows the DTO's fields and the reverse pass the entity's own, while
     * the @ref write-backs of the reverse pass follow the DTO's. A field with
     * no counterpart on the other side is skipped, which is how "--" removals
     * disappear from the reverse body.
     */
    @Rule(value = "mapper-fields", target = "mapper", order = 20)
    void fields(EntitySpec e) {
        SourceCode code = ctx(e);

        java.util.Set<String> entityNames = namesOf(e.allFields());
        java.util.Set<String> dtoNames = namesOf(e.dtoFields());

        // A row held through a cascade is changed where it stands (emitOneRow), and no service of its own puts a text
        // back that the answer showed masked. A member's mapping says it for itself (DddMapperRules).
        if (!code.compatible() && e.isHeldByACascade(e.getName()) && keptByNoRule(code, e))
            MembersByKey.keepShown(code, e);

        forwardPass(code, e, entityNames);
        if (!code.compatible()) keepRelated(code, e);
        keepSetOnce(code, e);
        reversePass(code, e, dtoNames);
        reverseRefPass(code, e);
    }

    private static boolean keptByNoRule(SourceCode code, EntitySpec e) {
        return (!code.hasRule("ddd-mapper-members") || e.aggregateRoot())
                && !io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                && !io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e);
    }

    private static java.util.Set<String> namesOf(java.util.List<FieldSpec> list) {
        java.util.Set<String> names = new java.util.HashSet<String>();
        for (FieldSpec f : list) names.add(f.name());
        return names;
    }

    /** Entity to DTO: walks the DTO's fields. */
    private void forwardPass(SourceCode code, EntitySpec e, java.util.Set<String> entityNames) {
        boolean legacyBoundaryEmitted = false;
        String lastDeclaring = null;

        for (FieldSpec f : e.dtoFields()) {
            String ref = f.dslValue("ref");
            // The DTO dropped it for the identity field beside it.
            if (SearchDtoBaseRules.flattensAReferenceById(e, f)) continue;
            // Or because not everyone who may read the holder may read that row (access-dto-nested).
            if (!ServiceAccessRules.nestedIsVisible(e, f)) continue;
            // Or because a rule left it out of the DTO (a related row's password).
            if (code.isRefHidden(f.name())) continue;
            // A path through no field of the entity has nothing to read through (issue 479): left
            // out, either way - or, in the 3.0 code, copied as the entity's column of the same name.
            sayRefStart(code, e, f, e.dtoClassName());
            sayRefWithoutPath(code, e, f);
            boolean ownColumn = refIgnoredForOwnColumn(e, f, code.compatible());
            if (ref != null && ref.contains(".") && !ownColumn) {
                String relation = refRelation(e, f, code.compatible());
                if (relation == null) continue;
                // Write-only, as below: said here or on the related row's field.
                if (!code.compatible() && f.hasDslAny("password", "writeonly", "nooutput")) continue;
                String[] path = ref.split("\\.");
                Syntax syntax = code.syntax();
                String relRead = syntax.getter("from", relation);
                // On through the value or the row inside it: box.pin.tel. 2.x read the second part of any path.
                if (path.length > 2 && !code.compatible()) {
                    refusedPastAKey(e, f);
                    String asked = String.format("hasValue(%s)", relRead);
                    for (int i = 1; i < path.length - 1; i++) {
                        relRead = syntax.getter(relRead, path[i]);
                        asked += String.format(" && hasValue(%s)", relRead);
                    }
                    code.line(FWD_BODY, "        if(%s)", asked)
                            .line(
                                    FWD_BODY,
                                    "            %s",
                                    syntax.statement(syntax.setter(
                                            "to",
                                            f.name(),
                                            throughItsDto(e, f, syntax.getter(relRead, path[path.length - 1])))));
                    continue;
                }
                String value = syntax.getter(relRead, path[1]);
                String joined = code.compatible() || !HiddenReference.isHeldByAnother(e, entityField(e, relation))
                        ? null
                        : readOnlyJoinOwner(e, relation);
                FieldSpec holder = joined == null ? null : entityField(e, joined);
                if (holder != null
                        && isKeyOf(e, relation, path[1])
                        && holder.typeName().equals(f.typeName())) {
                    // The key is that field's, also of a hidden row.
                    String key = syntax.getter("from", joined);
                    code.line(FWD_BODY, "        if(hasValue(%s))", key)
                            .line(FWD_BODY, "            %s", syntax.statement(syntax.setter("to", f.name(), key)));
                    continue;
                }
                if (!code.compatible()
                        && isKeyOf(e, relation, path[1])
                        && HiddenReference.keepsItsKey(e, entityField(e, relation))) {
                    // The reference is null where its row is hidden: the key is the entity's then.
                    String part = syntax == Syntax.KOTLIN ? "r?." + path[1] : syntax.getter("r", path[1]);
                    code.line(
                            FWD_BODY,
                            "        %s",
                            syntax.statement(syntax.setter(
                                    "to",
                                    f.name(),
                                    String.format(
                                            "%s.keyOf(from, %s, %s, %s, %s)",
                                            HIDDEN_ROWS,
                                            RuleText.quote(relation),
                                            RuleText.quote(path[1]),
                                            relRead,
                                            syntax.lambda("r", part)))));
                    continue;
                }
                if (!code.compatible() && HiddenReference.isLazyToHidden(e, entityField(e, relation))) {
                    // Kotlin takes the row for one that may be null, as the reference may be.
                    String part = syntax == Syntax.KOTLIN ? "r?." + path[1] : syntax.getter("r", path[1]);
                    value = String.format(
                            "%s.%s(%s, %s)",
                            HIDDEN_ROWS,
                            isKeyOf(e, relation, path[1]) ? "keyOf" : "ifShown",
                            isPartOfKeyOf(e, relation, path[1]) ? relRead + ", " + RuleText.quote(path[1]) : relRead,
                            syntax.lambda("r", part));
                }
                code.line(FWD_BODY, "        if(hasValue(%s))", relRead)
                        .line(
                                FWD_BODY,
                                "            %s",
                                syntax.statement(syntax.setter("to", f.name(), throughItsDto(e, f, value))));
                continue;
            }

            Conversion conv = conversion(e, f, true, false);
            if (conv.skip) continue;
            // A DTO field the entity does not carry has nothing to read from.
            if (!entityNames.contains(f.name())) continue;
            // A password is never handed out.
            if (f.hasDsl("password")) continue;
            // Nor is any write-only value, in the clean output: a DTO read
            // back and saved by server code carried it in again - a stored
            // password hash arrived at the service as if it were a new one.
            // The compatible output keeps 2.x's copy.
            if (!code.compatible() && f.hasDslAny("writeonly", "nooutput")) continue;

            // Only the forward direction marks where an @abstract ancestor's
            // fields begin - one guard per ancestor, as the declaring model
            // changes along the walk. A spec built without model meta keeps
            // the single-boundary behavior.
            String declaring = f.declaringName();
            if (declaring != null) {
                if (lastDeclaring != null && !declaring.equals(lastDeclaring)
                        && f.declaringAbstract() && !declaring.equals(e.getName())) {
                    code.line(FWD_BODY, "        if(isSkip(%s,%s)) return;",
                            RuleText.quote(e.getName()), RuleText.quote(declaring));
                }
                lastDeclaring = declaring;
            } else if (f.isParentField() && !legacyBoundaryEmitted && e.parentName() != null) {
                code.line(FWD_BODY, "        if(isSkip(%s,%s)) return;",
                        RuleText.quote(e.getName()), RuleText.quote(e.parentName()));
                legacyBoundaryEmitted = true;
            }

            emitSetter(code, FWD_BODY, f, conv);
        }
    }

    /**
     * Refuses a @ref through a row to another row it points at (order.customer.name) under MyBatis: a joined row has its
     * own relations by their keys alone, so the value would be null in every answer. A value object of it is read whole.
     */
    private static void refusedPastAKey(EntitySpec e, FieldSpec f) {
        if (!io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)) return;
        java.util.List<io.elasticore.base.model.entity.Entity> through = ServiceAccessRules.refThrough(e, f);
        String ref = f.dslValue("ref");
        for (int i = 1; i < through.size(); i++) {
            io.elasticore.base.model.entity.Entity row = through.get(i);
            if (row.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            String key = row.getPkField() == null ? null : row.getPkField().getName();
            if (i == through.size() - 1 && key != null && ref.trim().endsWith("." + key)) continue;
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[%s] %s.%s @ref(%s): mode: mybatis reads a joined row with its own values and value objects, and the"
                            + " rows it points at by their keys alone - read %s of a row %s points at itself",
                    e.domainClassName(),
                    e.dtoClassName(),
                    f.name(),
                    ref,
                    row.getIdentity().getName(),
                    e.getName()));
            return;
        }
    }

    /** What the write side of the mapper calls it that a relation of the entity stays where it was, by the relation. */
    private final java.util.Map<String, String> relatedKept = new java.util.LinkedHashMap<String, String>();

    /**
     * What a DTO says of a related row by a @ref is written into it only where the row had the relation before and the
     * request leaves it there: it names none, or the same key. A request that points at another row says which one, not
     * what it is called - the values it sends beside the key are, as a form sends them back, those of the row before.
     * Asked before anything is set.
     */
    private void keepRelated(SourceCode code, EntitySpec e) {
        relatedKept.clear();
        for (FieldSpec f : e.dtoFields()) {
            String relation = shownOfARow(code, e, f);
            if (relation == null || relatedKept.containsKey(relation)) continue;
            if (code.isRefReadOnly(f.name()) && !readAgain(code, e, relation)) continue;
            String kept = relation + "Kept";
            relatedKept.put(relation, kept);
            Syntax s = code.syntax();
            String row = s.getter("to", relation);
            StringBuilder same = new StringBuilder(row).append(" != null");
            for (String[] key : keysOfTheRelation(code, e, relation)) {
                same.append(
                        s == Syntax.KOTLIN
                                ? String.format(" && (!hasValue(%s) || %s == %s)", key[0], key[1], key[2])
                                : String.format(
                                        " && (!hasValue(%s) || java.util.Objects.equals(%s, %s))",
                                        key[0], key[1], key[2]));
            }
            for (String block : new String[] {REV_BODY, REV_BODY_EM}) {
                code.line(
                                block,
                                "        // What the request says of the %s row is written where it still points at it.",
                                relation)
                        .line(block, "        %s", s.localVar("boolean", kept, same.toString()));
            }
        }
    }

    /** Whether the row a relation points at is said when the holder is made and kept (@updatable(false)). 2.x drops it. */
    static boolean setOnce(SourceCode code, EntitySpec e, FieldSpec f) {
        return !code.compatible()
                && "false".equals(f.dslValue("updatable"))
                && f.isEntityRef()
                && !f.isList()
                && !embeddable(e, f.typeName())
                // Held by an identity, which carries the word, or written whole, where it stands.
                && f.dslValue("idref") == null
                && !hasCascade(e, f.name());
    }

    /** The relations set once that a DTO names, and what says that the row had none before anything was set. */
    private final java.util.Map<String, String> unset = new java.util.HashMap<String, String>();

    /** A review stays on its item: a relation set once is written, by its key and by its row, where there is none. */
    private void keepSetOnce(SourceCode code, EntitySpec e) {
        unset.clear();
        for (FieldSpec f : e.allFields()) {
            if (!setOnce(code, e, f) || code.isSystemManaged(f.name()) || code.isWrittenByRoot(f.name())) continue;
            if (joinedOn(code, e, f.name()) != null
                    || keysOfTheRelation(code, e, f.name()).isEmpty()) continue;
            unset.put(f.name(), f.name() + "Unset");
            Syntax s = code.syntax();
            for (String block : new String[] {REV_BODY, REV_BODY_EM}) {
                code.line(block, "        // An update keeps the %s the row was made with.", f.name())
                        .line(
                                block,
                                "        %s",
                                s.localVar("boolean", unset.get(f.name()), s.getter("to", f.name()) + " == null"));
            }
        }
    }

    /**
     * Every way the DTO names the row of the relation: what is there when it does, the key it says, and the one of the
     * row before.
     */
    private static java.util.List<String[]> keysOfTheRelation(SourceCode code, EntitySpec e, String relation) {
        java.util.List<String[]> out = new java.util.ArrayList<String[]>();
        Syntax s = code.syntax();
        String type = entityField(e, relation).typeName();
        String row = s.getter("to", relation);
        String joined = joinedOn(code, e, relation);
        java.util.List<String> keys = new java.util.ArrayList<String>();
        java.util.List<FieldSpec> found = MembersByKey.keyFields(e, type);
        // Every key field a DTO field can compare: an enumeration's, and those of plain fields. A key field that is a
        // relation itself has no field of its own in the DTO to compare with.
        for (FieldSpec key : found) if (!key.isEntityRef()) keys.add(key.name());
        if (keys.isEmpty() && found.isEmpty() && globalPkOf(type) != null) keys.add(globalPkOf(type));
        for (FieldSpec d : e.dtoFields()) {
            String sent = s.getter("from", d.name());
            String ref = d.dslValue("ref");
            if (joined != null && d.name().equals(joined)) {
                out.add(new String[] {sent, sent, s.getter("to", joined)});
            } else if (ref == null && d.name().equals(relation)) {
                for (String key : keys) {
                    out.add(new String[] {sent, s.getter(sent, key), s.getter(row, key)});
                }
            } else if (relation.equals(refRelation(e, d, false))) {
                for (String key : keys) {
                    if (!readsTheKey(ref, key)) continue;
                    out.add(new String[] {sent, sent, joined == null ? s.getter(row, key) : s.getter("to", joined)});
                }
            }
        }
        return out;
    }

    /** The relation of the entity whose row the DTO's field shows a value of, its key aside; null for any other field. */
    private static String shownOfARow(SourceCode code, EntitySpec e, FieldSpec f) {
        String ref = f.dslValue("ref");
        String relation = ref == null || code.isRefHidden(f.name()) ? null : refRelation(e, f, false);
        FieldSpec held = relation == null ? null : entityField(e, relation);
        if (held == null || held.isBaseType() || held.isList() || embeddable(e, held.typeName())) return null;
        if (SearchDtoBaseRules.flattensAReferenceById(e, f) || hasCascade(e, relation)) return null;
        for (FieldSpec key : MembersByKey.keyOf(e, held.typeName())) if (readsTheKey(ref, key.name())) return null;
        return relation;
    }

    /** The field a relation is joined on where a request may set it, or null. */
    private static String joinedOn(SourceCode code, EntitySpec e, String relation) {
        String field = readOnlyJoinOwner(e, relation);
        return field == null || entityField(e, field) == null || code.isSystemManaged(field) ? null : field;
    }

    /**
     * The answer shows the row the relation points at now, as the next read does: of one joined on a field of its own
     * (@joinBy) the entity holds the row before, or none on a create, until it is read again.
     */
    private void readTheRowJoinedNow(SourceCode code, EntitySpec e) {
        Syntax s = code.syntax();
        for (java.util.Map.Entry<String, String> one : relatedKept.entrySet()) {
            if (!readAgain(code, e, one.getKey())) continue;
            String joined = joinedOn(code, e, one.getKey());
            String key = s.getter("to", joined);
            code.line(REV_TAIL_EM, "        if(!%s && em != null && hasValue(%s))", one.getValue(), key)
                    .line(
                            REV_TAIL_EM,
                            "            %s",
                            s.statement(s.setter(
                                    "to",
                                    one.getKey(),
                                    String.format(
                                            "em.find(%s, %s)",
                                            s.javaClassLiteral(
                                                    entityField(e, one.getKey()).typeName()),
                                            key))));
        }
    }

    /** Of a relation joined on a field a request sets. A domain model's has no setter: its class reads it alone. */
    private static boolean readAgain(SourceCode code, EntitySpec e, String relation) {
        if (!managedByJpa(e) || code.hasRule("ddd-mapper-ref") || joinedOn(code, e, relation) == null) return false;
        // Kotlin: a reference another aggregate holds by its id is a property with a private setter
        // (DddReferenceRules),
        // where the entity does not take the field from a mapped superclass that keeps it open.
        FieldSpec ref = entityField(e, relation);
        return !(code.syntax() == Syntax.KOTLIN
                && !e.isMappedSuperclass()
                && ref != null
                && ref.dslValue("idref") != null);
    }

    /** What the DTO sends for a field at the end of a @ref, as that field takes it. The line asks hasValue() first. */
    private static String forTheField(EntitySpec e, FieldSpec f, Syntax syntax, String sent) {
        if (syntax != Syntax.KOTLIN) return sent;
        java.util.List<io.elasticore.base.model.entity.Entity> through = ServiceAccessRules.refThrough(e, f);
        String ref = f.dslValue("ref");
        if (through.isEmpty() || ref == null) return sent;
        io.elasticore.base.model.entity.Entity last = through.get(through.size() - 1);
        io.elasticore.base.model.entity.Field held = last.getAllFieldListMap() == null
                ? null
                : (io.elasticore.base.model.entity.Field) last.getAllFieldListMap()
                        .get(ref.substring(ref.lastIndexOf('.') + 1).trim());
        return held != null && e.specOf(held).neverNull() ? syntax.notNull(sent) : sent;
    }

    /**
     * Whether a @ref ends in a whole value object (dot: Dot @ref(keeper.dot)) the DTOs carry as its own DTO. It is read
     * alone (WriteGuardRules), as ddd and hexagonal read any: what its parts keep from a request is asked of the row's
     * own value, not of one behind a path.
     */
    static boolean endsInItsDto(EntitySpec e, FieldSpec f) {
        if (f.isBaseType() || String.valueOf(f.dslValue("ref")).indexOf('.') < 0) return false;
        String declared = f.dslValue("dtype");
        String named = declared == null || declared.isEmpty() ? f.typeName() : declared;
        String type = e.dtoTemplateEntity(named.startsWith("List<") ? typeParameterOf(named) : named);
        return !type.isEmpty() && embeddable(e, type);
    }

    /** What is read at the end of a @ref, as the DTO carries it: a whole value through its own DTO, as the row's is. */
    private static String throughItsDto(EntitySpec e, FieldSpec f, String read) {
        if (ctx(e).compatible() || !endsInItsDto(e, f)) return read;
        return conversion(e, f, true, false).func.replace("(e,", "(" + read + ",");
    }

    private static boolean managedByJpa(EntitySpec e) {
        return io.elasticore.base.model.pub.rules.RulesConfig.persistenceOfMode(e.config("mode"))
                == io.elasticore.base.model.pub.rules.RulesConfig.Persistence.JPA;
    }

    /**
     * A nested DTO of a row this DTO shows more of names the row: the entity holds the row itself, so what is written
     * reaches it and the answer shows what is stored. Any other conversion as it is.
     */
    private Conversion pointing(SourceCode code, EntitySpec e, FieldSpec f, Conversion made) {
        java.util.List<FieldSpec> key = relatedKept.containsKey(f.name()) && "toEntity".equals(made.method)
                ? MembersByKey.keyOf(e, f.typeName())
                : java.util.Collections.<FieldSpec>emptyList();
        if (key.size() != 1 || !managedByJpa(e)) return made;
        String sent = code.syntax().getter("e", key.get(0).name());
        String row = String.format("em.getReference(%s, %s)", code.syntax().javaClassLiteral(f.typeName()), sent);
        return Conversion.of(
                made.method,
                code.syntax() == Syntax.KOTLIN
                        ? String.format("if (em != null && hasValue(%s)) %s else %s", sent, row, made.func)
                        : String.format("em != null && hasValue(%s) ? %s : %s", sent, row, made.func));
    }

    /** DTO to entity: walks the entity's fields, once per overload. */
    private void reversePass(SourceCode code, EntitySpec e, java.util.Set<String> dtoNames) {
        java.util.List<FieldSpec> walk = e.allFields();
        for (FieldSpec f : walk) {
            // Its @ref is the DTO's way to read it - unless the path starts at no field of the
            // entity, which the 3.0 code ignores for the column itself (issue 479).
            if (f.dslValue("ref") != null && !refIgnoredForOwnColumn(e, f, code.compatible())) continue;

            // A field the DTO dropped with "--" has nothing to write from.
            if (!dtoNames.contains(f.name())) continue;
            // A row of an entity not anyone's to read is shown at most, never written from the DTO.
            if (ServiceAccessRules.nestedNotWritten(e, f)) continue;
            // A field the persistence layer owns is read out, never written in;
            // in the clean output so is one the server sets (@readonly), and
            // one only a root's own methods change (WriteGuardRules, ddd-*).
            if (code.isSystemManaged(f.name())) continue;
            // So is a @formula column, computed by the database on read. In
            // every output, the 2.x-compatible one too (MapperSrcPublisher).
            if (f.hasDsl("formula")) continue;
            if (!code.compatible()) WriteGuardRules.taken(code, e, f);

            // The identity of a reference marked @updatable(false) (IdReferences
            // carries it over) is written when the row has none - on create -
            // and kept after: a review stays on its item.
            String once = !code.compatible() && f.hasDsl("idof") && "false".equals(f.dslValue("updatable"))
                    ? code.syntax().getter("to", f.name()) + " == null"
                    : unset.get(f.name());
            if (once == null) once = code.writeCondition(f.name());

            if (oneRowOf(code, e, f)) {
                emitOneRow(code, REV_BODY, e, f, false);
                emitOneRow(code, REV_BODY_EM, e, f, true);
                continue;
            }

            // The 2.x-compatible output copies an embedded value toward the DTO only, as 2.x.
            FieldSpec read = code.compatible() ? f : heldAsDto(e, f);
            boolean checked = !code.compatible() && !f.isList() && hasRequiredPart(e, f.typeName(), 0);
            String merged = once == null && !f.hasDsl("forceupdate") ? mergedInto(code, e, f, read) : null;
            if (merged != null) {
                emitMerge(code, REV_BODY, f, read, merged, checked, false);
                emitMerge(code, REV_BODY_EM, f, read, merged, checked, true);
                continue;
            }
            Conversion plain = conversion(e, read, false, false);
            if (checked && !plain.skip) {
                for (String block : new String[] {REV_BODY, REV_BODY_EM}) {
                    code.line(
                                    block,
                                    "        // A value object is written in the place of the one there is: it is checked whole.")
                            .line(
                                    block,
                                    "        if(%s)",
                                    once == null
                                            ? String.format(
                                                    "c==null || c.fd(%s).checkEnable()", RuleText.quote(f.name()))
                                            : once)
                            .line(block, "            %s", checkHeld(code.syntax(), f));
                }
            }
            if (!plain.skip)
                emitSetter(code, REV_BODY, f, keeping(code, e, f, read, plain), code.mapperTarget(f.name()), once);

            Conversion managed = pointing(code, e, f, conversion(e, read, false, true));
            if (managed.skip) continue;
            String created = onlyOfANewRow(code, e, f);
            emitSetter(
                    code,
                    REV_BODY_EM,
                    f,
                    existing(code, e, f, keeping(code, e, f, read, managed)),
                    code.mapperTarget(f.name()),
                    created == null ? once : once == null ? created : created + " && " + once);
        }
    }

    /**
     * A value made anew from its DTO, or a list of them, takes from the one the row holds what the DTO does not carry: a
     * part the server sets, one the DTO leaves out. Any other conversion as it is.
     */
    private static Conversion keeping(SourceCode code, EntitySpec e, FieldSpec f, FieldSpec read, Conversion made) {
        if (carriesKeys(code, e, f)) {
            // The value itself: no answer has shown the key of a hidden row, and the request does not say it.
            return Conversion.of(
                    null,
                    String.format(
                            "%s.carried(%s, %s)",
                            HIDDEN_ROWS,
                            code.syntax().getter(code.mapperTarget(f.name()), f.name()),
                            made.func == null ? "e" : made.func));
        }
        if (code.compatible() || made.func == null || e.isEmbeddableType(e.getName())) return made;
        String kept = MaskedFields.keepUncarried(
                code.syntax(),
                code.syntax().getter("to", f.name()),
                made.func,
                f.coreItemType(),
                read.dslValue("dtype"));
        return kept == null ? made : Conversion.of(made.method, kept);
    }

    /**
     * The check of a value object a request brings to a row that takes it as a new one, each part it has to have
     * included. The check of an update asks for what is sent alone, as the rest of a row stays (BeanValidation).
     */
    private static String checkHeld(Syntax syntax, FieldSpec f) {
        return syntax.statement(String.format(
                "io.elasticore.springboot3.validation.BeanValidation.validateHeld(from, %s)",
                RuleText.quote(f.name())));
    }

    /** Whether a value object, or one inside it, has a part it cannot be without. */
    private static boolean hasRequiredPart(EntitySpec e, String type, int depth) {
        if (depth > 5 || !embeddable(e, type)) return false;
        if (!requiredParts(e, type).isEmpty()) return true;
        SourceCode own = e.ownMappingOf(type);
        if (own == null) return false;
        for (FieldSpec part : own.getEntity().allFields()) {
            if (!part.isList() && !part.isBaseType() && hasRequiredPart(e, part.typeName(), depth + 1)) return true;
        }
        return false;
    }

    /** The parts a value object cannot be without that a request sends; none where the run says nothing of the type. */
    private static java.util.List<FieldSpec> requiredParts(EntitySpec e, String type) {
        java.util.List<FieldSpec> out = new java.util.ArrayList<FieldSpec>();
        SourceCode own = e.ownMappingOf(type);
        if (own == null) return out;
        // The parts of a value the DTO holds as its own DTO follow the views: a create asks for what it reads.
        boolean whole = io.elasticore.base.model.pub.rules.verify.SpecFactory.valueObjectsInDto();
        for (FieldSpec part : own.getEntity().allFields()) {
            boolean required = part.required() || part.hasDsl("notblank");
            if (!required || part.hasDsl("primitive") || !own.takes(part.name(), false)) continue;
            if (whole || JsonViews.in(JsonViews.CREATE, own.getEntity(), part)) out.add(part);
        }
        return out;
    }

    /**
     * The condition of a field an update leaves as it is in the table (@updatable(false), JPA): written into a new row, and
     * not into one that is stored - the entity would say what the table does not, and the answer is made from it. Null for
     * any other field.
     */
    private static String onlyOfANewRow(SourceCode code, EntitySpec e, FieldSpec f) {
        if (code.compatible()
                || !"false".equals(f.dslValue("updatable"))
                || e.isEmbeddableType(e.getName())
                // Not read on a value object: its columns are written as its parts say (WordPlaces).
                || e.isEmbeddableType(f.coreItemType())
                || io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                || io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return null;
        return "(em == null || !em.contains(to))";
    }

    /**
     * An embedded value the DTO holds as a DTO the entity's field does not name - AddressDTO, which the 3.0 layered
     * DTO gives an Address without @dtype (issue 484): the DTO's field, so the value is written back through that
     * DTO, as a @dtype on the entity's field would have it. Any other field as it is.
     */
    private static FieldSpec heldAsDto(EntitySpec e, FieldSpec f) {
        String own = f.dslValue("dtype");
        if (f.isList() || (own != null && !own.isEmpty()) || !embeddable(e, f.typeName())) return f;
        for (FieldSpec d : e.dtoFields()) {
            if (!d.name().equals(f.name())) continue;
            String held = d.dslValue("dtype");
            return held != null && !held.isEmpty() && f.typeName().equals(d.typeName()) ? d : f;
        }
        return f;
    }

    /**
     * Whether the type is an @embeddable of any loaded domain. A DTO spec registers its own domain's alone, and a
     * value may be declared in another (common's Address in shop's Shipment).
     */
    static boolean embeddable(EntitySpec e, String typeName) {
        if (typeName == null) return false;
        if (e.isEmbeddableType(typeName)) return true;
        try {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.entity.Entity entity =
                    ctx == null ? null : ctx.findModelComponent(typeName, io.elasticore.base.model.entity.Entity.class);
            return entity != null && entity.getMetaInfo().hasMetaAnnotation("embeddable");
        } catch (RuntimeException notFound) {
            return false;
        }
    }

    private static final String HIDDEN_ROWS = "io.elasticore.springboot3.entity.HiddenRows";

    private static String relationType(EntitySpec e, String relation) {
        FieldSpec f = entityField(e, relation);
        return f == null ? null : f.coreItemType();
    }

    private static boolean isKeyOf(EntitySpec e, String relation, String field) {
        String type = relationType(e, relation);
        String key = e.pkFieldOf(type);
        return field.equals(key == null ? globalPkOf(type) : key) || isPartOfKeyOf(e, relation, field);
    }

    /** Whether the field is one of several that are the key of the row named. */
    private static boolean isPartOfKeyOf(EntitySpec e, String relation, String field) {
        java.util.List<FieldSpec> key = MembersByKey.keyFields(e, relationType(e, relation));
        if (key.size() < 2) return false;
        for (FieldSpec k : key) if (k.name().equals(field)) return true;
        return false;
    }

    /**
     * The mapper prefix ("" or "OtherMapper.") of an embedded value the 3.0 layered JPA code writes into the entity's
     * own instance, or null for any other field. The value goes through its embeddable's DTO - one @dtype names, or
     * the one the DTO holds it as (issue 484) - and the DTO's sub-values are written into the value the row holds,
     * so what a request leaves out (a skip-null update, a @writeonly part the response did not show) is kept. A
     * value object of DDD and hexagonal is immutable, and the 2.x-compatible output replaces it, as 2.x does.
     */
    private static String mergedInto(SourceCode code, EntitySpec e, FieldSpec f, FieldSpec read) {
        if (code.compatible() || e.valueObjectsInDto() || !"to".equals(code.mapperTarget(f.name()))) return null;
        if (f.isList() || !embeddable(e, f.typeName())) return null;
        String held = read.dslValue("dtype");
        if (held == null || held.isEmpty() || held.startsWith("List<")) return null;
        return e.isKnownDto(held) ? "" : foreignMapperOf(held, e);
    }

    /**
     * When the request sends the value, the row's value - made when it has none - takes its sub-values:
     * mapping(from.getAddr(), to.getAddr(), isSkipNull, c), with the EntityManager in its overload. One made here is a
     * new value: it is given its DTO's defaults, read as a create reads it (@view), and checked whole.
     */
    private static void emitMerge(
            SourceCode code,
            String block,
            FieldSpec f,
            FieldSpec read,
            String mapper,
            boolean checked,
            boolean withEntityManager) {
        Syntax syntax = code.syntax();
        String sent = syntax.getter("from", f.name());
        String held = syntax.getter("to", f.name());
        // A context of its own, at the depth of the row: the value is a part of it (MappingContext.forValue).
        String child = syntax == Syntax.KOTLIN ? "c?.forValue()?.getChild()" : "c!=null?c.forValue().getChild():null";
        String made = syntax.statement(syntax.setter("to", f.name(), syntax.newInstance(f.typeName(), "")));
        String readAsNew = JsonViews.readAsNew(read.dslValue("dtype"), sent);
        boolean defaults = DtoDefaults.hasCreateDefaults(read.dslValue("dtype"), f.typeName());
        code.line(block, "        if(c==null || c.fd(%s).checkEnable()){", RuleText.quote(f.name()))
                .line(block, "            if(%s != null){", sent);
        if (readAsNew == null && !defaults && !checked) {
            code.line(block, "                if(%s == null) %s", held, made);
        } else {
            code.line(block, "                if(%s == null){", held);
            if (readAsNew != null) code.line(block, "                    %s", syntax.statement(readAsNew));
            if (defaults) {
                String given = syntax == Syntax.KOTLIN ? sent + "!!" : sent;
                code.line(block, "                    %s", syntax.statement(mapper + "createDefaults(" + given + ")"));
            }
            if (checked) code.line(block, "                    %s", checkHeld(syntax, f));
            code.line(block, "                    %s", made).line(block, "                }");
        }
        code.line(
                        block,
                        "                %s",
                        syntax.statement(String.format(
                                "%smapping(%s, %s, isSkipNull, %s%s)",
                                mapper, sent, held, child, withEntityManager ? ", em" : "")))
                .line(block, "            }")
                .line(block, "        }");
    }

    /** The rule that says the value objects of the domain have no setters (DddValueObjectRules). */
    public static final String MADE_WHOLE = "ddd-mapper-value-object";

    /** Whether the entity is a value object without setters: made by its constructor, and written into by nobody. */
    static boolean madeWhole(SourceCode code, EntitySpec e) {
        return code.hasRule(MADE_WHOLE) && e.isEmbeddableType(e.getName());
    }

    /**
     * The key of a row in a field of the entity's own (@joinBy) names one that is there, or the one it has, as the key sent
     * for the reference does (attached). The domain rules ask the entity itself (DddReferenceRules).
     */
    private static Conversion existing(SourceCode code, EntitySpec e, FieldSpec f, Conversion made) {
        if (code.compatible() || made.func != null || SpecFactory.domainModel()) return made;
        String call = existing(code, e, f);
        return call == null ? made : Conversion.of(null, call);
    }

    private static String existing(SourceCode code, EntitySpec e, FieldSpec f) {
        FieldSpec to = HiddenReference.heldBy(e, f);
        if (to == null) return null;
        String missing = "reference." + e.getName() + "." + to.name();
        io.elasticore.base.model.pub.rules.ErrorCatalog.record(missing, to.coreItemType() + " {0} does not exist");
        return String.format(
                "%s.existing(em, %s, e, %s, %s, \"%s\")",
                HIDDEN_ROWS,
                code.syntax().javaClassLiteral(to.coreItemType()),
                code.mapperTarget(f.name()),
                RuleText.quote(f.name()),
                missing);
    }

    /** Whether the DTO holds the value object itself, and that may name a hidden row. */
    private static boolean carriesKeys(SourceCode code, EntitySpec e, FieldSpec f) {
        return !code.compatible()
                && !f.isList()
                && e.valueObjectsInDto()
                && embeddable(e, f.coreItemType())
                && !e.isEmbeddableType(e.getName())
                && HiddenReference.mayNameHidden(e, f.coreItemType(), true);
    }

    /**
     * The value made from its DTO, every field through the constructor that takes them all: in the order the class has
     * them, those it inherits last (DddValueObjectRules.values). What the DTO does not say - a field it leaves out, one
     * the server sets, a @default the request gives nothing for - is what an empty value has.
     */
    static void makeWhole(SourceCode code, String block, EntitySpec e, boolean withEntityManager) {
        Syntax syntax = code.syntax();
        java.util.Set<String> dtoNames = namesOf(e.dtoFields());
        java.util.List<FieldSpec> values = e.allFields();
        java.util.List<String> args = new java.util.ArrayList<String>();
        for (FieldSpec f : values) {
            String unsaid = syntax.getter("none", f.name());
            Conversion conv = (f.dslValue("ref") != null && !refIgnoredForOwnColumn(e, f, false))
                            || !dtoNames.contains(f.name())
                            || code.isSystemManaged(f.name())
                            || f.hasDsl("formula")
                            || ServiceAccessRules.nestedNotWritten(e, f)
                    ? Conversion.SKIP
                    : conversion(e, f, false, withEntityManager);
            if (conv.skip) {
                args.add(unsaid);
                continue;
            }
            String sent = syntax.getter("from", f.name());
            if (conv.func != null) {
                sent = String.format(
                        "java.util.Optional.ofNullable(%s).map(%s).orElse(null)", sent, syntax.lambda("e", conv.func));
            }
            String asked = String.format("c==null || c.fd(%s).checkEnable()", RuleText.quote(f.name()));
            if (f.dslValue("default") != null)
                asked = String.format("hasValue(%s) && (%s)", syntax.getter("from", f.name()), asked);
            args.add(String.format("%s ? %s : %s", asked, sent, unsaid));
        }
        code.line(block, "        // A value object has no setters: it is made whole.")
                .line(block, "        %s none = new %s();", e.getName(), e.getName())
                .line(block, "        %s to = new %s(", e.getName(), e.getName());
        for (int i = 0; i < args.size(); i++) {
            code.line(block, "            %s%s", args.get(i), i < args.size() - 1 ? "," : ");");
        }
        code.line(block, "        checkPermission(from, to);");
    }

    /**
     * One row the save goes on to - profile: Profile @OneToOne @cascade(ALL) - in the layered JPA code. The request
     * carries it as a DTO with a key, and made into an entity with that key, the save's merge wrote the row that has
     * it, whoever holds it. The domain rules write a member of the aggregate themselves (DddMapperRules).
     */
    private static boolean oneRowOf(SourceCode code, EntitySpec e, FieldSpec f) {
        if (code.compatible() || f.isList() || !f.hasDsl("onetoone") || f.hasDsl("forceupdate")) return false;
        if (!MembersByKey.savedThrough(f)
                || io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                || io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return false;
        return !MembersByKey.keyOf(e, f.coreItemType()).isEmpty();
    }

    /**
     * The key field of the DTO that points the relation at a row, or null: it points without writing the row. Not
     * where the DTO has the relation with its cascade: there the reverse pass leaves the key alone.
     */
    private static String pointsAtTheRow(EntitySpec e, FieldSpec f, String key) {
        if (hasCascade(e, f.name())) return null;
        // The other row holds the key of this relation: a key sent for it points at nothing (reverseRefPass).
        if (JpaEntityAnnotationRules.inverseOneToOne(e, f) != null) return null;
        for (FieldSpec d : e.dtoFields()) {
            String ref = d.dslValue("ref");
            if (readsTheKey(ref, key) && f.name().equals(refRelation(e, d, false))) return d.name();
        }
        return null;
    }

    /** Whether a @ref reads that key of the row it starts at: category.catId, and not category.parent.catId. */
    public static boolean readsTheKey(String ref, String key) {
        return ref != null
                && key != null
                && ref.trim().substring(ref.trim().indexOf('.') + 1).equals(key);
    }

    /**
     * The row held now is changed where it stands, and a holder without one gets a new row: the key in the nested DTO
     * chooses no other. Where the DTO also carries the relation's key (profileProfileId) and the request sends it, the
     * relation points at that row and the nested DTO writes nothing, as before (reverseRefPass).
     */
    private void emitOneRow(SourceCode code, String block, EntitySpec e, FieldSpec f, boolean withEntityManager) {
        Conversion made = conversion(e, f, false, withEntityManager);
        if (made.skip || made.func == null || !"toEntity".equals(made.method)) {
            if (!made.skip) emitSetter(code, block, f, made, code.mapperTarget(f.name()), null);
            return;
        }
        Syntax s = code.syntax();
        boolean kotlin = s == Syntax.KOTLIN;
        String row = f.coreItemType();
        java.util.List<FieldSpec> key = MembersByKey.keyOf(e, row);
        boolean given = MembersByKey.given(key);
        String sent = s.getter("from", f.name());
        String mapper = made.func.substring(0, made.func.indexOf("toEntity("));
        String more = withEntityManager ? ", c, em)" : ", c)";
        String points = pointsAtTheRow(e, f, key.get(0).name());

        code.line(block, "        if(c==null || c.fd(%s).checkEnable())", RuleText.quote(f.name()));
        code.line(
                block,
                "        if(hasValue(%s)%s){",
                sent,
                points == null ? "" : " && !hasValue(" + s.getter("from", points) + ")");
        code.line(block, "            // The row held now, or a new one: the key sent with it chooses no other.");
        code.line(
                        block,
                        "            %s",
                        kotlin
                                ? "var row = " + s.getter("to", f.name())
                                : row + " row = " + s.getter("to", f.name()) + ";")
                .line(block, "            %s", kotlin ? "val held = row != null" : "boolean held = row != null;");
        for (int i = 0; i < key.size(); i++) {
            String name = key.get(i).name();
            code.line(
                    block,
                    "            %s",
                    kotlin
                            ? String.format("val key%d = row?.%s", i, name)
                            : String.format(
                                    "%s key%d = held ? %s : null;",
                                    s.nullableType(key.get(i).typeName()), i, s.getter("row", name)));
        }
        FieldSpec carried = dtoFieldNamed(e, f.name());
        String newRow = JsonViews.newMember(JsonViews.carriedType((carried == null ? f : carried).raw()), sent);
        if (newRow != null)
            code.line(block, "            %s%s", kotlin ? "if (!held) " : "if(!held) ", s.statement(newRow));
        String into = String.format("%smapping(%s, row, isSkipNull%s", mapper, sent, more);
        String anew = String.format("%stoEntity(%s%s", mapper, sent, more);
        code.line(
                block,
                "            %s",
                kotlin
                        ? String.format("if (row != null) %s else row = %s", into, anew)
                        : String.format("if(held) %s; else row = %s;", into, anew));
        // toEntity answers none where the nesting ends (MappingContext).
        String some = kotlin ? "" : "if(row != null) ";
        for (int i = 0; i < key.size(); i++) {
            String set = kotlin
                    ? String.format("row?.%s = key%d", key.get(i).name(), i)
                    : s.setter("row", key.get(i).name(), "key" + i) + ";";
            code.line(block, "            %s%s", given ? (kotlin ? "if (held) " : "if(held) ") : some, set);
        }
        String back = f.dslProperty("onetoone", "mappedBy");
        if (back != null && !back.trim().isEmpty()) {
            code.line(
                    block,
                    "            %s",
                    kotlin ? "row?." + back.trim() + " = to" : some + s.setter("row", back.trim(), "to") + ";");
        }
        code.line(block, "            %s", s.statement(s.setter(code.mapperTarget(f.name()), f.name(), "row")))
                .line(block, "        }");
    }

    private void emitSetter(SourceCode code, String block, FieldSpec f, Conversion conv) {
        emitSetter(code, block, f, conv, "to");
    }

    private void emitSetter(SourceCode code, String block, FieldSpec f, Conversion conv, String target) {
        emitSetter(code, block, f, conv, target, null);
    }

    /** With a condition, the field is written only where it holds: while the target's value is null, say. */
    private void emitSetter(SourceCode code, String block, FieldSpec f, Conversion conv, String target, String onlyIf) {
        if (onlyIf != null) {
            code.line(block, "        if((c==null || c.fd(%s).checkEnable()) && %s)", RuleText.quote(f.name()), onlyIf);
        } else {
            code.line(block, "        if(c==null || c.fd(%s).checkEnable())", RuleText.quote(f.name()));
        }

        // @forceupdate assigns straight through instead of going via setVal,
        // so the value is written even when it is null. A converted field goes
        // through its mapper method on the way.
        //
        // 2.x opened that call and never closed it, emitting code that does
        // not compile; only base types, which need no call at all, reached it
        // in practice. The call is closed here.
        Syntax syntax = code.syntax();
        String read = syntax.getter("from", f.name());

        if (f.hasDsl("forceupdate") && (FWD_BODY.equals(block) || code.compatible() || forced(code.getEntity(), f))) {
            String value = conv.method == null ? read : String.format("%s(%s)", conv.method, read);
            // A value converted on the way (BaseTypeDtype), null staying null.
            if (conv.method == null && conv.func != null) {
                value = syntax == Syntax.KOTLIN
                        ? String.format("%s?.let(%s)", read, syntax.lambda("e", conv.func))
                        : String.format(
                                "java.util.Optional.ofNullable(%s).map(%s).orElse(null)",
                                read, syntax.lambda("e", conv.func));
            }
            code.line(block, "        %s", syntax.statement(syntax.setter(target, f.name(), value)));
            return;
        }

        String write = syntax.setterRef(target, f.name());
        if (conv.func != null) {
            code.line(block, "        %s", syntax.statement(String.format(
                    "setVal(%s, %s, isSkipNull, %s)", read, write,
                    syntax.lambda("e", conv.func))));
        } else {
            code.line(block, "        %s", syntax.statement(String.format(
                    "setVal(%s, %s, isSkipNull)", read, write)));
        }
    }

    /**
     * The @ref write-backs of the reverse direction, walking the DTO's fields.
     * They trail the method body because they depend on the relation object
     * the body has already assigned.
     */
    private void reverseRefPass(SourceCode code, EntitySpec e) {
        for (FieldSpec f : e.dtoFields()) {
            String ref = f.dslValue("ref");
            if (ref == null || !ref.contains(".")) continue;
            // The relation the path starts at; none - said by the forward pass, which copies the
            // field as its own column where the 3.0 code finds one.
            String relField = refRelation(e, f, code.compatible());
            if (relField == null) continue;
            if (SearchDtoBaseRules.flattensAReferenceById(e, f)) {
                doesNothing(e, f, "the relation is another aggregate's, held by its id field - send that id instead");
                continue;
            }
            if (code.isRefHidden(f.name())) continue;

            String[] path = ref.split("\\.");
            String childField = path[1];
            Syntax syntax = code.syntax();
            String relRead = syntax.getter("to", relField);

            // A cascading relation is written whole, so its parts are left alone. (Said once, when the model
            // was read: ForcedRefCheck.)
            if (hasCascade(e, relField)) continue;

            // The relation's ENTITY type: the entity's field list names it,
            // while the DTO's own list carries the relation as its DTO.
            String relType = null;
            FieldSpec relation = null;
            for (FieldSpec rel : e.allFields()) {
                if (rel.name().equals(relField)) {
                    relType = rel.typeName();
                    relation = rel;
                    break;
                }
            }
            // The side of a one-to-one the other row holds the key of (@OneToOne(mappedBy=...)): JPA
            // does not write it, so a key sent for it would be dropped on save. Not written in v3; the
            // 2.x output, which gives that side a column, still writes it.
            boolean inverseKey = !code.compatible()
                    && relation != null
                    && JpaEntityAnnotationRules.inverseOneToOne(e, relation) != null;
            if (relType == null) relType = e.typeOfField(relField);
            String pk = relType == null ? null : e.pkFieldOf(relType);
            if (pk == null) pk = globalPkOf(relType);

            // A relation joined read-only on another field's column is not
            // written through: its key belongs to that field. The plain pass
            // writes it when the DTO names it the same; otherwise it is
            // written here, to that field. (A @forceupdate here clears nothing in
            // any output, which ForcedRefCheck says once, for both generators.)
            String owningField = compatibleOrNull(code, readOnlyJoinOwner(e, relField));
            if (pk != null && pk.equals(childField) && owningField != null) {
                // Neither the relation nor the field it is joined on is a request's to set.
                if (code.isWrittenByRoot(relField) && code.isSystemManaged(owningField)) continue;
                if (!owningField.equals(f.name())) {
                    if (ofAnotherType(e, f, relField, relType, owningField)) continue;
                    String write = code.syntax().setterRef(code.mapperTarget(owningField), owningField);
                    FieldSpec owning = entityField(e, owningField);
                    String call = code.compatible() || SpecFactory.domainModel() || owning == null
                            ? null
                            : existing(code, e, owning);
                    // The row's own key says which row it is: by the relation's only where the row has none yet.
                    String unless = code.compatible() || owning == null || !owning.hasDslAny("id", "pk")
                            ? ""
                            : String.format(
                                    "if(%s == %s) ",
                                    code.syntax().getter("to", owningField), owning.hasDsl("primitive") ? "0" : "null");
                    for (String block : new String[]{REV_TAIL, REV_TAIL_EM}) {
                        code.line(
                                block,
                                "        " + unless + "%s",
                                code.syntax()
                                        .statement(String.format(
                                                "setVal(%s, %s, isSkipNull%s)",
                                                code.syntax().getter("from", f.name()),
                                                write,
                                                call == null || REV_TAIL.equals(block)
                                                        ? ""
                                                        : ", " + code.syntax().lambda("e", call))));
                    }
                }
            } else if (pk != null && pk.equals(childField)) {
                if (inverseKey) continue;
                if (closedByBehavior(code, relation)) continue;
                // A member held as the root's own is written through its DTO, and its key is never the request's:
                // it would hand the root another root's row, to be written next.
                if (code.isWrittenByRoot(relField)) continue;
                // An abstract entity cannot be made to hold the key: only a real proxy points at one.
                boolean noStub = !code.compatible() && abstractEntityNamed(e, relType);
                pkRefWriteBack(code, REV_TAIL, f, relField, childField, relType, false, noStub);
                pkRefWriteBack(code, REV_TAIL_EM, f, relField, childField, relType, true, noStub);
            } else if (!code.compatible()
                    && path.length == 2
                    && io.elasticore.base.model.pub.rules.verify.SpecFactory.keyFieldsOf(relType)
                            .contains(childField)) {
                // A part of a key of several fields says which row the relation points at, with the others; it is never
                // written into the row there is.
                if (inverseKey || code.isWrittenByRoot(relField) || closedByBehavior(code, relation)) continue;
                compositeWriteBack(code, e, f, relField, childField, relType);
            } else {
                // Not the relation's key, so this would edit the related row
                // rather than point at it. A rule may decline that; nothing
                // does unless one asks, so the default output is unchanged.
                if (code.isRefReadOnly(f.name())) continue;
                // One field of a key of several: over JPA the row keeps its key, and the build says that a
                // request cannot point at another. Sent back as it was read, it changes nothing.
                if (!code.compatible()
                        && isPartOfKeyOf(e, relField, childField)
                        && !io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                        && !io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) continue;

                if (!code.compatible() && (path.length > 2 || embeddable(e, relType))) {
                    writePart(code, e, f, relField, path);
                    continue;
                }

                String read = syntax.getter("from", f.name());
                String shown = code.compatible() || path.length != 2
                        ? ""
                        : MaskedFields.unlessShown(syntax, e, f, syntax.getter(relRead, childField), read);
                String kept = code.compatible() ? null : relatedKept.get(relField);
                String write = code.compatible() ? read : forTheField(e, f, syntax, read);
                for (String block : new String[]{REV_TAIL, REV_TAIL_EM}) {
                    code.line(
                                    block,
                                    "        if(%shasValue(%s) && hasValue(%s)%s)",
                                    kept == null ? "" : kept + " && ",
                                    read,
                                    relRead,
                                    shown)
                            .line(block, "            %s", syntax.statement(syntax.setter(relRead, childField, write)));
                }
            }
        }
        if (!code.compatible()) readTheRowJoinedNow(code, e);
        for (java.util.List<String> check : madeByParts.values()) {
            for (String line : check) code.line(REV_TAIL, "%s", line).line(REV_TAIL_EM, "%s", line);
        }
    }

    /** What is asked of each value object the parts of the DTO may make, by its path, once they are all written. */
    private final java.util.Map<String, java.util.List<String>> madeByParts =
            new java.util.LinkedHashMap<String, java.util.List<String>>();

    /**
     * A value made of the parts a request sends is stored with each part it has to have, or refused (400) as the value
     * sent whole is. Whether the row has none is kept before the first of its parts is written, and asked after the last.
     */
    private void checkWhatPartsMake(
            SourceCode code, EntitySpec e, String type, String path, String held, String missing, String there) {
        if (madeByParts.containsKey(path)) return;
        java.util.List<FieldSpec> required = requiredParts(e, type);
        if (required.isEmpty()) return;
        Syntax syntax = code.syntax();
        StringBuilder name = new StringBuilder("made");
        for (String step : path.split("\\.", -1)) name.append(RuleText.capital(step));
        for (String block : new String[] {REV_TAIL, REV_TAIL_EM}) {
            code.line(block, "        %s", syntax.localVar("boolean", name.toString(), missing));
        }
        java.util.List<String> lines = new java.util.ArrayList<String>();
        for (FieldSpec part : required) {
            String said = path + "." + part.name();
            for (FieldSpec d : e.dtoFields()) {
                if (said.equals(d.dslValue("ref"))) said = d.name();
            }
            lines.add(
                    String.format("        if(%s && %s && %s == null)", name, there, syntax.getter(held, part.name())));
            lines.add("            "
                    + syntax.statement("throw "
                            + syntax.newInstance(
                                    "io.elasticore.springboot3.validation.BadRequestException",
                                    String.format(
                                            "%s, %s, %s",
                                            RuleText.quote(PART_REQUIRED),
                                            RuleText.quote(IS_REQUIRED),
                                            RuleText.quote(said)))));
        }
        io.elasticore.base.model.pub.rules.ErrorCatalog.record(PART_REQUIRED, IS_REQUIRED);
        madeByParts.put(path, lines);
    }

    /** The code and the sentence of the refusal of a value object made without a part it has to have. */
    private static final String PART_REQUIRED = "value.part-required";

    private static final String IS_REQUIRED = "{0} is required";

    /**
     * A reference to a row whose key has several fields, written at the first of them: the DTO has to have every one.
     * All given, the row is looked up; none leaves the reference, and some are refused (References.named).
     */
    private void compositeWriteBack(
            SourceCode code, EntitySpec e, FieldSpec first, String relField, String childField, String relType) {
        java.util.List<String> keys = io.elasticore.base.model.pub.rules.verify.SpecFactory.keyFieldsOf(relType);
        String keyClass = io.elasticore.base.model.pub.rules.verify.SpecFactory.keyClassOf(relType);
        if (keyClass == null) return;
        Syntax syntax = code.syntax();
        java.util.List<String> parts = new java.util.ArrayList<String>();
        java.util.List<String> values = new java.util.ArrayList<String>();
        java.util.List<String> keyed = new java.util.ArrayList<String>();
        FieldSpec leading = null;
        for (String key : keys) {
            FieldSpec sent = null;
            for (FieldSpec f : e.dtoFields()) {
                String ref = f.dslValue("ref");
                if (sent == null
                        && ref != null
                        && ref.equals(first.dslValue("ref").replace("." + childField, "." + key))
                        && !code.isRefHidden(f.name())) sent = f;
            }
            if (sent == null) return;
            if (leading == null) leading = sent;
            parts.add(RuleText.quote(sent.name()));
            values.add(syntax.getter("from", sent.name()));
            parts.add(values.get(values.size() - 1));
            keyed.add(RuleText.quote(key));
            keyed.add(values.get(values.size() - 1));
        }
        if (!leading.name().equals(first.name())) return;

        String target = code.mapperTarget(relField);
        String asked = "io.elasticore.springboot3.mapper.References.named(" + RuleText.quote(relField) + ", "
                + String.join(", ", parts) + ")";
        // @updatable(false): written when the row has none, and kept after, as an identity is.
        for (FieldSpec rel : e.allFields()) {
            if (rel.name().equals(relField) && "false".equals(rel.dslValue("updatable")))
                asked += " && " + syntax.getter("to", relField) + " == null";
        }
        // As for a single key: a member changed where it stands keeps the row it names already.
        if (!e.aggregateRoot() && !"to".equals(target)) {
            StringBuilder same = new StringBuilder();
            String current = syntax.getter("to", relField);
            for (int i = 0; i < keys.size(); i++) {
                String named = syntax.getter(current, keys.get(i));
                same.append(i == 0 ? "" : " || ")
                        .append(
                                syntax == Syntax.KOTLIN
                                        ? named + " != " + values.get(i)
                                        : "!" + values.get(i) + ".equals(" + named + ")");
            }
            asked += syntax == Syntax.KOTLIN ? " && (" + same + ")" : " && (" + current + " == null || " + same + ")";
        }
        String row = String.format(
                "io.elasticore.springboot3.mapper.References.row(em, %s, %s, %s, %s)",
                syntax.javaClassLiteral(relType),
                syntax.newInstance(keyClass, String.join(", ", values)),
                RuleText.quote(e.getName() + "." + relField),
                String.join(", ", values));
        io.elasticore.base.model.pub.rules.ErrorCatalog.record(
                "reference." + e.getName() + "." + relField, relType + " {0} does not exist");
        boolean noStub = abstractEntityNamed(e, relType);
        FieldSpec to = entityField(e, relField);
        // The row it names already may be hidden by now, and is not looked up again.
        String other = HiddenReference.isLazyToHidden(e, to) || HiddenReference.keepsItsKey(e, to)
                ? String.format(
                        " && !%s.names(em, %s, %s, %s)",
                        HIDDEN_ROWS, target, RuleText.quote(relField), String.join(", ", keyed))
                : "";
        for (String block : new String[] {REV_TAIL, REV_TAIL_EM}) {
            boolean em = block.equals(REV_TAIL_EM);
            code.line(block, "        ")
                    .line(block, "        ")
                    .line(block, "        if(%s%s){", asked, em ? other : "");
            if (em) {
                code.line(block, "            if(em != null){")
                        .line(block, "                %s", syntax.statement(syntax.setter(target, relField, row)))
                        .line(block, "            }")
                        .line(block, "            else{");
            }
            String in = em ? "                " : "            ";
            if (noStub) {
                code.line(
                        block,
                        "%s%s",
                        in,
                        syntax.statement("throw "
                                + syntax.newInstance(
                                        "IllegalStateException",
                                        RuleText.quote(relField + " is the abstract entity " + relType
                                                + ": writing it needs an EntityManager"))));
            } else {
                code.line(block, "%s%s", in, syntax.localVar(relType, "t", syntax.newInstance(relType, "")));
                for (int i = 0; i < keys.size(); i++)
                    code.line(block, "%s%s", in, syntax.statement(syntax.setter("t", keys.get(i), values.get(i))));
                code.line(block, "%s%s", in, syntax.statement(syntax.setter(target, relField, "t")));
            }
            if (em) code.line(block, "            }");
            code.line(block, "        }");
        }
    }

    /**
     * A part of a value object the DTO holds under a name of its own (homeFee @ref(home.fee), pinTel @ref(box.pin.tel)),
     * written into the value - made where the row has none, as there is no row to look for. A value of a related row is
     * written with that row, over JPA, whose update writes every row it changed, and only when the relation points at
     * one. A part the value is made with (@updatable(false)) is written where it has none. Not written: what no request
     * writes of the value (WriteGuardRules), and a path through a second row, its own service's to change.
     */
    private void writePart(SourceCode code, EntitySpec e, FieldSpec f, String first, String[] path) {
        java.util.List<io.elasticore.base.model.entity.Entity> through = ServiceAccessRules.refThrough(e, f);
        if (through.size() != path.length - 1 || code.isSystemManaged(first)) return;
        boolean jpa = managedByJpa(e);
        for (int i = 0; i < through.size(); i++) {
            if (!through.get(i).getMetaInfo().hasMetaAnnotation("embeddable") && (i > 0 || !jpa)) return;
        }
        Syntax syntax = code.syntax();
        String sent = syntax.getter("from", f.name());
        String kept = relatedKept.get(first);
        String asked = String.format("%shasValue(%s)", kept == null ? "" : kept + " && ", sent);
        String holder = "to";
        // Each getter on the way, asked in turn: whether the last one has nothing, and whether it has something.
        java.util.List<String> missing = new java.util.ArrayList<String>();
        java.util.List<String> there = new java.util.ArrayList<String>();
        java.util.List<String> made = new java.util.ArrayList<String>();
        for (int i = 0; i < through.size(); i++) {
            String name = i == 0 ? first : path[i];
            String held = syntax.getter(holder, name);
            missing.add(held + " == null");
            there.add(held + " != null");
            if (through.get(i).getMetaInfo().hasMetaAnnotation("embeddable")) {
                String type = through.get(i).getIdentity().getName();
                StringBuilder at = new StringBuilder(first);
                for (int step = 1; step <= i; step++) at.append('.').append(path[step]);
                checkWhatPartsMake(
                        code, e, type, at.toString(), held, String.join(" || ", missing), String.join(" && ", there));
                String pkg = RuleText.componentPackage(type);
                String value =
                        syntax.newInstance(pkg == null || pkg.equals(e.pkg("entity")) ? type : pkg + "." + type, "");
                made.add(
                        String.format("if(%s == null) %s", held, syntax.statement(syntax.setter(holder, name, value))));
            } else {
                asked += String.format(" && hasValue(%s)", held);
            }
            holder = held;
        }
        String part = path[path.length - 1];
        String stored = syntax.getter(holder, part);
        String only = code.isRefOnce(f.name()) ? String.format(" && %s == null", stored) : "";
        only += MaskedFields.unlessShown(syntax, e, f, stored, sent);
        String write = syntax.statement(syntax.setter(holder, part, forTheField(e, f, syntax, sent)));
        for (String block : new String[] {REV_TAIL, REV_TAIL_EM}) {
            code.line(block, "        if(%s){", asked);
            for (String line : made) code.line(block, "            %s", line);
            code.line(block, "            %s%s", only.isEmpty() ? "" : "if(" + only.substring(4) + ") ", write)
                    .line(block, "        }");
        }
    }

    /**
     * A @ref onto the relation's primary key identifies a row rather than
     * editing one, so the reverse direction attaches a reference instead of
     * writing through. With an EntityManager at hand that is a real proxy.
     */
    private void pkRefWriteBack(
            SourceCode code,
            String block,
            FieldSpec f,
            String relField,
            String childField,
            String relType,
            boolean withEntityManager,
            boolean noStub) {
        Syntax syntax = code.syntax();
        String read = syntax.getter("from", f.name());
        String make = syntax.localVar(relType, "t", syntax.newInstance(relType, ""));
        String assign = syntax.statement(syntax.setter("t", childField, read));
        String target = code.mapperTarget(relField);
        String attach = syntax.statement(syntax.setter(target, relField, "t"));
        // A member with a behaviour class takes a relation when it is made; one that is changed where it stands
        // (MembersByKey) keeps it, and the row it names already is not one to refuse.
        String another = "";
        if (!code.getEntity().aggregateRoot() && !"to".equals(target)) {
            String current = syntax.getter("to", relField);
            String named = syntax.getter(current, childField);
            another = syntax == Syntax.KOTLIN
                    ? String.format(" && %s != %s", named, read)
                    : String.format(" && (%s == null || !%s.equals(%s))", current, read, named);
        }
        // Nothing to make a stub of, and leaving it unset would lose the relation without a word.
        String refuse = syntax.statement("throw "
                + syntax.newInstance(
                        "IllegalStateException",
                        "\"" + relField + " is the abstract entity " + relType
                                + ": writing it needs an EntityManager\""));

        String once = unset.containsKey(relField) ? unset.get(relField) + " && " : "";
        code.line(block, "        ")
                .line(block, "        ")
                .line(block, "        if(%shasValue(%s)%s){", once, read, another);

        if (withEntityManager) {
            code.line(block, "            if(em != null){")
                    .line(
                            block,
                            "                %s",
                            syntax.statement(syntax.setter(
                                    target, relField, attached(code, relField, childField, relType, read))))
                    .line(block, "            }")
                    .line(block, "            else{");
            if (noStub) {
                code.line(block, "                %s", refuse);
            } else {
                code.line(block, "                %s", make)
                        .line(block, "                %s", assign)
                        .line(block, "                %s", attach);
            }
            code.line(block, "            }");
        } else if (noStub) {
            code.line(block, "            %s", refuse);
        } else {
            code.line(block, "            %s", make)
                .line(block, "            %s", assign)
                .line(block, "            %s", attach);
        }
        code.line(block, "        }");
        // @forceupdate: no id takes the relation away - on a full update only, since a PATCH skips what it
        // does not send. As MapperSrcPublisher writes it.
        if (code.compatible() ? f.hasDsl("forceupdate") : forced(code.getEntity(), f)) {
            code.line(
                            block,
                            "        else if(%s!isSkipNull%s){",
                            once,
                            another.isEmpty() ? "" : " && !hasValue(" + read + ")")
                    .line(block, "            %s", syntax.statement(syntax.setter(target, relField, "null")));
            // A hidden row is taken away as well: the reference is none already, and its key goes.
            if (withEntityManager
                    && !code.compatible()
                    && HiddenReference.keepsItsKey(code.getEntity(), entityField(code.getEntity(), relField)))
                code.line(
                        block,
                        "            %s",
                        syntax.statement(
                                String.format("%s.none(em, %s, %s)", HIDDEN_ROWS, target, RuleText.quote(relField))));
            code.line(block, "        }");
        }
    }

    /** A proxy of the row the key names; where it may be a hidden one, the row, which has to be there. */
    private static String attached(SourceCode code, String relation, String key, String type, String read) {
        EntitySpec e = code.getEntity();
        String literal = code.syntax().javaClassLiteral(type);
        FieldSpec to = entityField(e, relation);
        if (code.compatible() || !(HiddenReference.isLazyToHidden(e, to) || HiddenReference.keepsItsKey(e, to)))
            return String.format("em.getReference(%s, %s)", literal, read);
        String missing = "reference." + e.getName() + "." + relation;
        io.elasticore.base.model.pub.rules.ErrorCatalog.record(missing, type + " {0} does not exist");
        return String.format(
                "%s.named(em, %s, %s, to, \"%s.%s\", \"%s\")", HIDDEN_ROWS, literal, read, relation, key, missing);
    }

    /**
     * The field of the entity a DTO field's dotted @ref path reads through, or
     * null when the path starts at none (issue 479). 2.x looks the first part
     * up among the entity's fields, exactly as written, and leaves the field
     * out of the mapper both ways when it finds none
     * (MapperSrcPublisher.makeModelRefMappingCode); the 2.x-compatible output
     * does the same. The 3.0 code also reads a first part written with a
     * capital letter, @ref(Customer.name), through the field it names once
     * lower-cased - the Java getter always did. A key field's @ref names the
     * entity its key refers to (AbstractDataModel), another reading: its path
     * is taken as written - as is any path of a spec that does not carry its
     * entity's fields, which has nothing to look it up in.
     */
    public static String refRelation(EntitySpec e, FieldSpec f, boolean compatible) {
        String ref = f.dslValue("ref");
        if (ref == null || ref.indexOf('.') < 0) return null;
        String first = firstPart(ref);
        if (!e.knowsEntityFields() || isKey(e, f) || entityField(e, first) != null) return first;
        if (compatible || first.isEmpty()) return null;
        String lower = decapitalized(first);
        return entityField(e, lower) != null ? lower : null;
    }

    /** Whether a DTO field's dotted @ref path starts at no field of the entity (refRelation). */
    public static boolean refStartsOutside(EntitySpec e, FieldSpec f, boolean compatible) {
        String ref = f.dslValue("ref");
        return ref != null && ref.indexOf('.') >= 0 && refRelation(e, f, compatible) == null;
    }

    /**
     * Whether the 3.0 code copies the field as the entity's own column of its
     * name, its @ref ignored: the path starts at no field of the entity, and
     * the entity holds the field - modelId: string! @ref(Model.id) on the
     * entity, copied into its DTO. Left out, every create through the API
     * failed on the column. The 2.x-compatible output leaves it out, as 2.x.
     */
    public static boolean refIgnoredForOwnColumn(EntitySpec e, FieldSpec f, boolean compatible) {
        return !compatible && refStartsOutside(e, f, false) && entityField(e, f.name()) != null;
    }

    /**
     * Says how the 3.0 code reads a dotted @ref path that does not start at a
     * field of the entity as written - nothing for one that does. Not in the
     * 2.x-compatible output, which is 2.x's: it left such a field out without
     * a word, and a model that built there must not meet a new DSL warning.
     */
    public static void sayRefStart(SourceCode code, EntitySpec e, FieldSpec f, String dtoName) {
        if (code.compatible()) return;
        String ref = f.dslValue("ref");
        if (ref == null || ref.indexOf('.') < 0) return;
        String first = firstPart(ref);
        String relation = refRelation(e, f, false);
        if (first.equals(relation)) return;
        String what;
        if (relation != null) {
            what = String.format("%s names no field of %s and is read as its field %s", first, e.getName(), relation);
        } else if (entityField(e, f.name()) != null) {
            what = String.format(
                    "%s is no relation of %s - the @ref is ignored and %s is copied as its own column",
                    first, e.getName(), f.name());
        } else {
            what = String.format("%s is no relation of %s, so the path reads nothing", first, e.getName());
        }
        // An entity's name: the relation to it is usually named the same, starting lower-case.
        String example = !first.isEmpty() && Character.isUpperCase(first.charAt(0))
                ? String.format(", as in %s%s", decapitalized(first), ref.substring(first.length()))
                : "";
        SourceCode.dslWarnOnce(String.format(
                "[%s] %s.%s @ref(%s): %s; a @ref path starts with a relation field%s",
                e.domainName(), dtoName, f.name(), ref, what, example));
    }

    /**
     * A @ref of one part, asked: Spot @ref(place), is no path: nothing is copied into the field or out of it, unless the
     * entity has one of the field's name. A search DTO's condition is another thing (MapperSpecRules).
     */
    private static void sayRefWithoutPath(SourceCode code, EntitySpec e, FieldSpec f) {
        String ref = f.dslValue("ref");
        if (code.compatible() || ref == null || ref.indexOf('.') >= 0) return;
        if (!e.knowsEntityFields() || entityField(e, f.name()) != null) return;
        FieldSpec named = entityField(e, ref.trim());
        String instead = named == null
                ? String.format("%s has no field %s", e.getName(), ref.trim())
                : String.format(
                        "call the field %s, as %s does - @json gives it another name in the JSON",
                        named.name(), e.getName());
        SourceCode.dslWarnOnce(String.format(
                "[%s] %s.%s @ref(%s) reads nothing and stores nothing: a @ref path goes on into a relation or a value"
                        + " object, as in @ref(customer.name); %s",
                e.domainName(), e.dtoClassName(), f.name(), ref, instead));
    }

    // The entity's field of that name - the entity's own fields only, as 2.x looks it up - or null.
    static FieldSpec entityField(EntitySpec e, String name) {
        for (FieldSpec own : e.allFields()) {
            if (own.name().equals(name)) return own;
        }
        return null;
    }

    // Whether the field, or the entity's field of its name, is a key.
    private static boolean isKey(EntitySpec e, FieldSpec f) {
        if (f.hasDslAny("id", "pk")) return true;
        FieldSpec own = entityField(e, f.name());
        return own != null && own.hasDslAny("id", "pk");
    }

    // What a @ref path names before its first dot - the whole path when it has none.
    private static String firstPart(String ref) {
        int dot = ref.indexOf('.');
        return dot < 0 ? ref : ref.substring(0, dot);
    }

    private static String decapitalized(String name) {
        return name.isEmpty() ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    /** A @ref with @forceupdate whose relation this mapper does not write: said, as it clears nothing. */
    private static void doesNothing(EntitySpec e, FieldSpec f, String why) {
        if (!f.hasDsl("forceupdate")) return;
        io.elasticore.base.model.pub.rules.ModelCheck.warn(String.format(
                "[%s] %s.%s @ref(%s) @forceupdate does nothing: %s",
                e.domainClassName(), e.dtoClassName(), f.name(), f.dslValue("ref"), why));
    }

    /**
     * The field whose column a relation is joined on read-only (@joinBy), or
     * null. The compatible output keeps writing the relation, as 2.x does.
     */
    private static String readOnlyJoinOwner(EntitySpec e, String relField) {
        for (FieldSpec rel : e.allFields()) {
            if (!rel.name().equals(relField)) continue;
            String owner = rel.dslValueAny("joinby", "joinfield");
            return owner == null || owner.isEmpty() ? null : owner;
        }
        return null;
    }

    /**
     * Whether the key the request sends for a relation is of another type than the field that holds it (noted: int beside
     * card: Card @joinBy(noted), whose key is a long). There is no value to write, and the call never compiled: said as a
     * failure, with both lines.
     */
    private static boolean ofAnotherType(
            EntitySpec e, FieldSpec sent, String relField, String relType, String owningField) {
        FieldSpec held = null;
        for (FieldSpec x : e.allFields()) {
            if (x.name().equals(owningField)) held = x;
        }
        if (held == null || boxed(held.typeName()).equals(boxed(sent.typeName()))) return false;
        String place = io.elasticore.base.model.loader.DslLocations.fieldPlace(e.domainName(), e.getName(), relField);
        io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                "[%s] %s.%s: %s holds the key of %s%s, and the key of %s is %s: write %s with the type of that key",
                e.domainName(),
                e.getName(),
                owningField,
                boxed(held.typeName()),
                relField,
                place == null ? "" : " (" + place + ")",
                relType,
                boxed(sent.typeName()),
                owningField));
        return true;
    }

    static String boxed(String type) {
        String simple = RuleText.simpleName(type);
        switch (simple) {
            case "int":
                return "Integer";
            case "long":
                return "Long";
            case "short":
                return "Short";
            case "char":
                return "Character";
            default:
                return simple.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + simple.substring(1);
        }
    }

    /**
     * A relation changed through the behaviour class alone (@behavior): its setter is closed to the mapper. One closed
     * for the row it points at, which others may not write, is still pointed at by its key.
     */
    private static boolean closedByBehavior(SourceCode code, FieldSpec relation) {
        return !code.compatible()
                && relation != null
                && relation.hasDsl("behavior")
                && code.isSystemManaged(relation.name());
    }

    private static String compatibleOrNull(SourceCode code, String value) {
        return code.compatible() ? null : value;
    }

    static boolean hasCascade(EntitySpec e, String fieldName) {
        for (FieldSpec f : e.ownFields()) {
            if (f.name().equals(fieldName)) return f.hasDsl("cascade");
        }
        for (FieldSpec f : e.allFields()) {
            if (f.name().equals(fieldName)) return f.hasDsl("cascade");
        }
        return false;
    }

    // ------------------------------------------------------------------
    // per-element conversion
    // ------------------------------------------------------------------

    /**
     * Outcome of resolving a field: skipped, plain, or converted.
     *
     * A converted field keeps both the mapper method's name and the call the
     * per-element lambda makes, because the two assignment forms need
     * different things: setVal passes the element and the context, while a
     * straight assignment passes the value alone.
     */
    private static final class Conversion {
        final boolean skip;
        final String method;
        final String func;

        private Conversion(boolean skip, String method, String func) {
            this.skip = skip;
            this.method = method;
            this.func = func;
        }

        static final Conversion SKIP = new Conversion(true, null, null);
        static final Conversion PLAIN = new Conversion(false, null, null);

        static Conversion of(String method, String func) {
            return new Conversion(false, method, func);
        }
    }

    /**
     * Decides how one field crosses the boundary. A base type copies straight
     * across; a type backed by a DTO goes through that DTO's mapper method;
     * an enum copies straight across as well; anything else has no mapping and
     * drops out of the method entirely.
     */
    private static Conversion conversion(EntitySpec e, FieldSpec f, boolean toDto, boolean withEntityManager) {
        if (f.isBaseType()) {
            // A @dtype of another base type the 3.0 code honours is converted, both ways (BaseTypeDtype). The DTO's
            // field says it: the way back walks the entity's fields, which may not carry the DTO's @dtype.
            String value = BaseTypeDtype.conversion(ctx(e), toDto ? f : dtoFieldNamed(e, f.name()), toDto);
            return value == null ? content(e, f) : Conversion.of(null, value);
        }

        // @dtype names the DTO-side type explicitly and may itself be a list.
        String declared = f.dslValue("dtype");
        boolean isList;
        String checkType;
        if (declared != null && !declared.isEmpty()) {
            isList = declared.startsWith("List<");
            checkType = isList ? typeParameterOf(declared) : declared;
        } else {
            isList = f.isList();
            checkType = isList ? f.coreItemType() : f.typeName();
        }

        // A nested DTO of an abstract entity cannot be made back into one.
        if (!toDto && !ctx(e).compatible() && e.isKnownAbstractEntity(e.dtoTemplateEntity(checkType))) {
            return Conversion.SKIP;
        }
        String mapper = e.isKnownDto(checkType) ? "" : foreignMapperOf(checkType, e);
        if (e.isKnownDto(checkType) || mapper != null) {
            if (mapper == null) mapper = "";
            if (isList) {
                // A list of entity-backed DTOs is not written back: the owning
                // side of the relation manages it. Values have no other side: the row holds them (the 3.0 code).
                String listed = e.dtoTemplateEntity(checkType);
                if (!toDto && mapper.isEmpty() && !listed.isEmpty() && (ctx(e).compatible() || !embeddable(e, listed)))
                    return Conversion.SKIP;
                boolean values = !toDto && !ctx(e).compatible() && embeddable(e, listed);
                String method = String.format("to%sList", values ? listed : checkType);
                String made = String.format("%s%s(e,c%s)", mapper, method, withEntityManager ? ",em" : "");
                return Conversion.of(
                        method, values && ctx(e).syntax() == Syntax.KOTLIN ? made + "?.toMutableList()" : made);
            }
            String method = toDto ? "toDTO" : "toEntity";
            // A value lies in the columns of its row, and takes no level of the nesting a row does (MappingContext).
            boolean value = !ctx(e).compatible()
                    && (embeddable(e, f.typeName()) || embeddable(e, e.dtoTemplateEntity(checkType)));
            String c = !value ? "c" : ctx(e).syntax() == Syntax.KOTLIN ? "c?.forValue()" : "c!=null?c.forValue():null";
            if (toDto && !ctx(e).compatible() && HiddenReference.isLazyToHidden(e, entityField(e, f.name()))) {
                return Conversion.of(
                        method,
                        String.format(
                                "%s.ifShown(e, %s)",
                                HIDDEN_ROWS, ctx(e).syntax().lambda("r", mapper + "toDTO(r,c)")));
            }
            return Conversion.of(
                    method,
                    toDto
                            ? String.format("%stoDTO(e,%s)", mapper, c)
                            : (withEntityManager
                                    ? String.format("%stoEntity(e,%s,em)", mapper, c)
                                    : String.format("%stoEntity(e,%s)", mapper, c)));
        }

        // An enum needs no conversion; anything else has no mapper to call.
        // 2.x resolves the type through the global context, so an enum
        // inherited from another domain's base entity still passes through.
        if (e.isKnownEnum(checkType) || isGlobalEnum(checkType)) return isList ? listOf(e) : Conversion.PLAIN;
        // A value object is immutable and has no identity: the same instance
        // can sit on both sides, and replacing it is how it changes. v3 and
        // Kotlin carry it in the DTO; 2.x does not, and its output stays as is.
        // The lists and arrays in one are no less the row's own for that.
        if (!isList && e.valueObjectsInDto() && embeddable(e, checkType) && !ctx(e).compatible()) {
            // One whose row is hidden would look for it while the answer is written, and find none.
            boolean shown = toDto && HiddenReference.mayNameHidden(e, checkType, false);
            if (!shown && !holdsContent(e, checkType)) return Conversion.PLAIN;
            String copy = copyOf(e, checkType, COPIES + ".of(e");
            return Conversion.of(null, shown ? copyOf(e, checkType, HIDDEN_ROWS + ".shown(" + copy) : copy);
        }
        // A list of values, List<String>, is a value on both sides. 2.x copies none, and neither did the 3.0 code:
        // what a request sent of one was stored nowhere.
        if (isList && !ctx(e).compatible() && sameListOfValues(e, f.name())) return listOf(e);
        return Conversion.SKIP;
    }

    private static final String COPIES = "io.elasticore.springboot3.mapper.Copies";

    /**
     * A list of values, as a new one: the entity's is Hibernate's own, which is read when the answer is written - after
     * the transaction, unless spring.jpa.open-in-view holds it open - and the request's stays the request's.
     */
    private static Conversion listOf(EntitySpec e) {
        if (ctx(e).compatible()) return Conversion.PLAIN;
        return Conversion.of(
                null, ctx(e).syntax() == Syntax.KOTLIN ? "e.toMutableList()" : "new java.util.ArrayList<>(e)");
    }

    /** The same of an array, the bytes of a file among them; any other value of a base type cannot change. */
    private static Conversion content(EntitySpec e, FieldSpec f) {
        if (ctx(e).compatible() || !isArray(f)) return Conversion.PLAIN;
        return Conversion.of(null, ctx(e).syntax() == Syntax.KOTLIN ? "e.copyOf()" : "e.clone()");
    }

    private static boolean isArray(FieldSpec f) {
        return f.isBaseType() && f.typeName().endsWith("[]");
    }

    /** The value again, with its lists and arrays, and those of the values in it that hold some, named by their paths. */
    private static String copyOf(EntitySpec e, String type, String call) {
        java.util.Set<String> paths = new java.util.TreeSet<String>();
        valuesWithContent(e, type, "", paths, 0);
        StringBuilder out = new StringBuilder(call);
        for (String path : paths) out.append(", ").append(RuleText.quote(path));
        return out.append(')').toString();
    }

    private static void valuesWithContent(
            EntitySpec e, String type, String at, java.util.Set<String> paths, int depth) {
        for (io.elasticore.base.model.pub.rules.ValuePart part : e.allValueParts(type)) {
            if (!isContent(part.in(e))) continue;
            StringBuilder path = new StringBuilder(at);
            for (FieldSpec inside : part.throughIn(e)) {
                paths.add(path.append(inside.name()).toString());
                path.append('.');
            }
            // The entries of a list, where they hold some themselves.
            String entry = part.in(e).coreItemType();
            if (depth > 5 || !part.in(e).isList() || !embeddable(e, entry) || !holdsContent(e, entry)) continue;
            paths.add(at + part.path);
            valuesWithContent(e, entry, at + part.path + ".", paths, depth + 1);
        }
    }

    /**
     * A reference that is read when it is asked for: one that says so, or that the value takes over from an @abstract
     * class, whose references to other aggregates are lazy (DddReferenceRules) - the value's own are read with the row.
     */
    private static boolean isLazyReference(FieldSpec f) {
        return !f.isBaseType()
                && f.isEntityRef()
                && !f.entity().isEmbeddableType(f.coreItemType())
                && (f.declaringAbstract() || "lazy".equalsIgnoreCase(f.dslValue("fetch")));
    }

    /** Whether a value object, or one in it, holds a list or an array, or a reference not read yet. */
    private static boolean holdsContent(EntitySpec e, String type) {
        for (io.elasticore.base.model.pub.rules.ValuePart part : e.allValueParts(type)) {
            if (isContent(part.in(e))) return true;
        }
        return false;
    }

    private static boolean isContent(FieldSpec f) {
        return f.isList()
                || isLazyReference(f)
                || isArray(f)
                || f.typeName().startsWith("Set<")
                || f.typeName().startsWith("Map<");
    }

    /** Whether the entity and its DTO both hold a list of the same values under the name. */
    private static boolean sameListOfValues(EntitySpec e, String name) {
        FieldSpec sent = dtoFieldNamed(e, name);
        if (sent == null || !sent.isList() || !sent.isBaseItemType()) return false;
        for (FieldSpec f : e.allFields()) {
            if (f.name().equals(name)) return f.isList() && sent.typeName().equals(f.typeName());
        }
        return false;
    }

    /**
     * Whether a field that comes without a value takes the stored one away (@forceupdate). Not one an update does not
     * read (@view): it comes without a value whatever the request says.
     */
    public static boolean forced(EntitySpec e, FieldSpec f) {
        if (!f.hasDsl("forceupdate")) return false;
        FieldSpec sent = dtoFieldNamed(e, f.name());
        return JsonViews.in(JsonViews.UPDATE, e, sent == null ? f : sent);
    }

    /** The DTO's field of that name, or null. */
    private static FieldSpec dtoFieldNamed(EntitySpec e, String name) {
        for (FieldSpec d : e.dtoFields()) {
            if (d.name().equals(name)) return d;
        }
        return null;
    }

    /**
     * The "OtherMapper." prefix a cross-domain DTO maps through, "" for a
     * same-domain one the spec somehow missed, or null when the type is no
     * DTO at all. Mirrors 2.x getMapperName.
     */
    private static String foreignMapperOf(String typeName, EntitySpec e) {
        if (typeName == null) return null;
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.DataModelComponent dto = ctx == null ? null : ctx.findModelComponent(typeName);
            if (!(dto instanceof io.elasticore.base.model.dto.DataTransfer)) return null;
            String domainId = dto.getIdentity().getDomainId();
            if (domainId == null || domainId.equals(e.domainName())) return "";
            return String.format("%sMapper.", RuleText.capital(domainId));
        } catch (Throwable t) {
            return null;
        }
    }

    /** Whether the loaded context knows the type as an enumeration. */
    private static boolean isGlobalEnum(String typeName) {
        if (typeName == null) return false;
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            return ctx != null && ctx.findModelComponent(typeName,
                    io.elasticore.base.model.enums.EnumModel.class) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The primary key field of an entity, resolved globally as 2.x does. */
    /** Whether a relation's type is an abstract entity, of this domain or, through the context, of another. */
    private static boolean abstractEntityNamed(EntitySpec e, String entityName) {
        if (entityName == null) return false;
        if (e.isKnownAbstractEntity(entityName)) return true;
        try {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.entity.Entity entity = ctx == null
                    ? null
                    : ctx.findModelComponent(entityName, io.elasticore.base.model.entity.Entity.class);
            return entity != null
                    && "entity"
                            .equalsIgnoreCase(
                                    String.valueOf(entity.getMetaInfo().getMetaAnnotationValue("abstract"))
                                            .trim());
        } catch (RuntimeException notFound) {
            return false;
        }
    }

    static String globalPkOf(String entityName) {
        if (entityName == null) return null;
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.entity.Entity entity = ctx == null ? null
                    : ctx.findModelComponent(entityName, io.elasticore.base.model.entity.Entity.class);
            if (entity == null || entity.getPkField() == null) return null;
            return entity.getPkField().getName();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String typeParameterOf(String listType) {
        int s = listType.indexOf('<');
        int t = listType.lastIndexOf('>');
        return (s < 0 || t < s) ? listType : listType.substring(s + 1, t).trim();
    }

    private static final String REV_TAIL_PK = "mapper-rev-tail-pk";
    private static final String REV_TAIL_PK_EM = "mapper-rev-tail-pk-em";

    // ------------------------------------------------------------------
    // assembly - build the two sections after all field rules ran
    // ------------------------------------------------------------------

}
