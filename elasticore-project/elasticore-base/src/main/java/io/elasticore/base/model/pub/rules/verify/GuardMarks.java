package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.MetaInfo;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.dto.DataTransferAnnotation;
import io.elasticore.base.model.dto.TemplateList;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.base.FieldAccess;
import io.elasticore.base.model.pub.rules.base.JsonViews;
import io.elasticore.base.model.pub.rules.base.MaskedFields;
import io.elasticore.base.model.pub.rules.base.ReferenceInValue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The guards a model writes - {@code @access}, {@code @password}, {@code @writeonly} - settled once, before any spec
 * is built (as prepareHtml and prepareEncrypt settle theirs), so that every artifact reads the same:
 *
 * <ul>
 *   <li>a word that would guard nothing where it is written stops the build;</li>
 *   <li>{@code @access} without an operation is {@code *=admin}, what the guide says of an operation not listed;</li>
 *   <li>a mark on an entity's field counts for the DTO field that stands for it, also one the DTO declares again or
 *       reads through a relation ({@code @ref});</li>
 *   <li>the runtime's {@code @Mask}, which says how a value is shown, counts for the same field declared again in a DTO
 *       of the entity.</li>
 * </ul>
 *
 * The 3.0 output only: the 2.x-compatible one reads the model as 2.x does.
 */
final class GuardMarks {

    /** The operations every service asks @access for, beside "*" and the entity's commands. */
    private static final List<String> OPERATIONS = Arrays.asList("read", "create", "update", "delete");

    /** The names of @expose(methods=...) that are no operation of @access, by the operation that governs them. */
    private static final Map<String, String> GOVERNED = new HashMap<String, String>();

    static {
        GOVERNED.put("search", "read");
        GOVERNED.put("export", "read");
        GOVERNED.put("updateone", "update");
        GOVERNED.put("updatebatch", "update");
        GOVERNED.put("deleteone", "delete");
        GOVERNED.put("deletebatch", "delete");
    }

    /** What keeps a value out of every answer. */
    private static final String[] WRITE_ONLY = {"password", "writeonly", "nooutput"};

    private static final Pattern COMMAS = Pattern.compile(",");

    private static final Pattern DOTS = Pattern.compile("\\.");

    private GuardMarks() {}

    /** With valuesInDto, where a DTO carries a value object as it is (layered JPA leaves it out). */
    static void settle(ECoreModel model, boolean valuesInDto) {
        ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
        for (int i = 0; i < entities.size(); i++) {
            Entity entity = entities.get(i);
            String name = entity.getIdentity().getName();
            boolean value = entity.getMetaInfo().hasMetaAnnotation("embeddable");
            entityAccess(entity, value);
            if (value) valueObject(entity, valuesInDto ? model : null);
            ModelComponentItems<Field> own = entity.getItems();
            for (int j = 0; own != null && j < own.size(); j++) {
                Field f = own.get(j);
                fieldAccess(f, at(entity.getIdentity().getDomainId(), name, f));
                joinedRow(entity, f);
                // The value read through the relation is another row's: its mark holds here too.
                if (!marked(f) && markedOnTheWay(entity, f, model)) mark(f, "writeonly");
                if (marked(f)) notSearched(f);
            }
        }
        if (model.getDataTransferModels() == null) return;
        ModelComponentItems<DataTransfer> dtos = model.getDataTransferModels().getItems();
        for (int i = 0; i < dtos.size(); i++) dto(dtos.get(i), model);
    }

    // ---- @access on the meta line

    private static void entityAccess(Entity entity, boolean value) {
        String at = String.format(
                "[%s] %s",
                entity.getIdentity().getDomainId(), entity.getIdentity().getName());
        Annotation access = entity.getMetaInfo().getMetaAnnotation("access");
        if (access == null) return;
        if (value) {
            ModelCheck.fail(
                    at + ": @access on a value object is checked by nothing - it has no service. Write it on the"
                            + " entity that holds it.");
            return;
        }
        if (access.getSiblings() != null && access.getSiblings().size() > 1) {
            ModelCheck.fail(at + ": @access is written " + access.getSiblings().size() + " times, and only the first is"
                    + " read. Write one, its entries separated by commas: @access(read=owner, create=user).");
            return;
        }
        String text = textOf(access);
        if (text.isEmpty()) {
            SourceCode.dslWarnOnce(at + " @access names no operation, so every operation is the administrator's"
                    + " (*=admin). Say who may do what - @access(read=user, create=user) - or @access(*=admin) where that"
                    + " is meant.");
            Properties everything = new Properties();
            everything.setProperty("*", "admin");
            entity.getMetaInfo().getMetaAnnotationMap().put("access", Annotation.create("access", null, everything));
            return;
        }
        for (String flag : access.getFlags()) {
            SourceCode.dslWarnOnce(
                    String.format("%s @access: '%s' is not operation=level, so nothing reads it.", at, flag));
        }
        Set<String> commands = commandsOf(entity);
        for (String entry : COMMAS.split(text, -1)) {
            int eq = entry.indexOf('=');
            // Without '=' the service says it (ServiceAccessRules.levels).
            if (eq <= 0) continue;
            operation(at, entry.substring(0, eq).trim(), entry.trim(), commands);
        }
    }

