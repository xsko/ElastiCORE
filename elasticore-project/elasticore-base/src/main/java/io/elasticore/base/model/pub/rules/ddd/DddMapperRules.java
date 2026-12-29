package io.elasticore.base.model.pub.rules.ddd;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.base.RuleText;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.base.DtoDefaults;
import io.elasticore.base.model.pub.rules.base.JsonViews;
import io.elasticore.base.model.pub.rules.base.MapperBaseRules;
import io.elasticore.base.model.pub.rules.base.MembersByKey;
import io.elasticore.base.model.pub.rules.base.ServiceAccessRules;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The boundary, kept where it is easiest to lose: the mapper.
 *
 * {@link DddReferenceRules} makes a reference to another aggregate lazy, and
 * the entity it writes says so in a comment. The mapper then contradicts it.
 * A DTO field declared "@ref(customer.firstName)" is read from the related
 * entity going out and assigned back coming in, so saving an Order edits a
 * Customer - the exact transaction an aggregate exists to prevent, written by
 * the same generator that had just promised otherwise.
 *
 * Reading is fine and stays: showing the customer's name on an order is what
 * a view is for. Only the way back is declined.
 *
 * Assigning the relation is also fine and also stays. Where the ref names the
 * related entity's key, the mapper points the reference at that row instead of
 * editing one - reference by identity, which is the form this boundary wants.
 * That branch is untouched; this rule only reaches the one that writes.
 *
 * Runs before the mapper's own rules at 20, because what it states is read
 * while they emit.
 */
public class DddMapperRules implements CodeRules {

    @Rule(value = "ddd-mapper-ref", target = "mapper", order = 10)
    void refsAcrossBoundaryAreReadOnly(EntitySpec e) {
        SourceCode c = ctx(e);

        // A single member is written by membersArriveWithTheirRoot instead:
        // the base mapper would build a new one on every update and leave the
        // row it replaced behind.
        // One the root only points at - a line of its own list it names once more - is pointed at by its key: written
        // through the reference, a request could first point it at another root's member and then change that one.
        for (FieldSpec f : e.ownFields()) {
            String[] member = memberNamed(e, f);
            if (member != null && (owns(e, f.name(), member[1]) || heldByRoot(e, member[1]))) c.systemManaged(f.name());
        }

        for (FieldSpec f : e.dtoFields()) {
            String ref = f.dslValue("ref");
            if (ref == null || ref.indexOf('.') < 0) continue;

            // The relation as the mapper reads it - a capital first letter names the field it does once
            // lower-cased (issue 479); a path through no field of the entity writes nothing back.
            String relation = MapperBaseRules.refRelation(e, f, false);
            if (relation != null && (leavesAggregate(e, relation) || pointsWithinAggregate(e, relation))) {
                c.refReadOnly(f.name());
            }
        }
    }

    /**
     * Whether the relation points at an entity of the aggregate it does not hold: a member's way back to its root or
     * holder, a second reference to a member of a list. A line's DTO that shows the order's memo is no way to write
     * it - least of all beside the order's id, which would choose whose.
     */
    public static boolean pointsWithinAggregate(EntitySpec e, String relation) {
        for (FieldSpec f : e.allFields()) {
            if (!f.name().equals(relation) || f.isList() || f.isBaseType()) continue;
            String type = f.coreItemType();
            return e.isKnownEntity(type) && e.sameAggregate(type) && !owns(e, relation, type);
        }
        return false;
    }

