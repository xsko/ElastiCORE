package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.mongo.MongoDocs;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which of a root's members an entry of a request's list writes - an order's lines, sent with the order.
 *
 * <p>Every entry used to become a new member, with the key it sent. What a request cannot carry was lost with the old
 * one - a @snapshot, a @readonly field, a hash, the time it was made - and over JPA the save's merge went on from the
 * root to the row that has the key, whosever it is: who may update an order could take over another order's line.
 *
 * <p>Now an entry with the key of one of the root's own members changes that one where it stands, under the rules the
 * root's own fields are written by. Any other entry is a new member. Its key is never the request's where the database
 * or @genid makes it; where the request gives it, the row is inserted and never merged (DddCollectionRules), so a key
 * another row has is refused.
 *
 * <p>The matching is a method of the mapper, {@code memberOf}, written once for each DTO a list holds: a section offers
 * it (METHODS) and names the ones its lists call (USED), and the runner writes the ones called. A member in a member's
 * list is matched by the same method, from that member's own mapping.
 *
 * <p>Used by the domain rules on every store, and by the layered MyBatis and MongoDB mappers. A layered JPA mapper
 * writes no list of members.
 */
public final class MembersByKey {

    /** The block that holds a member DTO's memberOf methods. */
    public static final String METHODS = "mapper-member-methods";

    /** The member DTOs whose memberOf the section's lists call, one a line. */
    public static final String USED = "mapper-members-used";

    private static final String MATCH = "io.elasticore.springboot3.entity.MemberMatch";
    private static final String VALIDATION = "io.elasticore.springboot3.validation.BeanValidation";

    private MembersByKey() {}

    /** Whether the request, not the database or a generator, gives a key: every part of it that is not a relation. */
    public static boolean given(List<FieldSpec> key) {
        for (FieldSpec k : key) {
            if (!k.isEntityRef() && generated(k)) return false;
        }
        return !key.isEmpty();
    }

    private static boolean generated(FieldSpec key) {
        if (MyBatisSql.generatedKey(key) || key.hasDsl("genid")) return true;
        for (String line : key.nativeAnnotationLines()) {
            if (line.contains("Generat")) return true;
        }
        return false;
    }

    /** Marks the DTO's list: its entries are checked for what they send, as the root is (BeanValidation). */
    public static void mark(SourceCode c, FieldSpec f) {
        c.field(f).ensure(AnnoCode.of("io.elasticore.springboot3.validation.MembersByKey"));
    }

    // ---- the root's side ----------------------------------------------------------

    /** Whether the request says anything about the members, of a list it may leave alone by an empty one. */
    public static String says(SourceCode c, FieldSpec f) {
        Syntax s = c.syntax();
        return String.format("%s.says(%s, %s)", MATCH, s.getter("from", f.name()), s.getter("to", f.name()));
    }

    /** The statement that takes the members the root holds, before its entries are looked at. */
    public static String held(SourceCode c, FieldSpec f, String member) {
        Syntax s = c.syntax();
        String current = s.getter("to", f.name());
        return s == Syntax.KOTLIN
                ? String.format("val held = %s<%s>(%s)", MATCH, member, current)
                : String.format("%s<%s> held = new %s<>(%s);", MATCH, member, MATCH, current);
    }

    /** The member the entry d writes. */
    public static String memberOf(SourceCode c, String memberDto, boolean withEntityManager) {
        if (!c.blockLines(USED).contains(memberDto)) c.line(USED, "%s", memberDto);
        return withEntityManager ? "memberOf(d, held, isSkipNull, c, em)" : "memberOf(d, held, isSkipNull, c)";
    }

