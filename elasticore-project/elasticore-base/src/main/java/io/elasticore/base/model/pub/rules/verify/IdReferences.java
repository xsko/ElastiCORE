package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Another aggregate is referenced by its identity.
 *
 * <pre>
 *   partner: Partner @ManyToOne            (the DSL, as written)
 *
 *   partnerId: long @db(partner_partner_id)                  the reference: written, sealed with the root
 *   partner: Partner @ManyToOne @joinBy(partnerId)           read-only: for queries and display
 * </pre>
 *
 * The aggregate holds the other root's identity and nothing it could write
 * through: the id is the field that is set, compared and saved, and the
 * relation stays only as a read-only join on the same column - no setter -
 * so a query can still say {@code o.partner.name} and a DTO can still show
 * the partner's name, while no code in this aggregate can change which
 * partner it points at except by its id, or change the partner at all.
 *
 * The column is the one the relation always had, so the table does not
 * change. The rewrite is of the model, before any spec is built, so every
 * artifact - entity, DTO, mapper, query class - sees the same two fields.
 *
 * With the DDD rule sets only (the ones that decide references), for a
 * to-one reference to another root of the same domain with a single key -
 * a root's reference to its own kind among them; a member's reference back
 * to its own root stays an object.
 * {@code @objectref} keeps a reference as an object; {@code @joinBy} written
 * by hand is left as it is.
 *
 * <p>A reference an @abstract class declares is rewritten there, once every entity
 * that takes it over would hold it by its identity: each of them has it as one
 * of its own. Where one of them would not (the class is one of a member too,
 * whose root the reference names) it stays an object for all of them.
 */
final class IdReferences {

    private IdReferences() {
    }

    private static final class Parser extends AbstractModelLoader {
        Field parse(String name, String line, Entity owner) {
            return super.parseFieldLine(name, line, owner.getMetaInfo());
        }
    }