    /**
     * The way into the aggregate that the boundary took away.
     *
     * The base mapper does not write a collection of entity-backed DTOs back,
     * and says why: the owning side of the relation manages it. That is right
     * for the model it was written for, where a member has an endpoint of its
     * own and is posted to it.
     *
     * These rules removed that endpoint. The reasoning still holds and the
     * premise no longer does, so the root has to accept its members with
     * itself or they cannot be sent at all - which is what the sample found:
     * an order was created and its lines silently dropped.
     *
     * Runs after the mapper has written the body it appends to.
     *
     * Java only, because what it calls is: the root's replaceX() comes from
     * {@link DddCollectionRules}, which states there why it has no Kotlin
     * form yet. Writing this half without that one would emit a call to a
     * method nothing generated - and in Java syntax, into a Kotlin mapper.
     */
    @Rule(value = "ddd-mapper-members", target = "mapper", order = 30)
    void membersArriveWithTheirRoot(EntitySpec e) {
        SourceCode c = ctx(e);
        io.elasticore.base.model.pub.rules.Syntax syntax = c.syntax();
        if (syntax != io.elasticore.base.model.pub.rules.Syntax.JAVA
                && syntax != io.elasticore.base.model.pub.rules.Syntax.KOTLIN) {
            return;
        }

        java.util.Set<String> written = new java.util.HashSet<String>();

        for (FieldSpec f : e.ownFields()) {
            if (!f.isList() || !written.add(f.name())) continue;
            String[] member = listMember(e, f);
            // One the DTO leaves out for its own @access (access-dto-nested) is not there to read.
            if (member == null || !ServiceAccessRules.nestedIsVisible(e, f)) continue;
            writeMembers(c, f, member[0], member[1], MapperBaseRules.REV_BODY, false);
            writeMembers(c, f, member[0], member[1], MapperBaseRules.REV_BODY_EM, true);
            // A list given when the root is made is written by no update.
            if ("to".equals(c.mapperTarget(f.name()))) MembersByKey.sayUnmatched(e, f, member[0], member[1]);
        }

        for (FieldSpec f : e.ownFields()) {
            String[] member = singleMember(e, f);
            if (member == null || !written.add(f.name())) continue;
            if (!ServiceAccessRules.nestedIsVisible(e, f)) continue;
            writeMember(c, f, member[0], member[1], MapperBaseRules.REV_BODY, false);
            writeMember(c, f, member[0], member[1], MapperBaseRules.REV_BODY_EM, true);
        }
    }

    /** The field a reference inside the aggregate is joined on, where nobody can say whether the row is this root's. */
    @Rule(value = "ddd-mapper-member-join-fields", target = "mapper", order = 12)
    void joinFieldsNobodyCanAsk(EntitySpec e) {
        MembersByKey.keysNobodyCanAsk(ctx(e), e, heldAsOne(e));
    }

    /**
     * A second reference to a member of one of the root's lists - the answer a question accepts - names one of that
     * list's by its key. Any other key is a row that is not there (404), another root's member among them. Before
     * the mapper's own rules (20), which would point at whatever the key says, and after the lists are written (30).
     */
    @Rule(value = "ddd-mapper-member-pointed-marks", target = "mapper", order = 6)
    void markWhatTheRootPointsAt(EntitySpec e) {
        for (FieldSpec f : e.dtoFields()) {
            String relation = pointedAt(e, f);
            if (relation != null) ctx(e).writtenByRoot(relation);
        }
    }

    @Rule(value = "ddd-mapper-member-pointed", target = "mapper", order = 32)
    void theRootPointsAtItsOwnMembers(EntitySpec e) {
        SourceCode c = ctx(e);
        Syntax s = c.syntax();
        if (s != Syntax.JAVA && s != Syntax.KOTLIN) return;
        for (String[] reference : e.memberReferences()) {
            // Joined on a field of the root's own (bestNo), that field is what a request sends.
            if (reference[4] == null || memberPointedAt(e, reference[1]) == null) continue;
            MembersByKey.ownReferenceOfTheRoot(
                    c, e, heldAsOne(e), reference, MapperBaseRules.REV_TAIL, MapperBaseRules.REV_TAIL_EM);
        }
        for (FieldSpec f : e.dtoFields()) {
            String relation = pointedAt(e, f);
            if (relation == null) continue;
            String member = memberPointedAt(e, relation);
            // The server's to set (@readonly), as what a member refers to.
            if (serverSet(e, relation)) continue;
            String sent = s.getter("from", f.name());
            String target = c.mapperTarget(relation);
            String own = String.format(
                    "io.elasticore.springboot3.entity.MemberMatch.own(%s, %s, %s, %s, %s)",
                    MembersByKey.heldBy(c, e, heldAsOne(e), member),
                    s.lambda("m", s.getter("m", e.keyFieldOf(member))),
                    sent,
                    RuleText.quote(DddReferenceRules.missingCode(e, relation)),
                    RuleText.quote(member));
            DddReferenceRules.recordMissing(e, relation, member);
            for (String block : new String[] {MapperBaseRules.REV_TAIL, MapperBaseRules.REV_TAIL_EM}) {
                c.line(block, "        if(hasValue(%s))", sent)
                        .line(block, "            %s", s.statement(s.setter(target, relation, own)));
                if (MapperBaseRules.forced(e, f)) {
                    c.line(block, "        else if(!isSkipNull)")
                            .line(block, "            %s", s.statement(s.setter(target, relation, "null")));
                }
            }
        }
    }

