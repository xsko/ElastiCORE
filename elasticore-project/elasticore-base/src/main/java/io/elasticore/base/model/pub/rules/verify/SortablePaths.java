package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.base.AccessExpression;
import io.elasticore.base.model.pub.rules.base.EncryptRules;
import io.elasticore.base.model.pub.rules.base.JsonViews;
import io.elasticore.base.model.pub.rules.base.MaskedFields;
import io.elasticore.base.model.pub.rules.base.ServiceAccessRules;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a search of an entity may sort by: the paths of the values its response shows. A sort on any
 * other value would give that value's order away to whoever may search - the order of a password's
 * hash, a {@code @writeonly} card number, a masked e-mail or a joined row's e-mail the response
 * leaves out - and, with rows of one's own to sort among, the value itself.
 *
 * <p>The rule, path by path (an entity path, as a sort names it - {@code name}, {@code address.city},
 * {@code customer.customerId}):
 * <ul>
 *   <li>a value of the entity the search's response DTO shows under its own name;</li>
 *   <li>a part of an embedded value the DTO carries whole ({@code address.city}) that it shows;</li>
 *   <li>a DTO field's {@code @ref} path - a reference's key ({@code customer.customerId}) or a joined
 *       value ({@code product.name}) the DTO copies into the response;</li>
 *   <li>the same, again, of a joined row whose DTO the response carries ({@code customer.name} where
 *       the response nests CustomerDTO - only for an entity everyone who may read the holder may
 *       read, as the DTO nests no other), up to three relations deep;</li>
 *   <li>the entity's key, which an export puts after the order, and the default order ({@code @sort}),
 *       which every search without a sort already answers in.</li>
 * </ul>
 * A value is not shown when the DTO takes it out ({@code --}), when it is write-only ({@code @writeonly},
 * {@code @nooutput}, {@code @password}), left out of the JSON ({@code @jsonignore}), written masked (the runtime's {@code @Mask}), or kept out
 * of the read view ({@code @view} without r). A list is never sorted by. An {@code @encrypt} value is
 * shown but never sorted by, nor is its blind index: its column holds ciphertext with a random IV, whose
 * order is not the value's, and a cipher of the application's own could give the value's order away
 * (issue 378) - a sort on it is refused as an unknown property is. {@code @sensitive} values are shown
 * and stored as they are, so they sort.
 */
final class SortablePaths {

    /** Relations followed through nested DTOs: deep enough for any response, short of a cycle. */
    private static final int DEPTH = 3;

    private static final java.util.regex.Pattern COMMAS = java.util.regex.Pattern.compile(",");

    private static final java.util.regex.Pattern DOTS = java.util.regex.Pattern.compile("\\.");

    private SortablePaths() {}

    /**
     * The paths a search of the entity may sort by, the key first; null when the model has no DTO the
     * search answers with (then nothing is checked, as before).
     *
     * @param defaultSort the search DTO's default order as a sort code ("name+,id-"), or null
     */
    // An empty term names nothing and is skipped, trailing ones included: split as it is.
    @SuppressWarnings("StringSplitter")
    static List<String> of(Entity entity, ECoreModel model, String defaultSort) {
        DataTransfer result = resultDto(entity, model);
        if (result == null) {
            // Nothing to tell what the response shows by: said, rather than left unchecked without a word.
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] the search of %s answers with no DTO of this model (%s), so its sort is not kept to what the"
                            + " response shows - any property sorts. Declare the DTO here to have it checked.",
                    entity.getIdentity().getDomainId(), entity.getIdentity().getName(), resultName(entity, model)));
            return null;
        }
        Set<String> out = new LinkedHashSet<String>();
        ListMap<String, Field> own = entity.getAllFieldListMap();
        if (own != null) {
            for (Field f : own.getList()) {
                if (f.hasAnnotation("id", "pk")) out.add(f.getName());
            }
        }
        shown(result, entity, model, "", 0, out);
        if (defaultSort != null) {
            for (String term : COMMAS.split(defaultSort)) {
                String t = term.trim();
                if (t.endsWith("+") || t.endsWith("-"))
                    t = t.substring(0, t.length() - 1).trim();
                if (t.isEmpty()) continue;
                // Every search without a sort answers in this order already, so a sort may name it;
                // on a value no response shows, or an encrypted one, that order is said - with a warning.
                Field named = own == null ? null : own.get(t);
                if (!out.contains(t) && ((named != null && encrypted(named)) || encryptedPartOfValue(t, own, model))) {
                    io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                            "[%s] @sort(%s) of %s orders by %s, which is kept encrypted: every search without a"
                                    + " sort answers in the order of its ciphertext, not of its value, and a sort may"
                                    + " name it. Order by a value that is not encrypted.",
                            entity.getIdentity().getDomainId(),
                            defaultSort,
                            entity.getIdentity().getName(),
                            t));
                } else if (!out.contains(t) && named != null && (hidden(named, "on") || takenOut(result, t))) {
                    io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                            "[%s] @sort(%s) of %s orders by %s, which no response shows: every search without a"
                                    + " sort answers in its order, and a sort may name it. Order by a shown value.",
                            entity.getIdentity().getDomainId(),
                            defaultSort,
                            entity.getIdentity().getName(),
                            t));
                }
                out.add(t);
            }
        }
        return new ArrayList<String>(out);
    }

    /** Whether the DTO says of the field that it has none of that name (--). */
    static boolean takenOut(DataTransfer dto, String name) {
        ListMap<String, Field> fields = dto.getAllFieldListMap();
        Field d = fields == null ? null : fields.get(name);
        return d != null && d.hasAnnotation("disable");
    }

    /** The DTO a search answers with: its @searchResult DTO, else the entity's own. */
    private static DataTransfer resultDto(Entity entity, ECoreModel model) {
        if (model.getDataTransferModels() == null) return null;
        return model.getDataTransferModels().getItems().findByName(resultName(entity, model));
    }

    private static String resultName(Entity entity, ECoreModel model) {
        String name = model.getDataTransferModels() == null ? null : SpecFactory.searchResultDtoOf(entity, model);
        return name != null ? name : entity.getIdentity().getName() + "DTO";
    }

    /** The paths the DTO shows of the entity's values, under the prefix of the relations followed to it. */
    private static void shown(
            DataTransfer dto, Entity entity, ECoreModel model, String prefix, int depth, Set<String> out) {
        ListMap<String, Field> fields = dto.getAllFieldListMap();
        if (fields == null) return;
        String mode = JsonViews.mode(dto, model);
        ListMap<String, Field> entityFields = entity == null ? null : entity.getAllFieldListMap();
        for (Field d : fields.getList()) {
            if (encrypted(d) || d.getTypeInfo().isList() || hidden(d, mode)) continue;
            // What the entity's field says of the views counts for a DTO field that says none: declared again, a key.
            if (outOfRead(JsonViews.of(mode, d, entityFields))) continue;
            if (d.hasAnnotation(EntityAnnotation.META_DEFERRED) && deferred(d, entity, model, prefix, depth, out))
                continue;
            String ref = d.getAnnotationValue("ref");
            // A @ref whose path starts at no field of the entity (@ref(Model.id)) is no path to sort by
            // (issue 479); on a field the entity holds under its own name, the mapper copies that column.
            boolean outside = ref != null && startsOutside(d, ref.trim(), entityFields);
            boolean ownColumn = outside && entityFields.get(d.getName()) != null;
            if (ref != null && !ref.trim().isEmpty() && !ownColumn) {
                // A @ref that reads a @password is left out of the DTO (access-dto-ref-password); one that
                // reads an encrypted value is shown, decrypted, but its column sorts by the ciphertext.
                if (!readsUnsortable(entity, ref.trim(), model) && !outside) out.add(prefix + ref.trim());
                continue;
            }
            Field stored = entityFields == null ? null : entityFields.get(d.getName());
            // Its @view counted already, where the DTO's field says none of its own.
            if (stored == null || stored.getTypeInfo().isList() || hidden(stored, "false") || encrypted(stored))
                continue;
            Entity target = entityNamed(stored.getTypeInfo().getDefaultTypeName(), model);
            if (target == null) {
                out.add(prefix + d.getName());
            } else if (target.getMetaInfo().hasMetaAnnotation("embeddable")) {
                String at = prefix + d.getName() + ".";
                if (SpecFactory.valueObjectsInDto() && sameType(d, stored)) {
                    parts(target, model, at, new java.util.HashSet<String>(), out);
                } else if (depth < DEPTH) {
                    // Held as its embeddable's DTO (SpecFactory.embeddedAsDto), or as the one @dtype names.
                    DataTransfer held = loadedDto(
                            sameType(d, stored) ? target.getIdentity().getName() + "DTO" : dtoTypeOf(d), model);
                    if (held != null) shown(held, target, model, at, depth + 1, out);
                }
            } else if (depth < DEPTH && carried(entity, target, model)) {
                // A relation is shown as far as the DTO it is carried as shows it - and that DTO is
                // carried only when everyone who may read the holder may read the row too
                // (access-dto-nested); else its key alone.
                DataTransfer nested = dtoNamed(dtoTypeOf(d), model);
                if (nested != null) shown(nested, target, model, prefix + d.getName() + ".", depth + 1, out);
            }
        }
    }

    /**
     * The paths a value object shows where the DTO holds it as it is: its own values, those it inherits, and those of a
     * value inside it ({@code box.pin.tel}), which is no value to sort by itself.
     */
    private static void parts(Entity value, ECoreModel model, String prefix, Set<String> around, Set<String> out) {
        ListMap<String, Field> parts = value.getAllFieldListMap();
        String name = value.getIdentity().getName();
        // A value inside itself has no end.
        if (parts == null || !around.add(name)) return;
        String mode = JsonViews.mode(value, model);
        for (Field p : parts.getList()) {
            if (p.getTypeInfo().isList() || hidden(p, mode) || encrypted(p)) continue;
            Entity inside = valueObjectOf(p, model);
            if (inside == null) out.add(prefix + p.getName());
            else parts(inside, model, prefix + p.getName() + ".", around, out);
        }
        around.remove(name);
    }

    /**
     * A relation the DSL deferred, read as SpecFactory.resolveDeferredFields writes it into the DTO - without
     * writing it, so the model is left as the run finds it: the related row's key flattened beside it
     * ({@code customer.customerId}), and the row's own DTO nested (CustomerDTO) where the model has one and
     * everyone who may read the holder may read the row. False for a field that is no such relation (an embedded value is no relation).
     */
    private static boolean deferred(
            Field d, Entity holder, ECoreModel model, String prefix, int depth, Set<String> out) {
        Entity target = entityNamed(d.getTypeInfo().getDefaultTypeName(), model);
        if (target == null || target.getMetaInfo().hasMetaAnnotation("embeddable")) return false;
        for (String key : keysOf(target, model, 0)) out.add(prefix + d.getName() + "." + key);
        if (depth < DEPTH && carried(holder, target, model)) {
            DataTransfer nested = dtoNamed(target.getIdentity().getName() + "DTO", model);
            if (nested != null) shown(nested, target, model, prefix + d.getName() + ".", depth + 1, out);
        }
        return true;
    }

    /**
     * Whether a DTO field's dotted @ref starts at no field of the entity - @ref(Model.id), an entity's name
     * where a relation's belongs (issue 479) - as the 3.0 mapper reads it (MapperBaseRules.refRelation): a
     * first part that names a field once its first letter is lower-cased (@ref(Customer.name)) is that
     * field's path, and sorts as written. A key field's @ref names the entity its key refers to, another
     * reading, and stays.
     */
    private static boolean startsOutside(Field d, String ref, ListMap<String, Field> entityFields) {
        int dot = ref.indexOf('.');
        if (dot < 0 || entityFields == null || d.isPrimaryKey()) return false;
        String first = ref.substring(0, dot);
        if (entityFields.get(first) != null) return false;
        if (!first.isEmpty() && entityFields.get(Character.toLowerCase(first.charAt(0)) + first.substring(1)) != null) {
            return false;
        }
        Field own = entityFields.get(d.getName());
        return own == null || !own.isPrimaryKey();
    }

    /** The key fields of an entity, its @extend parents' first, as flattenIdentity finds them. */
    static List<String> keysOf(Entity entity, ECoreModel model, int depth) {
        List<String> out = new ArrayList<String>();
        String parent = entity.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXTEND);
        if (parent != null && depth < DEPTH) {
            Entity p = entityNamed(parent, model);
            if (p != null) out.addAll(keysOf(p, model, depth + 1));
        }
        ModelComponentItems<Field> fields = entity.getItems();
        for (int i = 0; i < fields.size(); i++) {
            if (fields.get(i).hasAnnotation(EntityAnnotation.META_ID))
                out.add(fields.get(i).getName());
        }
        return out;
    }

    /**
     * Whether a DTO of the holder carries a whole row of the target, as the mapper fills it
     * (ServiceAccessRules.nestedIsVisible): the target says no @access, or everyone who may read the
     * holder may read the target too - or, under config: nestedRows: public, anyone may read it.
     */
    private static boolean carried(Entity holder, Entity target, ECoreModel model) {
        String referenced = ServiceAccessRules.readLevelOf(target);
        if (referenced == null) return true;
        if (!ServiceAccessRules.readersCarry(model.getConfig(ServiceAccessRules.NESTED_ROWS))) {
            AccessExpression read = AccessExpression.parse(referenced);
            return read != null && read.isPublic();
        }
        return ServiceAccessRules.readImplies(ServiceAccessRules.readLevelOf(holder), referenced);
    }

    /**
     * Whether a path names an encrypted field of a value object the entity embeds (buyer.phone), or the whole value
     * that holds one (buyer): ordering by the value orders by its columns, the encrypted ones by their ciphertext.
     */
    // An empty segment finds no field, and the path names no such value: split as it is.
    @SuppressWarnings("StringSplitter")
    private static boolean encryptedPartOfValue(String path, ListMap<String, Field> own, ECoreModel model) {
        String[] parts = DOTS.split(path);
        ListMap<String, Field> fields = own;
        for (int i = 0; i < parts.length - 1; i++) {
            Field f = fields == null ? null : fields.get(parts[i].trim());
            Entity value = valueObjectOf(f, model);
            // Only a value object is followed; a relation's path is not this rule's.
            if (value == null) return false;
            fields = value.getAllFieldListMap();
        }
        Field part = fields == null ? null : fields.get(parts[parts.length - 1].trim());
        if (part == null) return false;
        if (parts.length > 1) return encrypted(part);
        Entity whole = valueObjectOf(part, model);
        if (whole != null) {
            ListMap<String, Field> inner = whole.getAllFieldListMap();
            for (Field inside : inner.getList()) {
                if (encrypted(inside)) return true;
            }
        }
        return false;
    }

    /** The value object a field holds (an {@code @embeddable}, not a list), or null. */
    private static Entity valueObjectOf(Field f, ECoreModel model) {
        Entity value = f == null || f.getTypeInfo().isList()
                ? null
                : entityNamed(f.getTypeInfo().getDefaultTypeName(), model);
        return value != null && value.getMetaInfo().hasMetaAnnotation("embeddable") ? value : null;
    }

    /** Whether a @ref path, followed through the entity's relations, ends at a @password or an encrypted value. */
    // An empty segment finds no field, and the path reads no such value: split as it is.
    @SuppressWarnings("StringSplitter")
    private static boolean readsUnsortable(Entity entity, String ref, ECoreModel model) {
        String[] path = DOTS.split(ref);
        Entity at = entity;
        for (int i = 0; i < path.length && at != null; i++) {
            ListMap<String, Field> fields = at.getAllFieldListMap();
            Field f = fields == null ? null : fields.get(path[i].trim());
            if (f == null) return false;
            if (i == path.length - 1) return f.hasAnnotation("password") || encrypted(f);
            at = entityNamed(
                    f.getTypeInfo().isList()
                            ? f.getTypeInfo().getCoreItemType()
                            : f.getTypeInfo().getDefaultTypeName(),
                    model);
        }
        return false;
    }

    /**
     * The fields of the entity that no answer shows in full: neither the search's DTO nor the entity's own has the
     * field with its value as it is, or another one that reads it (@ref). What a search must not derive a pattern or a
     * range for - each request would tell whether the value starts with one character more, or lies in half the time.
     */
    static Set<String> unshown(Entity entity, ECoreModel model) {
        List<DataTransfer> answers = new ArrayList<DataTransfer>();
        DataTransfer result = resultDto(entity, model);
        if (result != null) answers.add(result);
        DataTransfer own = dtoNamed(entity.getIdentity().getName() + "DTO", model);
        if (own != null) answers.add(own);
        Set<String> out = new LinkedHashSet<String>();
        ListMap<String, Field> fields = entity.getAllFieldListMap();
        if (fields == null || answers.isEmpty()) return out;
        for (Field f : fields.getList()) {
            boolean shown = false;
            for (DataTransfer dto : answers) {
                ListMap<String, Field> carried = dto.getAllFieldListMap();
                if (carried == null) continue;
                String mode = JsonViews.mode(dto, model);
                for (Field d : carried.getList()) {
                    String ref = d.getAnnotationValue("ref");
                    if (!f.getName().equals(d.getName())
                            && (ref == null || !f.getName().equals(ref.trim()))) continue;
                    shown |= !hidden(d, mode) && !outOfRead(JsonViews.of(mode, d, fields));
                }
            }
            if (!shown) out.add(f.getName());
        }
        return out;
    }

    /**
     * Whether a response leaves the value out or writes it masked: taken out of the DTO (--), write-only, ignored by
     * JSON, the runtime's mask, or a @view without the read view.
     */
    static boolean hidden(Field f, String viewMode) {
        if (f.hasAnnotation("disable", "writeonly", "nooutput", "password", "jsonignore", "ignore")) return true;
        // In no column: nothing to sort by.
        if (f.hasAnnotation(io.elasticore.base.model.pub.rules.FieldSpec.TRANSIENT)) return true;
        Map<String, Annotation> map = f.getAnnotationMap();
        if (map != null) {
            for (Map.Entry<String, Annotation> en : map.entrySet()) {
                if (!en.getKey().contains("dto:") || en.getKey().contains("jpa:")) continue;
                String line = String.valueOf(en.getValue());
                // The runtime's mask, or Jackson told natively to leave the value out of the JSON.
                if (MaskedFields.namesMask(line) || line.contains("JsonIgnore") || line.contains("WRITE_ONLY"))
                    return true;
            }
        }
        return outOfRead(JsonViews.of(viewMode, f, null));
    }

    /**
     * Whether the value is kept encrypted ({@code @encrypt}) or is the blind index of one: shown or not, a sort
     * on it is refused - the column's order is the ciphertext's, or the index's, never the value's.
     */
    private static boolean encrypted(Field f) {
        return f.hasAnnotation(EncryptRules.ENCRYPT) || f.hasAnnotation(EncryptRules.INDEX_OF);
    }

    /** Whether the views leave the value out of every answer (null: it is in every view). */
    private static boolean outOfRead(Set<String> views) {
        return views != null && !views.contains(JsonViews.READ);
    }

    /** The DTO type a field is declared with: its @dtype, else its type. */
    private static String dtoTypeOf(Field f) {
        for (String alias : new String[] {"dtotype", "dtype", "dto"}) {
            String declared = f.getAnnotationValue(alias);
            if (declared != null && !declared.trim().isEmpty()) return declared.trim();
        }
        return f.getTypeInfo().getDefaultTypeName();
    }

    /** Whether the DTO field is the stored value itself, not a DTO of it. */
    private static boolean sameType(Field d, Field stored) {
        String a = d.getTypeInfo().getDefaultTypeName();
        return a != null && a.equals(stored.getTypeInfo().getDefaultTypeName());
    }

    static Entity entityNamed(String name, ECoreModel model) {
        if (name == null || name.isEmpty()) return null;
        Entity e = model.getEntityModels().findByName(name);
        return e != null ? e : SpecFactory.globalEntity(name);
    }

    /** A DTO of this domain, or of any other loaded one: a value object may be declared in another (issue 484). */
    private static DataTransfer loadedDto(String name, ECoreModel model) {
        DataTransfer own = dtoNamed(name, model);
        if (own != null) return own;
        io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
        return ctx == null ? null : ctx.findModelComponent(name, DataTransfer.class);
    }

    static DataTransfer dtoNamed(String name, ECoreModel model) {
        if (name == null || name.isEmpty() || model.getDataTransferModels() == null) return null;
        return model.getDataTransferModels().getItems().findByName(name);
    }
}
