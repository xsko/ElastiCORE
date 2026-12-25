package io.elasticore.base.model.pub.rules.mybatis;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.base.MapperBaseRules;
import io.elasticore.base.model.pub.rules.base.MembersByKey;
import io.elasticore.base.model.pub.rules.base.RuleText;
import io.elasticore.base.model.pub.rules.base.ServiceAccessRules;
import io.elasticore.base.model.pub.rules.ddd.DddMapperRules;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The members of an aggregate arrive with their root, in a MyBatis domain.
 *
 * The layered mapper does not write a collection of entity-backed DTOs back:
 * under JPA its rows are posted to their own endpoint, or cascade. A member -
 * an order's line, which has no service or endpoint of its own - can then
 * only be sent with its root, so the root's DTO carries its lines and this
 * writes them onto the entity: a new list (the service sees it was replaced)
 * of the members the entries name by their key and of new ones (MembersByKey),
 * each member pointing back at the root. The MyBatis service writes them
 * (MyBatisServiceFileRules). The members' own constraints are checked with
 * the root's DTO (@Valid), as they are where DDD rules write the same.
 */
public class MyBatisMapperMemberRules implements CodeRules {

    /**
     * A domain whose service writes the members with their root: MyBatis, and
     * MongoDB, whose document embeds them.
     */
    static boolean applies(EntitySpec e) {
        return MyBatisSql.applies(e) || io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e);
    }

    /** Says, before the rules at 10 ask, which relations the root writes its members through. */
    @Rule(value = "mybatis-mapper-member-marks", target = "mapper", order = 5)
    void marks(EntitySpec e) {
        if (!applies(e) || domainRulesWriteMembers(e)) return;
        for (FieldSpec f : e.ownFields()) {
            if (f.isList() && member(e, f) != null) ctx(e).writtenByRoot(f.name());
            if (embedded(e, f) != null) ctx(e).writtenByRoot(f.name());
        }
    }

    /**
     * {its DTO, the entity} of a DTO's single field when the MongoDB document that holds it has it inside: one without
     * a collection of its own (invoice: Invoice @OneToOne). Null for any other field, a member's way back among them.
     */
    private static String[] embedded(EntitySpec e, FieldSpec f) {
        if (!io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return null;
        String[] carried = DddMapperRules.carriedEntity(e, f);
        String entity = carried == null ? null : carried[1];
        if (entity == null || entity.equals(e.getName()) || e.isEmbeddableType(entity)) return null;
        if (io.elasticore.base.model.pub.rules.mongo.MongoDocs.ownCollection(entity)) return null;
        boolean inside = !io.elasticore.base.model.pub.rules.mongo.MongoDocs.ownCollection(e.getName());
        return inside && MembersByKey.names(entity, e.getName()) ? null : carried;
    }

    /** Whether the layered service writes the row, or the rows, the DTO's field carries with the root that holds them. */
    public static boolean writesMember(EntitySpec e, FieldSpec f) {
        return (f.isList() ? member(e, f) : embedded(e, f)) != null;
    }

    /** One member inside the document is changed where it stands, as the domain rules change theirs - not made anew. */
    @Rule(value = "mongo-mapper-member-one-marks", target = "mapper", order = 6)
    void markTheOneInside(EntitySpec e) {
        if (!applies(e) || domainRulesWriteMembers(e)) return;
        for (FieldSpec f : e.ownFields()) {
            if (embedded(e, f) != null) ctx(e).systemManaged(f.name());
        }
    }

    @Rule(value = "mongo-mapper-member-one", target = "mapper", order = 31)
    void theOneInside(EntitySpec e) {
        if (!applies(e) || domainRulesWriteMembers(e)) return;
        SourceCode c = ctx(e);
        if (c.syntax() != Syntax.JAVA && c.syntax() != Syntax.KOTLIN) return;
        java.util.Set<String> written = new java.util.HashSet<String>();
        for (FieldSpec f : e.ownFields()) {
            String[] member = embedded(e, f);
            if (member == null || !written.add(f.name()) || !ServiceAccessRules.nestedIsVisible(e, f)) continue;
            DddMapperRules.writeMember(c, f, member[0], member[1], MapperBaseRules.REV_BODY, false);
        }
    }

    /** What the members refer to within the aggregate, after the lists (30), as in the domain rules. */
    @Rule(value = "mybatis-mapper-member-references", target = "mapper", order = 33)
    void membersPointAtTheRootsOwnMembers(EntitySpec e) {
        if (!applies(e) || domainRulesWriteMembers(e) || writtenWithItsRoot(e)) return;
        SourceCode c = ctx(e);
        if (c.syntax() != Syntax.JAVA && c.syntax() != Syntax.KOTLIN) return;
        MembersByKey.ownReferences(c, e, insideTheDocument(e), MapperBaseRules.REV_TAIL);
        for (String[] reference : e.memberReferences()) {
            if (holdsInAList(e, reference[2]))
                MembersByKey.ownReferenceOfTheRoot(c, e, insideTheDocument(e), reference, MapperBaseRules.REV_TAIL);
        }
    }

    /** The field a reference inside the aggregate is joined on, where nobody can say whether the row is this root's. */
    @Rule(value = "mybatis-mapper-member-join-fields", target = "mapper", order = 12)
    void joinFieldsNobodyCanAsk(EntitySpec e) {
        if (!applies(e) || domainRulesWriteMembers(e) || e.isEmbeddableType(e.getName())) return;
        MembersByKey.keysNobodyCanAsk(ctx(e), e, insideTheDocument(e));
    }

    /** Whether a list of the root's own holds the member, and the service reads and writes it with the root. */
    private static boolean holdsInAList(EntitySpec e, String member) {
        for (FieldSpec f : e.allFields()) {
            if (!f.isList() || !member.equals(f.coreItemType())) continue;
            if (io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e))
                return !io.elasticore.base.model.pub.rules.mongo.MongoDocs.ownCollection(member);
            return e.getName().equals(e.aggregateOf(member)) && !MyBatisSql.hasOwnService(member);
        }
        return false;
    }

    /** The to-one relations (holder.relation) whose member a MongoDB document has inside it. A MyBatis row has none. */
    private static java.util.Set<String> insideTheDocument(EntitySpec e) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        if (!io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return out;
        for (String[] one : e.memberReferences()) {
            if (!io.elasticore.base.model.pub.rules.mongo.MongoDocs.ownCollection(one[2])
                    && !e.isListedMember(one[2])
                    && !e.holdsMember(one[2], one[0])) out.add(one[0] + "." + one[1]);
        }
        return out;
    }

    /** Before the DTO's fields are written (10): the key of a member is one a request sends. */
    @Rule(value = "mybatis-dto-member-key", target = "dto", order = 2)
    void aMembersKeyIsSent(EntitySpec e) {
        if (applies(e)) ctx(e).matchesMembers();
    }

    /**
     * Whether the domain rules map the members already (ddd-mapper-members,
     * through the root's replaceX): theirs is the one mapping, and the
     * adapter compares what it leaves with the rows stored.
     */
    static boolean domainRulesWriteMembers(EntitySpec e) {
        return ctx(e).hasRule("ddd-mapper-members");
    }

    /**
     * {member DTO, member entity} of a collection the service writes with
     * its root (MyBatisSql.isMemberOf: the root's own, no service of its
     * own), or null - the same collections, so a member the mapper fills is
     * one the service stores.
     */
    static String[] member(EntitySpec e, FieldSpec f) {
        // A MongoDB document embeds what has no collection of its own (MongoDocs).
        if (io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) {
            String[] listed = DddMapperRules.listedEntity(e, f);
            // A value is no member: it has no key, and the mapper writes the list as it is sent.
            return listed == null
                            || e.isEmbeddableType(listed[1])
                            || io.elasticore.base.model.pub.rules.mongo.MongoDocs.ownCollection(listed[1])
                    ? null
                    : listed;
        }
        String[] member = DddMapperRules.listMember(e, f);
        if (member == null || !e.getName().equals(e.aggregateOf(member[1])) || MyBatisSql.hasOwnService(member[1])) {
            return null;
        }
        return member;
    }

    @Rule(value = "mybatis-mapper-members", target = "mapper", order = 30)
    void members(EntitySpec e) {
        if (!applies(e) || domainRulesWriteMembers(e)) return;
        SourceCode c = ctx(e);
        if (c.syntax() != Syntax.JAVA && c.syntax() != Syntax.KOTLIN) return;
        java.util.Set<String> written = new java.util.HashSet<String>();
        for (FieldSpec f : e.ownFields()) {
            if (!f.isList() || !written.add(f.name())) continue;
            String[] member = member(e, f);
            // One the DTO leaves out for its own @access (access-dto-nested) is not there to read.
            if (member == null || !ServiceAccessRules.nestedIsVisible(e, f)) continue;
            MembersByKey.sayUnmatched(e, f, member[0], member[1]);
            String read = c.syntax().getter("from", f.name());
            String owner = e.ownerFieldOf(member[1]);
            if (c.syntax() == Syntax.KOTLIN) {
                // Not isNullOrEmpty(): an empty list replaces the members with none.
                c.line(MapperBaseRules.REV_BODY, "        val %sSent = %s", f.name(), read)
                        .line(
                                MapperBaseRules.REV_BODY,
                                "        if ((c == null || c.fd(%s).checkEnable()) && %sSent != null) {",
                                RuleText.quote(f.name()),
                                f.name())
                        .line(MapperBaseRules.REV_BODY, "            %s", MembersByKey.held(c, f, member[1]))
                        .line(
                                MapperBaseRules.REV_BODY,
                                "            val members = java.util.ArrayList<%s>()",
                                member[1])
                        .line(MapperBaseRules.REV_BODY, "            for (d in %sSent) {", f.name())
                        .line(
                                MapperBaseRules.REV_BODY,
                                "                val m = %s",
                                MembersByKey.memberOf(c, member[0], false));
                if (owner != null) {
                    c.line(
                            MapperBaseRules.REV_BODY,
                            "                %s",
                            c.syntax().setter("m", owner, "to"));
                }
                c.line(MapperBaseRules.REV_BODY, "                members.add(m)")
                        .line(MapperBaseRules.REV_BODY, "            }")
                        .line(
                                MapperBaseRules.REV_BODY,
                                "            %s",
                                c.syntax().setter(c.mapperTarget(f.name()), f.name(), "members"))
                        .line(MapperBaseRules.REV_BODY, "        }");
                continue;
            }
            // Not hasValue(), which an empty list fails: [] replaces the members with none.
            c.line(MapperBaseRules.REV_BODY, "        if(c==null || c.fd(%s).checkEnable())", RuleText.quote(f.name()))
                    .line(MapperBaseRules.REV_BODY, "        if(%s != null){", read)
                    .line(MapperBaseRules.REV_BODY, "            %s", MembersByKey.held(c, f, member[1]))
                    .line(
                            MapperBaseRules.REV_BODY,
                            "            java.util.List<%s> members = new java.util.ArrayList<%s>();",
                            member[1],
                            member[1])
                    .line(MapperBaseRules.REV_BODY, "            for(%s d : %s){", member[0], read)
                    .line(
                            MapperBaseRules.REV_BODY,
                            "                %s m = %s;",
                            member[1],
                            MembersByKey.memberOf(c, member[0], false));
            if (owner != null) {
                c.line(MapperBaseRules.REV_BODY, "                %s;", c.syntax().setter("m", owner, "to"));
            }
            c.line(MapperBaseRules.REV_BODY, "                members.add(m);")
             .line(MapperBaseRules.REV_BODY, "            }")
             .line(MapperBaseRules.REV_BODY, "            %s;", c.syntax().setter(c.mapperTarget(f.name()), f.name(), "members"))
             .line(MapperBaseRules.REV_BODY, "        }");
        }
    }

    /**
     * A member's own mapping: its @password and @access(admin) are not written from a DTO - the root's service hashes
     * and checks the root's fields only - and a masked text that comes back as it was shown keeps the stored one, as
     * the domain rules do for theirs. Before the mapper's fields (20).
     */
    @Rule(value = "mybatis-mapper-member-kept", target = "mapper", order = 10)
    void membersKeepWhatTheRootDoesNotWrite(EntitySpec e) {
        if (!writtenWithItsRoot(e)) return;
        SourceCode c = ctx(e);
        DddMapperRules.keepGuarded(c, e, e.containedIn() == null ? "its root" : e.containedIn());
        MembersByKey.keepShown(c, e);
        // A member that stays holds its root: a field of the root its DTO shows is not written through it.
        for (FieldSpec f : e.dtoFields()) {
            String relation = MapperBaseRules.refRelation(e, f, false);
            if (relation != null && DddMapperRules.pointsWithinAggregate(e, relation)) c.refReadOnly(f.name());
        }
    }

    /** How the lists of this member find the one an entry writes. After the lists (30), which may hold their own kind. */
    @Rule(value = "mybatis-mapper-member-match", target = "mapper", order = 35)
    void membersAreMatchedByTheirKey(EntitySpec e) {
        SourceCode c = ctx(e);
        if (!writtenWithItsRoot(e) || (c.syntax() != Syntax.JAVA && c.syntax() != Syntax.KOTLIN)) return;
        MembersByKey.methods(c, e);
    }

    /** An entity without a service of its own, in a domain whose layered services write the members. */
    private static boolean writtenWithItsRoot(EntitySpec e) {
        if (!applies(e) || domainRulesWriteMembers(e) || e.isEmbeddableType(e.getName())) return false;
        return io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)
                ? !io.elasticore.base.model.pub.rules.mongo.MongoDocs.ownCollection(e.getName())
                : !e.aggregateRoot() && !MyBatisSql.hasOwnService(e.getName());
    }

    /** What arrives with the root is validated with it: a line's @min(1) quantity is the request's to meet. */
    @Rule(value = "mybatis-dto-members-valid", target = "dto", order = 22)
    void valid(EntitySpec e, FieldSpec f) {
        if (!applies(e) || !f.isList() || domainRulesWriteMembers(e)) return;
        if (member(e, f) == null) return;
        SourceCode c = ctx(e);
        c.field(f).ensure(io.elasticore.base.model.pub.rules.AnnoCode.of("jakarta.validation.Valid"));
        if (c.syntax() == Syntax.JAVA || c.syntax() == Syntax.KOTLIN) MembersByKey.mark(c, f);
    }
}