    private static boolean serverSet(EntitySpec e, String relation) {
        for (FieldSpec f : e.allFields()) {
            if (f.name().equals(relation)) return io.elasticore.base.model.pub.rules.base.WriteGuardRules.serverSet(f);
        }
        return false;
    }

    /** The relation a DTO's key field points at one of the root's listed members through, or null for any other. */
    private static String pointedAt(EntitySpec e, FieldSpec f) {
        String relation = MapperBaseRules.refRelation(e, f, false);
        String member = memberPointedAt(e, relation);
        if (member == null) return null;
        String key = e.keyFieldOf(member);
        return MapperBaseRules.readsTheKey(f.dslValue("ref"), key) ? relation : null;
    }

    /** The listed member a to-one relation of the root names once more - the best of its lines - or null for any other. */
    static String memberPointedAt(EntitySpec e, String relation) {
        if (relation == null || !pointsWithinAggregate(e, relation)) return null;
        for (FieldSpec f : e.allFields()) {
            if (!f.name().equals(relation)) continue;
            String member = f.coreItemType();
            return heldByRoot(e, member) && e.isListedMember(member) ? member : null;
        }
        return null;
    }

    /** What the members refer to within the aggregate, after the lists (30) and the root's own references (32). */
    @Rule(value = "ddd-mapper-member-references", target = "mapper", order = 33)
    void membersPointAtTheRootsOwnMembers(EntitySpec e) {
        SourceCode c = ctx(e);
        if (!e.aggregateRoot() || (c.syntax() != Syntax.JAVA && c.syntax() != Syntax.KOTLIN)) return;
        MembersByKey.ownReferences(c, e, heldAsOne(e), MapperBaseRules.REV_TAIL, MapperBaseRules.REV_TAIL_EM);
    }