    /**
     * Rewrites every qualifying reference of the model; a second call finds nothing left to do.
     *
     * @param models every model of the run: an entity of another domain may extend a class of this one
     */
    static void apply(ECoreModel model, List<ECoreModel> models) {
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        List<Entity> entities = new ArrayList<Entity>();
        for (int i = 0; i < all.size(); i++) entities.add(all.get(i));
        Parser parser = new Parser();
        // config: referenceColumn: short - customer_id rather than 2.x's
        // customer_customer_id. Opt-in: renaming a column is a migration.
        String referenceColumn =
                String.valueOf(model.getConfig("referenceColumn")).trim();
        boolean shortColumns = "short".equalsIgnoreCase(referenceColumn);
        // config: referenceColumn: field - the relation field's name + _id: author_id
        // for author: Member, and parent_id for a root's reference to its own kind.
        boolean fieldColumns = "field".equalsIgnoreCase(referenceColumn);

        // The keys first, until none is left to do: a root may be keyed by a reference to a root keyed by one.
        boolean more = true;
        while (more) more = apply(model, models, entities, parser, shortColumns, fieldColumns, true);
        apply(model, models, entities, parser, shortColumns, fieldColumns, false);
        // One joined on a field that is not there, nor among the identities by now, is a reference as any other.
        if (withoutMissingJoins(model, models))
            apply(model, models, entities, parser, shortColumns, fieldColumns, false);
        // Over MongoDB the field of @joinBy is a value the document has, and is asked for nowhere.
        if (RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa")) == RulesConfig.Persistence.MONGO) return;
        for (Entity entity : entities) {
            if (!entity.getMetaInfo().hasMetaAnnotation("embeddable") && entity.getItems() != null)
                joined(entity, model);
        }
    }

    /**
     * Marks each reference to another aggregate the model joins on a field of its own (@joinBy) with that field: it holds
     * the identity as the one written above does, and the row it names has to exist as well (DddReferenceRules). Not where
     * the column is no key of the row, nor an optional one by the entity's own key: that row may come after this one.
     */
    private static void joined(Entity entity, ECoreModel model) {
        String name = entity.getIdentity().getName();
        String ownRoot = rootOf(name, model);
        ModelComponentItems<Field> items = entity.getItems();
        for (int i = 0; i < items.size(); i++) {
            Field f = items.get(i);
            Entity target = f.hasAnnotation("idref") ? null : target(f, model);
            String by = target == null ? null : f.getAnnotationValue("joinby", "joinfield");
            Field held = null;
            if (by != null)
                for (Field own : SpecFactory.fieldsOf(entity)) if (own.getName().equals(by.trim())) held = own;
            if (held == null || held.hasAnnotation("transient", "formula")) continue;
            if ((held.isPrimaryKey() || held.hasAnnotation("pk")) && !f.hasAnnotation("notnull")) continue;
            String targetName = target.getIdentity().getName();
            if (SpecFactory.aggregateOfModel(targetName, model) != null) continue;
            if (targetName.equals(ownRoot) && !targetName.equals(name)) continue;
            Field pk = singleKey(target);
            if (pk == null || !sameType(pk, held)) continue;
            f.getAnnotationMap().put("joinkey", Annotation.create("joinkey", by.trim()));
        }
    }

    /** What stands in the place of the @joinBy of a relation that names no field: what it said, for the warning. */
    public static final String MISSING_JOIN = "joinbymissing";

    /**
     * Reads a relation whose @joinBy names no field, or one that is a relation itself, as one without it, with a key
     * column of its own: that is what its entity was, while the mapper set the field that is not there, and the code did
     * not compile. The build says that the name leads nowhere (UnresolvedNames). Whether there was one.
     */
    static boolean withoutMissingJoins(ECoreModel model, List<ECoreModel> models) {
        boolean any = false;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            ModelComponentItems<Field> items = entity.getItems();
            for (int j = 0; items != null && j < items.size(); j++) {
                Field f = items.get(j);
                String by = f.getAnnotationValue("joinby", "joinfield");
                if (by == null || !by.trim().matches("[A-Za-z_$][\\w$]*")) continue;
                boolean found = holdsAKey(entity, by.trim(), model);
                for (Entity row : rowsWith(f, entity, models)) found |= holdsAKey(row, by.trim(), model);
                if (found) continue;
                f.getAnnotationMap().remove("joinby");
                f.getAnnotationMap().remove("joinfield");
                f.getAnnotationMap().put(MISSING_JOIN, Annotation.create(MISSING_JOIN, by.trim()));
                any = true;
            }
        }
        return any;
    }

    /** Whether the entity has a value of the name, which may hold a key. */
    private static boolean holdsAKey(Entity entity, String name, ECoreModel model) {
        Field field = (Field) entity.getAllFieldListMap().get(name);
        return field != null
                && (field.getTypeInfo() == null || !field.getTypeInfo().isList())
                && target(field, model) == null;
    }

    /** Whether both hold the same kind of key: a long, an int or a string. */
    static boolean sameType(Field one, Field other) {
        String type = dslType(one);
        String its = type == null ? null : dslType(other);
        return its != null && type.replaceAll("\\(.*", "").equals(its.replaceAll("\\(.*", ""));
    }

