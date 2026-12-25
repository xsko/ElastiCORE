package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Syntax;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the JSON has of the entity a value object refers to ({@code clerk: Clerk @ManyToOne} in {@code Place}).
 *
 * <p>A DTO that holds the value itself holds the reference with it. The reference names what is said of the entity - its
 * key and its plain fields - in {@code @JsonIncludeProperties}, and all else is out: a field that gets a mark later is out
 * by itself.
 *
 * <p>Plain is a field an answer may show ({@link FieldAccess}) and shows as it is: no mask, no {@code @encrypt}, no
 * {@code @access}, no annotation the DTO alone has but Jackson's access and name. The entity's DTO, where there is one,
 * has to show it as well. A value object in the entity is plain where all its parts are. A relation never is: it would be
 * the next whole entity; nor is a list, which may be read from the database only when it is written. Of an entity with
 * {@code @access} or {@code @owner} on its line the key alone is said.
 */
public final class ReferenceInValue {

    private static final String INCLUDE = "com.fasterxml.jackson.annotation.JsonIncludeProperties";

    /** The annotations of the DTO alone that say nothing of how the JSON shows the field. */
    private static final String[] OF_NO_JSON = {
        "jakarta.validation.", "javax.validation.", "org.hibernate.validator.", "io.swagger."
    };

    private ReferenceInValue() {}

    /** The annotation of a value's field that refers to an entity, one row or a list; null for any other field. */
    static AnnoCode included(EntitySpec value, FieldSpec f, Syntax syntax) {
        Entity entity = f.isBaseType() ? null : named(f.coreItemType(), Entity.class);
        if (entity == null || isValue(entity)) return null;
        if (!FieldAccess.of(f, JsonViews.of(value, f)).shown) return null;
        StringBuilder names = new StringBuilder();
        for (String name : jsonNames(entity)) {
            if (names.length() > 0) names.append(", ");
            names.append(RuleText.quote(name));
        }
        return AnnoCode.raw(
                INCLUDE,
                syntax == Syntax.KOTLIN ? "@JsonIncludeProperties(%s)" : "@JsonIncludeProperties({%s})",
                names);
    }

    /**
     * The field of the entity's key no answer shows as it is, or null: without its key a reference says nothing. Null too
     * for a reference that is in no answer itself.
     */
    public static String keyKeptBack(Entity value, String reference, Entity entity) {
        EntitySpec holder = specOf(value);
        for (FieldSpec f : holder.ownFields()) if (f.name().equals(reference) && !shown(holder, f)) return null;
        EntitySpec row = specOf(entity);
        for (FieldSpec f : row.ownFields()) {
            if (isKey(f) && !plain(row, f, 0)) return f.name();
        }
        return null;
    }

    /**
     * Whether that field of the key is left out for being a row itself, which no answer in a value has, and for no mark:
     * nothing is kept back by it, so such a model is built.
     */
    public static boolean isARow(Entity entity, String key) {
        EntitySpec row = specOf(entity);
        for (FieldSpec f : row.allFields()) {
            if (!f.name().equals(key)) continue;
            Entity named = f.isBaseType() ? null : named(f.coreItemType(), Entity.class);
            return named != null && !isValue(named) && !kept(row, f);
        }
        return false;
    }

    /** The fields of the entity of that name the answers leave out, mask or guard; empty for any other type. */
    static List<String> keptBack(String type) {
        List<String> names = new ArrayList<String>();
        Entity entity = named(type, Entity.class);
        if (entity == null || isValue(entity)) return names;
        EntitySpec row = specOf(entity);
        for (FieldSpec f : row.ownFields()) {
            if (keepsBack(row, f, 0) && !f.hasDsl(EncryptRules.INDEX_OF)) names.add(f.name());
        }
        return names;
    }

    /** Whether the field, or a part of the value object it is, has such a mark. */
    private static boolean keepsBack(EntitySpec of, FieldSpec f, int depth) {
        if (kept(of, f)) return true;
        Entity value = f.isBaseType() || depth > 5 ? null : named(f.coreItemType(), Entity.class);
        if (value == null || !isValue(value)) return false;
        EntitySpec parts = specOf(value);
        for (FieldSpec part : parts.ownFields()) if (keepsBack(parts, part, depth + 1)) return true;
        return false;
    }

    /** What goes out of a row that something refers to: its key and its plain fields, by the names the JSON has. */
    public static List<String> names(Entity entity) {
        return jsonNames(entity);
    }

    /** The key alone, where it goes out at all. */
    public static List<String> keyNames(Entity entity) {
        List<String> names = jsonNames(entity);
        List<String> key = new ArrayList<String>();
        for (FieldSpec f : specOf(entity).allFields()) if (isKey(f)) key.addAll(jsonNames(f));
        names.retainAll(key);
        return names;
    }

    private static List<String> jsonNames(Entity entity) {
        EntitySpec row = specOf(entity);
        DataTransfer dto = named(entity.getIdentity().getName() + "DTO", DataTransfer.class);
        EntitySpec shown = dto == null ? null : specOf(dto);
        boolean guarded = entity.getMetaInfo().hasMetaAnnotation("access", "owner");
        Set<String> names = new LinkedHashSet<String>();
        Set<String> others = new LinkedHashSet<String>();
        for (FieldSpec f : row.ownFields()) {
            boolean said = plain(row, f, 0)
                    && (isKey(f) || (!guarded && shownBy(shown, f.name()) && !ofAHiddenRelation(row, f)));
            (said ? names : others).addAll(jsonNames(f));
        }
        names.removeAll(others);
        return new ArrayList<String>(names);
    }