    /**
     * Says when the DTO of a list an update writes leaves the member's key out: no entry can name a member, so each is
     * a new one, and what the DTO does not carry is lost with the old.
     */
    public static void sayUnmatched(EntitySpec e, FieldSpec f, String memberDto, String member) {
        ECoreModelContext model = BaseECoreModelContext.getContext();
        DataTransfer dto = model == null ? null : model.findModelComponent(memberDto, DataTransfer.class);
        Entity entity = model == null ? null : model.findModelComponent(member, Entity.class);
        if (dto == null || entity == null) return;
        ListMap<String, Field> carried = dto.getAllFieldListMap();
        ListMap<String, Field> fields = entity.getAllFieldListMap();
        if (carried == null || fields == null) return;
        java.util.Set<String> shown = new java.util.HashSet<String>();
        for (Field d : carried.getList()) {
            // One taken out of the DTO (key: --) stays in this list, with no type.
            if (d.getTypeInfo().isBaseType()) shown.add(d.getName());
        }
        for (Field key : fields.getList()) {
            // A relation in the key is the member's holder.
            if (!key.hasAnnotation("id") && !key.hasAnnotation("pk")) continue;
            if (!key.getTypeInfo().isBaseType() || shown.contains(key.getName())) continue;
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s: %s leaves out %s, the key of %s, so an update cannot tell which one an entry is - it"
                            + " writes each as a new %s, and what the DTO does not carry is lost. Keep %s in the DTO.",
                    e.domainName(), e.getName(), f.name(), memberDto, key.getName(), member, member, key.getName()));
            return;
        }
    }

    /**
     * The members of an entity the root holds, by whichever of its lists or as one, read from the entity being written:
     * to.getLines(), or the ones below its members. Null where it holds none.
     */
    public static String heldBy(SourceCode c, EntitySpec root, java.util.Set<String> singles, String member) {
        List<String> held = new ArrayList<String>();
        for (List<String[]> path : paths(root, root.getName(), singles, new ArrayList<String[]>())) {
            if (path.get(path.size() - 1)[2].equals(member)) held.add(read(c.syntax(), path));
        }
        if (held.isEmpty()) return null;
        return held.size() == 1 ? held.get(0) : MATCH + ".all(" + String.join(", ", held) + ")";
    }

    /**
     * What a member refers to within the aggregate - the line a line is bundled with, the question an option depends
     * on - is one of this root's too: any other key is a row that is not there (404). Asked where the request sends
     * the list the member is in, once all are written - a DTO of the root without the list changes none of them. A
     * member's way back to its holder is said by the list.
     */
    public static void ownReferences(SourceCode c, EntitySpec root, java.util.Set<String> singles, String... blocks) {
        Syntax s = c.syntax();
        for (List<String[]> path : paths(root, root.getName(), singles, new ArrayList<String[]>())) {
            if (!sends(root, path.get(0)[1], path.get(0)[4] == null)) continue;
            String[] last = path.get(path.size() - 1);
            for (String[] reference : root.memberReferences()) {
                if (!reference[0].equals(last[2]) || reference[1].equals(last[3]) || "readonly".equals(reference[3]))
                    continue;
                // What the member holds as one is its own, and written with it.
                if (singles.contains(reference[0] + "." + reference[1]) || isACopy(c, root, reference)) continue;
                String held = heldBy(c, root, singles, reference[2]);
                String key = root.keyFieldOf(reference[2]);
                if (held == null || key == null) continue;
                String code = "reference." + reference[0] + "." + reference[1];
                io.elasticore.base.model.pub.rules.ErrorCatalog.record(code, reference[2] + " {0} does not exist");
                String ask = s.statement(String.format(
                        "%s.%s(%s, %s, %s, %s, %s, %s)",
                        MATCH,
                        reference[4] == null ? "ownEach" : "ownKeys",
                        read(s, path),
                        s.lambda("m", s.getter("m", reference[4] == null ? reference[1] : reference[4])),
                        held,
                        s.lambda("m", s.getter("m", key)),
                        RuleText.quote(code),
                        RuleText.quote(reference[2])));
                for (String block : blocks) {
                    c.line(block, "        if(%s != null)", s.getter("from", path.get(0)[1]))
                            .line(block, "            %s", ask);
                }
            }
        }
    }

    /**
     * The root's own reference to a member of one of its lists - the best of its lines - by the key a request sends for
     * it: the field it is joined on (@joinBy), or the DTO's key of the relation (bestLineId). Asked as the members' are.
     */
    public static void ownReferenceOfTheRoot(
            SourceCode c, EntitySpec root, java.util.Set<String> singles, String[] reference, String... blocks) {
        if (!reference[0].equals(root.getName()) || "readonly".equals(reference[3]) || isACopy(c, root, reference))
            return;
        String held = heldBy(c, root, singles, reference[2]);
        String key = root.keyFieldOf(reference[2]);
        if (held == null || key == null) return;
        Syntax s = c.syntax();
        String code = "reference." + reference[0] + "." + reference[1];
        String ask = s.statement(String.format(
                "%s.%s(%s, %s, %s, %s, %s, %s)",
                MATCH,
                reference[4] == null ? "ownEach" : "ownKeys",
                s == Syntax.KOTLIN ? "listOf(to)" : "java.util.Collections.singletonList(to)",
                s.lambda("m", s.getter("m", reference[4] == null ? reference[1] : reference[4])),
                held,
                s.lambda("m", s.getter("m", key)),
                RuleText.quote(code),
                RuleText.quote(reference[2])));
        for (FieldSpec d : root.dtoFields()) {
            String ref = d.dslValue("ref");
            boolean says = d.name().equals(reference[4])
                    || (MapperBaseRules.readsTheKey(ref, key)
                            && reference[1].equals(MapperBaseRules.refRelation(root, d, false)));
            if (!says || !d.isBaseType() || c.isSystemManaged(d.name())) continue;
            io.elasticore.base.model.pub.rules.ErrorCatalog.record(code, reference[2] + " {0} does not exist");
            for (String block : blocks) {
                c.line(block, "        if(%s != null)", s.getter("from", d.name()))
                        .line(block, "            %s", ask);
            }
        }
    }

    /**
     * Whether a reference is not to a row but to a copy: in a layered MongoDB document a row without a collection is
     * inside what refers to it, under a key of its own. The key a request sends for it reaches no other.
     */
    private static boolean isACopy(SourceCode c, EntitySpec e, String[] reference) {
        return reference[4] == null
                && !reference[0].equals(reference[2])
                && MongoDocs.applies(e)
                && !c.hasRule("ddd-mapper-members");
    }

    /**
     * What a request says of a member a row refers to is taken only where the root can be asked whose the member is. The
     * key of one no way from the root leads to would name another root's, and so would a field (@joinBy) that is the key
     * of what the row holds as one: the mapper leaves both alone, and the build says so. For the entity being mapped,
     * before its fields (20).
     */
    public static void keysNobodyCanAsk(SourceCode c, EntitySpec e, java.util.Set<String> singles) {
        for (String[] reference : e.memberReferences()) {
            if (!reference[0].equals(e.getName()) || isACopy(c, e, reference)) continue;
            // In a layered domain a member may have an API of its own: it is read and written under its own @access.
            // The
            // domain rules give none.
            if (!c.hasRule("ddd-mapper-members")
                    && (MongoDocs.applies(e)
                            ? MongoDocs.ownCollection(reference[2])
                            : MyBatisSql.hasOwnService(reference[2]))) continue;
            boolean held = singles.contains(reference[0] + "." + reference[1]);
            // Held as one, it is written with the row that holds it; by a field, nobody but the server can say which.
            if (held ? reference[4] == null : isHeld(e, singles, reference[2])) continue;
            c.writtenByRoot(reference[1]);
            if (!held) c.systemManaged(reference[1]);
            if (reference[4] != null) c.systemManaged(reference[4]);
            if ("readonly".equals(reference[3])) continue;
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s is not written from a DTO: it says which %s is %s's, and a request could name the one of"
                            + " another %s. Set it in your own code%s.",
                    e.domainClassName(),
                    e.getName(),
                    reference[4] == null ? reference[1] : reference[4],
                    reference[2],
                    e.getName(),
                    e.ownAggregate(),
                    held
                            ? ", or take @joinBy out to have the row written with it. A new row sent as it is now is not"
                                    + " stored: nothing would point at it"
                            : ""));
        }
    }

    /** Whether some way from the root leads to the member. */
    private static boolean isHeld(EntitySpec e, java.util.Set<String> singles, String member) {
        for (List<String[]> path : paths(e, e.ownAggregate(), singles, new ArrayList<String[]>())) {
            if (path.get(path.size() - 1)[2].equals(member)) return true;
        }
        return false;
    }

    /** Whether the DTO being read carries the member: not one taken out of it (lines: --), or left out for its @access. */
    private static boolean sends(EntitySpec e, String member, boolean list) {
        for (FieldSpec f : e.ownFields()) {
            if (f.name().equals(member) && f.isList() == list) return ServiceAccessRules.nestedIsVisible(e, f);
        }
        return false;
    }

    /**
     * Every way from the holder down to its members, each entity once on a way: its lists and, among the singles
     * (holder.relation), the ones it holds as one. A step is {holder, field, member, mappedBy or null, "one" or null}.
     */
    private static List<List<String[]>> paths(
            EntitySpec root, String holder, java.util.Set<String> singles, List<String[]> above) {
        List<String[]> steps = new ArrayList<String[]>();
        for (String[] list : root.memberLists()) {
            if (list[0].equals(holder)) steps.add(new String[] {holder, list[1], list[2], list[3], null});
        }
        for (String[] one : root.memberReferences()) {
            if (one[0].equals(holder) && singles.contains(holder + "." + one[1]))
                steps.add(new String[] {holder, one[1], one[2], null, "one"});
        }
        List<List<String[]>> out = new ArrayList<List<String[]>>();
        for (String[] step : steps) {
            boolean seen = false;
            for (String[] a : above) seen |= a[2].equals(step[2]);
            if (seen) continue;
            List<String[]> path = new ArrayList<String[]>(above);
            path.add(step);
            out.add(path);
            out.addAll(paths(root, step[2], singles, path));
        }
        return out;
    }

    private static String read(Syntax s, List<String[]> path) {
        String read = members(s, "to", path.get(0));
        for (String[] step : path.subList(1, path.size())) {
            read = String.format("%s.below(%s, %s)", MATCH, read, s.lambda("m", members(s, "m", step)));
        }
        return read;
    }

    /** The members one step leads to, as a list: the list itself, or the one member in one. */
    private static String members(Syntax s, String from, String[] step) {
        String read = s.getter(from, step[1]);
        if (step[4] == null) return read;
        return String.format(
                s == Syntax.KOTLIN ? "listOfNotNull(%s)" : "java.util.Collections.singletonList(%s)", read);
    }

    /** Whether a DTO has the field: one taken out of it (key: --) stays in its list, with no type. */
    public static boolean carries(String dtoName, String field) {
        ECoreModelContext model = BaseECoreModelContext.getContext();
        DataTransfer dto = model == null ? null : model.findModelComponent(dtoName, DataTransfer.class);
        ListMap<String, Field> fields = dto == null ? null : dto.getAllFieldListMap();
        if (fields == null) return true;
        for (Field f : fields.getList()) {
            if (f.getName().equals(field)) return f.getTypeInfo().isBaseType();
        }
        return false;
    }

    /** Whether an entity of the model has a relation to the other one. */
    public static boolean names(String entityName, String other) {
        ECoreModelContext model = BaseECoreModelContext.getContext();
        Entity entity = model == null ? null : model.findModelComponent(entityName, Entity.class);
        ListMap<String, Field> fields = entity == null ? null : entity.getAllFieldListMap();
        if (fields == null) return false;
        for (Field f : fields.getList()) {
            if (f.getTypeInfo().isBaseType()) continue;
            String type = f.getTypeInfo().isList()
                    ? f.getTypeInfo().getCoreItemType()
                    : f.getTypeInfo().getDefaultTypeName();
            if (other.equals(type)) return true;
        }
        return false;
    }

    /** The key fields of an entity of the model, inherited ones too; empty where one of them is a relation. */
    public static List<FieldSpec> keyOf(EntitySpec e, String entityName) {
        return keyOf(e, entityName, false);
    }

    /** The same, and with enumerations also of a key that is one or has one. */
    static List<FieldSpec> keyOf(EntitySpec e, String entityName, boolean enumerations) {
        ECoreModelContext model = BaseECoreModelContext.getContext();
        Entity entity = model == null ? null : model.findModelComponent(entityName, Entity.class);
        ListMap<String, Field> fields = entity == null ? null : entity.getAllFieldListMap();
        List<FieldSpec> key = new ArrayList<FieldSpec>();
        if (fields == null) return key;
        for (Field f : fields.getList()) {
            if (!f.hasAnnotation("id") && !f.hasAnnotation("pk")) continue;
            FieldSpec one = e.specOf(f);
            if (!f.getTypeInfo().isBaseType() && !(enumerations && e.isKnownEnum(one.typeName())))
                return new ArrayList<FieldSpec>();
            key.add(one);
        }
        return key;
    }

    /** The key fields of an entity whatever they are, an enumeration or a relation too (keyOf: of plain values alone). */
    static List<FieldSpec> keyFields(EntitySpec e, String entityName) {
        List<FieldSpec> key = new ArrayList<FieldSpec>();
        ECoreModelContext model = BaseECoreModelContext.getContext();
        Entity entity = model == null ? null : model.findModelComponent(entityName, Entity.class);
        ListMap<String, Field> fields = entity == null ? null : entity.getAllFieldListMap();
        if (fields == null) return key;
        for (Field f : fields.getList()) if (f.hasAnnotation("id", "pk")) key.add(e.specOf(f));
        return key;
    }

    /** Whether a save goes on through the relation: a cascade that says more than REMOVE. */
    public static boolean savedThrough(FieldSpec f) {
        if (!ServiceAccessRules.cascades(f)) return false;
        String said = f.hasDsl("cascade") ? f.dslValue("cascade") : String.join(" ", f.nativeAnnotationLines());
        if (said == null || said.trim().isEmpty()) return true;
        String upper = said.toUpperCase(java.util.Locale.ROOT);
        return upper.contains("ALL") || upper.contains("MERGE") || upper.contains("PERSIST");
    }

    /**
     * Whether a save of the entity cascades to one row whose key the request gives (@OneToOne @cascade): a new one is
     * inserted first, as a member is, so the save's merge does not reach the row that has its key.
     */
    public static boolean cascadesToAGivenKey(EntitySpec e) {
        for (FieldSpec f : e.allFields()) {
            if (f.isList() || !f.hasDsl("onetoone") || !savedThrough(f)) continue;
            if (given(keyOf(e, f.coreItemType()))) return true;
        }
        return false;
    }

    /**
     * Whether this is the key a member's entry names the member by. Such a key is sent also where it is @readonly:
     * that says no request sets it, which none does - it says which member the entry is.
     */
    public static boolean namesTheMember(SourceCode c, EntitySpec e, FieldSpec f) {
        return !c.compatible() && c.membersAreMatched() && f.hasDslAny("id", "pk") && e.isListedMember(e.getName());
    }

    // ---- the member's side --------------------------------------------------------

    /** The member DTO's memberOf, for the lists that hold it. */
    public static void methods(SourceCode c, EntitySpec e) {
        if (e.dtoClassName() == null || e.isKnownAbstractEntity(e.getName())) return;
        // The EntityManager overloads are JPA's: a MyBatis row and a document hold the keys themselves.
        boolean em = !MyBatisSql.applies(e) && !MongoDocs.applies(e);
        method(c, e, false);
        if (!em) return;
        c.line(METHODS, "    ").line(METHODS, "    ");
        method(c, e, true);
    }

    private static void method(SourceCode c, EntitySpec e, boolean withEntityManager) {
        Syntax s = c.syntax();
        String member = e.getName();
        String dto = e.dtoClassName();
        List<FieldSpec> key = keyOf(e);
        boolean given = given(key);
        String take = take(c, e, key, given);
        List<String> reset = new ArrayList<String>();
        for (FieldSpec k : key) {
            // The entity's key is an object, @primitive or not: that is the DTO's.
            if (!k.isEntityRef() && generated(k)) reset.add(s.statement(s.setter("to", k.name(), "null")));
        }

        c.line(METHODS, "    /**");
        if (take == null) {
            c.line(
                            METHODS,
                            "     * The %s an entry of its holder's list writes: a new one, since %s does not",
                            member,
                            dto)
                    .line(METHODS, "     * say which of those held it is.");
        } else {
            c.line(METHODS, "     * The %s an entry of its holder's list writes: the one held under the key it", member)
                    .line(
                            METHODS,
                            "     * sends, changed where it stands, or else a new one%s.",
                            reset.isEmpty() ? "" : ", whose key is its own");
        }
        c.line(METHODS, "     */");
        if (s == Syntax.KOTLIN) {
            c.line(METHODS, "    @JvmStatic")
                    .line(
                            METHODS,
                            "    private fun memberOf(from: %s?, held: %s<%s>, isSkipNull: Boolean, c: MappingContext?%s): %s {",
                            dto,
                            MATCH,
                            member,
                            withEntityManager ? ", em: EntityManager?" : "",
                            member);
        } else {
            c.line(
                    METHODS,
                    "    private static %s memberOf(%s from, %s<%s> held, boolean isSkipNull, MappingContext c%s){",
                    member,
                    dto,
                    MATCH,
                    member,
                    withEntityManager ? ", EntityManager em" : "");
        }
        String map = s.statement(
                withEntityManager ? "mapping(from, %s, isSkipNull, c, em)" : "mapping(from, %s, isSkipNull, c)");
        if (take != null) {
            if (s == Syntax.KOTLIN) {
                c.line(METHODS, "        val member = if (from == null) null else %s", take)
                        .line(METHODS, "        if (member != null) {")
                        .line(METHODS, "            " + map, "member")
                        .line(METHODS, "            return member")
                        .line(METHODS, "        }");
            } else {
                c.line(METHODS, "        %s member = from == null ? null : %s;", member, take)
                        .line(METHODS, "        if(member != null){")
                        .line(METHODS, "            " + map, "member")
                        .line(METHODS, "            return member;")
                        .line(METHODS, "        }");
            }
        }
        // The request was read as an update's (RequestView), and only here is it known that the entry is new.
        String newMember = JsonViews.newMember(dto, "from");
        // An update lets the root and its members leave out what they keep; a new member keeps nothing.
        String check = s == Syntax.KOTLIN
                ? "if (isSkipNull) " + VALIDATION + ".validate(from)"
                : "if(isSkipNull) " + VALIDATION + ".validate(from);";
        c.line(METHODS, "        %s", newMember == null ? check : s.statement(newMember))
                .line(METHODS, "        %s", s.localVar(member, "to", s.newInstance(member, "")));
        // What the member's DTO gives a new one by itself (DtoDefaults); one that is changed keeps what it has.
        if (DtoDefaults.hasCreateDefaults(c, e)) {
            c.line(
                    METHODS,
                    "        %s",
                    s == Syntax.KOTLIN
                            ? "if (from != null) createDefaults(from)"
                            : "if(from != null) createDefaults(from);");
        }
        c.line(METHODS, "        " + map, "to");
        for (String line : reset) c.line(METHODS, "        %s", line);
        c.line(METHODS, "        %s", s.statement("return to")).line(METHODS, "    }");
    }

    /** The key fields of the member, inherited ones too. */
    private static List<FieldSpec> keyOf(EntitySpec e) {
        List<FieldSpec> key = new ArrayList<FieldSpec>();
        for (FieldSpec f : e.allFields()) {
            if (f.hasDslAny("id", "pk")) key.add(f);
        }
        return key;
    }

    /**
     * The call that takes the member an entry names, or null where the DTO does not say which one it is: a key it
     * leaves out or reads through a path, a relation in the key that is not the member's holder. Such an entry is a
     * new member, and with a key the request gives it is inserted, so one the root has already is refused.
     */
    private static String take(SourceCode c, EntitySpec e, List<FieldSpec> key, boolean given) {
        Syntax s = c.syntax();
        List<String> held = new ArrayList<String>();
        List<String> sent = new ArrayList<String>();
        boolean holder = false;
        for (FieldSpec k : key) {
            if (k.isEntityRef()) {
                // The holder is said by the list the entry is in; a second relation of the aggregate is not.
                if (holder || k.isList() || !e.sameAggregate(k.coreItemType())) return null;
                holder = true;
                continue;
            }
            FieldSpec shown = null;
            for (FieldSpec d : e.dtoFields()) {
                if (d.name().equals(k.name())) shown = d;
            }
            if (shown == null || shown.dslValue("ref") != null) return null;
            String read = s.getter("m", k.name());
            String converted = BaseTypeDtype.conversion(c, shown, true);
            if (converted != null) {
                read = s == Syntax.KOTLIN
                        ? String.format("%s?.let(%s)", read, s.lambda("e", converted))
                        : String.format(
                                "java.util.Optional.ofNullable(%s).map(%s).orElse(null)",
                                read, s.lambda("e", converted));
            }
            held.add(read);
            sent.add(s.getter("from", k.name()));
        }
        if (held.isEmpty()) return null;
        String of = held.size() == 1 ? held.get(0) : "java.util.Arrays.asList(" + String.join(", ", held) + ")";
        String is = sent.size() == 1 ? sent.get(0) : "java.util.Arrays.asList(" + String.join(", ", sent) + ")";
        return given
                ? String.format("held.takeOnce(%s, %s, %s)", RuleText.quote(e.getName()), s.lambda("m", of), is)
                : String.format("held.take(%s, %s)", s.lambda("m", of), is);
    }

    // ---- what a member keeps while it is changed where it stands --------------------

    /**
     * A member's own mapping, before its fields (20): a text the answer shows masked is not written when it comes
     * back as shown. MaskedFields does this for a root in its service; a member has none.
     */
    public static void keepShown(SourceCode c, EntitySpec e) {
        Syntax s = c.syntax();
        String type = s == Syntax.KOTLIN ? "from.javaClass" : "from.getClass()";
        for (String line : MaskedFields.keepParts(s, e, "to", "from")) {
            c.line(MapperBaseRules.REV_BODY, "        %s", line).line(MapperBaseRules.REV_BODY_EM, "        %s", line);
        }
        for (MaskedFields.Masked m : MaskedFields.of(e)) {
            String stored = s.getter("to", m.field());
            String sent = s.getter("from", m.field());
            c.writtenOnlyIf(
                    m.field(),
                    s == Syntax.KOTLIN
                            ? String.format("%s?.let { %s.apply(it) == %s } != true", stored, m.function(type), sent)
                            : String.format(
                                    "(%s == null || !%s.apply(%s).equals(%s))",
                                    stored, m.function(type), stored, sent));
        }
    }

    /**
     * A member's @snapshot is of the row its relation names: an entry that points the member to another one has it
     * taken again, by the derive() before the save. Noted before the fields are written (20), asked after them.
     */
    public static void noteSnapshotSources(SourceCode c, EntitySpec e) {
        for (List<FieldSpec> taken : snapshots(c, e)) {
            String line = String.format(
                    c.syntax() == Syntax.KOTLIN ? "        val %s = %s" : "        Object %s = %s;",
                    noted(taken),
                    source(c, e, taken));
            c.line(MapperBaseRules.REV_BODY, "%s", line).line(MapperBaseRules.REV_BODY_EM, "%s", line);
        }
    }

    public static void retakeSnapshots(SourceCode c, EntitySpec e, boolean split) {
        Syntax s = c.syntax();
        for (List<FieldSpec> taken : snapshots(c, e)) {
            String was = noted(taken);
            List<String> lines = new ArrayList<String>();
            lines.add(String.format(
                    s == Syntax.KOTLIN
                            ? "        if (%s != null && %s != %s) {"
                            : "        if(%s != null && !%s.equals(%s)){",
                    was,
                    was,
                    source(c, e, taken)));
            for (FieldSpec f : taken) {
                // Of a member with a behaviour class the setter is the entity's own.
                String clear = split
                        ? String.format("io.elasticore.springboot3.mybatis.Rows.set(to, \"%s\", null)", f.name())
                        : s.setter("to", f.name(), "null");
                lines.add("            " + s.statement(clear));
            }
            lines.add("        }");
            for (String line : lines) {
                c.line(MapperBaseRules.REV_TAIL, "%s", line).line(MapperBaseRules.REV_TAIL_EM, "%s", line);
            }
        }
    }

    /** The @snapshot fields by the relation they read through, where the mapper may point it to another row. */
    private static List<List<FieldSpec>> snapshots(SourceCode c, EntitySpec e) {
        Map<String, List<FieldSpec>> out = new LinkedHashMap<String, List<FieldSpec>>();
        for (FieldSpec f : e.allFields()) {
            String relation = relationOf(f);
            FieldSpec reference = relation == null ? null : reference(e, relation);
            // A reference given when the member is made (a behaviour class) is refused another row.
            if (reference == null || reference.isList() || !"to".equals(c.mapperTarget(reference.name()))) continue;
            List<FieldSpec> taken = out.get(relation);
            if (taken == null) {
                taken = new ArrayList<FieldSpec>();
                out.put(relation, taken);
            }
            taken.add(f);
        }
        return new ArrayList<List<FieldSpec>>(out.values());
    }

    private static String relationOf(FieldSpec snapshot) {
        String ref = snapshot.dslValue("snapshot");
        int dot = ref == null ? -1 : ref.indexOf('.');
        return dot <= 0 ? null : ref.substring(0, dot).trim();
    }

    /** The field that names the row: the id field of a reference held by its identity, else the relation. */
    private static FieldSpec reference(EntitySpec e, String relation) {
        FieldSpec named = null;
        for (FieldSpec f : e.allFields()) {
            if (relation.equals(f.dslValue("idof"))) return f;
            if (f.name().equals(relation)) named = f;
        }
        return named;
    }

    private static String noted(List<FieldSpec> taken) {
        return taken.get(0).name() + "Source";
    }

    /** The key of the row the member names now. */
    private static String source(SourceCode c, EntitySpec e, List<FieldSpec> taken) {
        Syntax s = c.syntax();
        FieldSpec reference = reference(e, relationOf(taken.get(0)));
        String read = s.getter("to", reference.name());
        String key = reference.isEntityRef() ? e.keyFieldOf(reference.coreItemType()) : null;
        if (key == null) return read;
        return s == Syntax.KOTLIN
                ? s.getter(read, key)
                : String.format("%s == null ? null : %s", read, s.getter(read, key));
    }
}