    private static void operation(String at, String operation, String entry, Set<String> commands) {
        if ("*".equals(operation) || OPERATIONS.contains(operation) || commands.contains(operation)) return;
        String governing = GOVERNED.get(operation.toLowerCase(Locale.ROOT));
        if (governing != null) {
            ModelCheck.fail(String.format(
                    "%s @access(%s): %s has no level of its own - the %s entry governs it, and this one would be read by"
                            + " nothing. Take it out, and write %s=<level> for both.",
                    at, entry, operation, governing, governing));
            return;
        }
        List<String> known = new ArrayList<String>(OPERATIONS);
        known.addAll(commands);
        String nearest = nearest(operation, known);
        SourceCode.dslWarnOnce(String.format(
                "%s @access(%s): %s is no operation its service asks for (%s).%s The entry holds only where your own code"
                        + " asks for it.",
                at,
                entry,
                operation,
                String.join(", ", known),
                nearest == null ? "" : " Did you mean " + nearest + "?"));
    }

    /** The entity's commands - a move of states: is one - with those of the entities it extends. */
    private static Set<String> commandsOf(Entity entity) {
        Set<String> out = new LinkedHashSet<String>();
        Set<Entity> seen = new LinkedHashSet<Entity>();
        Entity at = entity;
        while (at != null && seen.add(at)) {
            if (at.getCommands() != null) out.addAll(at.getCommands().keySet());
            String parent = at.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXTEND);
            at = parent == null ? null : SpecFactory.globalEntity(parent.trim());
        }
        return out;
    }

    /** The known word a misspelt one is within two letters of, or null. */
    private static String nearest(String word, List<String> known) {
        String best = null;
        int least = 3;
        for (String k : known) {
            int d = distance(word.toLowerCase(Locale.ROOT), k.toLowerCase(Locale.ROOT));
            if (d < least && d < k.length()) {
                least = d;
                best = k;
            }
        }
        return best;
    }

    private static int distance(String a, String b) {
        int[] row = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int diagonal = row[0];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int change = diagonal + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                diagonal = row[j];
                row[j] = Math.min(change, Math.min(row[j], row[j - 1]) + 1);
            }
        }
        return row[b.length()];
    }

    // ---- the marks on a field

    /** A field takes one level, admin: any other is read by nothing, and leaves the field to whoever may update. */
    private static void fieldAccess(Field f, String at) {
        Annotation access = f.getAnnotation("access");
        if (access == null || adminOnly(f)) return;
        ModelCheck.fail(String.format(
                "%s: @access(%s) on a field is read by nothing - a field takes @access(admin), one only the administrator"
                        + " writes. Write that, or the level on the entity's meta line (@access(update=...)).",
                at, textOf(access)));
    }

    /**
     * {@code team: Team @ManyToOne @joinBy(teamNo) @access(admin)}: teamNo is what says which team it is, so it is the
     * administrator's too. An {@code @owner} field is the service's to write already. One that no mark can be added to -
     * the row's own key, a field a parent declares for its other children too - stops the build.
     */
    private static void joinedRow(Entity entity, Field relation) {
        if (!adminOnly(relation) || relation.getTypeInfo().isBaseType()) return;
        ListMap<String, Field> all = entity.getAllFieldListMap();
        Field joined = all == null ? null : SpecFactory.joinField(relation, all);
        if (joined == null || joined.hasAnnotation("access")) return;
        String owner = entity.getMetaInfo().getMetaAnnotationValue("owner");
        if (owner != null && owner.trim().equals(joined.getName())) return;
        boolean key = joined.hasAnnotation("id", "pk");
        if (!key && entity.getItems().findByName(joined.getName()) != null) {
            joined.getAnnotationMap().put("access", Annotation.create("access", "admin"));
            return;
        }
        ModelCheck.fail(String.format(
                "%s: @access(admin) is kept by nothing - %s says which row the relation points at, and %s. %s.",
                at(entity.getIdentity().getDomainId(), entity.getIdentity().getName(), relation),
                joined.getName(),
                key
                        ? "a request sends it as the row's own key"
                        : "the entity that declares it leaves it to any request",
                key
                        ? "Take the mark out, and guard the create itself (@access(create=admin))"
                        : "Write @access(admin) on it"));
    }

    /**
     * A value object is written with the entity that holds it, whose service hashes and checks its own fields. And a
     * DTO carries it as it is: of a row it refers to an answer has the key and the plain fields (ReferenceInValue), so
     * the key has to be one an answer shows.
     */
    private static void valueObject(Entity entity, ECoreModel carriedIn) {
        ListMap<String, Field> fields = entity.getAllFieldListMap();
        if (fields == null) return;
        for (Field f : fields.getList()) {
            Entity row = carriedIn == null ? null : rowOf(f, carriedIn);
            String key = row == null || row.getMetaInfo().hasMetaAnnotation("embeddable")
                    ? null
                    : ReferenceInValue.keyKeptBack(entity, f.getName(), row);
            if (key != null) {
                String name = row.getIdentity().getName();
                String said = String.format(
                        "%s: a DTO carries a value object whole, and says which %s it refers to by its key - and no answer"
                                + " shows %s.%s as it is. Put the reference on the entity that holds the value object.",
                        at(
                                entity.getIdentity().getDomainId(),
                                entity.getIdentity().getName(),
                                f),
                        name,
                        name,
                        key);
                if (ReferenceInValue.isARow(row, key)) SourceCode.dslWarnOnce(said);
                else ModelCheck.fail(said);
            }
            boolean password = f.hasAnnotation("password");
            if (!password && !adminOnly(f)) continue;
            ModelCheck.fail(String.format(
                    "%s: %s in a value object %s - the service %s the fields of its entity, and a value object has no"
                            + " service. Put the field on the entity that holds it.",
                    at(entity.getIdentity().getDomainId(), entity.getIdentity().getName(), f),
                    password ? "@password" : "@access(admin)",
                    password ? "is stored as sent" : "is anyone's to write",
                    password ? "hashes" : "guards"));
        }
    }

    /** The entity a field refers to, one row or a list, or null. */
    private static Entity rowOf(Field f, ECoreModel model) {
        if (f.getTypeInfo().isBaseType()) return null;
        return SortablePaths.entityNamed(
                f.getTypeInfo().isList()
                        ? f.getTypeInfo().getCoreItemType()
                        : f.getTypeInfo().getDefaultTypeName(),
                model);
    }

    /** The name of the identity field the entity holds a relation by (IdReferences), or null. */
    static String identityOf(Entity entity, Field relation) {
        ListMap<String, Field> all = entity.getAllFieldListMap();
        for (Field f : all.getList()) {
            if (relation.getName().equals(f.getAnnotationValue("idof"))) return f.getName();
        }
        return null;
    }

    private static void dto(DataTransfer dto, ECoreModel model) {
        MetaInfo meta = dto.getMetaInfo();
        // One the loader derives holds the entity's own fields.
        if (meta.hasMetaAnnotation(EntityAnnotation.AUTOGENERATED)) return;
        String name = dto.getIdentity().getName();
        List<Entity> entities = new ArrayList<Entity>();
        // The one it answers for first: a field of that name is that entity's, whatever else the DTO is made from.
        entitiesNamed(meta.getMetaAnnotationValue(DataTransferAnnotation.META_SEARCH_RESULT_NAME), model, entities);
        entitiesNamed(meta.getMetaAnnotationValue(DataTransferAnnotation.META_SEARCHABLE_NAME), model, entities);
        entitiesOf(dto, model, entities, new LinkedHashSet<String>());
        // It is filled from each entity of its template, and has one field for all of them.
        List<Entity> templates = new ArrayList<Entity>();
        entitiesNamed(TemplateList.namesOf(meta), model, templates);
        if (meta.hasMetaAnnotation("access")) {
            ModelCheck.fail(String.format(
                    "[%s] %s: @access on a DTO is checked by nothing - the service reads the entity's. Write it on %s.",
                    dto.getIdentity().getDomainId(),
                    name,
                    entities.isEmpty()
                            ? "the entity"
                            : entities.get(0).getIdentity().getName()));
        }
        // A search DTO is a request alone: how an answer shows a value is nothing to it.
        boolean answers = !meta.hasMetaAnnotation(DataTransferAnnotation.META_SEARCHABLE);
        ModelComponentItems<Field> own = dto.getItems();
        for (int i = 0; own != null && i < own.size(); i++) {
            Field f = own.get(i);
            // "--": taken out of the DTO, there is no value to guard.
            if (f.hasAnnotation("disable")) continue;
            String at = at(dto.getIdentity().getDomainId(), name, f);
            fieldAccess(f, at);
            Field stored = null;
            Field relation = null;
            Entity holder = null;
            boolean related = false;
            String of = null;
            for (Entity entity : entities) {
                holder = entity;
                Field read = through(entity, f, model);
                related = read != null;
                relation = related && read.hasAnnotation("id", "pk") ? through(entity, f, 1, model) : null;
                stored = related ? read : entityField(entity, f.getName());
                of = related
                        ? f.getAnnotationValue("ref").trim()
                        : entity.getIdentity().getName() + "." + f.getName();
                if (stored != null) break;
            }
            if (f.hasAnnotation("password") && stored != null && !stored.hasAnnotation("password")) {
                ModelCheck.fail(String.format(
                        "%s: @password on the DTO alone hides the value and hashes nothing - %s has no @password, so it is"
                                + " stored as sent. Write @password on %s (or @writeonly here, where your own code hashes"
                                + " it).",
                        at, of, of));
            }
            if (adminOnly(f) && (stored == null || !adminOnly(stored))) {
                ModelCheck.fail(String.format(
                        "%s: @access(admin) on the DTO alone is checked by nothing - the service reads the entity's field."
                                + " Write it on %s.",
                        at, stored == null ? "the entity's field" : of));
            }
            if (stored == null) continue;
            if (related) {
                // Read through a relation: written only, whichever mark says so, the value's or that of a step to it.
                if (!marked(f) && markedOnTheWay(holder, f, model)) mark(f, "writeonly");
                if (relation == null) continue;
                // Held by an identity, the relation has that in the DTO in place of a key the DTO names otherwise.
                String identity = identityOf(holder, relation);
                if (identity != null && !identity.equals(f.getName())) continue;
                // Its key says which row that is: it stands for the relation, by whatever name.
                stored = relation;
                of = of.substring(0, of.lastIndexOf('.'));
            }
            if (answers) {
                if (!related) masked(f, stored);
                String by = marked(stored) ? null : FieldAccess.leftOutBy(stored);
                if (by != null && !SortablePaths.hidden(f, JsonViews.mode(dto, model))) {
                    SourceCode.dslWarnOnce(String.format(
                            "%s shows a value %s leaves out of the JSON (%s): a field the DTO declares again is its"
                                    + " own. @writeonly on it hides it in the answers and still reads it; @jsonignore leaves"
                                    + " it out of both.",
                            at, of, by));
                }
            }
            for (String m : WRITE_ONLY) {
                if (stored.hasAnnotation(m) && !f.hasAnnotation(m)) mark(f, m);
            }
            if (related) continue;
            for (Entity each : templates) {
                if (!marked(f) && marked(entityField(each, f.getName()))) mark(f, "writeonly");
            }
            if (adminOnly(stored) && !f.hasAnnotation("access")) {
                f.getAnnotationMap().put("access", Annotation.create("access", "admin"));
            }
        }
    }

    /**
     * A mask of an entity's field holds for the same field declared again in a DTO of the entity; one with a mask of its
     * own keeps its own. Not for one that reads the value through a relation (@ref): that DTO says itself how it shows
     * another row's value. And not @jsonignore, which also keeps what a request sends from the DTO: said instead.
     */
    private static void masked(Field f, Field stored) {
        Map.Entry<String, Annotation> mask = maskOf(stored);
        if (mask == null || maskOf(f) != null) return;
        // The runtime masks a text.
        if (f.getTypeInfo().isStringType() && stored.getTypeInfo().isStringType()) {
            f.getAnnotationMap().put(mask.getKey(), mask.getValue());
        }
    }

    /** The annotation that writes the field masked, as the DSL hands it to the DTO (@dto:), or null. */
    private static Map.Entry<String, Annotation> maskOf(Field f) {
        Map<String, Annotation> map = f.getAnnotationMap();
        if (map == null) return null;
        for (Map.Entry<String, Annotation> each : map.entrySet()) {
            if (!each.getKey().contains("dto:") || each.getKey().contains("jpa:")) continue;
            if (MaskedFields.namesMask(String.valueOf(each.getValue()))) return each;
        }
        return null;
    }

    private static Field entityField(Entity entity, String name) {
        ListMap<String, Field> fields = entity == null ? null : entity.getAllFieldListMap();
        return fields == null ? null : fields.get(name);
    }

    /** The field a dotted @ref reads: its first part a relation of the entity, as the 3.0 mapper reads it. */
    private static Field through(Entity entity, Field f, ECoreModel model) {
        return through(entity, f, 0, model);
    }

    /** The same, so many steps before the last. */
    private static Field through(Entity entity, Field f, int before, ECoreModel model) {
        String ref = f.getAnnotationValue("ref");
        if (ref == null || ref.indexOf('.') < 0) return null;
        String[] path = DOTS.split(ref.trim(), -1);
        Entity at = entity;
        for (int i = 0; i < path.length && at != null; i++) {
            String part = path[i].trim();
            Field read = entityField(at, part);
            if (read == null && i == 0 && !part.isEmpty()) {
                read = entityField(at, Character.toLowerCase(part.charAt(0)) + part.substring(1));
            }
            if (read == null || i == path.length - 1 - before) return read;
            at = rowOf(read, model);
        }
        return null;
    }

    /** Whether the value a dotted @ref reads is kept out of the answers, or a relation or value object on the way to it. */
    private static boolean markedOnTheWay(Entity entity, Field f, ECoreModel model) {
        String ref = f.getAnnotationValue("ref");
        if (ref == null) return false;
        for (int before = DOTS.split(ref.trim(), -1).length - 1; before >= 0; before--) {
            if (marked(through(entity, f, before, model))) return true;
        }
        return false;
    }

    /** The entities of these names, of this domain first. */
    private static void entitiesNamed(String names, ECoreModel model, List<Entity> out) {
        if (names == null) return;
        for (String each : COMMAS.split(names, -1)) {
            Entity entity = each.trim().isEmpty() ? null : SortablePaths.entityNamed(each.trim(), model);
            if (entity != null) out.add(entity);
        }
    }

    /** The entities a DTO is made from, through the DTOs it is made from: @template, @extend, @searchable, @searchResult. */
    private static void entitiesOf(DataTransfer dto, ECoreModel model, List<Entity> out, Set<String> seen) {
        MetaInfo meta = dto.getMetaInfo();
        for (String names : new String[] {
            TemplateList.namesOf(meta),
            meta.getMetaAnnotationValue(DataTransferAnnotation.META_EXTEND),
            meta.getMetaAnnotationValue(DataTransferAnnotation.META_SEARCHABLE_NAME),
            meta.getMetaAnnotationValue(DataTransferAnnotation.META_SEARCH_RESULT_NAME)
        }) {
            if (names == null) continue;
            for (String each : COMMAS.split(names, -1)) {
                String name = each.trim();
                if (name.isEmpty() || !seen.add(name)) continue;
                // A name this domain has is this domain's.
                Entity entity = SortablePaths.entityNamed(name, model);
                DataTransfer made = entity != null ? null : dtoNamed(name, model);
                if (entity != null) out.add(entity);
                else if (made != null) entitiesOf(made, model, out, seen);
            }
        }
    }

    private static DataTransfer dtoNamed(String name, ECoreModel model) {
        DataTransfer own = model.getDataTransferModels().getItems().findByName(name);
        if (own != null) return own;
        try {
            ECoreModelContext context = BaseECoreModelContext.getContext();
            return context == null ? null : context.findModelComponent(name, DataTransfer.class);
        } catch (RuntimeException notFound) {
            return null;
        }
    }

    /**
     * The condition the loader gives each field of an entity that says @dto is not one the developer wrote: a value
     * no answer shows is not searched by it.
     */
    private static void notSearched(Field f) {
        if (!f.hasAnnotation(EntityAnnotation.AUTOSEARCH)) return;
        f.getAnnotationMap().remove(EntityAnnotation.AUTOSEARCH);
        f.getAnnotationMap().remove("searchable");
    }

    private static boolean marked(Field f) {
        return f != null && f.hasAnnotation(WRITE_ONLY);
    }

    private static void mark(Field f, String name) {
        f.getAnnotationMap().put(name, Annotation.create(name));
    }

    static boolean adminOnly(Field f) {
        String access = f.getAnnotationValue("access");
        return access != null && "admin".equalsIgnoreCase(access.trim());
    }

    /** What the brackets of an annotation hold, as written: its value, or its key=value pairs; "" when nothing. */
    private static String textOf(Annotation a) {
        String text = a.getValue() != null ? a.getValue() : SpecFactory.keyValues(a);
        return text == null ? "" : text.trim();
    }

    private static String at(String domain, String owner, Field f) {
        return String.format("[%s] %s.%s", domain, owner, f.getName());
    }
}
