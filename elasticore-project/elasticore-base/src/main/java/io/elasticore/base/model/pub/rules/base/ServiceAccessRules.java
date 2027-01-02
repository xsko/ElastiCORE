package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * Who may do what, and how a password is kept - said in the DSL, enforced in
 * the CoreService.
 *
 * <pre>
 * PurchaseOrder:
 *   meta: entity @root @expose @owner(customerId)
 *         @access(read=owner, create=user, cancel=owner, ship=admin)
 * Customer:
 *   fields:
 *     login:    string(10)! @login @unique
 *     password: string(255)! @password
 *     role:     UserRole @access(admin)       # only the administrator writes it
 * </pre>
 *
 * The CoreService rather than the controller: the controller is the
 * developer's after it is first written, and the service is regenerated, so
 * a rule changed in the DSL reaches every endpoint - and every other caller
 * that goes through the use case - on the next build.
 *
 * The caller is the application itself only inside CurrentUser.runAsSystem;
 * anyone else nobody signed in is a visitor, in a request or not.
 *
 * The template carries a slot at each place a check belongs; with nothing
 * declared the slots are empty and the service is what it was.
 */
public class ServiceAccessRules implements CodeRules {

    /** The template's line slots, registered empty by the service file rules. */
    public static final String[] SLOTS = {
        "accessFindAll",
        "accessDeleteBySearch",
        "accessSearch",
        "accessFindById",
        "accessCreate",
        "accessUpdate",
        "accessDelete",
        "accessUpdateAll",
        "accessUpdateBySearch"
    };

    /**
     * The template's inline slots around a search's specification and around
     * what create and update answer (carriedRows), and after the rows a delete by search found (deleteFound, the
     * lifecycle's delete guard - ServiceStateRules), empty by default.
     */
    public static final List<String> INLINE = java.util.Collections.unmodifiableList(java.util.Arrays.asList(
            "accessSpecOpen",
            "accessSpecClose",
            "deleteEachOpen",
            "deleteEachClose",
            "answerOpen",
            "answerClose",
            "deleteFound"));

    private static final String RT = "io.elasticore.springboot3.security.";
    private static final java.util.regex.Pattern ENTRY =
            java.util.regex.Pattern.compile("^\\s*([\\w*]+)\\s*=\\s*(\\S.*?)\\s*$");

    /** An entry's operation and its level expression (AccessExpression), or null when it is not one. */
    private static String[] entry(String part) {
        java.util.regex.Matcher m = ENTRY.matcher(part.replace("'", "").replace("\"", ""));
        if (!m.matches()) return null;
        AccessExpression level = AccessExpression.parse(m.group(2));
        return level == null ? null : new String[] {m.group(1), level.text()};
    }

    /** Whether the entity's service has anything to check or hash. */
    public static boolean guarded(EntitySpec e) {
        if (e.metaText("access") != null || e.metaValue("owner") != null) return true;
        // The inherited ones too: the service writes a row whole, whichever class declares the field.
        for (FieldSpec f : e.allFields()) {
            if (f.hasDsl("password") || adminOnly(f)) return true;
        }
        return false;
    }

    /** A field only the administrator writes: @access(admin) on the field. */
    static boolean adminOnly(FieldSpec f) {
        return "admin".equalsIgnoreCase(trim(f.dslValue("access")));
    }

    /** Whether the key is generated - a sequence, @genid, or a raw @jpa:GeneratedValue - rather than sent. */
    public static boolean keyGenerated(FieldSpec pk) {
        if (pk.generationType() != null
                || pk.hasDslAny("sequence", "genid", "generated", "identity", "autoincrement")) return true;
        for (String line : pk.nativeAnnotationLines()) {
            if (line.contains("GeneratedValue")) return true;
        }
        return false;
    }