    /** The id a domain model has beside a relation says which row it is: not where the relation is kept back. */
    private static boolean ofAHiddenRelation(EntitySpec row, FieldSpec id) {
        String relation = id.dslValue("idof");
        if (relation == null) return false;
        for (FieldSpec f : row.ownFields()) if (f.name().equals(relation.trim())) return kept(row, f);
        return false;
    }

    /** Whether the entity's own DTO has the field and shows it as it is; one without a DTO has nothing to add. */
    private static boolean shownBy(EntitySpec dto, String name) {
        if (dto == null) return true;
        for (FieldSpec f : dto.ownFields()) {
            if (f.name().equals(name)) return !f.hasDsl("ref") && plain(dto, f, 0);
        }
        return false;
    }

    private static boolean isKey(FieldSpec f) {
        return f.hasDslAny("id", "pk");
    }

    private static boolean shown(EntitySpec of, FieldSpec f) {
        return FieldAccess.of(f, JsonViews.of(of.viewMode(), f.raw(), of.viewedFields())).shown;
    }

    /** Whether a mark of the field leaves it out of the answers, shows it otherwise there, or guards it. */
    private static boolean kept(EntitySpec of, FieldSpec f) {
        if (f.hasDslAny("access", "encrypt", "disable", EncryptRules.INDEX_OF)) return true;
        if (!shown(of, f)) return true;
        for (String line : f.dtoNativeAnnotationLines()) {
            if (!ofNoJson(line) && !FieldAccess.isJacksons(line)) return true;
        }
        return false;
    }

    private static boolean plain(EntitySpec of, FieldSpec f, int depth) {
        if (f.isList() || depth > 5 || kept(of, f)) return false;
        if (f.isBaseType()) return true;
        boolean asDto = f.dtoTypeName() != null && !f.dtoTypeName().isEmpty();
        String type = asDto ? f.dtoTypeName() : f.coreItemType();
        if (named(type, EnumModel.class) != null) return true;
        Entity value = named(type, Entity.class);
        DataTransfer dto = value == null ? named(type, DataTransfer.class) : null;
        if (dto == null && (value == null || !isValue(value))) return false;
        EntitySpec parts = dto == null ? specOf(value) : specOf(dto);
        for (FieldSpec part : parts.ownFields()) if (!plain(parts, part, depth + 1)) return false;
        return true;
    }

    private static boolean ofNoJson(String annotation) {
        String name = annotation.trim();
        if (name.startsWith("@")) name = name.substring(1);
        for (String known : OF_NO_JSON) if (name.startsWith(known)) return true;
        return false;
    }

    /**
     * The names Jackson has for a property of a bean, which the entity's class is: of getURL() url, of getAName() aname,
     * and of isOpen() open. A name that is none of its own is of no harm in the list.
     */
    private static List<String> jsonNames(FieldSpec f) {
        List<String> names = new ArrayList<String>();
        names.add(f.name());
        names.add(ofGetter(f.capitalName()));
        if (f.name().startsWith("is")
                && f.name().length() > 2
                && Character.isUpperCase(f.name().charAt(2)))
            names.add(ofGetter(f.name().substring(2)));
        return names;
    }

    private static String ofGetter(String name) {
        int upper = 0;
        while (upper < name.length() && Character.isUpperCase(name.charAt(upper))) upper++;
        return name.substring(0, upper).toLowerCase(java.util.Locale.ROOT) + name.substring(upper);
    }

    private static boolean isValue(Entity entity) {
        return entity.getMetaInfo().hasMetaAnnotation("embeddable");
    }

    /** The fields of a model type, a DTO's or an entity's with those it extends; none for any other type. */
    static List<FieldSpec> fieldsOf(String type) {
        DataTransfer dto = named(type, DataTransfer.class);
        Entity entity = dto == null ? named(type, Entity.class) : null;
        if (dto == null && entity == null) return new ArrayList<FieldSpec>();
        return (dto != null ? specOf(dto) : specOf(entity)).ownFields();
    }

    private static <T> T named(String type, Class<T> kind) {
        ECoreModelContext context = type == null ? null : JsonViews.loaded();
        return context == null ? null : context.findModelComponent(type, kind);
    }

    private static EntitySpec specOf(Entity entity) {
        return specOf(
                entity.getIdentity().getName(),
                entity.getAllFieldListMap(),
                JsonViews.mode(entity, modelOf(entity.getIdentity().getDomainId())),
                entity.getAllFieldListMap());
    }

    private static EntitySpec specOf(DataTransfer dto) {
        ECoreModel model = modelOf(dto.getIdentity().getDomainId());
        return specOf(
                dto.getIdentity().getName(),
                dto.getAllFieldListMap(),
                JsonViews.mode(dto, model),
                JsonViews.entityFields(dto, model));
    }

    private static ECoreModel modelOf(String domain) {
        return JsonViews.loaded().getDomain(domain).getModel();
    }

    private static EntitySpec specOf(
            String name, ListMap<String, Field> fields, String views, Map<String, Field> stored) {
        EntitySpec spec = new EntitySpec(name).viewed(views, true, stored);
        if (fields != null) for (Field f : fields.getList()) spec.addField(f);
        return spec;
    }
}