    /** Rewrites the references in the keys, or all; whether there was one. */
    private static boolean apply(
            ECoreModel model,
            List<ECoreModel> models,
            List<Entity> entities,
            Parser parser,
            boolean shortColumns,
            boolean fieldColumns,
            boolean keys) {
        boolean jpa = RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa")) == RulesConfig.Persistence.JPA;
        boolean any = false;
        for (Entity entity : entities) {
            if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            // An @abstract(entity) root is served by an API of its own, which names the key as it always did.
            if (entity.getMetaInfo().hasMetaAnnotation("abstract") && !SpecFactory.isFrame(entity)) continue;
            if (entity.getItems() == null) continue;
            String name = entity.getIdentity().getName();

            List<Field> own = new ArrayList<Field>();
            ModelComponentItems<Field> items = entity.getItems();
            for (int i = 0; i < items.size(); i++) own.add(items.get(i));

            for (Field f : own) {
                boolean key = f.isPrimaryKey() || f.hasAnnotation("pk");
                if (keys && !key) continue;
                List<Entity> rows = target(f, model) == null ? new ArrayList<Entity>() : rowsWith(f, entity, models);
                Entity target = referred(rows, f, model);
                if (target == null) continue;
                String targetName = target.getIdentity().getName();
                Field pk = singleKey(target);
                String type = dslType(pk);
                String idName = pk.getName().startsWith(f.getName())
                        ? pk.getName()
                        : f.getName() + Character.toUpperCase(pk.getName().charAt(0)) + pk.getName().substring(1);
                if (SpecFactory.isFrame(entity) && namedByADto(rows, f, pk, idName, models)) continue;
                boolean taken = false;
                boolean ownKind = false;
                for (Entity row : rows) {
                    taken |= hasField(row, idName);
                    ownKind |= targetName.equals(row.getIdentity().getName());
                }
                if (taken) {
                    io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                            "[%s] %s.%s refers to another aggregate, and %s is already a field - the reference"
                                    + " stays an object. Rename the field, or mark it @objectref.",
                            name, name, f.getName(), idName));
                    continue;
                }

                String column = f.getAnnotationValue("column", "col", "db");
                if (column == null || column.isEmpty()) {
                    // A root's reference to its own kind keeps the column the relation
                    // had, whatever else the setting renames, so the table does not change.
                    // So does a relation of an @abstract class: the setting named none of
                    // those before, and the rows are there.
                    boolean kept = SpecFactory.isFrame(entity);
                    if (fieldColumns && !kept) {
                        column = StringUtils.camelToSnake(f.getName()) + "_id";
                    } else if (shortColumns && !ownKind && !kept) {
                        // The column is named after the field it is: customer_id.
                        column = StringUtils.camelToSnake(idName);
                    } else {
                        // 2.x's join column, so a database made from 2.x keeps fitting.
                        String pkColumn = pk.getAnnotationValue("column", "col", "db");
                        if (pkColumn == null || pkColumn.isEmpty()) pkColumn = StringUtils.camelToSnake(pk.getName());
                        column = StringUtils.camelToSnake(f.getName()) + "_" + pkColumn;
                    }
                }

                // Over JPA @nn and @required say it as ! does: the relation is read-only beside its key, whose column
                // it is.
                boolean required = f.hasAnnotation("notnull") || (jpa && f.hasAnnotation("nn", "required"));
                for (String word : new String[] {"nn", "required"}) {
                    // The DTO @dtype names takes it.
                    if (required || !f.hasAnnotation(word) || f.hasAnnotation("dtype", "dtotype", "dto")) continue;
                    io.elasticore.base.util.ConsoleLog.storeLog(
                            "DSL_WARN",
                            String.format(
                                    "[%s] %s.%s: @%s is not read on a relation held by its id (%s); write a ! after the type",
                                    model.getInternalDomainName(), name, f.getName(), word, idName));
                }
                StringBuilder line = new StringBuilder(type).append(required ? "!" : "");
                line.append(" @db(").append(column).append(")");
                line.append(" @idof(").append(f.getName()).append(")");
                // Every spelling of @search, with a condition or without; not what the loader adds for an @dto entity.
                if (f.hasAnnotation(EntityAnnotation.SEARCH) && !f.hasAnnotation(EntityAnnotation.AUTOSEARCH)) {
                    String search = f.getAnnotationValue(EntityAnnotation.SEARCH);
                    line.append(" @search");
                    if (search != null && !search.trim().isEmpty())
                        line.append("(").append(search).append(")");
                }
                // "a review stays on its item": the identity is what is written, so it carries the relation's
                // @updatable(false) - the column is not updated and the mapper writes it only on create.
                if ("false".equalsIgnoreCase(String.valueOf(f.getAnnotationValue("updatable")).trim())) {
                    line.append(" @updatable(false)");
                }
                // Whether a PUT changes it once the root is stored, and whether only the root's own methods do.
                if (f.hasAnnotation("editable")) line.append(" @editable");
                if (f.hasAnnotation("behavior")) line.append(" @behavior");
                // And whose it is to write: which row the relation points at is what the identity says.
                if (GuardMarks.adminOnly(f)) line.append(" @access(admin)");
                // A reference in the key is there by the identity, in the relation's place: the order of a key is that
                // of its path, of its class and of the table's key. The relation is read-only.
                if (key) line.append(" @id");
                Field id = parser.parse(idName, line.toString(), entity);
                // The identity is what the DTO carries of the relation: what hides that or closes it holds for this
                // too.
                io.elasticore.base.model.pub.rules.base.FieldAccess.handOn(f, id.getAnnotationMap());
                if (key) entity.addDerivedKey(f, id);
                else entity.addDerivedField(id);
                any = true;

                f.getAnnotationMap().put("joinby", Annotation.create("joinby", idName));
                f.getAnnotationMap().put("idref", Annotation.create("idref", idName));
            }
        }
        return any;
    }

    /**
     * Says of a reference no request can write: the row it points at has a key of several fields, or one that is a relation
     * itself. The DTO shows what it can of it, and the mapper writes none.
     */
    static void sayNotWritten(ECoreModel model) {
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            String name = entity.getIdentity().getName();
            if (!entity.getMetaInfo().hasMetaAnnotation("dto")
                    && !entity.getMetaInfo().hasMetaAnnotation("expose")
                    && !entity.getMetaInfo().hasMetaAnnotation("service")) continue;
            io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
            for (Field f : fields.getList()) {
                Entity target = target(f, model);
                if (target == null
                        || f.isPrimaryKey()
                        || f.hasAnnotation("joinby", "joinfield", "cascade", "embedded", "transient")
                        || noRequestWrites(entity, f, model)) continue;
                if (f.hasAnnotation("onetomany", "manytomany")
                        || (f.getAnnotation("onetoone") != null
                                && f.getAnnotation("onetoone").getProperties() != null
                                && f.getAnnotation("onetoone").getProperties().getProperty("mappedBy") != null))
                    continue;
                // The root a member belongs to is set where the root writes it.
                if (target.getIdentity().getName().equals(rootOf(name, model))) continue;
                List<Field> key = keyOf(target);
                if (key.isEmpty() || (key.size() == 1 && target(key.get(0), model) == null)) continue;
                // One of several values is sent by all of them (MapperBaseRules.compositeWriteBack).
                if (SpecFactory.keyClassOf(target.getIdentity().getName()) != null) continue;
                List<String> values = new ArrayList<String>();
                values(f.getName(), target, model, values, 0);
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s: %s is keyed by %s, and a request cannot point at such a row: what it sends for %s is"
                                + " not written. Keep the key in fields of %s's own in its place (%s), or mark it @readonly where your service sets it.",
                        model.getInternalDomainName(),
                        name,
                        f.getName(),
                        target.getIdentity().getName(),
                        key.size() == 1 ? "the relation " + key.get(0).getName() : key.size() + " fields",
                        f.getName(),
                        name,
                        String.join(", ", values)));
            }
        }
    }

    /**
     * Reads a reference lazily that could lose its key otherwise: read with its row it is null where the filter of the
     * entity hides that row, and a key that is a relation, or holds one, has no field beside it that keeps it
     * (HiddenReference). A lazy one knows its key itself.
     */
    static void readLate(ECoreModel model) {
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            for (Field f : SpecFactory.fieldsOf(entity)) {
                if (f.hasAnnotation("joinby", "joinfield", "join", "manytomany", "embedded", "transient", "id", "pk")
                        || "LAZY".equalsIgnoreCase(f.getAnnotationValue("fetch"))
                        || !SpecFactory.namesFiltered(f, model)
                        || !hasARelationInItsKey(f.getTypeInfo().getCoreItemType(), model)) continue;
                f.getAnnotationMap().put("fetch", Annotation.create("fetch", "LAZY"));
                f.getAnnotationMap().put("readlate", Annotation.create("readlate", "true"));
                // It would be read with its row again by each page of a search.
                boolean fetched = f.getAnnotationMap().remove("fetchjoin") != null;
                String type = f.getTypeInfo().getCoreItemType();
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s: it is read lazily%s. The key of %s is a relation or holds one, and where the row filter of"
                                + " %s hides the row, an update could not keep that key otherwise. Write @fetch(LAZY)%s to say"
                                + " so yourself, and this note ends.",
                        model.getInternalDomainName(),
                        entity.getIdentity().getName(),
                        f.getName(),
                        fetched ? ", and not fetched with a page (@fetchjoin)" : "",
                        type,
                        type,
                        fetched ? " in the place of @fetchjoin" : ""));
            }
        }
    }

    private static boolean hasARelationInItsKey(String type, ECoreModel model) {
        Entity target = SortablePaths.entityNamed(type, model);
        if (target == null) return false;
        for (Field key : keyOf(target)) {
            if (!key.getTypeInfo().isBaseType()
                    && SortablePaths.entityNamed(key.getTypeInfo().getCoreItemType(), model) != null) return true;
        }
        return false;
    }

    /** Whether the model says itself that no request writes the reference: the server sets it, or the DTO has none (--). */
    private static boolean noRequestWrites(Entity entity, Field f, ECoreModel model) {
        if (f.hasAnnotation("readonly", "noinput") || entity.getMetaInfo().hasMetaAnnotation("readonly")) return true;
        io.elasticore.base.model.dto.DataTransfer dto =
                SortablePaths.dtoNamed(entity.getIdentity().getName() + "DTO", model);
        return dto != null && SortablePaths.takenOut(dto, f.getName());
    }

    private static List<Field> keyOf(Entity target) {
        List<Field> key = new ArrayList<Field>();
        io.elasticore.base.model.core.ListMap<String, Field> fields = target.getAllFieldListMap();
        for (Field f : fields.getList()) if (f.isPrimaryKey() || f.hasAnnotation("pk")) key.add(f);
        return key;
    }

    /** The values of a key as fields of the one that refers to it: lineBillId: long, lineSeq: int. */
    private static void values(String prefix, Entity target, ECoreModel model, List<String> out, int depth) {
        for (Field f : keyOf(target)) {
            String name = prefix
                    + Character.toUpperCase(f.getName().charAt(0))
                    + f.getName().substring(1);
            Entity through = target(f, model);
            if (through != null && depth < 5) {
                values(name, through, model, out, depth + 1);
                continue;
            }
            String type = dslType(f);
            out.add(name + ": " + (type == null ? f.getTypeInfo().getCoreItemType() : type));
        }
    }

    /** The entities with rows that have the field: the one that declares it, or each that takes it over from its class. */
    @SuppressWarnings("ReferenceEquality") // the same field, not one of the same name
    private static List<Entity> rowsWith(Field f, Entity declares, List<ECoreModel> models) {
        List<Entity> rows = new ArrayList<Entity>();
        if (!SpecFactory.isFrame(declares)) {
            rows.add(declares);
            return rows;
        }
        for (Entity entity : SpecFactory.extending(declares, models)) {
            // Not one that declares a field of the name itself.
            if (entity.getAllFieldListMap().get(f.getName()) == f) rows.add(entity);
        }
        return rows;
    }

    /**
     * Whether a DTO the developer wrote for one of these entities names the key itself, by another name than the identity
     * has: {@code buyerBuyerId: long @ref(buyer.buyerId)}, the one way there was before the relation came into the DTO. The
     * identity would take its place, and with it what clients send today, so the relation stays the object it reads.
     */
    private static boolean namedByADto(List<Entity> rows, Field f, Field pk, String idName, List<ECoreModel> models) {
        String key = f.getName() + "." + pk.getName();
        for (ECoreModel model : models) {
            if (model == null || model.getDataTransferModels() == null) continue;
            ModelComponentItems<DataTransfer> dtos =
                    model.getDataTransferModels().getItems();
            for (int i = 0; i < dtos.size(); i++) {
                DataTransfer dto = dtos.get(i);
                if ("entity".equals(dto.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_TYPE))
                        || !rows.contains(SpecFactory.shownBy(dto, model))) continue;
                ModelComponentItems<Field> lines = dto.getItems();
                for (int j = 0; lines != null && j < lines.size(); j++) {
                    Field line = lines.get(j);
                    if (key.equals(line.getAnnotationValue("ref")) && !idName.equals(line.getName())) return true;
                }
            }
        }
        return false;
    }

    /** The root every one of these entities refers to by its key, or null. */
    private static Entity referred(List<Entity> rows, Field f, ECoreModel model) {
        Entity target = null;
        for (Entity row : rows) {
            String name = row.getIdentity().getName();
            target = referred(name, rootOf(name, model), f, model);
            if (target == null) return null;
        }
        return target;
    }

    /** The root of another aggregate a relation of the entity refers to by its single key, or null. */
    private static Entity referred(String name, String ownRoot, Field f, ECoreModel model) {
        Entity target = target(f, model);
        if (target == null) return null;
        if (f.hasAnnotation("cascade")
                || f.hasAnnotation("embedded")
                || f.hasAnnotation("joinby")
                || f.hasAnnotation("joinfield")
                || f.hasAnnotation("objectref")) return null;
        if (f.hasAnnotation("onetomany") || f.hasAnnotation("manytomany") || f.hasAnnotation("transient")) return null;
        String mappedBy = f.getAnnotation("onetoone") == null
                ? null
                : f.getAnnotation("onetoone").getProperties() == null
                        ? null
                        : f.getAnnotation("onetoone").getProperties().getProperty("mappedBy");
        if (mappedBy != null) return null;

        String targetName = target.getIdentity().getName();
        // A root of its own; not this entity's own root, which a
        // member points back at. A root that refers to its own kind
        // (a comment's parent) refers to another instance, another
        // aggregate, so it is referenced by its id like any other root.
        if (SpecFactory.aggregateOfModel(targetName, model) != null) return null;
        if (targetName.equals(ownRoot) && !targetName.equals(name)) return null;
        Field pk = singleKey(target);
        return pk == null || dslType(pk) == null ? null : target;
    }

    private static Entity target(Field f, ECoreModel model) {
        if (f.getTypeInfo() == null || f.getTypeInfo().isList() || f.getTypeInfo().isBaseType()) return null;
        String type = f.getTypeInfo().getBaseTypeName();
        if (type == null) return null;
        Entity target = model.getEntityModels().findByName(type);
        if (target == null) return null;
        if (target.getMetaInfo().hasMetaAnnotation("embeddable")
                || target.getMetaInfo().hasMetaAnnotation("abstract")) return null;
        return target;
    }

    private static String rootOf(String name, ECoreModel model) {
        String holder = SpecFactory.aggregateOfModel(name, model);
        return holder == null ? name : holder;
    }

    private static Field singleKey(Entity target) {
        Field key = null;
        io.elasticore.base.model.core.ListMap<String, Field> fields = target.getAllFieldListMap();
        for (Field f : fields.values()) {
            if (!f.isPrimaryKey() && !f.hasAnnotation("pk")) continue;
            if (key != null) return null;
            key = f;
        }
        return key;
    }

    /** The key's type as the DSL writes it, with its length; null for a key this cannot mirror. */
    private static String dslType(Field pk) {
        BaseFieldType t = pk.getTypeInfo().getBaseFieldType();
        if (t == null) return null;
        switch (t) {
            case STRING:
                int length = pk.getLength() > 0 ? pk.getLength() : pk.getMaxLength();
                return length > 0 ? "string(" + length + ")" : "string";
            case P_LONG:
            case LONG:
                return "long";
            case P_INT:
            case INTEGER:
                return "int";
            default:
                return null;
        }
    }

    private static boolean hasField(Entity entity, String name) {
        io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
        return fields.get(name) != null;
    }
}