    /**
     * The levels @access declares, operation -> level; "*" holds the default.
     * An entry that does not read as operation=level is reported by the
     * build, rather than found when the application refuses to start.
     */
    static Map<String, String> levels(EntitySpec e, boolean warn) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        String declared = e.metaText("access");
        if (declared == null || declared.trim().isEmpty()) return out;
        for (String part : declared.split(",")) {
            if (part.trim().isEmpty()) continue;
            String[] entry = entry(part);
            if (entry == null) {
                if (warn) {
                    io.elasticore.base.util.ConsoleLog.storeLog(
                            "DSL_WARN",
                            String.format(
                                    "[%s] %s @access: '%s' is not operation=level (public, user, owner, admin, none);"
                                            + " the application would refuse to start.",
                                    e.domainClassName(), e.getName(), part.trim()));
                }
                continue;
            }
            out.put(entry[0], entry[1]);
        }
        return out;
    }

    /** The level a read is at: what "read" says, else "*", else admin; public with no @access. */
    public static String readLevel(String declaration) {
        if (declaration == null || declaration.trim().isEmpty()) return "public";
        String star = null;
        for (String part : declaration.split(",")) {
            String[] entry = entry(part);
            if (entry == null) continue;
            if ("read".equals(entry[0])) return entry[1];
            if ("*".equals(entry[0])) star = entry[1];
        }
        return star != null ? star : "admin";
    }

    /**
     * May it be written: whether a DTO field carrying a whole row of another
     * entity is left out of the DTO -> entity mapping - when that entity is
     * not anyone's to read (read=public|MANAGER is anyone's). A row sent in a
     * create or update never writes the referenced one, cascade included;
     * its key still points the relation. Not whether it is shown: that is
     * nestedIsVisible.
     */
    public static boolean nestedNotWritten(EntitySpec e, FieldSpec f) {
        return !anyones(nestedReadLevel(e, f));
    }

    /** Whether anyone reads rows of that level; null is no level. */
    private static boolean anyones(String level) {
        AccessExpression read = level == null ? null : AccessExpression.parse(level);
        return level == null || (read != null && read.isPublic());
    }

    /**
     * The read level of the entity a DTO field carries a whole row of - as the entity or as its DTO - or null: no
     * such row, an entity without @access (a member of the holder's own aggregate, usually), or a list of members
     * whose level says no more than the holder's.
     */
    private static String nestedReadLevel(EntitySpec e, FieldSpec f) {
        if (f.isBaseType() || f.dslValue("ref") != null) return null;
        String type = simple(f.isList() ? nestedDtoType(f) : f.typeName());
        if (!f.isList()) {
            String level = e.readLevelOf(type);
            if (level == null && type.endsWith("DTO")) {
                String entity = e.dtoTemplateEntity(type);
                level = e.readLevelOf(
                        entity != null && !entity.isEmpty() ? entity : type.substring(0, type.length() - 3));
            }
            if (level != null) return level;
        }
        // A list of rows, and a row of another domain, are read the same way where the mapper fills the field. The
        // 2.x-compatible output fills them as it did.
        if (!filled(e, f) || ctx(e).compatible()) return null;
        return levelOfRows(e, f, type);
    }

    private static String levelOfRows(EntitySpec e, FieldSpec f, String type) {
        String here = rowHere(e, type);
        if (here == null) return readLevelOf(rowBehind(f));
        return f.isList() && readWithTheHolder(e, here) ? null : e.readLevelOf(here);
    }

    /**
     * Whether the 3.0 output leaves this list of rows out of the DTO (access-dto-nested), asked of a DTO's spec no file
     * is being written of: the contract tests send and check what a request can carry.
     */
    public static boolean listLeftOut(EntitySpec e, FieldSpec f) {
        if (!f.isList() || f.isBaseType() || f.dslValue("ref") != null || !filled(e, f)) return false;
        return !visible(e, levelOfRows(e, f, simple(nestedDtoType(f))));
    }

    /**
     * Whether an entity is a member of the holder's own aggregate without an API of its own - its rows are read through
     * the holder alone - and everyone who may read the holder passes its level too: an order's lines that repeat the
     * order's read=owner. They are part of the order, carried and written with it.
     */
    private static boolean readWithTheHolder(EntitySpec e, String member) {
        String holder = holderOf(e);
        String aggregate = e.aggregateOf(member);
        if (aggregate == null || !aggregate.equals(e.aggregateOf(holder))) return false;
        if (member.equals(aggregate) || member.equals(holder) || e.guardedWithApi(member)) return false;
        String read = e.readLevelOf(holder);
        AccessExpression holderRead = AccessExpression.parse(read == null ? "public" : read);
        return holderRead != null && holderRead.impliesOfAPart(AccessExpression.parse(e.readLevelOf(member)));
    }

    /**
     * The entity whose readers a DTO is answered to: the one its spec is named after - or, of a @searchResult DTO,
     * whose own spec does not carry its entity, the one it names.
     */
    private static String holderOf(EntitySpec e) {
        if (e.knowsEntityFields()) return e.getName();
        String named = e.metaProperty("searchresult", "entity");
        if (named == null) named = e.metaValue("searchresult");
        return named == null || named.trim().isEmpty() ? e.getName() : named.trim();
    }

    /** The entity of this domain whose row a type is - itself, or what a DTO of this domain is made from - or null. */
    private static String rowHere(EntitySpec e, String type) {
        if (e.isKnownEntity(type)) return type;
        String made = e.dtoTemplateEntity(type);
        if (made.isEmpty() && type.endsWith("DTO")) made = type.substring(0, type.length() - 3);
        return e.isKnownEntity(made) ? made : null;
    }

    /**
     * Whether the mapper fills a DTO field: the entity behind the DTO has the field too. One only the DTO declares is
     * the application's own to fill.
     */
    private static boolean filled(EntitySpec e, FieldSpec f) {
        if (!e.knowsEntityFields()) {
            io.elasticore.base.model.entity.Entity answered = entityNamed(holderOf(e));
            return answered != null && answered.getAllFieldListMap().get(f.name()) != null;
        }
        for (FieldSpec own : e.allFields()) {
            if (own.name().equals(f.name())) return true;
        }
        return false;
    }

    /**
     * The entity whose rows a DTO field carries, of whatever domain: its type, or what the DTO it crosses as is made
     * from (@template, @searchResult). Null for a list without a DTO for its items (@dtype), which no DTO carries.
     */
    private static io.elasticore.base.model.entity.Entity rowBehind(FieldSpec f) {
        String type = simple(f.isList() ? nestedDtoType(f) : f.typeName());
        if (!f.isList()) {
            io.elasticore.base.model.entity.Entity entity = entityNamed(type);
            if (entity != null) return entity;
        }
        io.elasticore.base.model.dto.DataTransfer dto = dtoNamed(type);
        if (dto == null) return null;
        String made = io.elasticore.base.model.dto.TemplateList.namesOf(dto.getMetaInfo());
        if (made == null) {
            made = dto.getMetaInfo()
                    .getMetaAnnotationValue(
                            io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCH_RESULT_NAME);
        }
        if (made == null) made = type.endsWith("DTO") ? type.substring(0, type.length() - 3) : type;
        return entityNamed(made.trim());
    }

    /** The level the rows of an entity are read at, or null when it says no @access. */
    public static String readLevelOf(io.elasticore.base.model.entity.Entity entity) {
        io.elasticore.base.model.core.Annotation access =
                entity == null ? null : entity.getMetaInfo().getMetaAnnotation("access");
        if (access == null) return null;
        return readLevel(
                access.getValue() != null
                        ? access.getValue()
                        : io.elasticore.base.model.pub.rules.verify.SpecFactory.keyValues(access));
    }

    /**
     * A row of another entity travels in a DTO only if everyone who may read
     * the holder may read it too (nestedIsVisible) - or, under config:
     * nestedRows: public, only if anyone may read it: a ticket must not hand its
     * readers the agent behind it when only that agent may read the agent,
     * while a coverage read at user carries a product read at user. The
     * identity stays; the row does not. Where a row travels for the holder's
     * readers, it does so in what a read answers; what a write answers leaves
     * it out (carriedRows).
     */
    @Rule(value = "access-dto-nested", target = "dto", order = 0)
    void nested(EntitySpec e, FieldSpec f) {
        // A key DTO holds the key alone: no row is carried by it, or left out of it (issue 615).
        boolean keyOnly = e.keyDtoClassName() != null && !ctx(e).compatible();
        if (nestedIsVisible(e, f)) {
            if (!keyOnly) noteCarriedRow(e, f);
            return;
        }
        ctx(e).removeField(f);
        if (keyOnly) return;
        // Under public, a row the default would carry says which setting keeps it out.
        String level = nestedReadLevel(e, f);
        String hint = !readersCarry(e) && readImplies(e.readLevelOf(holderOf(e)), level)
                ? " Every reader of " + e.getName() + " may read it: config: " + NESTED_ROWS
                        + ": public in env.yml keeps it out (readers, the default, carries it)."
                : "";
        // A list has no identity beside it.
        String type = simple(f.isList() ? nestedDtoType(f) : f.typeName());
        String stays = f.isList() ? "" : " Its identity stays.";
        // A member without an API of its own is read through its root alone: a level there guards nothing else.
        String member = rowHere(e, type);
        if (member != null
                && !member.equals(e.getName())
                && e.getName().equals(e.aggregateOf(member))
                && !e.guardedWithApi(member)) {
            stays += " " + member + " is a member of " + e.getName() + "'s aggregate and has no API of its own:"
                    + " take its @access out, and it is read as " + e.getName() + " is.";
        }
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                "[%s] %s.%s is left out: %s is read under @access(read=%s), and a DTO carrying it would show it"
                        + " to whoever reads %s.%s%s",
                e.domainClassName(), e.getName(), f.name(), type, level, e.getName(), stays, hint));
    }

    /**
     * A row this DTO carries because readers is the default from 3.1, and that
     * 3.0's default (public) left out - for elcoreMigrationCheck (issue 406). A
     * domain that said nestedRows: readers carried it in 3.0 already: 3.0 read
     * readers, in any case, as the one value that carries; any other value was
     * public there. (3.0 did not read blueprint/env.yml: a readers said only
     * there is not told apart - the report's root env.yml item names that file.)
     */
    private static void noteCarriedRow(EntitySpec e, FieldSpec f) {
        String level = nestedReadLevel(e, f);
        if (level == null || !nestedNotWritten(e, f)) return;
        if ("readers".equalsIgnoreCase(trim(e.config(NESTED_ROWS)))) return;
        io.elasticore.base.model.pub.rules.UpgradeNotes.record(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.CARRIED_ROW,
                "[" + e.domainClassName() + "] " + e.getName() + "." + f.name(),
                simple(f.isList() ? nestedDtoType(f) : f.typeName()) + ", read=" + level);
    }

    /**
     * A DTO field read through a relation (@ref(assignee.login)) is written
     * back into the related row on the way in - past every check that row's
     * own service makes. Whoever may update a ticket renamed the assignee's
     * login, or stored a password hash of their own making and signed in as
     * the assignee. So a @ref into an entity that says who may write it
     * (guarded: @access, @owner, a @password or an @access(admin) field) is
     * read-only, as the DDD bundles make every @ref into another aggregate;
     * a @ref onto the related row's key still points the relation at a row.
     * A @password is not read through a @ref either: the DTO does not carry
     * it (access-dto-ref-password).
     *
     * Runs before the mapper's own rules at 20, which read what it states.
     */
    @Rule(value = "access-mapper-ref", target = "mapper", order = 10)
    void refsIntoGuardedRowsAreReadOnly(EntitySpec e) {
        SourceCode c = ctx(e);
        for (FieldSpec f : e.dtoFields()) {
            io.elasticore.base.model.entity.Entity target = refEntity(e, f);
            if (target == null || !guarded(target)) continue;
            c.refReadOnly(f.name());
            if (refsAPassword(e, f)) c.refHidden(f.name());
        }
    }

    /**
     * A whole row of another entity carried as a DTO (member: Member
     * {@literal @}OneToOne {@literal @}cascade(merge) {@literal @}dtype(MemberDTO)) is
     * mapped onto the relation on the way in, and the cascade saves it - past
     * every check the row's own service makes. Whoever may update a profile
     * rewrote the member's login, or stored a password hash of their own
     * making and signed in as that member. So the reverse mapping does not
     * write a cascaded relation into an entity that says who may write it
     * (guarded, as for @ref): the row is changed through its own service.
     * A relation the DTO also points by key (memberMemberId) is still
     * pointed by it; a list of another domain's rows, which the mapper does
     * write back, is not written either.
     *
     * A relation without a cascade is left alone: saving the outer row does
     * not save the related one, so its fields are not written by it.
     *
     * Runs before the mapper's own rules at 20, which read what it states.
     */
    @Rule(value = "access-mapper-nested", target = "mapper", order = 10)
    void nestedGuardedRowsAreNotWritten(EntitySpec e) {
        SourceCode c = ctx(e);
        java.util.Set<String> inDto = new java.util.HashSet<String>();
        for (FieldSpec d : e.dtoFields()) inDto.add(d.name());
        List<FieldSpec> walk = e.allFields();
        for (FieldSpec f : walk) {
            if (f.isBaseType() || f.dslValue("ref") != null || !cascades(f)) continue;
            // A member of this root's own aggregate arrives with it, by design
            // (ddd-mapper-members); what only a service may write in it is
            // kept out by ddd-mapper-member-guards.
            if (c.isWrittenByRoot(f.name())) continue;
            io.elasticore.base.model.entity.Entity target =
                    entityNamed(simple(f.isList() ? f.coreItemType() : f.typeName()));
            if (target == null || !guarded(target)) continue;
            c.systemManaged(f.name());
            // Said where the DTO would have carried the row in.
            String dto = nestedDtoType(f);
            if (!inDto.contains(f.name()) || dto == null || !isDto(e, dto)) continue;
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s is not written from the DTO: %s says who may write it (@access, @owner, @password),"
                            + " and the cascade would save the row past those checks. Change it through its own"
                            + " service; a key the DTO sends still points the relation.",
                    e.domainClassName(), e.getName(), f.name(), target.getIdentity().getName()));
        }
    }

    /** Whether saving the owning row saves this relation's rows too: @cascade, or a JPA cascade written natively. */
    public static boolean cascades(FieldSpec f) {
        if (f.hasDsl("cascade")) return true;
        for (String line : f.nativeAnnotationLines()) {
            if (NATIVE_CASCADE.matcher(line).find()) return true;
        }
        return false;
    }

    /** A relation annotation with a cascade attribute: @OneToOne(cascade = CascadeType.ALL). */
    private static final java.util.regex.Pattern NATIVE_CASCADE = java.util.regex.Pattern.compile(
            "(?i)\\b(OneToOne|OneToMany|ManyToOne|ManyToMany)\\s*\\([^)]*\\bcascade\\s*=");

    /** The DTO type a relation crosses as - @dtype, without List, or the field's own item type. */
    private static String nestedDtoType(FieldSpec f) {
        String declared = trim(f.dslValue("dtype"));
        if (declared != null && !declared.isEmpty()) {
            int s = declared.indexOf('<');
            int t = declared.lastIndexOf('>');
            return s >= 0 && t > s ? declared.substring(s + 1, t).trim() : declared;
        }
        return simple(f.isList() ? f.coreItemType() : f.typeName());
    }

    /** Whether the type is a DTO of this domain or of another one. */
    private static boolean isDto(EntitySpec e, String type) {
        return e.isKnownDto(type) || dtoNamed(type) != null;
    }

    private static io.elasticore.base.model.dto.DataTransfer dtoNamed(String type) {
        try {
            io.elasticore.base.ECoreModelContext context =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            return context == null
                    ? null
                    : context.findModelComponent(type, io.elasticore.base.model.dto.DataTransfer.class);
        } catch (Throwable t) {
            return null;
        }
    }

    /** A related row's @password is never handed out, and never written through another entity. */
    @Rule(value = "access-dto-ref-password", target = "dto", order = 0)
    void noPasswordThroughRef(EntitySpec e, FieldSpec f) {
        if (!refsAPassword(e, f)) return;
        ctx(e).removeField(f);
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                "[%s] %s DTO field %s is left out: @ref(%s) reads a @password, which is never handed out or"
                        + " written through another entity.",
                e.domainClassName(), e.getName(), f.name(), trim(f.dslValue("ref"))));
    }

    /** Whether a DTO field's @ref(relation.field) reads a field marked @password (the contract tests ask it too). */
    public static boolean refsAPassword(EntitySpec e, FieldSpec f) {
        String[] path = String.valueOf(f.dslValue("ref")).split("\\.", -1);
        List<io.elasticore.base.model.entity.Entity> through = refThrough(e, f);
        if (through.isEmpty() || through.size() != path.length - 1) return false;
        io.elasticore.base.model.entity.Field read =
                fieldOf(through.get(through.size() - 1), path[path.length - 1].trim());
        return read != null && read.hasAnnotation("password");
    }

    /**
     * The rows and value objects a DTO field's @ref goes through, the one it reads the value from last: Box and Pin of
     * {@code @ref(box.pin.tel)}. As many as the path has parts but one, unless a part names none.
     */
    public static List<io.elasticore.base.model.entity.Entity> refThrough(EntitySpec e, FieldSpec f) {
        List<io.elasticore.base.model.entity.Entity> out = new ArrayList<io.elasticore.base.model.entity.Entity>();
        io.elasticore.base.model.entity.Entity at = refEntity(e, f);
        String[] path = String.valueOf(f.dslValue("ref")).split("\\.", -1);
        for (int i = 1; at != null; i++) {
            out.add(at);
            if (i >= path.length - 1) break;
            io.elasticore.base.model.entity.Field next = fieldOf(at, path[i].trim());
            at = next == null
                            || next.getTypeInfo().isBaseType()
                            || next.getTypeInfo().isList()
                    ? null
                    : entityNamed(simple(next.getTypeInfo().getDefaultTypeName()));
        }
        return out;
    }

    static io.elasticore.base.model.entity.Field fieldOf(io.elasticore.base.model.entity.Entity entity, String name) {
        io.elasticore.base.model.core.ListMap<String, io.elasticore.base.model.entity.Field> fields =
                entity.getAllFieldListMap();
        return fields == null ? null : fields.get(name);
    }

    /**
     * The entity a DTO field's @ref(relation.field) reads through, or null -
     * the relation looked for the way the mapper looks for it: the entity's
     * full field list first, the field's own declared type second.
     */
    static io.elasticore.base.model.entity.Entity refEntity(EntitySpec e, FieldSpec f) {
        String ref = f.dslValue("ref");
        if (ref == null) return null;
        String[] path = ref.split("\\.");
        if (path.length < 2 || path[0].trim().isEmpty() || path[1].trim().isEmpty()) return null;
        // A capital first letter names the field it does once lower-cased, as the mapper reads it (issue 479).
        String read = MapperBaseRules.refRelation(e, f, false);
        String relation = read != null ? read.trim() : path[0].trim();
        String type = null;
        for (FieldSpec rel : e.allFields()) {
            if (rel.name().equals(relation)) {
                type = rel.isList() ? null : rel.typeName();
                break;
            }
        }
        if (type == null) type = e.typeOfField(relation);
        type = simple(type);
        if (type.isEmpty()) return null;
        io.elasticore.base.model.entity.Entity found = entityNamed(type);
        if (found == null && e.isKnownDto(type) && !e.dtoTemplateEntity(type).isEmpty()) {
            found = entityNamed(e.dtoTemplateEntity(type));
        }
        return found;
    }

    static io.elasticore.base.model.entity.Entity entityNamed(String name) {
        try {
            io.elasticore.base.ECoreModelContext context =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            return context == null ? null
                    : context.findModelComponent(name, io.elasticore.base.model.entity.Entity.class);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Whether an entity of the model says who may write it: guarded(EntitySpec), read off the model. */
    public static boolean guarded(io.elasticore.base.model.entity.Entity entity) {
        io.elasticore.base.model.MetaInfo meta = entity.getMetaInfo();
        if (meta != null && meta.hasMetaAnnotation("access", "owner")) return true;
        io.elasticore.base.model.core.ListMap<String, io.elasticore.base.model.entity.Field> fields =
                entity.getAllFieldListMap();
        if (fields == null) return false;
        for (io.elasticore.base.model.entity.Field f : fields.values()) {
            if (f.hasAnnotation("password")) return true;
            if ("admin".equalsIgnoreCase(trim(f.getAnnotationValue("access")))) return true;
        }
        return false;
    }

    /**
     * No DTO default for what only the administrator writes: sent back on
     * every update, the default reset it - an administrator saving a
     * telephone demoted an administrator. The entity keeps the default.
     */
    @Rule(value = "access-dto-default", target = "dto", order = 32)
    void noDefault(EntitySpec e, FieldSpec f) {
        if (!adminOnly(f) || !f.hasDsl("default")) return;
        ctx(e).field(f).noInitial().removeAnnotation("lombok.Builder");
    }

    /**
     * An entity's meta line is its own: a child does not take the parent's {@code @access} over. One served
     * without its own, under a parent that has one, is open to anyone - said, as nothing in the child shows it.
     */
    private static boolean warnParentsAccess(EntitySpec e) {
        if (e.metaText("access") != null || e.parentName() == null) return false;
        java.util.Set<String> seen = new java.util.HashSet<String>();
        String parent = e.parentName().trim();
        while (parent != null && seen.add(parent)) {
            io.elasticore.base.model.entity.Entity entity = entityNamed(parent);
            io.elasticore.base.model.MetaInfo meta = entity == null ? null : entity.getMetaInfo();
            if (meta == null) return false;
            // A parent that says whose the row is means it to be kept, as one with @access does.
            if (meta.hasMetaAnnotation("access", "owner")) {
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                        "[%s] %s has no @access, and its parent %s's"
                                + (meta.hasMetaAnnotation("access") ? "" : " @owner")
                                + " is not inherited: its service"
                                + " checks nobody who reads or changes a %s. Write @access on %s too (@access(*=public) where that is meant).",
                        e.domainClassName(),
                        e.getName(),
                        parent,
                        e.getName(),
                        e.getName()));
                return true;
            }
            parent = trim(meta.getMetaAnnotationValue("extend"));
        }
        return false;
    }

    /** The rule that writes the service's checks. */
    public static final String SERVICE_RULE = "service-access";

    /** {@code @owner} is what a level names: alone it asks nothing of a caller, and nothing in the service shows it. */
    private static void warnOwnerAlone(EntitySpec e) {
        if (e.metaText("access") != null || e.metaValue("owner") == null) return;
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                "[%s] %s @owner names whose the row is; without @access nothing is checked: write @access(...)",
                e.domainClassName(), e.getName()));
    }

    @Rule(value = SERVICE_RULE, target = "service", order = 40)
    void access(EntitySpec e) {
        // The first says to write @access as well.
        if (!warnParentsAccess(e)) warnOwnerAlone(e);
        if (!guarded(e)) return;
        SourceCode c = ctx(e);
        boolean kt = c.syntax() == Syntax.KOTLIN;

        String entity = e.getName();
        String dto = entity + "DTO";
        String srch = e.searchDtoClassName();
        Map<String, String> levels = levels(e, true);
        FieldSpec owner = ownerField(e);
        String ownerType = owner == null ? null : idType(owner.typeName());
        if (owner != null && ownerType == null) {
            io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                    "[%s] %s @owner(%s): an owner is a long, int, string or UUID identity; %s is none, so owner-level"
                            + " operations are the administrator's.", e.domainClassName(), entity, owner.name(), owner.typeName()));
            owner = null;
        }
        if (owner == null && mentionsOwner(levels)) {
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] %s @access has owner-level operations but no @owner field resolves%s - they are the"
                                    + " administrator's alone until @owner names the identity that holds the owner.%s",
                            e.domainClassName(),
                            entity,
                            e.metaValue("owner") == null ? "" : " (@owner(" + e.metaValue("owner") + "))",
                            ownerThroughReference(e)));
        }
        FieldSpec pk = e.servedKeyField();
        boolean ownerIsKey = owner != null && pk != null && owner.name().equals(pk.name());
        boolean keyGenerated = pk != null && keyGenerated(pk);
        List<FieldSpec> passwords = new ArrayList<FieldSpec>();
        List<FieldSpec> adminOnly = new ArrayList<FieldSpec>();
        for (FieldSpec f : e.allFields()) {
            if (f.hasDsl("password")) passwords.add(f);
            if (adminOnly(f)) adminOnly.add(f);
        }
        // What the DTO brings of them. One it leaves out ("--") has no property to check there and is written by
        // nobody:
        // a create leaves it as the entity starts, an update as the row holds it.
        List<FieldSpec> sentPasswords = sent(e, passwords);
        List<FieldSpec> sentAdminOnly = new ArrayList<FieldSpec>();
        // One the DTO holds as another type - a relation's row as its DTO - has no value to copy back: it is taken out
        // of
        // what anyone else sends, and the key beside it says the stored row.
        List<String> cleared = new ArrayList<String>();
        Map<String, String> storedKeys = new LinkedHashMap<String, String>();
        for (FieldSpec f : e.allFields()) {
            for (Map.Entry<String, String> key : e.relationKeys(f.name()).entrySet()) {
                String row = getter(kt, "entity", f.name());
                FieldSpec joined = joinedOn(e, f, key.getValue());
                storedKeys.put(
                        key.getKey(),
                        joined != null
                                ? getter(kt, "entity", joined.name())
                                : kt
                                        ? row + "?." + key.getValue()
                                        : row + " == null ? null : " + getter(false, row, key.getValue()));
            }
        }
        for (FieldSpec f : adminOnly) {
            if (e.leftOutOfDto(f.name())) continue;
            if (!heldAsAnother(e, f, c)) {
                sentAdminOnly.add(f);
                continue;
            }
            cleared.add(f.name());
            keepsItsRow(e, f);
        }
        boolean ownerSent = owner != null && !e.leftOutOfDto(owner.name());

        // The slots.
        c.varLine("accessFindAll", stmt(kt, "accessAll(\"read\")"))
                .varLine("accessDeleteBySearch", stmt(kt, "accessAll(\"delete\")"))
                .varLine("accessSearch", stmt(kt, "accessSearch(searchDTO)"))
                .varLine("accessFindById", kt ? ".filter { readable(it) }" : ".filter(this::readable)")
                .varLine("accessRead", stmt(kt, "ACCESS.require(currentUser, \"read\")"))
                .varLine("accessCreate", stmt(kt, "accessCreate(dto)"))
                .varLine("accessUpdate", stmt(kt, "accessUpdate(entity, dto)"))
                .varLine("accessUpdateAll", stmt(kt, "accessUpdateAll(dto)"));
        // JPA, whose update by search hands on a Specification: ahead of the application's condition (searchCondition).
        c.varLine("accessUpdateBySearch", stmt(kt, "accessAll(\"update\")"));
        // A MyBatis service hands the owner to the mapper, whose XML compares it;
        // a MongoDB one to the repository's Criteria.
        boolean mybatis = "mybatis".equals(c.varValue("persistence")) || "mongo".equals(c.varValue("persistence"));
        if (mybatis) c.var("ownerArg", "ownedOnly()");
        else c.var("accessSpecOpen", "ownedOnly(").var("accessSpecClose", ")");
        String repo = orDefault(c.varValue("cmdRef"), "repository");
        String id = orDefault(c.varValue("pkDtoInfo2"), pk == null ? "id" : pk.name());
        c.varLine("accessDelete", stmt(kt, String.format("accessDelete(%s.findById(%s).orElse(null))", repo, id)));

        String policy = policyArguments(e).literal();
        String ownerRead = owner == null ? "null" : getter(kt, "entity", owner.name());

        Lines m = new Lines(kt);
        // ---- what the service holds
        if (kt) {
            m.add("/** Who is asking: a visitor unless signed in, the application itself inside CurrentUser.runAsSystem. */")
             .add("@set:org.springframework.beans.factory.annotation.Autowired(required = false)")
             .add("protected var currentUser: %sCurrentUser = %sSessionCurrentUser()", RT, RT).add("");
            if (!passwords.isEmpty()) {
                m.add("/** How a password is kept: the application's PasswordHasher bean, or PBKDF2. */")
                 .add("@set:org.springframework.beans.factory.annotation.Autowired(required = false)")
                 .add("protected var passwordHasher: %sPasswordHasher = %sPasswordHasher.standard()", RT, RT).add("");
            }
        } else {
            m.add("/** @access of the DSL. */")
                    .add("protected static final %sAccessPolicy ACCESS =", RT)
                    .add("        %sAccessPolicy.parse(%s);", RT, policy)
                    .add("")
                    .add(
                            "/** Who is asking: a visitor unless signed in, the application itself inside CurrentUser.runAsSystem. */")
                    .add("protected %sCurrentUser currentUser = new %sSessionCurrentUser();", RT, RT)
                    .add("")
                    .add("/** The application's CurrentUser bean, when it has one - Spring Security's, say. */")
                    .add("@org.springframework.beans.factory.annotation.Autowired(required = false)")
                    .add("public void setCurrentUser(%sCurrentUser currentUser) {", RT)
                    .add("    this.currentUser = currentUser;")
                    .add("}")
                    .add("");
            if (!passwords.isEmpty()) {
                m.add("/** How a password is kept: PBKDF2 unless the application has a PasswordHasher bean. */")
                 .add("protected %sPasswordHasher passwordHasher = %sPasswordHasher.standard();", RT, RT).add("")
                 .add("@org.springframework.beans.factory.annotation.Autowired(required = false)")
                 .add("public void setPasswordHasher(%sPasswordHasher passwordHasher) {", RT)
                 .add("    this.passwordHasher = passwordHasher;")
                 .add("}").add("");
            }
        }

        // ---- over many rows
        m.fun("accessAll", "operation: String", "String operation")
         .stmt("ACCESS.requireAll(currentUser, operation)")
         .end();
        m.fun("accessSearch", "searchDTO: " + srch, srch + " searchDTO")
         .stmt("ACCESS.require(currentUser, \"read\")")
         .end();

        // ---- a search narrowed to the caller's own rows, by an equality on the owner
        m.add("/** A search narrowed to the caller's own rows where read is the owner's: an equality, whatever the field searches by. */");
        if (kt && mybatis) {
            m.add("private fun ownedOnly(): Any? {");
            if (owner != null) {
                m.add("    val owner = ACCESS.ownerFilter(currentUser, \"read\") ?: return null")
                        .add("    return %sAccessPolicy.`as`(owner, %s::class.javaObjectType)", RT, ktId(ownerType));
            } else {
                m.add("    ACCESS.ownerFilter(currentUser, \"read\") ?: return null")
                        .add(
                                "    throw %sForbiddenException(\"%s is read by its owner, and names none (@owner)\")",
                                RT, entity);
            }
            m.add("}").add("");
        } else if (kt) {
            m.add("private fun ownedOnly(spec: Specification<%s>): Specification<%s> {", entity, entity)
             .add("    val owner = ACCESS.ownerFilter(currentUser, \"read\") ?: return spec");
            if (owner != null) {
                m.add("    val id = %sAccessPolicy.`as`(owner, %s::class.javaObjectType)", RT, ktId(ownerType))
                        .add(
                                "    return spec.and(Specification<%s> { r, _, cb -> cb.equal(r.get<Any>(\"%s\"), id) })",
                                entity, owner.name());
            } else {
                m.add("    throw %sForbiddenException(\"%s is read by its owner, and names none (@owner)\")", RT, entity);
            }
            m.add("}").add("");
        } else if (mybatis) {
            m.add("private Object ownedOnly() {")
             .add("    Object owner = ACCESS.ownerFilter(currentUser, \"read\");")
             .add("    if (owner == null) return null;");
            if (owner != null) {
                m.add("    return %sAccessPolicy.as(owner, %s.class);", RT, ownerType);
            } else {
                m.add("    throw new %sForbiddenException(\"%s is read by its owner, and names none (@owner)\");", RT, entity);
            }
            m.add("}").add("");
        } else {
            m.add("private Specification<%s> ownedOnly(Specification<%s> spec) {", entity, entity)
             .add("    Object owner = ACCESS.ownerFilter(currentUser, \"read\");")
             .add("    if (owner == null) return spec;");
            if (owner != null) {
                m.add("    final %s id = %sAccessPolicy.as(owner, %s.class);", ownerType, RT, ownerType)
                 .add("    Specification<%s> mine = (r, q, cb) -> cb.equal(r.get(\"%s\"), id);", entity, owner.name())
                 .add("    return spec == null ? mine : spec.and(mine);");
            } else {
                m.add("    throw new %sForbiddenException(\"%s is read by its owner, and names none (@owner)\");", RT, entity);
            }
            m.add("}").add("");
        }

        // ---- one row
        m.fun("readable", "entity: " + entity, entity + " entity", "Boolean", "boolean")
         .stmt("ACCESS.require(currentUser, \"read\")")
         .ret("ACCESS.owns(currentUser, \"read\", " + ownerRead + ")")
         .end();
        m.fun("accessWrite", "entity: " + entity + ", operation: String", entity + " entity, String operation")
         .stmt("ACCESS.require(currentUser, operation)");
        if (kt) {
            m.add("    if (!ACCESS.owns(currentUser, operation, %s))", ownerRead)
                    .add(
                            "        throw %s(\"%s not found\")",
                            orDefault(c.varValue("notFoundException"), "EntityNotFoundException"), entity);
        } else {
            m.add("    if (!ACCESS.owns(currentUser, operation, %s))", ownerRead)
                    .add(
                            "        throw new %s(\"%s not found\");",
                            orDefault(c.varValue("notFoundException"), "EntityNotFoundException"), entity);
        }
        m.end();

        // ---- delete: who may not is told the same whether the row is there or not
        m.add(
                "/** Who may delete no row is refused before it is said whether there is one; a missing row is as another's. */");
        m.fun("accessDelete", "entity: " + entity + "?", entity + " entity")
                .stmt("ACCESS.require(currentUser, \"delete\")");
        String whose = owner == null
                ? "null"
                : kt ? "entity?." + owner.name() : "entity == null ? null : " + getter(false, "entity", owner.name());
        m.add("    if (!ACCESS.owns(currentUser, \"delete\", %s))", whose)
                .add(
                        kt ? "        throw %s(\"%s not found\")" : "        throw new %s(\"%s not found\");",
                        orDefault(c.varValue("notFoundException"), "EntityNotFoundException"),
                        entity);
        m.end();

        // ---- create: the owner is whoever is signed in, unless the administrator says otherwise
        m.fun("accessCreate", "dto: " + dto, dto + " dto")
         .stmt("ACCESS.require(currentUser, \"create\")");
        FieldSpec claimed = owner == null ? null : (!ownerIsKey || !keyGenerated) ? owner : null;
        if (claimed != null) {
            String idOf = kt
                    ? String.format(
                            "%sAccessPolicy.`as`(currentUser.id(), %s::class.javaObjectType)", RT, ktId(ownerType))
                    : String.format("%sAccessPolicy.as(currentUser.id(), %s.class)", RT, ownerType);
            if (ownerIsKey) {
                // Keyed by its owner: a visitor has no identity to key it by.
                if (kt) m.add("    if (!ACCESS.isAdmin(currentUser) && !currentUser.signedIn()) throw %sNotSignedInException(\"Sign in to create %s\")", RT, entity);
                else m.add("    if (!ACCESS.isAdmin(currentUser) && !currentUser.signedIn()) throw new %sNotSignedInException(\"Sign in to create %s\");", RT, entity);
            }
            if (ownerSent) {
                m.add("    // Whoever is signed in owns what they create - a visitor's claim is cleared, not kept.");
                if (kt) m.add("    if (!ACCESS.isAdmin(currentUser)) dto.%s = %s", claimed.name(), idOf);
                else m.add("    if (!ACCESS.isAdmin(currentUser)) dto.%s(%s);", setterName(claimed.name()), idOf);
            }
        }
        for (FieldSpec f : sentAdminOnly) {
            String fallback = kt ? entity + "()." + f.name() : "new " + entity + "()." + getterName(f.name()) + "()";
            if (kt) {
                m.add("    if (!ACCESS.isAdmin(currentUser) || dto.%s == null) dto.%s = %s", f.name(), f.name(), fallback);
            } else {
                m.add("    if (!ACCESS.isAdmin(currentUser) || dto.%s() == null) dto.%s(%s);",
                        getterName(f.name()), setterName(f.name()), fallback);
            }
        }
        if (!cleared.isEmpty() || !storedKeys.isEmpty()) {
            m.add("    // Which row it points at is not this caller's to say.");
            m.add("    if (!ACCESS.isAdmin(currentUser)) {");
            for (String name : cleared) setNull(m, kt, name);
            for (String name : storedKeys.keySet()) setNull(m, kt, name);
            m.add("    }");
        }
        for (FieldSpec f : sentPasswords) {
            // The entity's default, which the DTO does not carry (DtoDefaults): put on it here, so that it is hashed
            // too.
            if (!f.hasDsl("default") || adminOnly.contains(f)) continue;
            if (kt) m.add("    dto.%s = dto.%s ?: %s().%s", f.name(), f.name(), entity, f.name());
            else
                m.add(
                        "    if (dto.%s() == null) dto.%s(new %s().%s());",
                        getterName(f.name()), setterName(f.name()), entity, getterName(f.name()));
        }
        String login = e.hasMeta("signin") ? loginField(e) : null;
        if (login != null && e.leftOutOfDto(login)) login = null;
        if (login != null) m.stmt("loginIsFree(" + getter(kt, "dto", login) + ")");
        m.stmt("hashPasswords(dto)").end();
        if (login != null) loginIsFree(m, e, c, kt, login);

        // ---- a @readonly owner: no request carries it, and the mapper does
        // not write it, so the claim above never reached the row - stored
        // without an owner, its owner was answered 404. It is claimed on the
        // entity instead, for every signed-in caller (the administrator too:
        // no request can name another owner); inside runAsSystem it is left
        // as the application set it. On update the mapper leaves the stored
        // value, for everyone. An owner the DTO leaves out ("--") is claimed the same way.
        if (claimed != null && (WriteGuardRules.setByTheServer(e, claimed) || !ownerSent)) {
            String before = c.varValue("createIdReset");
            c.var("createIdReset", (before == null ? "" : before) + "\n        " + stmt(kt, "claimOwner(entity)"));
            String target = io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules.sealed(e, claimed)
                    ? "entity.creation()" : "entity";
            String value = kt
                    ? String.format("%sAccessPolicy.`as`(id, %s::class.javaObjectType)", RT, ktId(ownerType))
                    : String.format("%sAccessPolicy.as(id, %s.class)", RT, ownerType);
            m.add(
                    "/** %s is the server's: whoever is signed in owns what they create. */",
                    ownerSent ? "A @readonly owner" : "An owner the DTO leaves out");
            if (kt) {
                m.add("private fun claimOwner(entity: %s) {", entity)
                 .add("    if (currentUser.system()) return")
                 .add("    val id = currentUser.id() ?: return")
                 .add("    %s", c.syntax().setter(target, claimed.name(), value))
                 .add("}").add("");
            } else {
                m.add("private void claimOwner(%s entity) {", entity)
                 .add("    if (currentUser.system()) return;")
                 .add("    Object id = currentUser.id();")
                 .add("    if (id == null) return;")
                 .add("    %s", c.syntax().statement(c.syntax().setter(target, claimed.name(), value)))
                 .add("}").add("");
            }
        }

        // A password the DTO leaves out, with a default: the row starts with it, and no request brings another. It is
        // kept as its hash too.
        for (FieldSpec f : passwords) {
            if (!f.hasDsl("default") || !e.leftOutOfDto(f.name())) continue;
            String target = io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules.sealed(e, f)
                    ? "entity.creation()"
                    : "entity";
            String start = getter(kt, "entity", f.name());
            String before = c.varValue("createIdReset");
            c.var(
                    "createIdReset",
                    (before == null ? "" : before) + "\n        "
                            + (kt
                                    ? String.format(
                                            "%s?.let { %s }",
                                            start, c.syntax().setter(target, f.name(), "passwordHasher.hash(it)"))
                                    : String.format(
                                            "if (%s != null) %s",
                                            start,
                                            c.syntax()
                                                    .statement(c.syntax()
                                                            .setter(
                                                                    target,
                                                                    f.name(),
                                                                    "passwordHasher.hash(" + start + ")")))));
        }

        // ---- update one row: what the caller may not change is what the row holds
        m.fun("accessUpdate", "entity: " + entity + "?, dto: " + dto, entity + " entity, " + dto + " dto")
                .stmt("ACCESS.require(currentUser, \"update\")")
                .add(kt ? "    if (entity == null) return" : "    if (entity == null) return;")
                .stmt("accessWrite(entity, \"update\")");
        List<FieldSpec> kept = new ArrayList<FieldSpec>(sentAdminOnly);
        if (ownerSent && !ownerIsKey) kept.add(owner);
        boolean keeps = !kept.isEmpty() || !cleared.isEmpty() || !storedKeys.isEmpty();
        if (keeps) {
            m.add("    if (!ACCESS.isAdmin(currentUser)) {");
            for (FieldSpec f : kept) {
                if (kt) m.add("        dto.%s = entity.%s", f.name(), f.name());
                else m.add("        dto.%s(entity.%s());", setterName(f.name()), getterName(f.name()));
            }
            for (String name : cleared) setNull(m, kt, name);
            for (Map.Entry<String, String> key : storedKeys.entrySet()) {
                if (kt) m.add("        dto.%s = %s", key.getKey(), key.getValue());
                else m.add("        dto.%s(%s);", setterName(key.getKey()), key.getValue());
            }
            m.add("    }");
        }
        if (login != null) {
            String sent = getter(kt, "dto", login);
            String has = getter(kt, "entity", login);
            if (kt) m.add("    if (%s != %s) loginIsFree(%s)", sent, has, sent);
            else m.add("    if (%s != null && !%s.equals(%s)) loginIsFree(%s);", sent, sent, has, sent);
        }
        m.stmt("hashPasswords(dto)");
        if (refreshesWithPassword(e) && pk != null && passwords.size() == 1 && !sentPasswords.isEmpty()) {
            // @signin(refresh=password): the session that changes its own password keeps going, with the new stamp.
            String password = passwords.get(0).name();
            String key = getter(kt, "entity", pk.name());
            if (kt) {
                m.add("    dto.%s?.let { %sPasswordRefreshFilter.written(%s, it) }", password, RT, key);
            } else {
                m.add(
                        "    if (dto.%s() != null) %sPasswordRefreshFilter.written(%s, dto.%s());",
                        getterName(password), RT, key, getterName(password));
            }
        }
        m.end();

        // ---- update by condition: merged skipping nulls, so leaving them out is enough
        m.fun("accessUpdateAll", "dto: " + dto, dto + " dto")
         .stmt("accessAll(\"update\")");
        if (keeps) {
            m.add("    if (!ACCESS.isAdmin(currentUser)) {");
            for (FieldSpec f : kept) setNull(m, kt, f.name());
            for (String name : cleared) setNull(m, kt, name);
            for (String name : storedKeys.keySet()) setNull(m, kt, name);
            m.add("    }");
        }
        m.stmt("hashPasswords(dto)").end();
        keepsOfEachRow(e, c, m, kt, kept, storedKeys);

        m.add("/** A password a request carries is kept only as its hash. */");
        if (kt) {
            m.add("private fun hashPasswords(dto: %s) {", dto);
            for (FieldSpec f : sentPasswords) {
                m.add("    dto.%s?.let { dto.%s = passwordHasher.hash(it) }", f.name(), f.name());
            }
            m.add("}")
                    .add("")
                    .add("companion object {")
                    .add("    /** @access of the DSL. */")
                    .add("    @JvmStatic")
                    .add("    protected val ACCESS: %sAccessPolicy =", RT)
                    .add("        %sAccessPolicy.parse(%s)", RT, policy)
                    .add("}");
        } else {
            m.add("private void hashPasswords(%s dto) {", dto);
            for (FieldSpec f : sentPasswords) {
                m.add("    if (dto.%s() != null) dto.%s(passwordHasher.hash(dto.%s()));",
                        getterName(f.name()), setterName(f.name()), getterName(f.name()));
            }
            m.add("}");
        }
        c.addMethod(m.text());
        carriedOut(e, c, kt, dto);

        authenticate(e, c, kt, passwords);
    }

    /**
     * A login is one row's: another with it is refused before it is written, with the answer the unique index gives (409).
     * The index is for two at the same moment; a table from before it had one, whose migration waits for review, has this.
     */
    private static void loginIsFree(Lines m, EntitySpec e, SourceCode c, boolean kt, String login) {
        FieldSpec field = null;
        for (FieldSpec f : e.allFields()) if (f.name().equals(login)) field = f;
        String type = field == null ? "String" : field.typeName();
        String taken = "org.springframework.dao.DuplicateKeyException(\"A " + e.getName() + " with this " + login
                + " exists already\")";
        m.add("/** The %s names one %s: a taken one is refused. */", login, e.getName());
        if (kt) {
            m.add("private fun loginIsFree(%s: %s?) {", login, c.syntax().typeName(type))
                    .add("    if (%s != null && %s.isNotEmpty()) throw %s", login, byLogin(e, c, true, login), taken)
                    .add("}")
                    .add("");
            return;
        }
        m.add("private void loginIsFree(%s %s) {", type, login)
                .add("    if (%s != null && !%s.isEmpty()) throw new %s;", login, byLogin(e, c, false, login), taken)
                .add("}")
                .add("");
    }

    /**
     * A field that comes without a value is written as none where it says @forceupdate, so leaving it out of an update
     * by condition is not enough: each row is given back what it holds, before the DTO is read for it.
     */
    private static void keepsOfEachRow(
            EntitySpec e, SourceCode c, Lines m, boolean kt, List<FieldSpec> kept, Map<String, String> storedKeys) {
        List<String> lines = new ArrayList<String>();
        for (FieldSpec f : kept) {
            if (!isForced(e, f.name())) continue;
            lines.add(c.syntax().statement(c.syntax().setter("dto", f.name(), getter(kt, "entity", f.name()))));
        }
        for (Map.Entry<String, String> key : storedKeys.entrySet()) {
            // The key of a relation that says it, or a key field that does.
            boolean forced = isForced(e, key.getKey());
            for (FieldSpec f : e.allFields()) {
                forced |= isForced(e, f.name()) && e.relationKeys(f.name()).containsKey(key.getKey());
            }
            if (forced) lines.add(c.syntax().statement(c.syntax().setter("dto", key.getKey(), key.getValue())));
        }
        if (lines.isEmpty()) return;
        m.fun(
                "accessUpdateEach",
                "entity: " + e.getName() + ", dto: " + e.dtoClassName(),
                e.getName() + " entity, " + e.dtoClassName() + " dto");
        m.add(kt ? "    if (ACCESS.isAdmin(currentUser)) return" : "    if (ACCESS.isAdmin(currentUser)) return;");
        for (String line : lines) m.add("    %s", line);
        m.end();
        String rest = c.varValue("maskEach");
        c.var("maskEach", "\n            " + stmt(kt, "accessUpdateEach(entity, dto)") + (rest == null ? "" : rest));
    }

    /** Whether the entity's field, or the DTO's of that name, is written without a value too (@forceupdate). */
    private static boolean isForced(EntitySpec e, String name) {
        for (FieldSpec f : e.allFields()) if (f.name().equals(name) && f.hasDsl("forceupdate")) return true;
        for (FieldSpec f : e.dtoFields()) if (f.name().equals(name) && f.hasDsl("forceupdate")) return true;
        return false;
    }

    private static void setNull(Lines m, boolean kt, String field) {
        if (kt) m.add("        dto.%s = null", field);
        else m.add("        dto.%s(null);", setterName(field));
    }

    /** Whether the DTO's property of the field is of another type than the entity's: a row as its DTO, a base type's @dtype. */
    private static boolean heldAsAnother(EntitySpec e, FieldSpec f, SourceCode c) {
        FieldSpec held = null;
        for (FieldSpec d : e.dtoFields()) {
            if (d.name().equals(f.name())) held = d;
        }
        if (held == null) return false;
        String declared = held.dtoTypeName();
        if (declared != null && !declared.isEmpty()) {
            return !BaseTypeDtype.keepsTheModelType(e, held, c) && !oneType(declared, f.typeName());
        }
        // A value object is held as it is, or - where the DTOs hold none, in layered JPA - as its embeddable's DTO.
        if (e.isEmbeddableType(simple(f.typeName()))) {
            return !io.elasticore.base.model.pub.rules.verify.SpecFactory.valueObjectsInDto();
        }
        // The loader defers every type of the model's own, an enum too: only a relation is held as its row's DTO.
        if (held.hasDsl("deferred") && namesARow(e, simple(f.typeName()))) return true;
        return !oneType(held.typeName(), f.typeName());
    }

    /** Whether a type is an entity whose rows a relation points at: no enum, and no value object. */
    private static boolean namesARow(EntitySpec e, String type) {
        if (e.isEmbeddableType(type) || e.isKnownEnum(type)) return false;
        return e.isKnownEntity(type) || entityNamed(type) != null;
    }

    private static boolean oneType(String a, String b) {
        String base = BaseTypeDtype.baseType(a);
        return base != null ? base.equals(BaseTypeDtype.baseType(b)) : simple(a).equals(simple(b));
    }

    /** The entity's field a relation is joined on (@joinBy), where it is of the type of the key it holds; or null. */
    private static FieldSpec joinedOn(EntitySpec e, FieldSpec relation, String key) {
        String name = trim(relation.dslValueAny("joinby", "joinfield"));
        io.elasticore.base.model.entity.Entity target = entityNamed(simple(relation.typeName()));
        if (name == null || name.isEmpty() || target == null || target.getAllFieldListMap() == null) return null;
        io.elasticore.base.model.core.ListMap<String, io.elasticore.base.model.entity.Field> stored =
                target.getAllFieldListMap();
        io.elasticore.base.model.entity.Field held = stored.get(key);
        for (FieldSpec f : e.allFields()) {
            if (f.name().equals(name)
                    && held != null
                    && oneType(f.typeName(), e.specOf(held).typeName())) return f;
        }
        return null;
    }

    /**
     * An update of @dynamicupdate(false) writes what the DTO leaves out as null, and any update does so for a field that
     * says @forceupdate. A field of @access(admin) taken out of what someone else sends would be lost then, unless the
     * DTO holds the key of its row, which the service puts back.
     */
    private static void keepsItsRow(EntitySpec e, FieldSpec f) {
        boolean cleared = f.hasDsl("forceupdate");
        for (FieldSpec d : e.dtoFields()) cleared |= d.name().equals(f.name()) && d.hasDsl("forceupdate");
        if ((!cleared && !"false".equals(e.metaValue("dynamicupdate")))
                || !e.relationKeys(f.name()).isEmpty()) return;
        for (FieldSpec id : e.allFields()) {
            if (f.name().equals(id.dslValue("idof"))) return;
        }
        io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                "[%s] %s.%s: @access(admin) cannot be kept with %s - the DTO holds the field as another"
                        + " type and no key of it, so an update by anyone else would clear it. Take %s"
                        + " out, or the field out of %s (%s: --).",
                e.domainClassName(),
                e.getName(),
                f.name(),
                cleared ? "@forceupdate" : "@dynamicupdate(false)",
                cleared ? "@forceupdate" : "@dynamicupdate(false)",
                e.dtoClassName(),
                f.name()));
    }

    /** The fields of these a request can bring: those the entity's DTO has a property of. */
    private static List<FieldSpec> sent(EntitySpec e, List<FieldSpec> guarded) {
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (FieldSpec f : guarded) {
            if (!e.leftOutOfDto(f.name())) out.add(f);
        }
        return out;
    }

    /** The rows of that login, as each store reads them. */
    private static String byLogin(EntitySpec e, SourceCode c, boolean kt, String login) {
        String query = orDefault(c.varValue("qryRef"), "repository");
        if ("mybatis".equals(c.varValue("persistence")) || "mongo".equals(c.varValue("persistence"))) {
            return query + ".findAllByLogin(" + login + ")";
        }
        String get = kt ? "r.get<Any>(\"%s\")" : "r.get(\"%s\")";
        String same = "cb.equal(" + String.format(get, login) + ", " + login + ")";
        // @deleted: a deleted row signs in no more (the MyBatis findAllByLogin says the same).
        if (SoftDelete.applies(e)) {
            same = "cb.and(" + same + ", cb.isNull("
                    + String.format(get, SoftDelete.field(e).name()) + "))";
        }
        return kt
                ? query + ".findAll(Specification<" + e.getName() + "> { r, _, cb -> " + same + " })"
                : query + ".findAll((Specification<" + e.getName() + ">) (r, q, cb) -> " + same + ")";
    }

    /**
     * Signing in: a field marked @login and one marked @password give the
     * service authenticate(login, password) - the row, or empty. A login
     * nobody has costs the same hash as a wrong password, so the time taken
     * does not say which logins exist.
     */
    private void authenticate(EntitySpec e, SourceCode c, boolean kt, List<FieldSpec> passwords) {
        String loginName = loginField(e);
        if (loginName == null) return;
        FieldSpec password = passwords.get(0);
        String entity = e.getName();
        String dto = entity + "DTO";
        String mapper = orDefault(c.varValue("mapperName"), e.domainClassName() + "Mapper");

        StringBuilder m = new StringBuilder();
        m.append("    /** The ").append(entity).append(" this ").append(loginName).append(" and password belong to, or empty. */\n");
        if (kt) {
            m.append("    open fun authenticate(")
                    .append(loginName)
                    .append(": String?, password: String?): Optional<")
                    .append(dto)
                    .append("> {\n")
                    .append("        if (")
                    .append(loginName)
                    .append(" == null || password == null) return Optional.empty()\n")
                    .append("        val found = ")
                    .append(byLogin(e, c, true, loginName))
                    .append("\n");
            m.append("        if (found.size != 1) {\n")
                    .append("            passwordHasher.hash(password)\n")
                    .append("            return Optional.empty()\n")
                    .append("        }\n")
                    .append("        if (!passwordHasher.matches(password, found[0].")
                    .append(password.name())
                    .append(")) return Optional.empty()\n")
                    .append("        return Optional.ofNullable(")
                    .append(answered(e, mapper + ".toDTO(found[0])"))
                    .append(")\n")
                    .append("    }");
        } else {
            m.append("    public Optional<")
                    .append(dto)
                    .append("> authenticate(String ")
                    .append(loginName)
                    .append(", String password) {\n")
                    .append("        if (")
                    .append(loginName)
                    .append(" == null || password == null) return Optional.empty();\n")
                    .append("        List<")
                    .append(entity)
                    .append("> found = ")
                    .append(byLogin(e, c, false, loginName))
                    .append(";\n");
            m.append("        if (found.size() != 1) {\n")
                    .append("            passwordHasher.hash(password);\n")
                    .append("            return Optional.empty();\n")
                    .append("        }\n")
                    .append("        if (!passwordHasher.matches(password, found.get(0).")
                    .append(getterName(password.name()))
                    .append("())) return Optional.empty();\n")
                    .append("        return Optional.of(")
                    .append(answered(e, mapper + ".toDTO(found.get(0))"))
                    .append(");\n")
                    .append("    }");
        }
        c.addMethod(m.toString());
        me(e, c, kt);
    }

    /**
     * Who is signed in: the row whose key the session holds - read past the
     * entity's read level, since anyone signed in may see themselves.
     *
     * Only for the entity the API signs in through (@signin): the session's
     * key is that entity's, and an entity that signs in its own way keeps
     * the service it had - a me() of its own included.
     */
    private void me(EntitySpec e, SourceCode c, boolean kt) {
        if (!signsIn(e)) return;
        String keyType = idType(e.servedKey().get(0).typeName());
        String entity = e.getName();
        String dto = entity + "DTO";
        String repo = orDefault(c.varValue("cmdRef"), "repository");
        String mapper = orDefault(c.varValue("mapperName"), e.domainClassName() + "Mapper");
        // MongoDB: a document kept under @deleted is no one's session (the reads of the service leave it out too).
        String live = orDefault(c.varValue("liveFilter"), "");
        StringBuilder m = new StringBuilder();
        m.append("    /** The ").append(entity).append(" signed in now - the row the session's identity names - or empty for a visitor. */\n");
        if (kt) {
            m.append("    open fun me(): Optional<")
                    .append(dto)
                    .append("> {\n")
                    .append("        val id = currentUser.id() ?: return Optional.empty()\n")
                    .append("        return ")
                    .append(repo)
                    .append(".findById(")
                    .append(RT)
                    .append("AccessPolicy.`as`(id, ")
                    .append(ktId(keyType))
                    .append("::class.javaObjectType))")
                    .append(live)
                    .append(".map { ")
                    .append(answered(e, mapper + ".toDTO(it)"))
                    .append(" }\n")
                    .append("    }");
        } else {
            m.append("    public Optional<")
                    .append(dto)
                    .append("> me() {\n")
                    .append("        Object id = currentUser.id();\n")
                    .append("        if (id == null) return Optional.empty();\n")
                    .append("        return ")
                    .append(repo)
                    .append(".findById(")
                    .append(RT)
                    .append("AccessPolicy.as(id, ")
                    .append(keyType)
                    .append(".class))")
                    .append(live)
                    .append(".map(row -> ")
                    .append(answered(e, mapper + ".toDTO(row)"))
                    .append(");\n")
                    .append("    }");
        }
        c.addMethod(m.toString());
        if (refreshesWithPassword(e)) signedInRow(e, c, kt, repo, keyType, live);
    }

    /**
     * {@code @signin(refresh=password)}: what the session refresh reads, in the
     * one read me() makes - the row's roles, and its password hash, which the
     * runtime only stamps. The entity, not the DTO: no DTO carries the hash.
     */
    private void signedInRow(EntitySpec e, SourceCode c, boolean kt, String repo, String keyType, String live) {
        String password = null;
        for (FieldSpec f : e.allFields()) {
            if (f.hasDsl("password")) password = f.name();
        }
        String role = roleText(e, kt, kt ? "it" : "row");
        String rowType = RT + "PasswordRefreshFilter.Row";
        StringBuilder m = new StringBuilder();
        m.append("    /** The ")
                .append(e.getName())
                .append(" signed in now as the session refresh reads it - its roles and")
                .append(" the stamp of its password - or empty when the row is gone (@signin(refresh=password)). */\n");
        if (kt) {
            m.append("    open fun signedInRow(): Optional<")
                    .append(rowType)
                    .append("> {\n")
                    .append("        val id = currentUser.id() ?: return Optional.empty()\n")
                    .append("        return ")
                    .append(repo)
                    .append(".findById(")
                    .append(RT)
                    .append("AccessPolicy.`as`(id, ")
                    .append(ktId(keyType))
                    .append("::class.javaObjectType))")
                    .append(live)
                    .append(".map {\n")
                    .append("            ")
                    .append(RT)
                    .append("PasswordRefreshFilter.row(")
                    .append(RT)
                    .append("SessionRefreshFilter.roles(")
                    .append(role == null ? "" : role)
                    .append("), it.")
                    .append(password)
                    .append(")\n")
                    .append("        }\n")
                    .append("    }");
        } else {
            m.append("    public Optional<")
                    .append(rowType)
                    .append("> signedInRow() {\n")
                    .append("        Object id = currentUser.id();\n")
                    .append("        if (id == null) return Optional.empty();\n")
                    .append("        return ")
                    .append(repo)
                    .append(".findById(")
                    .append(RT)
                    .append("AccessPolicy.as(id, ")
                    .append(keyType)
                    .append(".class))")
                    .append(live)
                    .append("\n")
                    .append("                .map(row -> ")
                    .append(RT)
                    .append("PasswordRefreshFilter.row(\n")
                    .append("                        ")
                    .append(RT)
                    .append("SessionRefreshFilter.roles(")
                    .append(role == null ? "" : role)
                    .append("), row.")
                    .append(getterName(password))
                    .append("()));\n")
                    .append("    }");
        }
        c.addMethod(m.toString());
    }

    /**
     * Whether the API signs in through this entity: the entity line says
     * {@code @signin}, it has a @login and a @password, it is exposed, it has
     * one key of a type a session holds, only the row's own user or the
     * administrator may change the row (credentialsGuarded), and it is the
     * only entity of the application that says @signin - the session holds a
     * bare key, which two signing-in entities would read as each other's.
     *
     * Asked for, not assumed: an application that signs in its own way (its
     * own checks of an account's state, Spring Security) gets no second path.
     */
    public static boolean signsIn(EntitySpec e) {
        return e.hasMeta("signin") && hasMe(e) && e.hasMeta("expose") && credentialsGuarded(e)
                && !keyReusable(e) && e.signInEntities() == 1;
    }

    /**
     * Whether someone other than the row's own user or the administrator may
     * free a key the request chose: delete the member 'alice', then sign up
     * as 'alice' and own every row whose @owner is 'alice'. A generated key
     * is never handed out twice, so only a key the request names is asked.
     */
    static boolean keyReusable(EntitySpec e) {
        if (e.servedKey().size() != 1 || keyGenerated(e.servedKey().get(0))) return false;
        return !ownerOrAdminOnly(e, level(e, "delete"));
    }

    /** Whether a level (an AccessExpression's text) lets in only the administrator, or the row's own user. */
    private static boolean ownerOrAdminOnly(EntitySpec e, String level) {
        AccessExpression read = AccessExpression.parse(level);
        return read != null && read.ownerOrAdminOnly(ownerIsTheKey(e));
    }

    /** Whether an entry of @access names the owner: read=owner, read=owner|MANAGER. */
    private static boolean mentionsOwner(Map<String, String> levels) {
        for (String level : levels.values()) {
            AccessExpression read = AccessExpression.parse(level);
            if (read != null && read.mentions("owner")) return true;
        }
        return false;
    }

    /** Why an entity that says @signin gets no sign-in endpoints; null when it gets them or does not ask. */
    static String whyNoSignIn(EntitySpec e) {
        if (!e.hasMeta("signin")) return null;
        if (loginField(e) == null) return "it needs one field marked @login and exactly one marked @password";
        if (e.servedKey().size() != 1 || idType(e.servedKey().get(0).typeName()) == null)
            return "its key must be one long, int, string or UUID field - the session holds it";
        if (!e.hasMeta("expose")) return "it is not @expose - there is no controller to put them on";
        if (!credentialsGuarded(e)) return whoMayChangeCredentials(e);
        if (keyReusable(e)) {
            String key = e.servedKey().get(0).name();
            return "delete is " + level(e, "delete") + " and its key " + key + " is one the request chooses, so"
                    + " whoever deletes a row may sign up again under its " + key + " and own every row that was"
                    + " its owner's. Let only the row's own user or the administrator delete it: delete=owner with"
                    + " @owner(" + key + "), or delete=admin - or generate the key (@genid, @sequence)";
        }
        if (e.signInEntities() > 1)
            return "more than one entity of the application says @signin, and the session holds a bare key they"
                    + " would read as each other's";
        return null;
    }

    /**
     * The level an update of the row is at, as AccessPolicy reads it: what
     * "update" says, else "*", else admin - and public with no @access.
     * Every request path that writes a row (PUT, PUT /batch, an update by
     * condition) asks for this one level.
     */
    static String updateLevel(EntitySpec e) {
        return level(e, "update");
    }

    /** The level an operation is at, as AccessPolicy reads it: its own entry, else "*", else admin; public with no @access. */
    public static String level(EntitySpec e, String operation) {
        String declared = e.metaText("access");
        if (declared == null || declared.trim().isEmpty()) return "public";
        Map<String, String> levels = levels(e, false);
        if (levels.containsKey(operation)) return levels.get(operation);
        if (levels.containsKey("*")) return levels.get("*");
        return "admin";
    }

    /**
     * Whether only the row's own user and the administrator may write its
     * @password and @login: update is admin or none, or owner with @owner on
     * the key - the signed-in key is then the row's own. Anything wider lets
     * someone else set the administrator's password and sign in as them.
     */
    static boolean credentialsGuarded(EntitySpec e) {
        return ownerOrAdminOnly(e, updateLevel(e));
    }

    private static boolean ownerIsTheKey(EntitySpec e) {
        FieldSpec owner = ownerField(e);
        return owner != null
                && e.servedKey().size() == 1
                && owner.name().equals(e.servedKey().get(0).name());
    }

    private static String whoMayChangeCredentials(EntitySpec e) {
        String level = updateLevel(e);
        String declared = e.metaText("access");
        Map<String, String> levels = levels(e, false);
        String source = declared == null || declared.trim().isEmpty() ? " (it has no @access)"
                : levels.containsKey("update") ? "" : levels.containsKey("*") ? " (from *=" + level + ")" : "";
        String key = e.servedKey().get(0).name();
        String password = "password";
        for (FieldSpec f : e.allFields()) {
            if (f.hasDsl("password")) password = f.name();
        }
        // Owner in every term (owner, REP&owner): it would hold were the owner the key.
        AccessExpression update = AccessExpression.parse(level);
        String who = update != null && update.ownerOrAdminOnly(true)
                ? "update is " + level + ", but @owner"
                        + (e.metaValue("owner") == null
                                ? " is not given"
                                : "(" + trim(e.metaValue("owner")) + ") is not the key " + key)
                        + ", so the row's owner is not the one who signs in with it"
                : "update is " + level + source + ", so "
                        + ("user".equals(level)
                                ? "anyone signed in"
                                : "public".equals(level) ? "anyone" : "someone other than the row's own user")
                        + " may change another row's " + password + " and " + loginField(e);
        String fix = declared == null || declared.trim().isEmpty()
                ? "@owner(" + key + ") @access(read=owner, create=public, update=owner) - an operation @access does not"
                        + " name is the administrator's"
                : "@owner(" + key + ") and update=owner in @access, or update=admin";
        return who + " - they could set the administrator's password and sign in as the administrator."
                + " Let only the row's own user change it: " + fix;
    }

    /** Whether the service has me(): an entity that signs in (@login, @password) with one key of a type a session holds. */
    public static boolean hasMe(EntitySpec e) {
        return loginField(e) != null
                && e.servedKey().size() == 1
                && idType(e.servedKey().get(0).typeName()) != null;
    }

    /**
     * The field the signed-in user's role is read from: the one marked @role,
     * else one named role - when only an administrator may write it
     * (@access(admin)) and it is an enum or a string. A role a member could
     * set on their own record would let them sign in as an administrator.
     */
    public static FieldSpec roleField(EntitySpec e) {
        FieldSpec f = roleCandidate(e);
        return f != null && roleIsSafe(e, f) ? f : null;
    }

    private static FieldSpec roleCandidate(EntitySpec e) {
        for (FieldSpec f : e.allFields()) {
            if (f.hasDsl("role")) return f;
        }
        for (FieldSpec f : e.allFields()) {
            if ("role".equals(f.name())) return f;
        }
        return null;
    }

    private static boolean roleIsSafe(EntitySpec e, FieldSpec f) {
        if (f.isList() || !adminOnly(f)) return false;
        String type = simple(f.typeName());
        return e.isKnownEnum(type) || "String".equals(type);
    }

    private static String storedLogin(EntitySpec e, String login) {
        for (FieldSpec f : e.allFields()) {
            if (!f.name().equals(login)) continue;
            String named = io.elasticore.base.model.pub.rules.mongo.MongoDocs.explicitName(f);
            return named != null ? named : login;
        }
        return login;
    }

    private static void warnSignIn(EntitySpec e, String what) {
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(
                String.format("[%s] %s: %s", e.domainClassName(), e.getName(), what));
    }

    /**
     * What the build says about signing in, for every entity - on the entity,
     * which every entity has, rather than on the controller, which only an
     * exposed one gets: an entity whose @signin cannot be met said nothing
     * when the reason was the missing @expose.
     */
    @Rule(value = "access-signin-check", target = "entity", order = 0)
    void signInCheck(EntitySpec e) {
        checkRoles(e);
        String why = whyNoSignIn(e);
        if (why != null) warnSignIn(e, "@signin generates no sign-in: " + why);
        for (String problem : signInOptionProblems(e)) warnSignIn(e, problem);
        String login = loginField(e);
        boolean serviced = e.hasMeta("expose") || e.hasMeta("service");
        if (login != null && serviced && !e.hasMeta("signin") && !loginUnique(e)) {
            warnSignIn(e, login + " is @login but not unique (@unique, or a unique @Index on it alone): authenticate"
                    + " refuses a " + login + " two rows share, so whoever creates a row with someone's " + login
                    + " locks them out.");
        }
        if (login != null
                && e.hasMeta("signin")
                && io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)
                && !loginUnique(e)) {
            warnSignIn(
                    e,
                    String.format(
                            "MongoDB has no unique index for the login %1$s, so two sign-ups at the same moment can store one"
                                    + " twice, and nobody signs in with it then. Write @unique on %1$s once no two documents"
                                    + " share one: db.%2$s.aggregate([{$group:{_id:\"$%3$s\",n:{$sum:1}}},{$match:{n:{$gt:1}}}])"
                                    + " lists those that do",
                            login,
                            io.elasticore.base.model.pub.rules.mongo.MongoDocs.collection(e),
                            storedLogin(e, login)));
        }
        if (!signsIn(e)) return;
        if (SoftDelete.applies(e) && !refreshesPerRequest(e)) {
            warnSignIn(
                    e,
                    "a member deleted (@deleted) signs in no more, but a session it already has keeps working"
                            + " - an administrator's role included - until it expires. Say @signin(refresh=request) to end it"
                            + " with its next request.");
        }
        FieldSpec candidate = roleCandidate(e);
        if (candidate != null && !roleIsSafe(e, candidate)) {
            warnSignIn(e, candidate.name() + " is not put in the session as a role: only a field an administrator alone"
                    + " writes (@access(admin)), an enum or a string, can be - otherwise a member could make"
                    + " themselves an administrator. The generated sign-in puts no role in the session.");
        } else if (candidate != null && e.leftOutOfDto(candidate.name())) {
            warnSignIn(
                    e,
                    candidate.name() + " is left out of " + e.dtoClassName()
                            + ", which the sign-in answers: the generated"
                            + " sign-in puts no role in the session. Keep the field in the DTO - only an administrator"
                            + " writes it (@access(admin)).");
        }
        FieldSpec pk = e.servedKey().get(0);
        if ("String".equals(idType(pk.typeName())) && !keyGenerated(pk)) {
            warnSignIn(e, "its key " + pk.name() + " is a string the request gives: a row keyed 'me' is answered by"
                    + " GET /me (whoever is signed in), not by GET /{" + pk.name() + "}. Refuse 'me' in beforeSave, or"
                    + " generate the key (@genid, @sequence).");
        }
        // Every owner check and me() read the session's bare key as this
        // entity's; another entity of the application with a login of its
        // own, signed in through SessionCurrentUser by hand, would be too.
        List<String> others = e.otherLoginEntities();
        if (!others.isEmpty()) {
            String other = others.get(0);
            boolean one = others.size() == 1;
            warnSignIn(e, String.format("the session the generated sign-in starts holds only a bare %s key, and %s %s"
                            + " @login and @password too. Signed in through SessionCurrentUser as well, %s 7 would be %s 7"
                            + " to me() and to every owner check - sign %s in through a CurrentUser of %s own (Spring"
                            + " Security, say), or only through %s.",
                    e.getName(), String.join(", ", others), one ? "has" : "have", other, e.getName(),
                    one ? other : "them", one ? "its" : "their", e.getName()));
        }
    }

    /** Words of @access that a role enum constant cannot be named by: they are levels (admin is the administrator's). */
    private static final List<String> LEVEL_NAMES = java.util.Arrays.asList("public", "user", "owner", "none");

    /**
     * The role names of @access (issue 269), checked where the domain has a
     * role enum to check them by: the @signin entity's role field, of this
     * domain or another of the application. A name that is neither a level
     * nor one of its constants stops the build - a misspelt MANAGER would let
     * nobody in. Without one (no @signin, a string role) a name is not
     * checked. Said too: a constant that a level's word hides, and an &amp;
     * that adds nothing (public, user) or lets nobody in (none).
     */
    static void checkRoles(EntitySpec e) {
        String declared = e.metaText("access");
        if (declared == null || declared.trim().isEmpty()) return;
        String roleEnum = e.roleEnum();
        List<String> constants = e.roleConstants();
        if (roleEnum != null && constants != null) {
            List<String> hidden = new ArrayList<String>();
            for (String c : constants) {
                if (LEVEL_NAMES.contains(c.toLowerCase(java.util.Locale.ROOT))) hidden.add(c);
            }
            // Said where it may mislead: the entity names a role, or writes a hidden constant's word as the
            // constant is written (read=USER) - a model that names no role is not told about its enum.
            if (!hidden.isEmpty() && !namesRoles(declared, hidden)) hidden.clear();
            if (!hidden.isEmpty()) {
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s cannot be named in @access: %s is a level there (any case), so a rule for the"
                                + " role alone needs a role named otherwise.",
                        e.domainClassName(),
                        roleEnum,
                        String.join(", ", hidden),
                        hidden.size() == 1 ? "the word" : "each word"));
            }
        }
        for (String part : declared.split(",", -1)) {
            java.util.regex.Matcher m = ENTRY.matcher(part.replace("'", "").replace("\"", ""));
            if (!m.matches()) continue;
            String operation = m.group(1);
            String text = m.group(2);
            for (String term : text.split("\\|", -1)) {
                String[] words = term.split("&", -1);
                for (String raw : words) {
                    String word = raw.trim();
                    String lower = word.toLowerCase(java.util.Locale.ROOT);
                    if (AccessExpression.LEVELS.contains(lower)) {
                        if (words.length > 1 && !"owner".equals(lower) && !"admin".equals(lower)) {
                            String why = "none".equals(lower)
                                    ? "none with & lets nobody in: it contradicts every other word"
                                    : "user".equals(lower)
                                            ? "user with & adds nothing: the other words let in only someone signed in"
                                            : "public with & adds nothing: anyone passes it, so the other words alone"
                                                    + " decide";
                            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                                    "[%s] %s @access(%s=%s): %s.",
                                    e.domainClassName(), e.getName(), operation, text, why));
                        }
                        continue;
                    }
                    // Only a word that can be a role name (a capital first) is checked against the enum: any
                    // other word that is no level (read=owners) stays the warning levels() says, as it was.
                    if (roleEnum == null
                            || constants == null
                            || !word.matches("[A-Z]\\w*")
                            || constants.contains(word)) {
                        continue;
                    }
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                            "[%s] %s @access(%s=%s): %s is neither a level (public, user, owner, admin, none) nor a"
                                    + " constant of the role enum %s (%s).",
                            e.domainClassName(),
                            e.getName(),
                            operation,
                            text,
                            word,
                            roleEnum,
                            String.join(", ", constants)));
                }
            }
        }
    }

    /** Whether an entry of the declaration names a role, or writes one of these constants exactly as it is written. */
    private static boolean namesRoles(String declared, List<String> hidden) {
        for (String part : declared.split(",", -1)) {
            java.util.regex.Matcher m = ENTRY.matcher(part.replace("'", "").replace("\"", ""));
            if (!m.matches()) continue;
            for (String word : m.group(2).split("[|&]", -1)) {
                String w = word.trim();
                if (hidden.contains(w)) return true;
                if (!AccessExpression.LEVELS.contains(w.toLowerCase(java.util.Locale.ROOT)) && w.matches("\\w+")) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A @signin entity's login is unique: authenticate refuses a login two
     * rows share, so a second row with someone's login locked them out of
     * the generated sign-in. The database now refuses the second row - a
     * taken login is 409, as any constraint is.
     */
    @Rule(value = "access-signin-login-unique", target = "entity", order = 31)
    void uniqueLogin(EntitySpec e, FieldSpec f) {
        if (!uniqueBySignIn(e, f)) return;
        LOGINS.put(e.getName(), f.dbColumnName() == null ? snake(f.name()) : f.dbColumnName());
        ctx(e).field(f).merge(io.elasticore.base.model.pub.rules.AnnoCode.of("jakarta.persistence.%s", "Column")
                .valRaw("unique", "true"));
    }

    /**
     * One an @abstract class above declares is unique among the rows that sign in, so it is said of their table and not
     * of the column in that class, which other entities may extend. Before the table's own annotation (5).
     */
    @Rule(value = "access-signin-login-inherited", target = "entity", order = 4)
    void uniqueInheritedLogin(EntitySpec e) {
        if (io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.applies(e)
                || io.elasticore.base.model.pub.rules.mongo.MongoDocs.applies(e)) return;
        for (FieldSpec f : e.allFields()) {
            if (!e.takesOver(f) || !uniqueBySignIn(e, f)) continue;
            String column = f.dbColumnName() == null ? snake(f.name()) : f.dbColumnName();
            LOGINS.put(e.getName(), column);
            e.index(null, column, "true");
        }
    }

    /** The column of the login of each entity of this run whose table has a unique index for the sign-in alone. */
    private static final Map<String, String> LOGINS =
            java.util.Collections.synchronizedMap(new LinkedHashMap<String, String>());

    public static void forgetLogins() {
        LOGINS.clear();
    }

    /** Such an index waits for review where the table has rows (DdlRun): the generated class does not say who asked for it. */
    public static void loginsToReview(io.elasticore.base.model.pub.rules.schema.Schema schema) {
        for (io.elasticore.base.model.pub.rules.schema.Table t : schema.tables()) {
            String column = t.entity() == null ? null : LOGINS.get(t.entity());
            if (column != null) t.uniqueToReview(column);
        }
    }

    /** The same where the table is said by the class beside the regenerated one (ddd-behavior-entity, 10). */
    @Rule(value = "access-signin-login-inherited-split", target = "behavior", order = 4)
    void uniqueInheritedLoginOfASplitRoot(EntitySpec e) {
        uniqueInheritedLogin(e);
    }

    /** Whether the field is the login of a sign-in, unique because of that alone. */
    public static boolean uniqueBySignIn(EntitySpec e, FieldSpec f) {
        return e.hasMeta("signin") && f.name().equals(loginField(e)) && !loginUnique(e);
    }

    /** Whether the @login field is unique already: @unique, the key, or a unique @Index on that column alone. */
    static boolean loginUnique(EntitySpec e) {
        String login = loginField(e);
        if (login == null) return false;
        FieldSpec f = null;
        for (FieldSpec each : e.allFields()) {
            if (each.name().equals(login)) f = each;
        }
        if (f == null) return false;
        if (f.hasDsl("unique") && !"false".equals(f.dslValue("unique"))) return true;
        if (e.servedKey().size() == 1 && e.servedKey().get(0).name().equals(login)) return true;
        for (EntitySpec.IndexSpec idx : e.indexes()) {
            if (!"true".equalsIgnoreCase(trim(idx.unique())) || idx.columnList() == null) continue;
            String column = idx.columnList().trim();
            if (column.equalsIgnoreCase(login) || column.equalsIgnoreCase(f.dbColumnName())
                    || column.equalsIgnoreCase(snake(login))) return true;
        }
        return false;
    }

    private static String snake(String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * The three endpoints a sign-in needs, next to the entity's own:
     *
     * <pre>
     *   POST /api/shop/customer/signin   {"login": "...", "password": "..."}  -> 200 the customer, 401
     *   POST /api/shop/customer/signout                                       -> 204
     *   GET  /api/shop/customer/me                                            -> 200 the customer, 401
     * </pre>
     *
     * The session holds the row's key and its role (the @role field, or one
     * named role); the generated services read them through CurrentUser.
     * Every project wrote this controller by hand before.
     */
    @Rule(value = "spring-signin-control", target = "control", order = 31)
    void signInControl(EntitySpec e) {
        // What stands in the way is said by access-signin-check, for every entity.
        if (!signsIn(e)) return;
        SourceCode c = ctx(e);
        boolean kt = c.syntax() == Syntax.KOTLIN;
        String entity = e.getName();
        String dto = entity + "DTO";
        String service = e.varName() + "Service";
        String login = loginField(e);
        String password = null;
        for (FieldSpec f : e.allFields()) {
            if (f.hasDsl("password")) password = f.name();
        }
        FieldSpec pk = e.servedKey().get(0);
        String role = signedInRole(e, kt);
        String roles = role == null ? "" : ", " + role;
        String body = entity + "SignIn";
        String req = "jakarta.servlet.http.HttpServletRequest";
        String session = RT + "SessionCurrentUser";
        String refused = RT + "NotSignedInException";
        StringBuilder m = new StringBuilder();
        if (kt) {
            m.append("    /** What signin is sent: the ").append(login).append(" and the password. */\n")
             .append("    class ").append(body).append("(var ").append(login).append(": String? = null, var ")
             .append(password).append(": String? = null)\n\n")
             .append("    @Operation(summary = \"").append(entity).append(": sign in - 401 when the ").append(login)
             .append(" or the password is wrong\")\n")
             .append("    @PostMapping(\"/signin\")\n")
             .append("    fun signIn(@RequestBody credentials: ").append(body).append(", request: ").append(req).append("): ").append(dto).append(" {\n")
             .append("        val signedIn = ").append(service).append(".authenticate(credentials.").append(login)
             .append(", credentials.").append(password).append(")\n")
             .append("            .orElseThrow { ").append(refused).append("(\"Wrong ").append(login).append(" or password\") }\n")
             .append("        ").append(session).append(".signIn(request, signedIn.").append(pk.name()).append(roles).append(")\n")
             .append("        return signedIn\n")
             .append("    }\n\n")
             .append("    @Operation(summary = \"").append(entity).append(": sign out\")\n")
             .append("    @PostMapping(\"/signout\")\n")
             .append("    fun signOut(request: ").append(req).append("): ResponseEntity<Void> {\n")
             .append("        ").append(session).append(".signOut(request)\n")
             .append("        return ResponseEntity.noContent().build()\n")
             .append("    }\n\n")
             .append("    @Operation(summary = \"").append(entity).append(": the one signed in - 401 for a visitor\")\n")
             .append("    @GetMapping(\"/me\")\n")
             .append("    fun me(): ").append(dto).append(" =\n")
             .append("        ").append(service).append(".me().orElseThrow { ").append(refused).append("(\"Sign in first\") }");
        } else {
            m.append("    /** What signin is sent: the ").append(login).append(" and the password. */\n")
             .append("    public record ").append(body).append("(String ").append(login).append(", String ").append(password).append(") {\n")
             .append("    }\n\n")
             .append("    @Operation(summary = \"").append(entity).append(": sign in - 401 when the ").append(login)
             .append(" or the password is wrong\")\n")
             .append("    @PostMapping(\"/signin\")\n")
             .append("    public ").append(dto).append(" signIn(@RequestBody ").append(body).append(" credentials, ").append(req).append(" request) {\n")
             .append("        ").append(dto).append(" signedIn = ").append(service).append(".authenticate(credentials.").append(login)
             .append("(), credentials.").append(password).append("())\n")
             .append("                .orElseThrow(() -> new ").append(refused).append("(\"Wrong ").append(login).append(" or password\"));\n")
             .append("        ").append(session).append(".signIn(request, signedIn.").append(getterName(pk.name())).append("()").append(roles).append(");\n")
             .append("        return signedIn;\n")
             .append("    }\n\n")
             .append("    @Operation(summary = \"").append(entity).append(": sign out\")\n")
             .append("    @PostMapping(\"/signout\")\n")
             .append("    public ResponseEntity<Void> signOut(").append(req).append(" request) {\n")
             .append("        ").append(session).append(".signOut(request);\n")
             .append("        return ResponseEntity.noContent().build();\n")
             .append("    }\n\n")
             .append("    @Operation(summary = \"").append(entity).append(": the one signed in - 401 for a visitor\")\n")
             .append("    @GetMapping(\"/me\")\n")
             .append("    public ").append(dto).append(" me() {\n")
             .append("        return ").append(service).append(".me().orElseThrow(() -> new ").append(refused).append("(\"Sign in first\"));\n")
             .append("    }");
        }
        c.addMethod(m.toString());
    }

    /** The same of the DTO a sign-in or me() answers, named signedIn: null too where the DTO leaves the field out. */
    static String signedInRole(EntitySpec e, boolean kt) {
        FieldSpec role = roleField(e);
        return role == null || e.leftOutOfDto(role.name()) ? null : roleText(e, kt, "signedIn");
    }

    /**
     * The role a row holds, as text for the session: the @role field's value
     * (an enum's name, or the string), or null. Null when there is no such
     * field, which means the session holds no role. The sign-in and
     * {@code @signin(refresh=request)} read it the same way.
     */
    static String roleText(EntitySpec e, boolean kt, String row) {
        FieldSpec role = roleField(e);
        if (role == null) return null;
        boolean isEnum = e.isKnownEnum(simple(role.typeName()));
        if (kt) return row + "." + role.name() + (isEnum ? "?.name" : "?.toString()");
        String get = row + "." + getterName(role.name()) + "()";
        return isEnum
                ? get + " == null ? null : " + get + ".name()"
                : get + " == null ? null : String.valueOf(" + get + ")";
    }

    /**
     * Whether a signed-in session is brought up to date with its row on each
     * request: @signin(refresh=request) on the entity that signs in. A
     * generated filter reads the row again through me(). When the row is
     * gone, the session ends; when the role has changed, the session takes
     * the new one. @signin(refresh=password) does the same, and more
     * (refreshesWithPassword).
     */
    public static boolean refreshesPerRequest(EntitySpec e) {
        String refresh = trim(e.metaProperty("signin", "refresh"));
        return signsIn(e) && ("request".equals(refresh) || "password".equals(refresh));
    }

    /**
     * Whether a session opened before a password change ends:
     * {@code @signin(refresh=password)}, which does what refresh=request does too. The session holds a stamp of the
     * hash, read in the same one read of the row (signedInRow).
     */
    public static boolean refreshesWithPassword(EntitySpec e) {
        return signsIn(e) && "password".equals(trim(e.metaProperty("signin", "refresh")));
    }

    /** What @signin is given that it does not take, one sentence each. */
    static List<String> signInOptionProblems(EntitySpec e) {
        List<String> out = new ArrayList<String>();
        if (!e.hasMeta("signin")) return out;
        String bare = trim(e.metaValue("signin"));
        String takes = "@signin takes refresh=request or refresh=password; ";
        if (bare != null && !bare.isEmpty()) {
            out.add("@signin(" + bare + "): " + takes + bare + " is ignored.");
        }
        for (Map.Entry<String, String> p : e.metaProperties("signin").entrySet()) {
            String key = p.getKey();
            String value = trim(p.getValue());
            if (!"refresh".equals(key)) {
                out.add("@signin(" + key + "=...): " + takes + key + " is ignored.");
            } else if (!"request".equals(value) && !"password".equals(value)) {
                out.add("@signin(refresh=" + value + "): refresh takes request (the row read again on each"
                        + " request) or password (the same, and a session opened before a password change ends);"
                        + " the session keeps what the sign-in put in it.");
            }
        }
        return out;
    }

    /** The @login field's name when the entity also has exactly one @password, else null. */
    public static String loginField(EntitySpec e) {
        if (e.hasMeta("readonly")) return null;
        String login = null;
        int passwords = 0;
        for (FieldSpec f : e.allFields()) {
            if (f.hasDsl("login")) login = f.name();
            if (f.hasDsl("password")) passwords++;
        }
        return passwords == 1 ? login : null;
    }

    /**
     * The field @owner names - or, when it names a relation (@owner(customer)),
     * the identity that holds it (customerId). Null when nothing resolves.
     */
    public static FieldSpec ownerField(EntitySpec e) {
        String name = trim(e.metaValue("owner"));
        if (name == null || name.isEmpty()) return null;
        for (FieldSpec f : e.allFields()) {
            if (!f.name().equals(name)) continue;
            if (!f.isEntityRef()) return f;
            for (FieldSpec other : e.allFields()) {
                if (name.equals(other.dslValue("idof"))) return other;
            }
            return null;
        }
        return null;
    }

    /**
     * What to write when @owner names the identity of a to-one reference the entity holds as an object -
     * customerId of customer: Customer @ManyToOne in layered, where only ddd and hexagonal hold the
     * identity as a field: declare it on the relation's join column and join the relation by it. Empty
     * when @owner names nothing of the kind.
     */
    static String ownerThroughReference(EntitySpec e) {
        String name = trim(e.metaValue("owner"));
        if (name == null || name.isEmpty()) return "";
        for (FieldSpec ref : e.allFields()) {
            if (ref.isList() || !ref.isEntityRef()) continue;
            if (ref.dslValueAny("joinby", "joinfield") != null) continue;
            io.elasticore.base.model.entity.Entity target = entityNamed(ref.typeName());
            io.elasticore.base.model.entity.PkField key = target == null ? null : target.getPkField();
            io.elasticore.base.model.entity.Field pk =
                    key == null || key.isMultiple() ? null : key.getItems().get(0);
            if (pk == null || !pk.getTypeInfo().isBaseType()) continue;
            String type = pk.getTypeInfo().getDefaultTypeName();
            String dsl = "Long".equals(type) || "long".equals(type)
                    ? "long"
                    : "Integer".equals(type) || "int".equals(type) ? "int" : "String".equals(type) ? "string" : null;
            if (dsl == null) continue;
            String declared = ref.dslValueAny("column", "col", "db");
            String column = declared != null && !declared.isEmpty()
                    ? declared
                    : io.elasticore.base.util.StringUtils.camelToSnake(ref.name()) + "_" + pk.getDbColumnName();
            // The identity as ddd/hexagonal name it: customerId for customer and the key customerId.
            String owner = pk.getName().startsWith(ref.name())
                    ? pk.getName()
                    : ref.name()
                            + Character.toUpperCase(pk.getName().charAt(0))
                            + pk.getName().substring(1);
            if (!name.equals(ref.name()) && !name.equals(owner)) continue;
            return String.format(
                    " %s is the identity of %s: %s, which only architecture = 'ddd' and 'hexagonal' hold as a field."
                            + " Here, declare it on the column the relation joins on - %s: %s @db(%s) - and join the"
                            + " relation by it: %s: %s @ManyToOne @joinBy(%s); then @owner(%s).",
                    owner, ref.name(), ref.typeName(), owner, dsl, column, ref.name(), ref.typeName(), owner, owner);
        }
        return "";
    }

    /** The owner's identity type as both languages name it, or null for one that is not an identity. */
    private static String idType(String type) {
        String t = simple(type);
        if ("long".equals(t) || "Long".equals(t)) return "Long";
        if ("int".equals(t) || "Integer".equals(t)) return "Integer";
        if ("String".equals(t)) return "String";
        if ("UUID".equals(t)) return "java.util.UUID";
        return null;
    }

    /**
     * An identity type as Kotlin names it: Int rather than java.lang.Integer,
     * whose class literal gives an Integer that an Int property does not take.
     */
    private static String ktId(String idType) {
        return io.elasticore.base.model.pub.rules.Syntax.KOTLIN.typeName(idType);
    }

    /** Method text written once and read as Java or Kotlin. */
    private static final class Lines {
        private final boolean kt;
        private final StringBuilder out = new StringBuilder();

        Lines(boolean kt) {
            this.kt = kt;
        }

        Lines add(String format, Object... args) {
            String text = args.length == 0 ? format : String.format(format, args);
            out.append(text.isEmpty() ? "" : "    " + text).append('\n');
            return this;
        }

        Lines fun(String name, String ktParams, String javaParams) {
            return fun(name, ktParams, javaParams, null, "void");
        }

        Lines fun(String name, String ktParams, String javaParams, String ktReturn, String javaReturn) {
            if (kt) return add("private fun %s(%s)%s {", name, ktParams, ktReturn == null ? "" : ": " + ktReturn);
            return add("private %s %s(%s) {", javaReturn, name, javaParams);
        }

        Lines stmt(String code) {
            return add("    %s%s", code, kt ? "" : ";");
        }

        Lines ret(String code) {
            return add("    return %s%s", code, kt ? "" : ";");
        }

        Lines end() {
            return add("}").add("");
        }

        String text() {
            String s = out.toString();
            while (s.endsWith("\n")) s = s.substring(0, s.length() - 1);
            return s;
        }
    }

    private static String stmt(boolean kt, String code) {
        return kt ? code : code + ";";
    }

    private static String getter(boolean kt, String receiver, String field) {
        return kt ? receiver + "." + field : receiver + "." + getterName(field) + "()";
    }

    private static String getterName(String field) {
        return "get" + Character.toUpperCase(field.charAt(0)) + field.substring(1);
    }

    private static String setterName(String field) {
        return "set" + Character.toUpperCase(field.charAt(0)) + field.substring(1);
    }

    static String simple(String type) {
        if (type == null) return "";
        String t = type.replace("?", "").trim();
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    /**
     * What the service's {@code ACCESS = AccessPolicy.parse(entity, declaration, adminRole)} is given,
     * in Java and Kotlin alike: one place, so that whatever else states an entity's access - the
     * schema answer of issue 373 - states the policy the service enforces.
     */
    public static PolicyArguments policyArguments(EntitySpec e) {
        String declared = e.metaText("access");
        return new PolicyArguments(
                e.getName(),
                declared == null ? null : declared.trim().replace("\"", "'"),
                orDefault(e.config("adminRole"), "ADMIN"));
    }

    /**
     * The @owner identity the service compares a row's owner by (ACCESS.owns, ownerFilter): the field @owner
     * names, when it is a long, int, string or UUID identity. Null otherwise - the service then compares nothing,
     * and owner-level operations are the administrator's alone (access() says so).
     */
    public static FieldSpec comparedOwner(EntitySpec e) {
        FieldSpec owner = ownerField(e);
        return owner != null && idType(owner.typeName()) != null ? owner : null;
    }

    /**
     * Whether create refuses a visitor who is not the administrator: the row is keyed by its owner, by a key the
     * request gives (@owner on a key that is not generated) - a visitor has no identity to key it by.
     */
    public static boolean createNeedsSignIn(EntitySpec e) {
        FieldSpec owner = comparedOwner(e);
        FieldSpec pk = e.servedKeyField();
        return owner != null && pk != null && owner.name().equals(pk.name()) && !keyGenerated(pk);
    }

    /** The three arguments of AccessPolicy.parse, as the policy receives them. */
    public static final class PolicyArguments {
        private final String entity;
        private final String declaration;
        private final String adminRole;

        PolicyArguments(String entity, String declaration, String adminRole) {
            this.entity = entity;
            this.declaration = declaration;
            this.adminRole = adminRole;
        }

        /** The entity's name: what a refusal names. */
        public String entity() {
            return entity;
        }

        /** The @access declaration, trimmed, its double quotes made single; null when the entity has none. */
        public String declaration() {
            return declaration;
        }

        /** The role that is the administrator: env.yml adminRole, ADMIN when not set. */
        public String adminRole() {
            return adminRole;
        }

        /** The three as the generated source passes them: {@code "Order", "read=owner", "ADMIN"}. */
        public String literal() {
            String decl = declaration == null ? "null" : "\"" + declaration.replace("\\", "\\\\") + "\"";
            return String.format("\"%s\", %s, \"%s\"", entity, decl, adminRole);
        }
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }

    /**
     * May it be shown: whether a DTO field carrying a whole row of another
     * entity is carried at all - when everyone who passes the holder's read
     * also passes the referenced entity's, or, under config: nestedRows:
     * public, when anyone may read that entity. A field that carries no such row
     * is always shown. The DTO (access-dto-nested), the entity -> DTO pass
     * of the mapper and the sortable paths ask this.
     */
    public static boolean nestedIsVisible(EntitySpec e, FieldSpec f) {
        return visible(e, nestedReadLevel(e, f));
    }

    private static boolean visible(EntitySpec e, String referencedLevel) {
        if (referencedLevel == null) return true;
        if (!readersCarry(e)) return anyones(referencedLevel);
        return readImplies(e.readLevelOf(holderOf(e)), referencedLevel);
    }

    /**
     * The env.yml setting, domain-wide: config: nestedRows. "readers" (the
     * default from 3.1; 3.0's opt-in) carries a whole row of another entity
     * for whoever may read the holder (issue 321): readImplies, left out of
     * what a write answers (carriedRows), never written inbound. "public"
     * keeps 3.0's default: a row only when anyone may read it.
     */
    public static final String NESTED_ROWS = "nestedRows";

    /** Whether the domain carries rows for the holder's readers: unless it says config: nestedRows: public. */
    public static boolean readersCarry(EntitySpec e) {
        return readersCarry(e.config(NESTED_ROWS));
    }

    /** The same, from a domain's config value (SortablePaths reads the model, not a spec). */
    public static boolean readersCarry(String nestedRows) {
        return !"public".equalsIgnoreCase(trim(nestedRows));
    }

    /**
     * Whether every caller who passes the holder's read level (null: no
     * {@literal @}access, public) passes the referenced one too - read=user
     * carries read=user, read=MANAGER carries read=user, nothing carries
     * read=owner (the owner of one row is not the owner of the other).
     */
    public static boolean readImplies(String holderLevel, String referencedLevel) {
        AccessExpression holderRead = AccessExpression.parse(holderLevel == null ? "public" : holderLevel);
        AccessExpression referencedRead = AccessExpression.parse(referencedLevel);
        return holderRead != null && referencedRead != null && holderRead.implies(referencedRead);
    }

    /**
     * The rows the DTO carries only for those who passed the holder's read:
     * shown (nestedIsVisible), and of an entity not everyone may read. They
     * are cleared from what a write answers - create, update, a command,
     * me() and sign-in check create, update or nothing, never read - so a
     * caller who may create a Coverage does not get the MANAGER-only
     * Product back through it. Empty for a model that carries no such row,
     * whose service is then what it was.
     */
    public static List<FieldSpec> carriedRows(EntitySpec e) {
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (FieldSpec f : e.dtoFields()) {
            if (nestedNotWritten(e, f) && nestedIsVisible(e, f) && !e.leftOutOfDto(f.name())) out.add(f);
        }
        return out;
    }

    /** An answer of a write, without the carried rows (carriedRows): the expression as it was when there are none. */
    public static String answered(EntitySpec e, String expression) {
        return carriedRows(e).isEmpty() ? expression : CARRIED_OUT + "(" + expression + ")";
    }

    /** The service's method that clears the carried rows from a DTO it answers a write with. */
    static final String CARRIED_OUT = "withoutCarriedRows";

    /** withoutCarriedRows(dto), when the DTO carries a row only a reader of the holder may see; nothing otherwise. */
    private static void carriedOut(EntitySpec e, SourceCode c, boolean kt, String dto) {
        List<FieldSpec> carried = carriedRows(e);
        if (carried.isEmpty()) return;
        c.var("answerOpen", CARRIED_OUT + "(").var("answerClose", ")");
        StringBuilder names = new StringBuilder();
        for (FieldSpec f : carried)
            names.append(names.length() == 0 ? "" : ", ").append(f.name());
        StringBuilder m = new StringBuilder();
        m.append("    /**\n")
                .append("     * What a write answers, without the rows the DTO carries only for those who\n")
                .append("     * passed the read of ")
                .append(e.getName())
                .append(" (")
                .append(names)
                .append("): create, update, a command\n")
                .append("     * and me() check other levels. Their identity fields stay.\n")
                .append("     */\n");
        if (kt) {
            m.append("    protected fun ")
                    .append(CARRIED_OUT)
                    .append("(dto: ")
                    .append(dto)
                    .append("?): ")
                    .append(dto)
                    .append("? {\n");
            for (FieldSpec f : carried)
                m.append("        dto?.").append(f.name()).append(" = null\n");
            m.append("        return dto\n");
        } else {
            m.append("    protected ")
                    .append(dto)
                    .append(' ')
                    .append(CARRIED_OUT)
                    .append('(')
                    .append(dto)
                    .append(" dto) {\n")
                    .append("        if (dto == null) return null;\n");
            for (FieldSpec f : carried)
                m.append("        dto.").append(setterName(f.name())).append("(null);\n");
            m.append("        return dto;\n");
        }
        m.append("    }");
        c.addMethod(m.toString());
    }
}