    /** The to-one relations of an aggregate (holder.relation) whose member is written with the row that holds it (owns). */
    private static java.util.Set<String> heldAsOne(EntitySpec e) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        boolean rootsAlone = io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e);
        for (String[] one : e.memberReferences()) {
            boolean root = one[0].equals(e.ownAggregate());
            boolean held = "cascade".equals(one[3])
                    || (root && one[5] != null)
                    || ((root || (!rootsAlone && (one[5] != null || !rootHoldsOne(e, one[2]))))
                            && !e.isListedMember(one[2])
                            && !e.holdsMember(one[2], one[0]));
            if (held) out.add(one[0] + "." + one[1]);
        }
        return out;
    }

    /**
     * What arrives with the root is validated with it.
     *
     * The mapper writes these members into the aggregate, so their own
     * constraints - a line's @min(1) qty - are the request's to meet. Bean
     * Validation stops at a nested object unless told to cascade, and without
     * it a line with qty 0 was stored under a DSL that said it could not be.
     */
    @Rule(value = "ddd-dto-members-valid", target = "dto", order = 22)
    void membersAreValidatedWithTheirRoot(EntitySpec e, FieldSpec f) {
        String memberDto = f.coreItemType();
        if (memberDto == null) return;
        String memberEntity;
        if (!memberDto.endsWith("DTO") && e.isKnownEntity(memberDto) && f.dslValue("dtype") != null) {
            // Taken from the template entity: the type names the member itself.
            memberEntity = memberDto;
        } else {
            if (!memberDto.endsWith("DTO")) return;
            memberEntity = e.dtoTemplateEntity(memberDto);
        }
        if (memberEntity == null || memberEntity.isEmpty()) return;
        if (!e.knowsAggregateOf(memberEntity) || !e.sameAggregate(memberEntity)) return;
        if (!e.getName().equals(e.aggregateOf(memberEntity))) return;
        ctx(e).field(f).ensure(io.elasticore.base.model.pub.rules.AnnoCode.of("jakarta.validation.Valid"));
    }

    /** Before the DTO's fields are written (10): the key of a member is one a request sends. */
    @Rule(value = "ddd-dto-member-key", target = "dto", order = 2)
    void aMembersKeyIsSent(EntitySpec e) {
        ctx(e).matchesMembers();
    }

    /**
     * The lists whose entries an update matches with the members by their key, a member's own list too: such an entry
     * is checked for what it sends. Not a list the root takes only when it is made.
     */
    @Rule(value = "ddd-dto-members-by-key", target = "dto", order = 23)
    void entriesAreCheckedForWhatTheySend(EntitySpec e, FieldSpec f) {
        SourceCode c = ctx(e);
        if (c.syntax() != Syntax.JAVA && c.syntax() != Syntax.KOTLIN) return;
        if (!f.isList() || listMember(e, f) == null) return;
        for (FieldSpec own : e.allFields()) {
            if (own.name().equals(f.name()) && DddBehaviorRules.sealed(e, own)) return;
        }
        MembersByKey.mark(c, f);
    }

    /**
     * {member DTO, member entity} of a collection of this aggregate's
     * members, which membersArriveWithTheirRoot writes; null for any other.
     */
    public static String[] listMember(EntitySpec e, FieldSpec f) {
        String[] member = listedEntity(e, f);
        if (member == null || !e.sameAggregate(member[1])) return null;
        return member;
    }

    /**
     * {member DTO, member entity} of a collection of entity-backed DTOs,
     * whatever aggregate the entity is in; null for any other field.
     */
    public static String[] listedEntity(EntitySpec e, FieldSpec f) {
        // This spec views a DTO, so the collection names a DTO type. The
        // aggregate is a fact about entities, so the type is resolved back
        // to the one it stands for before the boundary is asked about it.
        String memberDto = f.coreItemType();
        String memberEntity = e.dtoTemplateEntity(memberDto);
        // A collection the DTO takes from its template entity names the
        // entity itself; its DTO is the one @dtype says, else <Entity>DTO.
        if ((memberEntity == null || memberEntity.isEmpty()) && e.isKnownEntity(memberDto)) {
            memberEntity = memberDto;
            String dtype = f.dslValue("dtype");
            if (dtype != null && dtype.contains("<") && dtype.endsWith(">")) {
                memberDto = dtype.substring(dtype.indexOf('<') + 1, dtype.length() - 1).trim();
            } else {
                memberDto = memberEntity + "DTO";
            }
            // @dtype(List<Line>) holds the rows themselves: past what a DTO keeps back, so none is taken from a
            // request.
            if (e.isKnownEntity(memberDto)) {
                SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s: @dtype(List<%s>) is the entity itself and not a DTO, so no request writes it and no"
                                + " answer shows it - say @dtype(List<%sDTO>), with @dto on %s",
                        e.domainName(), e.getName(), f.name(), memberDto, memberEntity, memberEntity));
                return null;
            }
        }
        if (memberEntity == null || memberEntity.isEmpty()) return null;
        return new String[]{memberDto, memberEntity};
    }

    /**
     * {its DTO, the entity} of a DTO's field that carries one entity-backed row; null for any other field. As in a
     * collection, a field the DTO takes from its template entity names the entity, and @dtype says which DTO it is.
     */
    public static String[] carriedEntity(EntitySpec e, FieldSpec f) {
        if (f.isList() || f.isBaseType()) return null;
        String dto = f.coreItemType();
        String entity = e.dtoTemplateEntity(dto);
        if ((entity == null || entity.isEmpty()) && e.isKnownEntity(dto)) {
            String dtype = f.dslValue("dtype");
            // Without one the DTO does not carry the row.
            if (dtype == null || dtype.trim().isEmpty()) return null;
            entity = dto;
            dto = dtype.trim();
        }
        return entity == null || entity.isEmpty() ? null : new String[] {dto, entity};
    }

    /**
     * Says which relations the root writes its members through, before the
     * rules at 10 ask: a member is changed through its root by design, and
     * a rule that keeps another entity's row out of the mapping
     * (access-mapper-nested) leaves these to the root.
     *
     * A single member is marked by the entity's relation, whether or not the
     * DTO carries it: the key the DTO sends beside it (sheetSheetId) would
     * hand the root another root's member, so the mapper leaves it alone
     * (MapperBaseRules.reverseRefPass).
     */
    @Rule(value = "ddd-mapper-member-marks", target = "mapper", order = 5)
    void markWhatTheRootWrites(EntitySpec e) {
        SourceCode c = ctx(e);
        for (FieldSpec f : e.ownFields()) {
            if (f.isList() && listMember(e, f) != null) c.writtenByRoot(f.name());
        }
        for (FieldSpec f : e.allFields()) {
            String member = f.isList() || f.isBaseType() ? null : f.coreItemType();
            if (member != null && e.isKnownEntity(member) && e.sameAggregate(member) && owns(e, f.name(), member)) {
                c.writtenByRoot(f.name());
            }
        }
    }

    /**
     * A member's @password and @access(admin) fields are not written from a
     * DTO. A member has no service of its own here: it arrives with its root,
     * and the root's service hashes and checks the root's own fields only -
     * a password a request sent through the root was stored as sent, and a
     * field only the administrator writes was the root's owner's to set.
     * Declared on the root, they are hashed and checked.
     */
    @Rule(value = "ddd-mapper-member-guards", target = "mapper", order = 10)
    void membersKeepWhatOnlyTheirServiceMayWrite(EntitySpec e) {
        if (e.aggregateRoot()) return;
        keepGuarded(ctx(e), e, e.ownAggregate());
    }

    /** The same for a member of a layered root whose service writes it (MyBatisMapperMemberRules). */
    public static void keepGuarded(SourceCode c, EntitySpec e, String root) {
        // Which row a relation points at: neither the row nor its key beside it is written.
        for (FieldSpec f : e.allFields()) {
            if (!f.isBaseType() && adminOnly(f)) {
                c.systemManaged(f.name());
                c.writtenByRoot(f.name());
            }
        }
        for (FieldSpec f : e.ownFields()) {
            FieldSpec own = f;
            for (FieldSpec declared : e.allFields()) {
                // The mark is the entity's: a DTO that declares the field again does not take it away.
                if (declared.name().equals(f.name())) own = declared;
            }
            boolean password = f.hasDsl("password") || own.hasDsl("password");
            boolean admin = adminOnly(f) || adminOnly(own);
            if (!password && !admin) continue;
            c.systemManaged(f.name());
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s is not written from a DTO: %s is a member of %s's aggregate and arrives with it,"
                            + " and the root's service %s only its own fields. Declare it on %s.",
                    e.domainClassName(),
                    e.getName(),
                    f.name(),
                    e.getName(),
                    root,
                    password ? "hashes a @password of" : "checks @access(admin) on",
                    root));
        }
    }

    private static boolean adminOnly(FieldSpec f) {
        String access = f.dslValue("access");
        return access != null && "admin".equalsIgnoreCase(access.trim());
    }

    /**
     * A member that stays is changed where it stands (MembersByKey), so its own mapping keeps what an entry cannot
     * mean to change: a masked text that comes back as it was shown. And it notices when the entry points the member
     * to another row, whose values its @snapshot fields take. Before the mapper's fields (20) and after them.
     */
    @Rule(value = "ddd-mapper-member-kept", target = "mapper", order = 15)
    void membersKeepWhatWasShown(EntitySpec e) {
        if (e.aggregateRoot()) return;
        MembersByKey.keepShown(ctx(e), e);
        MembersByKey.noteSnapshotSources(ctx(e), e);
    }

    @Rule(value = "ddd-mapper-member-snapshot", target = "mapper", order = 25)
    void membersTakeTheSnapshotOfAnotherRow(EntitySpec e) {
        if (e.aggregateRoot()) return;
        MembersByKey.retakeSnapshots(ctx(e), e, DddBehaviorRules.splits(e));
    }

    /** How the lists of this member find the one an entry writes. After the lists (30), which may hold their own kind. */
    @Rule(value = "ddd-mapper-member-match", target = "mapper", order = 35)
    void membersAreMatchedByTheirKey(EntitySpec e) {
        SourceCode c = ctx(e);
        if (e.aggregateRoot() || (c.syntax() != Syntax.JAVA && c.syntax() != Syntax.KOTLIN)) return;
        MembersByKey.methods(c, e);
    }

    /**
     * {member DTO, member entity} of a DTO field that holds one member of this aggregate -
     * a to-one inside the boundary, like a customer's VIP profile - or null.
     */
    private static String[] singleMember(EntitySpec e, FieldSpec f) {
        String[] member = memberNamed(e, f);
        return member != null && owns(e, f.name(), member[1]) ? member : null;
    }

    /** Whether the domain rules write the row, or the rows, the DTO's field carries with the root that holds them. */
    public static boolean writesMember(EntitySpec e, FieldSpec f) {
        return (f.isList() ? listMember(e, f) : singleMember(e, f)) != null;
    }

    /** The same for a member the DTO's single field carries, in whichever way the entity holds it. */
    private static String[] memberNamed(EntitySpec e, FieldSpec f) {
        String[] carried = carriedEntity(e, f);
        return carried != null && e.knowsAggregateOf(carried[1]) && e.sameAggregate(carried[1]) ? carried : null;
    }

    /** Whether the relation to a member is joined on a field of the entity's own (@joinBy). */
    private static boolean isJoined(EntitySpec e, String relation) {
        for (String[] reference : e.memberReferences()) {
            if (reference[0].equals(e.getName()) && reference[1].equals(relation)) return reference[4] != null;
        }
        return false;
    }

    private static boolean heldByRoot(EntitySpec e, String member) {
        return e.getName().equals(e.aggregateOf(member));
    }

    /**
     * Whether a to-one relation holds a member of the aggregate as its own, saved with the row that holds it: a
     * cascade, the root's one-to-one, and any relation to a member no list of the aggregate holds - an order's
     * address, which nothing else could be. Never the way back to the root or to a member's holder - writing through
     * it would let a request edit the root by way of one of its parts.
     *
     * <p>Over MyBatis the last is the root's alone: the adapter stores what a member holds as one by its key, not its
     * row. And what a member says of a row the root holds as one is that row (rootHoldsOne), not one of its own.
     */
    public static boolean owns(EntitySpec e, String relation, String member) {
        if (member.equals(e.ownAggregate())) return false;
        for (FieldSpec own : e.allFields()) {
            if (!own.name().equals(relation)) continue;
            return ServiceAccessRules.cascades(own)
                    || (heldByRoot(e, member) && own.hasDsl("onetoone"))
                    || (e.knowsAggregateOf(member)
                            && e.sameAggregate(member)
                            && (e.getName().equals(e.ownAggregate())
                                    || (!io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                                            && (own.hasDsl("onetoone") || !rootHoldsOne(e, member))))
                            && !e.isListedMember(member)
                            && !e.holdsMember(member, e.getName()));
        }
        return false;
    }

    /**
     * Whether the root holds a row of the entity as one - an order's billing address: a line's address then names that
     * one, as it would name a line. Not in a document, where a member of another kind is a copy inside what refers to it.
     */
    private static boolean rootHoldsOne(EntitySpec e, String member) {
        if (io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return false;
        for (String[] one : e.memberReferences()) {
            if (one[0].equals(e.ownAggregate()) && one[2].equals(member) && one[4] == null) return true;
        }
        return false;
    }

    /** The member's field that says whose it is: the root's, or the one a member's one-to-one is mapped by; or null. */
    private static String ownerField(EntitySpec e, FieldSpec f, String member) {
        if (heldByRoot(e, member)) return e.ownerFieldOf(member);
        for (FieldSpec own : e.allFields()) {
            String mappedBy = own.name().equals(f.name()) ? own.dslProperty("onetoone", "mappedBy") : null;
            if (mappedBy != null && !mappedBy.trim().isEmpty()) return mappedBy.trim();
        }
        return null;
    }

    /**
     * One member, changed where it stands.
     *
     * The member the root already has is updated in place, so it keeps its
     * identity and its row; only a root that has none gets a new one. A
     * member that is replaced wholesale on every request is a new row each
     * time and an abandoned one behind it.
     */
    public static void writeMember(
            SourceCode c, FieldSpec f, String memberDto, String item, String block, boolean withEntityManager) {
        io.elasticore.base.model.pub.rules.Syntax syntax = c.syntax();
        String read = syntax.getter("from", f.name());
        String current = syntax.getter("to", f.name());
        String call = withEntityManager ? "mapping(d, m, isSkipNull, c, em)" : "mapping(d, m, isSkipNull, c)";
        // The member's identity is its own, never the request's: a different
        // id would alter the key of a loaded row, and an echoed one on a
        // create would persist a detached instance. Only where the request is
        // what gives a key does a new member take the one sent - and is
        // inserted, so one a row has already is refused (NewMembers).
        String pk = c.getEntity().keyFieldOf(item);
        boolean given = MembersByKey.given(MembersByKey.keyOf(c.getEntity(), item));
        // A DTO without the key sends none.
        if (pk != null && !MembersByKey.carries(memberDto, pk)) pk = null;
        // One the root did not have is read as a create reads it (RequestView), and checked as one.
        String newMember = JsonViews.newMember(memberDto, "d");
        // Joined on a field no request writes (keysNobodyCanAsk): the row there is written, and a new one, which
        // nothing would point at, is not stored.
        String there = isJoined(c.getEntity(), f.name()) ? " && " + current + " != null" : "";

        if (syntax == io.elasticore.base.model.pub.rules.Syntax.KOTLIN) {
            c.line(block, "        if(c==null || c.fd(%s).checkEnable())", RuleText.quote(f.name()))
                    .line(block, "        if(hasValue(%s)%s){", read, there)
                    .line(block, "            val d = %s!!", read)
                    .line(block, "            var m = %s", current);
            if (pk != null)
                c.line(block, given ? "            if (m != null) d.%s = m.%s" : "            d.%s = m?.%s", pk, pk);
            if (newMember != null) c.line(block, "            if (m == null) %s", newMember);
            if (DtoDefaults.hasCreateDefaults(memberDto, item))
                c.line(block, "            if (m == null) createDefaults(d)");
            c.line(block, "            if (m == null) m = %s()", item)
             .line(block, "            " + call)
             .line(block, "            %s.%s = m", c.mapperTarget(f.name()), f.name());
            String ktOwner = ownerField(c.getEntity(), f, item);
            if (ktOwner != null) c.line(block, "            m.%s = to", ktOwner);
            c.line(block, "        }");
            return;
        }

        c.line(block, "        if(c==null || c.fd(%s).checkEnable())", RuleText.quote(f.name()))
                .line(block, "        if(hasValue(%s)%s){", read, there)
                .line(block, "            %s d = %s;", memberDto, read)
                .line(block, "            %s m = %s;", item, current);
        if (pk != null && given) {
            c.line(block, "            if(m != null) %s;", syntax.setter("d", pk, syntax.getter("m", pk)));
        } else if (pk != null) {
            c.line(block, "            %s;", syntax.setter("d", pk,
                    String.format("m != null ? %s : null", syntax.getter("m", pk))));
        }
        if (newMember != null) c.line(block, "            if (m == null) %s;", newMember);
        if (DtoDefaults.hasCreateDefaults(memberDto, item))
            c.line(block, "            if (m == null) createDefaults(d);");
        c.line(block, "            if (m == null) m = new %s();", item)
         .line(block, "            " + call + ";")
         .line(block, "            %s;", syntax.setter(c.mapperTarget(f.name()), f.name(), "m"));
        // And the member says whose it is: a new member written through its
        // root would otherwise have no owner on its side of the relation.
        String owner = ownerField(c.getEntity(), f, item);
        if (owner != null) c.line(block, "            %s;", syntax.setter("m", owner, "to"));
        c.line(block, "        }");
    }

    /**
     * The one block that hands an aggregate its members, in either language.
     *
     * Written out per language rather than through the seam because these are
     * bodies: the loop, the local and the collection read differ in more than
     * spelling, and a Kotlin property that is nullable needs the assertion
     * that a Java getter does not.
     */
    private void writeMembers(SourceCode c, FieldSpec f, String memberDto,
                              String item, String block, boolean withEntityManager) {
        String read = c.syntax().getter("from", f.name());
        String member = MembersByKey.memberOf(c, memberDto, withEntityManager);

        // Not hasValue(), which an empty list fails: [] lets every member go, as far as the root allows it.
        c.line(block, "        if(c==null || c.fd(%s).checkEnable())", RuleText.quote(f.name()))
                .line(block, "        if(%s){", MembersByKey.says(c, f))
                .line(block, "            %s", MembersByKey.held(c, f, item));
        if (c.syntax() == Syntax.KOTLIN) {
            c.line(block, "            val members = java.util.ArrayList<%s>()", item)
                    .line(block, "            for(d in %s!!) members.add(%s)", read, member)
                    .line(block, "            %s.replace%s(members)", c.mapperTarget(f.name()), f.capitalName())
                    .line(block, "        }");
            return;
        }
        c.line(block, "            java.util.List<%s> members = new java.util.ArrayList<%s>();", item, item)
                .line(block, "            for(%s d : %s) members.add(%s);", memberDto, read, member)
                .line(block, "            %s.replace%s(members);", c.mapperTarget(f.name()), f.capitalName())
                .line(block, "        }");
    }

    /**
     * Whether the ref reads through a relation to another entity.
     *
     * Only that much is decided here. Whether the relation leaves the
     * aggregate is already settled by the time the statement is read: the
     * mapper skips a cascading relation - one whose rows are part of what is
     * being saved - before it ever asks, and answers a ref naming the
     * relation's key by pointing the reference rather than writing through it.
     * What is left to decline is exactly the case this boundary forbids.
     *
     * The relation is looked for the way the mapper looks for it, the entity's
     * full field list first and its declared type second, because a field
     * arriving through @extend is absent from one and named by the other.
     */
    private boolean leavesAggregate(EntitySpec e, String relationField) {
        FieldSpec relation = relationNamed(e, relationField);
        String type = relation != null && relation.isEntityRef()
                ? relation.coreItemType()
                : e.typeOfField(relationField);
        if (type == null || !e.isKnownEntity(type)) return false;

        if (e.knowsAggregateOf(type)) return !e.sameAggregate(type);

        // Nothing known about the type: the mapper has already skipped the
        // cascading case by the time it asks, so what is left crosses.
        return relation == null || !relation.hasDsl("cascade");
    }

    /** The relation the ref reads through, the entity's own or one it takes over. */
    private FieldSpec relationNamed(EntitySpec e, String name) {
        for (FieldSpec rel : e.allFields()) {
            if (rel.name().equals(name)) return rel;
        }
        return null;
    }
}
