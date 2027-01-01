package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.ClassLines;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.RulesConfig;

/**
 * Builds rule-engine specs from the REAL loaded model (ECoreModel), so the
 * new pipeline consumes exactly what the 2.x pipeline consumes.
 */
public final class SpecFactory {

    private SpecFactory() {
    }

    /**
     * Wraps a loaded entity for the rule engine.
     *
     * @param entity        the model entity
     * @param model         the domain model (namespaces, sibling entities)
     * @param domainDirName blueprint directory name, e.g. "content"
     */
    /**
     * The entity that holds this one by a cascading relation, or null.
     *
     * Cascade is the DSL saying the other entity's rows are written and
     * removed with this one's - which is the same boundary an aggregate
     * draws. Nothing new has to be declared for a domain model to see it.
     * What an @abstract class cascades to is written with the rows of the
     * entity that extends it.
     */
    private static String aggregateHolderOf(String name, ECoreModel model) {
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        while (all.hasNext()) {
            Entity holder = all.next();
            String holderName = holder.getIdentity().getName();
            if (holderName.equals(name) || isFrame(holder)) continue;

            for (Field f : ownAndFrameFields(holder, model)) {
                if (f.getAnnotation("cascade") == null) continue;
                if (name.equals(f.getTypeInfo().getCoreItemType())) return holderName;
            }
        }
        return ownerByCollection(name, model);
    }

    /**
     * The one declared root that holds this entity in a to-many it maps
     * (@OneToMany), when the entity is not a root itself.
     *
     * A root that says "lines: List<SalesOrderLine> @OneToMany(mappedBy=order)"
     * has already said the lines are its own; an entity no root claims, or
     * that two roots claim, stays undecided and needs @aggregate(X).
     */
    private static String ownerByCollection(String name, ECoreModel model) {
        Entity self = model.getEntityModels().findByName(name);
        if (self == null || self.getMetaInfo().hasMetaAnnotation("root")
                || self.getMetaInfo().hasMetaAnnotation("embeddable")
                || self.getMetaInfo().hasMetaAnnotation("abstract")) return null;
        String owner = null;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int n = 0; n < all.size(); n++) {
            Entity holder = all.get(n);
            if (!holder.getMetaInfo().hasMetaAnnotation("root")) continue;
            String holderName = holder.getIdentity().getName();
            if (holderName.equals(name) || holder.getItems() == null) continue;
            for (Field f : ownAndFrameFields(holder, model)) {
                if (f.getTypeInfo() == null || !f.getTypeInfo().isList()) continue;
                if (!f.hasAnnotation("onetomany")) continue;
                if (!name.equals(f.getTypeInfo().getCoreItemType())) continue;
                if (owner != null && !owner.equals(holderName)) return null;
                owner = holderName;
            }
        }
        return owner;
    }

    /**
     * Which aggregate an entity belongs to, from the model rather than from a
     * persistence setting.
     *
     * The DSL states the boundary directly - "@root" for one, "@aggregate(X)"
     * for a member - and that statement wins. Cascade is consulted only when
     * nothing was declared, which keeps a model written before the
     * annotations existed reading the same way it always did.
     *
     * The order matters and is the point. Cascade is the ORM being told what
     * to write with what; an aggregate is the domain saying what belongs to
     * what. Letting the first decide the second inverts the causality - and
     * it did, until every rule that draws the boundary was made to come
     * through here.
     */
    /** The aggregate an entity belongs to, or null for a root - for the model rewrites of this package. */
    static String aggregateOfModel(String name, ECoreModel model) {
        return aggregateOf(name, model);
    }

    private static String aggregateOf(String name, ECoreModel model) {
        Entity entity = model.getEntityModels().findByName(name);
        if (entity != null) {
            if (entity.getMetaInfo().hasMetaAnnotation("root")) return null;
            if (entity.getMetaInfo().hasMetaAnnotation("aggregate")) {
                String declared = entity.getMetaInfo().getMetaAnnotationValue("aggregate");
                return (declared == null || declared.trim().isEmpty()) ? null : declared.trim();
            }
        }
        return aggregateHolderOf(name, model);
    }

    /**
     * Tells a spec which aggregate every entity of the model belongs to, so a
     * rule looking at a field can ask about the type it points at instead of
     * inferring it from the relation.
     */
    /**
     * Whether an entity is split into a regenerated base and a behaviour class
     * (ddd-behavior). Known to every spec, because the DTO and mapper specs
     * carry the DTO's meta annotations and cannot read the entity's.
     */
    private static boolean splitsForBehavior(Entity entity, ECoreModel model) {
        if (!entity.getMetaInfo().hasMetaAnnotation("behavior")) {
            // A root is split by default: its state is regenerated and its
            // behaviour has a class to live in, so the model does not start
            // out anemic. @editable says the root is plain data on purpose -
            // master data edited field by field - and keeps it whole.
            if (!rootsSplitByDefault) return false;
            if (entity.getMetaInfo().hasMetaAnnotation("editable")) return false;
            if (entity.getMetaInfo().hasMetaAnnotation("root")) {
                // declared, nothing more to ask
            } else if (aggregateOf(entity.getIdentity().getName(), model) != null) {
                return false;
            }
        }
        if (entity.getMetaInfo().hasMetaAnnotation("abstract")
                || entity.getMetaInfo().hasMetaAnnotation("embeddable")
                || entity.getMetaInfo().hasMetaAnnotation("rollup")) return false;
        io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
        if (fields == null) return false;
        int keys = 0;
        for (Field f : fields.getList()) {
            if (f.hasAnnotation("discriminator")) return false;
            if (f.hasAnnotation("id") || f.hasAnnotation("pk")) keys++;
        }
        return keys == 1;
    }

    /**
     * Whether the layered CoreService writes the entity's lifecycle (ServiceStateRules, issue 320): a run that
     * writes them, states: declared, a service (@expose or @service), one key, and neither @readonly nor a shape
     * without a table of its own. Asked of an entity that is not split for its behaviour.
     */
    private static boolean lifecycleInService(Entity entity) {
        if (!lifecyclesInService
                || entity.getStates() == null
                || entity.getStates().isEmpty()) return false;
        io.elasticore.base.model.MetaInfo meta = entity.getMetaInfo();
        if (!meta.hasMetaAnnotation("expose") && !meta.hasMetaAnnotation("service")) return false;
        if (meta.hasMetaAnnotation("readonly")
                || meta.hasMetaAnnotation("abstract")
                || meta.hasMetaAnnotation("embeddable")) return false;
        io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
        if (fields == null) return false;
        int keys = 0;
        for (Field f : fields.getList()) {
            if (f.hasAnnotation("id") || f.hasAnnotation("pk")) keys++;
        }
        return keys == 1;
    }

    /** Whether the run writes a layered entity's lifecycle in its CoreService (jpa-service-state, issue 320). */
    private static volatile boolean lifecyclesInService;

    public static void lifecyclesInService(boolean on) {
        lifecyclesInService = on;
    }

    public static boolean lifecyclesInService() {
        return lifecyclesInService;
    }

    /**
     * The query methods the repository DSL declares for this entity.
     *
     * The repository rules have rendered them since the port from 2.x, but
     * nothing handed them over: every v3 repository, Java and Kotlin, came
     * out without the queries its DSL declared, and said nothing.
     */
    private static void declaredQueries(EntitySpec spec, String entityName, ECoreModel model) {
        if (model.getRepositoryModels() == null) return;
        ModelComponentItems<io.elasticore.base.model.repo.Repository> repos = model.getRepositoryModels().getItems();
        if (repos == null) return;
        for (int i = 0; i < repos.size(); i++) {
            io.elasticore.base.model.repo.Repository repo = repos.get(i);
            if (!entityName.equals(repo.getIdentity().getName())) continue;
            ModelComponentItems<io.elasticore.base.model.repo.Method> methods = repo.getItems();
            if (methods == null) continue;
            for (int j = 0; j < methods.size(); j++) spec.addQueryMethod(methods.get(j));
        }
    }

    /** Whether a field of the entity declares @min / @max - a promise the DDD rules check on write. */
    private static boolean declaresFieldBounds(Entity entity) {
        io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
        if (fields == null) return false;
        for (Field f : fields.getList()) {
            if (f.getTypeInfo() != null && f.getTypeInfo().isList()) {
                if (f.hasAnnotation("minsize") || f.hasAnnotation("maxsize")) return true;
                continue;
            }
            for (String k : new String[]{"min", "minval", "minvalue", "max", "maxval", "maxvalue"}) {
                if (f.hasAnnotation(k)) return true;
            }
        }
        return false;
    }

    /** The entities with a behaviour class above one, of this domain or another, the nearest first; told to the spec. */
    private static java.util.List<String> splitAbove(EntitySpec spec, Entity entity, ECoreModel model) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        boolean nearest = true;
        boolean inheritance = saysInheritance(entity);
        java.util.Set<String> seen = new java.util.HashSet<String>();
        String parent = parentOf(entity, model);
        while (parent != null && seen.add(parent)) {
            ECoreModel its = model.getEntityModels().findByName(parent) == null ? modelOf(parent) : model;
            if (its == null) break;
            Entity above = its.getEntityModels().findByName(parent);
            if (nearest && !above.getMetaInfo().hasMetaAnnotation("abstract")) {
                spec.entityExtends(entity.getIdentity().getName(), parent);
                nearest = false;
            }
            if (splitsForBehavior(above, its)) out.add(parent);
            inheritance |= saysInheritance(above);
            parent = parentOf(above, its);
        }
        if (inheritance)
            spec.entityInHierarchyWithInheritance(entity.getIdentity().getName());
        return out;
    }

    /** Whether the entity's own line of the DSL says @jpa:Inheritance(...). */
    private static boolean saysInheritance(Entity entity) {
        java.util.Map<String, io.elasticore.base.model.core.Annotation> meta =
                entity.getMetaInfo().getMetaAnnotationMap();
        if (meta == null) return false;
        for (String name : meta.keySet()) {
            String said = name.toLowerCase(java.util.Locale.ROOT);
            if (said.endsWith(":inheritance") || said.endsWith(".inheritance")) return true;
        }
        return false;
    }

    /** Tells the spec which enumerations are the key of an entity (SourceCode.withKeyEnums). */
    private static void teachKeyEnums(EntitySpec spec, Entity entity) {
        io.elasticore.base.model.core.ListMap<String, Field> fields =
                entity == null ? null : entity.getAllFieldListMap();
        if (fields == null) return;
        for (Field f : fields.getList()) {
            if (!f.hasAnnotation(EntityAnnotation.META_ID, "pk")
                    || f.getTypeInfo().isBaseType()) continue;
            String type = f.getTypeInfo().getCoreItemType();
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            if (ctx != null && ctx.findModelComponent(type, io.elasticore.base.model.enums.EnumModel.class) != null)
                spec.keyEnum(type);
        }
    }

    private static void teachAggregates(EntitySpec spec, ECoreModel model) {
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        while (all.hasNext()) {
            Entity entity = all.next();
            // A value object is not an aggregate and does not belong to one:
            // it has no identity, so there is no boundary for it to sit
            // inside or to cross. Left in, it answers "itself" and every
            // reference to one reads as a reference to another aggregate.
            if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            spec.knownAggregate(entity.getIdentity().getName(),
                    aggregateOf(entity.getIdentity().getName(), model));

            // Read through the field map, not getItems(): that iterator is
            // shared, and walking it here would leave it spent for the spec
            // that is built from the same entity next.
            String entityName = entity.getIdentity().getName();
            if ("entity"
                    .equalsIgnoreCase(String.valueOf(entity.getMetaInfo().getMetaAnnotationValue("abstract"))
                            .trim())) {
                spec.knownAbstractEntity(entityName);
            }
            // A root: it is its own aggregate, which aggregateOf answers with
            // null or its own name.
            String holder = aggregateOf(entityName, model);
            if ((entity.getMetaInfo().hasMetaAnnotation("invariant") || declaresFieldBounds(entity))
                    && !entity.getMetaInfo().hasMetaAnnotation("abstract")
                    && (holder == null || holder.equals(entityName))) {
                spec.rootWithInvariants(entityName);
                if (limitsMembers(entity)) spec.rootLimitingMembers(entityName);
            }
            teachKeyEnums(spec, entity);
            String owner = ownersOf(model).get(entityName);
            if (owner != null) spec.knownOwnerField(entityName, owner);
            java.util.List<String> above = splitAbove(spec, entity, model);
            if (!above.isEmpty()) spec.entitySplitAbove(entityName, above);
            if (splitsForBehavior(entity, model)) {
                spec.entitySplitForBehavior(entityName);
                for (String extended : above) spec.entityExtendedBySplit(extended);
            } else if (lifecycleInService(entity))
                spec.entityLifecycleInService(entityName, entity.getStates().keySet());
            // An aggregate one of whose entities holds another by id: the
            // root's service reads the saved row back (DddReferenceRules).
            io.elasticore.base.model.core.ListMap<String, Field> byIdFields = entity.getAllFieldListMap();
            if (byIdFields != null) {
                for (Field f : byIdFields.getList()) {
                    if (f.hasAnnotation("idref")) {
                        spec.aggregateReferencingById(holder == null ? entityName : holder);
                        break;
                    }
                }
            }

            io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
            if (fields != null) {
                java.util.List<Field> key = new java.util.ArrayList<Field>();
                for (Field f : fields.getList()) {
                    if (f.hasAnnotation("id") || f.hasAnnotation("pk")) key.add(f);
                }
                if (!key.isEmpty()) spec.knownEntityKey(entityName, key.get(0).getName());
                teachMemberRelations(spec, entity, holder == null ? entityName : holder, fields, model);
                for (Field f : fields.getList()) {
                    String type = f.getTypeInfo() == null || f.getTypeInfo().isBaseType()
                            ? null
                            : f.getTypeInfo().getCoreItemType();
                    if (type != null && ofAnotherDomain(type, entity)) teachKeyEnums(spec, globalEntity(type));
                }
                for (Field f : fields.getList()) {
                    if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType() || !f.hasAnnotation("onetoone"))
                        continue;
                    if (io.elasticore.base.model.pub.rules.base.MembersByKey.savedThrough(spec.specOf(f)))
                        spec.rowHeldByACascade(f.getTypeInfo().getDefaultTypeName());
                }
                if (holder != null && !holder.equals(entityName) && spec.givenKey(key)) {
                    spec.rootWithGivenMemberKeys(holder);
                }
            }
        }
        for (String row : rowsHeldElsewhere(model)) spec.rowHeldByACascade(row);
    }

    /** The rows the saves of other domains go on to, by model, with what the other domains were when it was asked. */
    private static final java.util.Map<ECoreModel, java.util.Map.Entry<Integer, java.util.Set<String>>> HELD_ELSEWHERE =
            java.util.Collections.synchronizedMap(
                    new java.util.WeakHashMap<ECoreModel, java.util.Map.Entry<Integer, java.util.Set<String>>>());

    /** Every row a @OneToOne of another domain cascades to: this domain's mapper writes it (person: Person @cascade(ALL)). */
    private static java.util.Set<String> rowsHeldElsewhere(ECoreModel model) {
        java.util.List<ECoreModel> others = new java.util.ArrayList<ECoreModel>();
        io.elasticore.base.ECoreModelContext context = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
        if (context != null && context.getAllDomainNames() != null) {
            for (String domain : context.getAllDomainNames()) {
                io.elasticore.base.ModelDomain d = context.getDomain(domain);
                ECoreModel other = d == null ? null : d.getModel();
                if (other != null && !other.equals(model) && other.getEntityModels() != null) others.add(other);
            }
        }
        int state = 0;
        for (ECoreModel other : others) state = 31 * state + System.identityHashCode(other);
        java.util.Map.Entry<Integer, java.util.Set<String>> known = HELD_ELSEWHERE.get(model);
        if (known != null && known.getKey() == state) return known.getValue();
        java.util.Set<String> rows = new java.util.TreeSet<String>();
        for (ECoreModel other : others) {
            ModelComponentItems<Entity> all = other.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                io.elasticore.base.model.core.ListMap<String, Field> fields =
                        all.get(i).getAllFieldListMap();
                if (fields == null) continue;
                EntitySpec reader = new EntitySpec(all.get(i).getIdentity().getName());
                for (Field f : fields.getList()) {
                    if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType() || !f.hasAnnotation("onetoone"))
                        continue;
                    // A row of the other domain's own, or of a third one it means, is none of this one's.
                    Entity row = model.getEntityModels() == null
                            ? null
                            : model.getEntityModels().findByName(f.getTypeInfo().getDefaultTypeName());
                    if (row != null
                            && !meansAnother(other, model, row)
                            && io.elasticore.base.model.pub.rules.base.MembersByKey.savedThrough(reader.specOf(f)))
                        rows.add(f.getTypeInfo().getDefaultTypeName());
                }
            }
        }
        HELD_ELSEWHERE.put(
                model, new java.util.AbstractMap.SimpleImmutableEntry<Integer, java.util.Set<String>>(state, rows));
        return rows;
    }

    /** The relations of an entity to others of its aggregate, its root not among them. */
    private static void teachMemberRelations(
            EntitySpec spec,
            Entity entity,
            String root,
            io.elasticore.base.model.core.ListMap<String, Field> fields,
            ECoreModel model) {
        for (Field f : fields.getList()) {
            if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType()) continue;
            boolean list = f.getTypeInfo().isList();
            String named =
                    list ? f.getTypeInfo().getCoreItemType() : f.getTypeInfo().getDefaultTypeName();
            if (named == null || named.equals(root) || !root.equals(aggregateOf(named, model))) continue;
            io.elasticore.base.model.pub.rules.FieldSpec relation = spec.specOf(f);
            if (list) {
                String mappedBy = relation.dslProperty("onetomany", "mappedBy");
                spec.memberList(
                        entity.getIdentity().getName(),
                        f.getName(),
                        named,
                        mappedBy == null || mappedBy.trim().isEmpty() ? null : mappedBy.trim());
            } else {
                // Joined on a field of the member's own (@joinBy), that field says which row it is.
                Field joined = joinField(f, fields);
                boolean cascades =
                        joined == null && io.elasticore.base.model.pub.rules.base.ServiceAccessRules.cascades(relation);
                boolean readOnly = (joined == null ? f : joined).hasAnnotation("readonly", "noinput");
                spec.memberReference(
                        entity.getIdentity().getName(),
                        f.getName(),
                        named,
                        cascades ? "cascade" : readOnly ? "readonly" : null,
                        joined == null ? null : joined.getName(),
                        relation.hasDsl("onetoone"));
            }
        }
    }

    /** The field of the entity whose column a relation is joined on read-only (@joinBy), or null. */
    static Field joinField(Field relation, io.elasticore.base.model.core.ListMap<String, Field> fields) {
        for (String word : new String[] {"joinby", "joinfield"}) {
            String name = relation.getAnnotationValue(word);
            Field f = name == null || name.trim().isEmpty() ? null : fields.get(name.trim());
            if (f != null && f.getTypeInfo() != null && f.getTypeInfo().isBaseType()) return f;
        }
        return null;
    }

    /** A promise about a list's size that one more member can break: lines.size < 10, lines.size == 2, @maxsize. */
    private static final java.util.regex.Pattern SIZE_LIMIT =
            java.util.regex.Pattern.compile("^\\s*\\w+\\.size\\s+(<=?|==|!=)\\s");

    /** Whether an entity limits how many members one of its lists holds. */
    private static boolean limitsMembers(Entity entity) {
        io.elasticore.base.model.core.Annotation invariant =
                entity.getMetaInfo().getMetaAnnotationMap() == null
                        ? null
                        : entity.getMetaInfo().getMetaAnnotationMap().get("invariant");
        if (invariant != null) {
            for (io.elasticore.base.model.core.Annotation each : invariant.getSiblings()) {
                if (each.getValue() != null
                        && SIZE_LIMIT.matcher(each.getValue()).find()) return true;
            }
        }
        io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
        if (fields == null) return false;
        for (Field f : fields.getList()) {
            if (f.getTypeInfo() != null && f.getTypeInfo().isList() && f.hasAnnotation("maxsize")) return true;
        }
        return false;
    }

    /**
     * The field by which a member points back at its root.
     *
     * Read from the root's side first - the mappedBy its relation names -
     * because a member can hold more than one reference of the root's type,
     * and only the one the root maps is its owner. Inherited fields count.
     */
    /** Member name -> its owner field, computed once per model (specs are built per artifact). */
    private static final java.util.Map<ECoreModel, java.util.Map<String, String>> OWNERS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<ECoreModel, java.util.Map<String, String>>());

    private static java.util.Map<String, String> ownersOf(ECoreModel model) {
        java.util.Map<String, String> known = OWNERS.get(model);
        if (known != null) return known;
        known = new java.util.HashMap<String, String>();
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        java.util.Map<String, Entity> byName = new java.util.HashMap<String, Entity>();
        for (int i = 0; i < all.size(); i++) byName.put(all.get(i).getIdentity().getName(), all.get(i));
        for (Entity member : byName.values()) {
            String owner = ownerOf(member, byName, model);
            if (owner != null) known.put(member.getIdentity().getName(), owner);
        }
        OWNERS.put(model, known);
        return known;
    }

    /**
     * The field by which a member points back at its root, or null.
     *
     * Read from the root's side: the mappedBy of a relation the root holds
     * whose target is this member. Only when the root names none is a field of
     * the root's type taken instead, and then only if there is exactly one -
     * a member may hold other references of that type, and the generator
     * writes through the owner, so a guess would write the wrong one.
     */
    private static String ownerOf(Entity member, java.util.Map<String, Entity> byName, ECoreModel model) {
        String name = member.getIdentity().getName();
        String root = aggregateOf(name, model);
        if (root == null || root.equals(name)) return null;

        java.util.List<String> candidates = new java.util.ArrayList<String>();
        io.elasticore.base.model.core.ListMap<String, Field> fields = member.getAllFieldListMap();
        if (fields != null) {
            for (Field f : fields.getList()) {
                if (f.getTypeInfo().isList()) continue;
                if (root.equals(f.getTypeInfo().getDefaultTypeName())) candidates.add(f.getName());
            }
        }
        if (candidates.isEmpty()) return null;

        Entity rootEntity = byName.get(root);
        io.elasticore.base.model.core.ListMap<String, Field> rootFields =
                rootEntity == null ? null : rootEntity.getAllFieldListMap();
        if (rootFields != null) {
            for (Field rf : rootFields.getList()) {
                String target = rf.getTypeInfo().isList()
                        ? rf.getTypeInfo().getCoreItemType() : rf.getTypeInfo().getDefaultTypeName();
                if (!name.equals(target)) continue;
                for (String rel : new String[]{"onetomany", "onetoone", "manytomany"}) {
                    String mb = propertyOf(rf, rel, "mappedBy");
                    if (mb == null) continue;
                    mb = mb.trim().replace("\"", "");
                    if (candidates.contains(mb)) return mb;
                }
            }
        }
        return candidates.size() == 1 ? candidates.get(0) : null;
    }

    /** One property of a relation annotation, read the way FieldSpec.dslProperty reads it. */
    private static String propertyOf(Field f, String annotation, String key) {
        io.elasticore.base.model.core.Annotation a = f.getAnnotation(annotation);
        if (a == null || a.getProperties() == null) return null;
        String v = a.getProperties().getProperty(key);
        return v != null ? v : a.getProperties().getProperty(key.toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * What a key that is a relation is in the key class: the type of the related entity's key and its package, or the
     * related entity's own key class where that is one of several fields; null where it cannot be told.
     */
    private static String[] keyOfRelated(String entityName, ECoreModel model, java.util.Set<String> seen) {
        if (!seen.add(entityName)) return null;
        ECoreModel its = model.getEntityModels().findByName(entityName) == null ? modelOf(entityName) : model;
        Entity related = its == null ? null : its.getEntityModels().findByName(entityName);
        if (related == null || related.getAllFieldListMap() == null) return null;
        java.util.List<Field> keys = new java.util.ArrayList<Field>();
        io.elasticore.base.model.core.ListMap<String, Field> fields = related.getAllFieldListMap();
        for (Field f : fields.getList()) {
            if (f.hasAnnotation(EntityAnnotation.META_ID, "pk")) keys.add(f);
        }
        if (keys.isEmpty()) return null;
        if (keys.size() > 1) {
            // The class is written for the entity that declares the key (EntitySpec.identityClassName).
            io.elasticore.base.model.MetaInfo declaring =
                    declaresKey(related) ? null : keys.get(0).getParentMetaInfo();
            String owner = declaring == null ? null : declaring.getMetaAnnotationValue("name");
            return new String[] {(owner == null ? entityName : owner) + "Identity", its.getNamespace("entity")};
        }
        Field key = keys.get(0);
        String type = key.getTypeInfo().getDefaultTypeName();
        if (key.getTypeInfo().isBaseType()) return new String[] {type, null};
        if (globalEntity(key.getTypeInfo().getCoreItemType()) != null) {
            return keyOfRelated(key.getTypeInfo().getCoreItemType(), its, seen);
        }
        return new String[] {type, enumPackage(type)};
    }

    /** The class of an entity's key of several fields, by its full name; null for a key of one, or of none. */
    static String keyClassNamed(Entity entity) {
        String name = entity.getIdentity().getName();
        ECoreModel its = modelOf(name);
        int keys = 0;
        for (Field f : fieldsOf(entity)) if (f.hasAnnotation(EntityAnnotation.META_ID, "pk")) keys++;
        String[] named = keys < 2 || its == null ? null : keyOfRelated(name, its, new java.util.HashSet<String>());
        return named == null || named[1] == null ? null : named[1] + "." + named[0];
    }

    /** The key fields of an entity, its own and inherited, in their order; empty for a name that is no entity's. */
    public static java.util.List<String> keyFieldsOf(String entityName) {
        java.util.List<String> keys = new java.util.ArrayList<String>();
        Entity entity = entityName == null ? null : globalEntity(entityName);
        if (entity == null || entity.getAllFieldListMap() == null) return keys;
        io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
        for (Field f : fields.getList()) if (f.hasAnnotation(EntityAnnotation.META_ID, "pk")) keys.add(f.getName());
        return keys;
    }

    /**
     * The class of an entity's key of several fields, by its full name, where a request can say each of them: null for a
     * single key, and for one that holds a relation (the layered code, JPA), whose value the DTO has no field for.
     */
    public static String keyClassOf(String entityName) {
        java.util.List<String> keys = keyFieldsOf(entityName);
        if (keys.size() < 2) return null;
        Entity entity = globalEntity(entityName);
        ECoreModel model = modelOf(entityName);
        if (model == null
                || io.elasticore.base.model.pub.rules.RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa"))
                        != io.elasticore.base.model.pub.rules.RulesConfig.Persistence.JPA) return null;
        for (String key : keys) {
            Field f = (Field) entity.getAllFieldListMap().get(key);
            if (!f.getTypeInfo().isBaseType() && globalEntity(f.getTypeInfo().getCoreItemType()) != null) return null;
        }
        return keyClassNamed(entity);
    }

    /** The domain's env.yml config, for a rule to read by dotted key. */
    static io.elasticore.base.model.pub.rules.ConfigSource configOf(final ECoreModel model) {
        return new io.elasticore.base.model.pub.rules.ConfigSource() {
            public String get(String key) {
                return model.getConfig(key);
            }
        };
    }

    /** An entity as the rules read it. The types it names are looked up from its own domain, whichever one asks. */
    public static EntitySpec fromEntity(Entity entity, ECoreModel model, String domainDirName) {
        return io.elasticore.base.model.core.BaseECoreModelContext.workingOn(
                model, () -> specOf(entity, model, domainDirName));
    }

    private static EntitySpec specOf(Entity entity, ECoreModel model, String domainDirName) {
        String name = entity.getIdentity().getName();
        EntitySpec spec = new EntitySpec(name);
        spec.configSource(configOf(model));
        // The search's maximum, for the export to page within it.
        spec.declaredMaxPageSize(declaredMaxPageSizeOf(entity, model));

        // Sibling entities of the domain: relation detection base
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        while (all.hasNext()) {
            spec.knownEntity(all.next().getIdentity().getName());
        }

        spec.containedIn(aggregateOf(name, model));
        teachAggregates(spec, model);
        teachSoftDeletes(spec, model);
        for (java.util.Map.Entry<String, java.util.Map<String, String>> machine : entity.getStates().entrySet()) {
            spec.addStateMachine(machine.getKey(), machine.getValue());
        }
        registerDeriving(spec, model);
        registerReferencing(spec, model);
        registerOptionalEmbeddables(spec, model);
        spec.knownOnDelete(onDeleteOf(model));
        spec.knownCounts(countsOf(model));
        spec.knownSignInEntities(signInsFor(model));
        spec.knownOtherLoginEntities(otherLoginsFor(model));
        java.util.List<String> roles = rolesFor(model);
        if (roles != null) spec.knownRoles(roles.get(0), roles.subList(1, roles.size()));
        registerReadLevels(spec, model);
        if (entity.getCommands() != null) {
            for (java.util.Map.Entry<String, io.elasticore.base.model.core.Items<Field>> cmd
                    : entity.getCommands().entrySet()) {
                spec.addCommand(cmd.getKey(), cmd.getValue() == null ? null : cmd.getValue().getItemList());
            }
            // The domain's enums, for a command parameter of one.
            if (!entity.getCommands().isEmpty() && model.getEnumModels() != null) {
                String enumPkg = model.getNamespace("enumeration");
                if (enumPkg == null || enumPkg.isEmpty()) enumPkg = model.getNamespace("entity");
                ModelComponentItems<io.elasticore.base.model.enums.EnumModel> enums = model.getEnumModels().getItems();
                for (int i = 0; i < enums.size(); i++) {
                    spec.typePackage(enums.get(i).getIdentity().getName(), enumPkg);
                }
            }
            // A parameter whose type another domain declares - an enum, a value object - is written
            // with that domain's package (issue 331).
            for (io.elasticore.base.model.core.Items<Field> params :
                    entity.getCommands().values()) {
                if (params == null) continue;
                for (Field p : params.getItemList()) {
                    String type = p.getTypeInfo().getCoreItemType();
                    if (p.getTypeInfo().isBaseType() || type == null || spec.typePackageOf(type) != null) continue;
                    if (ofAnotherDomain(type, entity)) spec.typePackage(type, componentPackage(type));
                }
            }
            // A state's enum another domain declares, for the layered CoreService that names it (issue 320).
            // Read through the field map, not getItems(): that iterator is shared.
            io.elasticore.base.model.core.ListMap<String, Field> stateFields = entity.getAllFieldListMap();
            if (lifecycleInService(entity) && stateFields != null) {
                for (String stateField : entity.getStates().keySet()) {
                    Field f = stateFields.get(stateField);
                    String type = f == null ? null : f.getTypeInfo().getCoreItemType();
                    if (type == null || f.getTypeInfo().isBaseType() || spec.typePackageOf(type) != null) continue;
                    if (ofAnotherDomain(type, entity)) spec.typePackage(type, enumPackage(type));
                }
            }
        }
        declaredQueries(spec, name, model);
        // A declared query may answer with a DTO; the repository rules have
        // to know one when they see it, as 2.x does.
        registerDtos(spec, model);

        String parent = extendOf(entity);
        if (parent != null && !parent.isEmpty()) spec.parent(parent);
        // A @rollup(entity=X) without @extend extends X (EntitySpec.parentName): what is above it is X's.
        else spec.rollupParent(rollupParentOf(entity, model));
        if (spec.parentName() != null) {
            spec.abstractEntityAbove(abstractEntityAbove(entity, model));
            teachAbstractEntityRoot(spec, model);
        }

        // Annotations the DSL hands to the class as written: "@jpa:..." first,
        // then "@entity:...", which is the order setNativeAnnotation appends.
        for (String line : ClassLines.declared(entity)) spec.nativeEntityAnnotation(line);
        spec.classLines(ClassLines.of(entity, above(entity, model)));
        registerFiltered(spec, entity, model);

        // The class javadoc text, as 2.x reads it off the meta info.
        spec.docLabel(entity.getMetaInfo().getLabel());
        spec.docDescription(entity.getMetaInfo().getDescription());
        spec.describedAs(entity.getMetaInfo().describedAs());

        // A rolled-up entity extends its target when it has no @extend (EntitySpec.parentName)
        // and declares a discriminator; the aliases live behind the dotted meta lookups.
        String rollupTarget = entity.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_ROLL_UP_TARGET);
        if (rollupTarget != null && !rollupTarget.isEmpty()) {
            spec.meta("rollupTarget", rollupTarget);
        }
        String rollupDisc = entity.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_ROLL_UP_DISCRIMINATOR);
        if (rollupDisc != null && !rollupDisc.isEmpty()) {
            spec.meta("rollup.discriminator", rollupDisc);
        }

        // Meta annotations (@expose, @readonly, @restExclude...) drive
        // artifact-level decisions such as endpoint selection.
        java.util.Map<String, io.elasticore.base.model.core.Annotation> metaMap =
                entity.getMetaInfo().getMetaAnnotationMap();
        if (metaMap != null) {
            for (java.util.Map.Entry<String, io.elasticore.base.model.core.Annotation> en : metaMap.entrySet()) {
                io.elasticore.base.model.core.Annotation a = en.getValue();
                spec.meta(en.getKey(), a == null ? null : a.getValue());
                if (a != null) spec.metaKeyValues(en.getKey(), keyValues(a));
                if (a != null) metaPropertiesOf(spec, en.getKey(), a);
                if (a != null) spec.metaFlags(en.getKey(), a.getFlags());
                if (a != null && "label".equals(en.getKey())) {
                    spec.labelTranslations(io.elasticore.base.model.core.LabelTranslations.of(a));
                }

                // The loader keeps a second and further occurrence of the same
                // annotation as siblings of the first. Nothing in 2.x read
                // them, because nothing in 2.x could be written twice and mean
                // two things; an invariant can, so they are carried across.
                if (a == null || a.getSiblings() == null) continue;
                for (io.elasticore.base.model.core.Annotation sibling : a.getSiblings()) {
                    spec.metaOccurrence(en.getKey(), sibling.getValue());
                }
            }
        }

        // Domain enums: db column length and converter flag (setFieldColumnAnnotation
        // lines 1498-1514 / setConvertAnnotation). Index access, not hasNext/next:
        // EnumModels.getItems() returns a shared iterator instance that would be
        // consumed by the first entity otherwise.
        registerEnums(spec, model);
        registerEmbeddables(spec, model);

        ModelComponentItems<Field> fields = entity.getItems();
        while (fields.hasNext()) {
            spec.addField(inJava(fields.next(), entity));
        }

        // Inherited fields included: an artifact describing the entity as a
        // table has to name every column, not just the ones declared here.
        io.elasticore.base.model.core.ListMap<String, Field> everyField = entity.getAllFieldListMap();
        if (everyField != null) {
            for (Field f : everyField.getList()) {
                spec.addAllField(asState(entity, inJava(f, entity), model));
            }
        }
        classesAbove(spec, entity, model);

        spec.domain(domainDirName, domainClassNameOf(model, domainDirName));

        // env.yml config values relevant to emission (ControlSrcPublisher /
        // resolveJsonViewMode fallback path).
        // @Index declarations repeat, so they arrive as annotation siblings.
        io.elasticore.base.model.core.Annotation idx =
                entity.getMetaInfo().getMetaAnnotation("index");
        if (idx != null && idx.getSiblings() != null) {
            for (io.elasticore.base.model.core.Annotation one : idx.getSiblings()) {
                java.util.Properties props = one.getProperties();
                if (props == null || props.getProperty("columnList") == null) {
                    io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                            "[%s] %s @index%s names no columnList, and no index is written - @Index(name=\"ix_%s\","
                                    + " columnList=\"...\")",
                            model.getInternalDomainName(),
                            entity.getIdentity().getName(),
                            one.getValue() == null ? "" : "(" + one.getValue() + ")",
                            entity.getIdentity().getName().toLowerCase(java.util.Locale.ROOT)));
                    continue;
                }
                spec.index(props.getProperty("name"),
                        props.getProperty("columnList"),
                        props.getProperty("unique"));
            }
        }
        teachSubclassTable(spec, entity, model);
        // The blind index of an encrypted field (prepareEncrypt) is what its search reads: indexed.
        // Those of a plain @abstract parent too: it has no table, and its columns are in this one's.
        if (!isFrame(entity)) {
            for (Field f : ownAndFrameFields(entity, model)) {
                if (!f.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_OF)) continue;
                spec.index(null, f.getAnnotationValue("db"), null);
            }
        }

        // Entity @schema wins over the env.yml tableSchema config.
        String schema = entity.getMetaInfo().getMetaAnnotationValue("schema");
        if (schema == null || schema.isEmpty()) {
            schema = model.getConfig("tableSchema");
        }
        spec.schema(schema);

        // 2.x asks the search DTO whether it carries a pageSize. That page size
        // is derived for every @expose entity - a bare @expose gets the default
        // one - so the observable condition here is the annotation itself, not
        // its value. Skill is declared "@expose" with no size and still pages.
        spec.pageable(entity.getMetaInfo().hasMetaAnnotation("expose"));

        // What the generated service actually returns: a Page when the search
        // DTO names a page size, a List otherwise (ControlSrcPublisher.isPageable).
        io.elasticore.base.model.dto.DataTransfer srch = searchDtoOf(entity, model);
        if (srch != null) spec.searchDtoClassName(srch.getIdentity().getName());
        spec.searchResultDtoName(searchResultDtoOf(entity, model));
        spec.testCode("true".equals(model.getConfig("testCode", "false")));

        spec.searchPageable(srch != null
                && srch.getMetaInfo().getMetaAnnotationValue("searchable.pageSize") != null);

        // The fields the entity's DTO carries. An artifact that writes to a
        // DTO - the generated test's fixture - can only touch these: a field
        // the DTO left out has no setter there.
        io.elasticore.base.model.dto.DataTransfer view = model.getDataTransferModels() == null
                ? null
                : model.getDataTransferModels().getItems()
                        .findByName(String.format("%sDTO", name));
        if (view != null) {
            io.elasticore.base.model.core.ListMap<String, Field> viewFields = view.getAllFieldListMap();
            if (viewFields != null) {
                for (Field f : viewFields.getList()) spec.addDtoField(f);
            }
            io.elasticore.base.model.core.ListMap<String, Field> stored = entity.getAllFieldListMap();
            java.util.List<Field> asked = new java.util.ArrayList<Field>();
            if (stored != null) asked.addAll(stored.getList());
            // One the DTO alone declares may be no property of it either (other: Product, a row and not its DTO).
            if (viewFields != null) asked.addAll(viewFields.getList());
            for (Field f : asked) {
                if (!carries(view, f.getName(), model, new java.util.HashSet<String>()))
                    spec.knownLeftOutOfDto(f.getName());
            }
            guardedRelations(spec, entity, view, model);
        }

        spec.apiPath(model.getConfig("apiPath", "/api"));
        String jsonView = model.getConfig("jsonview", "false");
        spec.jsonView(!"false".equalsIgnoreCase(jsonView));
        spec.jsonViewConfig(jsonView);

        copyNamespaces(spec, model);

        // v3 clean mode inputs (harmless for the 2.x-compatible path)
        spec.tablePrefix(model.getConfig("table.prefix", ""));

        for (io.elasticore.base.model.pub.rules.FieldSpec key : spec.pkFieldsOrInherited()) {
            if (!key.isEntityRef()) continue;
            String[] related = keyOfRelated(key.coreItemType(), model, new java.util.HashSet<String>());
            if (related != null) spec.relatedKey(key.name(), related[0], related[1]);
        }

        return spec;
    }

    /**
     * Wraps a loaded DTO for the rule engine.
     *
     * The spec is named after the entity the DTO is a view of, because the
     * artifact names are built from that, and it carries both field lists:
     * the entity's own, which the reverse direction of the mapper walks, and
     * the DTO's expanded one, which everything else does.
     *
     * Meta annotations come from the DTO, not the entity. They decide things
     * the two disagree about - whether views are on, whether the search
     * derives a condition per field - and 2.x asks the DTO in every case.
     */
    /**
     * The entity's @deleted field, its own or a parent's (@extend), or null.
     * The entity's own spec checks it (SoftDelete); a DTO only needs its name.
     */
    static Field deletedFieldOf(Entity entity, ECoreModel model) {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (Entity at = entity; at != null && seen.add(at.getIdentity().getName()); ) {
            ModelComponentItems<Field> items = at.getItems();
            for (int i = 0; items != null && i < items.size(); i++) {
                if (items.get(i).hasAnnotation(io.elasticore.base.model.pub.rules.base.SoftDelete.DELETED)) {
                    return items.get(i);
                }
            }
            String parent = extendOf(at);
            at = parent == null || parent.isEmpty()
                    ? null
                    : model.getEntityModels().findByName(parent);
            // A parent of another domain, as an @abstract(entity) root may be.
            if (at == null && parent != null && !parent.isEmpty()) at = globalEntity(parent);
        }
        return null;
    }

    /**
     * Tells a spec which of its fields come from the @abstract classes above it, up to a class with rows of its own, and
     * which class that is: what the entity's class answers for, and what is that one's (EntitySpec.rowFields).
     */
    private static void classesAbove(EntitySpec spec, Entity entity, ECoreModel model) {
        if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) return;
        java.util.List<Entity> above = classesAbove(entity, model);
        java.util.Set<String> answered = new java.util.HashSet<String>();
        for (Field f : ownAndFrameFields(entity, model)) {
            answered.add(f.getName());
            if (entity.getItems().findByName(f.getName()) == null) spec.takesOver(f.getName());
        }
        java.util.Set<Entity> seen = new java.util.HashSet<Entity>();
        for (Entity next = withRows(above);
                next != null && seen.add(next);
                next = withRows(classesAbove(next, model))) {
            spec.rowsAbove(next.getIdentity().getName());
            for (Field f : ownAndFrameFields(next, model)) {
                if (answered.add(f.getName())) {
                    spec.answeredAbove(f.getName(), next.getIdentity().getName());
                }
            }
        }
    }

    /** The one of those classes with rows of its own, or null. */
    private static Entity withRows(java.util.List<Entity> above) {
        Entity last = above.isEmpty() ? null : above.get(above.size() - 1);
        return last == null || isFrame(last) ? null : last;
    }

    /**
     * A field as the entity has it: the state its lifecycle moves (states:) is marked where a class above declares it, as
     * the loader marks one of its own. A copy: another entity that extends the class may have no lifecycle.
     *
     * Only where the commands that move it are written. A root without a behaviour class has none (DddCommandRules says
     * so), and a request that set the state in every release would be the last way to change it.
     */
    public static Field asState(Entity entity, Field f, ECoreModel model) {
        if (!entity.getStates().containsKey(f.getName()) || f.hasAnnotation("statefield")) return f;
        if (!lifecycleInService(entity) && !splitsForBehavior(entity, model)) return f;
        java.util.Map<String, io.elasticore.base.model.core.Annotation> marked =
                new java.util.LinkedHashMap<String, io.elasticore.base.model.core.Annotation>();
        if (f.getAnnotationMap() != null) marked.putAll(f.getAnnotationMap());
        put(marked, io.elasticore.base.model.core.Annotation.create("statefield"));
        return Field.builder()
                .name(f.getName())
                .parentMetaInfo(f.getParentMetaInfo())
                .type(f.getTypeInfo().getInitTypeInfo())
                .description(f.getDescription())
                .annotationMap(marked)
                .build();
    }

    /** The classes an entity extends, nearest first: the @abstract ones, and the first with rows of its own as the last. */
    private static java.util.List<Entity> classesAbove(Entity entity, ECoreModel model) {
        java.util.List<Entity> out = new java.util.ArrayList<Entity>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        seen.add(entity.getIdentity().getName());
        for (String above = parentOf(entity, model); above != null && !above.isEmpty() && seen.add(above); ) {
            Entity parent = model.getEntityModels().findByName(above);
            if (parent == null) parent = globalEntity(above);
            if (parent == null) return out;
            out.add(parent);
            if (!isFrame(parent)) return out;
            above = parentOf(parent, model);
        }
        return out;
    }

    /** The entities with rows that extend an @abstract class, in any domain; none for an entity with rows of its own. */
    static java.util.List<Entity> extending(Entity frame, java.util.List<ECoreModel> models) {
        java.util.List<Entity> out = new java.util.ArrayList<Entity>();
        if (!isFrame(frame)) return out;
        for (ECoreModel model : models) {
            if (model == null || model.getEntityModels() == null) continue;
            ModelComponentItems<Entity> all = model.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                Entity entity = all.get(i);
                if (!isFrame(entity)
                        && !entity.getMetaInfo().hasMetaAnnotation("embeddable")
                        && classesAbove(entity, model).contains(frame)) out.add(entity);
            }
        }
        return out;
    }

    /** Tells the spec of an @abstract class which entities extend it (EntitySpec.heirs). */
    public static void registerExtending(EntitySpec spec, Entity entity, java.util.List<ECoreModel> models) {
        for (Entity each : extending(entity, models))
            spec.heir(each.getIdentity().getName());
    }

    /**
     * The model's entities whose rows a delete keeps, with their column -
     * for a rule about a relation to one (a collection of them leaves the
     * deleted out; a delete that would remove them outright is refused).
     */
    static void teachSoftDeletes(EntitySpec spec, ECoreModel model) {
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            // A plain @abstract frame has no rows; an @abstract(entity) root reads its subclasses'.
            if (isFrame(entity) || entity.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            Field deleted = deletedFieldOf(entity, model);
            if (deleted == null) continue;
            spec.knownSoftDeleted(entity.getIdentity().getName(), spec.columnOf(deleted));
            String root = abstractEntityAbove(entity, model);
            if (root != null && joined(root, model))
                spec.knownKeptBelowJoined(entity.getIdentity().getName(), root);
        }
    }

    /** Whether the @abstract(entity) of that name maps JOINED (its @jpa:Inheritance or @entity: line). */
    private static boolean joined(String rootName, ECoreModel model) {
        Entity root = model.getEntityModels().findByName(rootName);
        if (root == null) root = globalEntity(rootName);
        java.util.Map<String, io.elasticore.base.model.core.Annotation> meta =
                root == null ? null : root.getMetaInfo().getMetaAnnotationMap();
        if (meta == null) return false;
        for (java.util.Map.Entry<String, io.elasticore.base.model.core.Annotation> en : meta.entrySet()) {
            boolean nativeLine = en.getKey().contains("jpa:") || en.getKey().contains("entity:");
            if (nativeLine && String.valueOf(en.getValue()).contains("JOINED")) return true;
        }
        return false;
    }

    /**
     * The DTO an entity's key DTO is cut from: what "entity @dto" gives the entity, whatever the DTOs made from it say
     * of their own - a @jsonview, an @implements, a key of another type.
     *
     * @param template the entity as a @template names it, or the DTO
     */
    static io.elasticore.base.model.dto.DataTransfer keyDtoOf(
            String domainId, String template, String keyName, ECoreModel model) {
        java.util.Map<String, Annotation> meta = Annotation.createAnnotationMap();
        meta.put("name", Annotation.create("name", keyName));
        meta.put(EntityAnnotation.META_TYPE, Annotation.create(EntityAnnotation.META_TYPE, "dto"));
        meta.put("template", Annotation.create("template", template));
        io.elasticore.base.model.core.Items<Field> items = io.elasticore.base.model.core.Items.create(Field.class);
        String description = null;
        Entity entity = model.getEntityModels().findByName(template);
        if (entity != null) {
            meta.put(EntityAnnotation.META_DTO, Annotation.create(EntityAnnotation.META_DTO));
            meta.put(EntityAnnotation.AUTOGENERATED, Annotation.create(EntityAnnotation.AUTOGENERATED));
            description = entity.getMetaInfo().getDescription();
            // A relation is resolved to its DTO and its id, as of the entity's own DTO (DataTransferModelLoader).
            ModelComponentItems<Field> fields = entity.getItems();
            for (int i = 0; i < fields.size(); i++) {
                Field f = fields.get(i);
                if (f.getTypeInfo().isBaseType() || f.getTypeInfo().isList()) continue;
                java.util.Map<String, Annotation> annotations =
                        new java.util.HashMap<String, Annotation>(f.getAnnotationMap());
                annotations.put(EntityAnnotation.META_DEFERRED, Annotation.create(EntityAnnotation.META_DEFERRED));
                items.addItem(Field.builder()
                        .name(f.getName())
                        .parentMetaInfo(entity.getMetaInfo())
                        .type(f.getTypeInfo().getDefaultTypeName())
                        .annotationMap(annotations)
                        .build());
            }
        }
        return io.elasticore.base.model.dto.DataTransfer.create(
                domainId, keyName, items, io.elasticore.base.model.MetaInfo.creat(null, meta, description));
    }

    public static EntitySpec fromDto(io.elasticore.base.model.dto.DataTransfer dto,
                                     ECoreModel model, String domainDirName) {
        return io.elasticore.base.model.core.BaseECoreModelContext.workingOn(
                model, () -> specOf(dto, model, domainDirName, viewedEntityOf(dto)));
    }

    /** A DTO seen as a view of the entity named, as the mapper sees a @searchResult DTO. */
    static EntitySpec fromDto(
            io.elasticore.base.model.dto.DataTransfer dto, ECoreModel model, String domainDirName, String entityName) {
        return io.elasticore.base.model.core.BaseECoreModelContext.workingOn(
                model, () -> specOf(dto, model, domainDirName, entityName));
    }

    private static EntitySpec specOf(
            io.elasticore.base.model.dto.DataTransfer dto, ECoreModel model, String domainDirName, String entityName) {
        // A relation the DSL deferred is resolved before the field list is
        // read: 2.x does this in DtoSrcFilePublisher before asking for the
        // fields, and the resolution adds fields of its own.
        resolveDeferredFields(dto, model);

        Entity entity = entityName == null ? null
                : model.getEntityModels().findByName(entityName);

        EntitySpec spec = new EntitySpec(entityName == null ? dto.getIdentity().getName() : entityName);
        spec.configSource(configOf(model));
        spec.valueObjectsInDto(valueObjectsInDto);
        spec.ofNoEntity(entityName == null);

        // A DTO stands for an entity, so it stands inside whatever aggregate
        // that entity does. Without this a rule reading the boundary off a DTO
        // spec would see every one of them as a root.
        if (entityName != null) spec.containedIn(aggregateOf(entityName, model));
        teachAggregates(spec, model);
        teachSoftDeletes(spec, model);

        // Sibling entities and the domain's enums and embeddables: the same
        // model knowledge an entity spec carries, since the DTO's fields are
        // the entity's fields.
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        while (all.hasNext()) {
            spec.knownEntity(all.next().getIdentity().getName());
        }
        registerEnums(spec, model, true);
        documentSharedEnums(spec, model);
        registerEmbeddables(spec, model);
        registerDtos(spec, model);
        registerReadLevels(spec, model);

        if (entity != null) {
            String parent = extendOf(entity);
            if (parent != null && !parent.isEmpty()) spec.parent(parent);
            // A @rollup(entity=X) without @extend has X's fields, as fromEntity reads it: what the
            // search DTO inherits from X keeps the model's type there (issue 483).
            else spec.rollupParent(rollupParentOf(entity, model));
            Field deleted = deletedFieldOf(entity, model);
            spec.softDeleteField(deleted == null ? null : deleted.getName());
            registerFiltered(spec, entity, model);
        } else if (entityName == null) {
            spec.commandParameters(holdsCommandParameters(dto.getIdentity().getName(), model));
        }

        // The DTO's own fields, expanded: what @template brought in, minus
        // what "--" removed, plus whatever the DTO declares for itself.
        //
        // These are the spec's fields, because a per-field rule walks those,
        // and every DTO rule is asking about the DTO. The entity's fields are
        // the mapper's business, and it gets a spec of its own.
        boolean searchable = dto.getMetaInfo().hasMetaAnnotation(
                io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE);

        // A DTO extending another declares only its own fields; the parent's
        // arrive through the extends clause. 2.x swaps the field list for the
        // DTO's own items in that case. The search DTO ignores extension.
        String parentDto = dto.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXTEND);
        boolean ownFieldsOnly = !searchable && parentDto != null && !parentDto.isEmpty();

        io.elasticore.base.model.core.ListMap<String, Field> dtoFields = dto.getAllFieldListMap();
        java.util.List<Field> fieldSource = new java.util.ArrayList<Field>();
        if (ownFieldsOnly) {
            ModelComponentItems<Field> own = dto.getItems();
            for (int i = 0; i < own.size(); i++) fieldSource.add(own.get(i));
        } else if (dtoFields != null) {
            fieldSource.addAll(dtoFields.getList());
        }
        // The request of an auto-generated DTO names a required reference by
        // its key, so the flattened key is what is required there.
        boolean keyRequired = referenceRequiredByKey && !searchable && entity != null
                && dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.AUTOGENERATED);
        java.util.Set<String> unshown = searchable && entity != null
                ? SortablePaths.unshown(entity, model)
                : java.util.Collections.<String>emptySet();
        if (searchable) {
            java.util.List<Field> searched = new java.util.ArrayList<Field>();
            for (Field f : fieldSource) {
                if (f.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_OF)) continue;
                if (searchesEncryptedValue(f, dto, model)) continue;
                if (encryptedWithoutIndex(f, entity, model)) continue;
                if (searchesTransient(f, dto, entity, model)) continue;
                if (namedAsThePage(f, dto, unshown.contains(f.getName()))) continue;
                searched.add(f);
            }
            fieldSource = withoutTheNamesOfOthers(searched, dto, unshown);
        }
        {
            for (Field f : fieldSource) {
                // An encrypted field's blind index is the model's own: no request sends it, no response shows it.
                if (f.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_OF)) continue;
                // As the entity has it: a row to compare with, not the DTO of one.
                if (searchable && entity != null && f.hasAnnotation(InheritedRelations.COMPARED_WHOLE)) {
                    f = relationOf(entity, f.getName());
                }
                if (keyRequired && flattensRequiredReference(f, entity, model)) {
                    f = requiredCopyOf(f, dto);
                }
                // A field still typed as an entity has no place in a DTO: the
                // relation is carried by the counterpart's DTO and by the
                // flattened id, both added when the deferral was resolved.
                // The search DTO is the exception: a relation it carries stays
                // as an equality property beside the flattened id, required
                // or not - which is what 2.x emits for a declared
                // @searchable DTO. (One derived from the entity's @search
                // carries the flattened id alone; its fields never name an
                // entity here.)
                if (namesAnEntity(f, model)) {
                    boolean embedded = !searchable
                            && !f.getTypeInfo().isList()
                            && isEmbeddable(f.getTypeInfo().getDefaultTypeName(), model);
                    // A value object travels whole: it is immutable, has no
                    // identity and no relation to follow, so the DTO can carry
                    // it as it is. v3 and Kotlin only - 2.x leaves it out.
                    if (embedded && valueObjectsInDto) {
                        spec.addField(f);
                        spec.addDtoField(f);
                        continue;
                    }
                    // Where a DTO holds no value objects (layered JPA), it holds
                    // the value as its embeddable's DTO, or leaves it out.
                    Field carried = embedded ? embeddedAsDto(f, dto, entityName) : null;
                    if (carried != null) {
                        f = carried;
                    } else {
                        if (!searchable) continue;
                        if (f.getTypeInfo().isList()) continue;
                        if (comparedByJpaAlone(f, dto, model)) continue;
                    }
                }
                // A named model type the context cannot serve is dropped, as
                // isEnableInDTO drops it: a relation whose counterpart has no
                // DTO travels only through its flattened id.
                if (!enabledInDto(f)) {
                    // A list of values (List<Long>, List<string>) is no relation:
                    // 2.x dropped it as one, without a word. The 3.0 code keeps
                    // it; the 2.x-compatible output drops it as 2.x did, and says so.
                    String item = valueListItem(f);
                    if (item == null) {
                        if (f.getTypeInfo().isList()) {
                            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                                    "[%s] %s.%s: %s - no entity, DTO, enum or value type is named %s; the field is"
                                            + " left out of the DTO",
                                    dto.getIdentity().getDomainId(),
                                    dto.getIdentity().getName(),
                                    f.getName(),
                                    f.getTypeInfo().getDefaultTypeName(),
                                    f.getTypeInfo().getCoreItemType()));
                        }
                        continue;
                    }
                    if (!valueListsInDto) {
                        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                                "[%s] %s.%s: a list of values is left out of the DTO in the 2.x-compatible output, as"
                                        + " 2.x left it out; the 3.0 code (output = 'v3') carries it",
                                dto.getIdentity().getDomainId(),
                                dto.getIdentity().getName(),
                                f.getName()));
                        continue;
                    }
                    f = valueListCopy(f, dto.getMetaInfo(), item);
                } else if (valueListsInDto && f.getTypeInfo().isList()) {
                    // One read through a path (@ref) is carried already, in the DSL's type: List<string>.
                    String item = valueListItem(f);
                    if (item != null) f = valueListCopy(f, dto.getMetaInfo(), item);
                }
                if (searchable && f.hasAnnotation(
                        io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE_BYPASS)) {
                    continue;
                }
                if (searchable)
                    wordsChecked(
                            f,
                            dto.getIdentity().getDomainId(),
                            dto.getIdentity().getName(),
                            entity,
                            model);
                if (searchable)
                    encryptedPathsChecked(
                            f,
                            dto.getIdentity().getDomainId(),
                            dto.getIdentity().getName(),
                            entity,
                            model);
                spec.addField(f);
                spec.addDtoField(f);
            }
        }

        // Asked directly, because a DTO can be exposed without the annotation
        // appearing in its own declared meta map.
        if (dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.META_EXPOSE)) {
            spec.meta("expose", dto.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXPOSE));
        }

        // The entity's fields in the entity's order: the mapper's reverse
        // direction walks these, as 2.x walks the entity's field map.
        if (entity != null) {
            io.elasticore.base.model.core.ListMap<String, Field> entityFields =
                    entity.getAllFieldListMap();
            if (entityFields != null) {
                for (Field f : entityFields.getList()) {
                    spec.addAllField(asState(entity, inJava(f, entity), model));
                }
            }
            classesAbove(spec, entity, model);
        }

        // The DTO's own body vs what the referenced entity carried in: a
        // declared field stays in a search DTO even without a condition.
        for (io.elasticore.base.model.pub.rules.FieldSpec fs : spec.ownFields()) {
            fs.declaredInDto(dto.getItems().findByName(fs.name()) != null);
            Boolean flattened = FLATTENED_IDS.get(fs.raw());
            fs.flattenedKey(flattened != null);
            fs.flattenedUnsearched(Boolean.FALSE.equals(flattened));
        }

        // A search DTO that is not @expose still searches the fields its entity
        // inherits when an @expose search DTO has them - decided in AutoSearch,
        // as the 2.x publisher decides it, with the entity found the same way
        // (@searchable(entity=X) or @searchable(X), in any domain). Issue 376.
        if (searchable && !dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.META_EXPOSE)) {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            Entity searched = io.elasticore.base.model.pub.jpa.AutoSearch.searchedEntity(ctx, dto.getMetaInfo());
            java.util.Set<java.util.Map<String, io.elasticore.base.model.core.Annotation>> exposed = null;
            if (searched != null) {
                for (io.elasticore.base.model.pub.rules.FieldSpec fs : spec.ownFields()) {
                    if (fs.hasSearch() || !io.elasticore.base.model.pub.jpa.AutoSearch.isInherited(searched, fs.raw()))
                        continue;
                    if (exposed == null) exposed = exposedSearchAnnotationMaps(ctx);
                    fs.searchedAsInherited(exposed.contains(fs.raw().getAnnotationMap()));
                }
            }
        }
        if (searchable && entity != null) {
            for (io.elasticore.base.model.pub.rules.FieldSpec fs : spec.ownFields()) {
                fs.hiddenInAnswers(unshown.contains(fs.name()));
            }
        }

        java.util.Map<String, io.elasticore.base.model.core.Annotation> metaMap =
                dto.getMetaInfo().getMetaAnnotationMap();
        if (metaMap != null) {
            for (java.util.Map.Entry<String, io.elasticore.base.model.core.Annotation> en : metaMap.entrySet()) {
                io.elasticore.base.model.core.Annotation a = en.getValue();
                spec.meta(en.getKey(), a == null ? null : a.getValue());
                if (a != null) spec.metaKeyValues(en.getKey(), keyValues(a));
                if (a != null) metaPropertiesOf(spec, en.getKey(), a);
                if (a != null) spec.metaFlags(en.getKey(), a.getFlags());
                if (a != null && "label".equals(en.getKey())) {
                    spec.labelTranslations(io.elasticore.base.model.core.LabelTranslations.of(a));
                }
            }
        }

        String declaredName = dto.getIdentity().getName();
        // What makes a search DTO is @searchable, not its name: CouponQuery
        // is one as much as CouponSrchDTO is, and a plain DTO that happens to
        // be called ReportSrchDTO is a plain DTO. The loader marks every search
        // DTO it derives from an entity @searchable, and the runner chooses the
        // file rule by that mark alone - a name test here gave the plain DTO
        // the search name, and its file rule then wrote ReportSrchDTODTO.
        if (searchable) {
            spec.searchDtoClassName(declaredName);
        } else {
            spec.dtoClassName(declaredName);
        }
        Integer pageSize = searchPageSizeOf(dto);
        if (pageSize == null && searchable && entity != null) {
            io.elasticore.base.model.dto.DataTransfer served = searchDtoOf(entity, model);
            if (served != null
                    && served.getIdentity().getName().equals(dto.getIdentity().getName())) {
                pageSize = servedPageSizeOf(entity);
            }
        }
        spec.searchPageSize(pageSize);
        if (searchable) {
            spec.declaredMaxPageSize(declaredMaxPageSizeOf(entity, model));
            spec.defaultSort(defaultSortOf(dto, entity, model));
            if (sortsShownOnly && entity != null) {
                spec.sortableProperties(SortablePaths.of(entity, model, spec.defaultSort()));
            }
        }

        // What the DTO leaves out of its JSON.
        String include = dto.getMetaInfo().getMetaAnnotationValue("jsonInclude");
        if (include != null && !include.isEmpty()) {
            spec.nativeClassAnnotation(String.format(
                    "@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.%s)",
                    include.toUpperCase(java.util.Locale.ROOT)));
        }
        spec.domain(domainDirName, domainClassNameOf(model, domainDirName));
        spec.jsonViewConfig(model.getConfig("jsonview", "false"));
        spec.viewed(
                io.elasticore.base.model.pub.rules.base.JsonViews.mode(dto, model),
                io.elasticore.base.model.pub.rules.base.JsonViews.modeSaid(dto, model),
                io.elasticore.base.model.pub.rules.base.JsonViews.entityFields(dto, model));
        spec.pageableInterface(model.getConfig("interface.pageable"));
        spec.sortableInterface(model.getConfig("interface.sortable"));

        copyNamespaces(spec, model);

        collectShadowImports(spec, dto, searchable, parentDto);
        return spec;
    }

    /**
     * The entity file's import list, as 2.x assembles it: @Audited first,
     * then the HashSet of every referenced model type's FQCN. The @Entity
     * import and a cross-domain parent's FQCN are appended by the file rule,
     * because they depend on what the class rules rendered.
     */
    public static void collectEntityImports(EntitySpec spec, Entity entity, ECoreModel model) {
        if (entity.getMetaInfo().hasMetaAnnotation("audited")) {
            spec.dtoImport("org.hibernate.envers.Audited");
        }

        // @NotAudited names its own import while the field renders, as
        // @Audited does for the class.
        ModelComponentItems<Field> forAudit = entity.getItems();
        int auditCount = forAudit.size();
        for (int i = 0; i < auditCount; i++) {
            if (forAudit.get(i).hasAnnotation("notaudited")) {
                spec.dtoImport("org.hibernate.envers.NotAudited");
                break;
            }
        }

        // getDefaultValueSetup adds these while the fields render, before the
        // referenced-type set is appended.
        ModelComponentItems<Field> forDefaults = entity.getItems();
        int defaultCount = forDefaults.size();
        for (int i = 0; i < defaultCount; i++) {
            Field f = forDefaults.get(i);
            if (!f.hasAnnotation("default")) continue;
            String val = f.getAnnotationValue("default");
            String base = f.getTypeInfo().getBaseFieldType() == null
                    ? null : f.getTypeInfo().getBaseFieldType().name();
            if (f.getTypeInfo().isBigDecimal()) {
                spec.dtoImport("java.math.BigDecimal");
            } else if ("now".equalsIgnoreCase(val)) {
                if ("DATE".equals(base)) spec.dtoImport("java.time.LocalDate");
                else if ("DATETIME".equals(base)) spec.dtoImport("java.time.LocalDateTime");
                else if ("TIME".equals(base)) spec.dtoImport("java.time.LocalTime");
            }
        }

        java.util.Set<String> importSet = new java.util.HashSet<String>();
        boolean hasEnumNs = model.getNamespace("enumeration") != null;

        ModelComponentItems<Field> fields = entity.getItems();
        int count = fields.size();
        for (int i = 0; i < count; i++) {
            Field f = fields.get(i);
            // The shadow model's individual class set: every named model type.
            if (!f.getTypeInfo().isBaseType()) {
                for (String t : f.getTypeInfo().getTypes()) {
                    String fq = componentFqcn(t);
                    if (fq != null) importSet.add(fq);
                }
            }
            // addEnumImportsToSet resolves the core item type the same way,
            // but only when the domain names an enumeration namespace.
            if (hasEnumNs) {
                String fq = componentFqcn(f.getTypeInfo().getCoreItemType());
                if (fq != null) importSet.add(fq);
            }
        }
        for (String fq : importSet) {
            spec.dtoImport(fq);
        }

        // A parent of another domain is named simply and imported fully. The
        // @extend, or else the @rollup target as written: what 2.x reads here.
        String parent = spec.declaredParentName();
        if (parent == null || parent.isEmpty()) parent = spec.metaValue("rollupTarget");
        if (parent != null && !parent.isEmpty()) {
            try {
                io.elasticore.base.ECoreModelContext ctx =
                        io.elasticore.base.model.core.BaseECoreModelContext.getContext();
                io.elasticore.base.model.DataModelComponent c =
                        ctx == null ? null : ctx.findModelComponent(parent);
                if (c != null && !c.getIdentity().getDomainId()
                        .equals(entity.getIdentity().getDomainId())) {
                    String fq = componentFqcn(c.getIdentity().getName());
                    if (fq != null && fq.indexOf('.') > 0) {
                        spec.parentImport(fq);
                    }
                }
            } catch (Throwable ignore) {
            }
        }
    }

    /**
     * Every other domain's enums, for the example a field typed with one
     * documents itself by: a common Indicator used from account is listed
     * the way account's own enums are. The spec's own domain registered
     * first, so its enums win a shared name, as in 2.x's getExample.
     */
    static void documentSharedEnums(EntitySpec spec, ECoreModel own) {
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            if (ctx == null || ctx.getAllDomainNames() == null) return;
            for (String domainNm : ctx.getAllDomainNames()) {
                io.elasticore.base.ModelDomain d = ctx.getDomain(domainNm);
                if (d == null || d.getModel() == null || d.getModel().getEnumModels() == null) continue;
                ModelComponentItems<io.elasticore.base.model.enums.EnumModel> enums =
                        d.getModel().getEnumModels().getItems();
                for (int i = 0; i < enums.size(); i++) {
                    if (!meansAnother(own, d.getModel(), enums.get(i)))
                        spec.documentEnum(fromEnum(enums.get(i), d.getModel()));
                }
            }
        } catch (RuntimeException ignore) {
            // Documentation only: a context that cannot be walked leaves the example out.
        }
    }

    /** The fully-qualified name of a type of the domain at work, or else of another. */
    private static String fqcnAcrossDomains(String typeName) {
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.DataModelComponent c = ctx == null ? null : ctx.findModelComponent(typeName);
            if (c == null) return null;
            String ns = ctx.getDomain(c.getIdentity().getDomainId())
                    .getModel()
                    .getNamespace(c.getIdentity().getComponentType().getName());
            return ns == null
                    ? null
                    : String.format("%s.%s", ns, c.getIdentity().getName());
        } catch (Throwable ignore) {
        }
        return null;
    }

    /** The package a model type lives in - shared with the mapper's shadow. */
    public static String packageOfType(String typeName) {
        return componentPackage(typeName);
    }

    /** The fully-qualified name of a model type, or null when it is not one. */
    private static String componentFqcn(String typeName) {
        if (typeName == null) return null;
        String pkg = componentPackage(typeName);
        return pkg == null ? null : String.format("%s.%s", pkg, typeName);
    }

    /**
     * The import list, as the 2.x shadow model collects it: the packages of
     * every referenced model type, plus jackson wildcards driven by what the
     * field rules will emit. The same HashSet as 2.x, because the file's
     * import order is that set's iteration order.
     */
    private static void collectShadowImports(EntitySpec spec,
                                             io.elasticore.base.model.dto.DataTransfer dto,
                                             boolean searchable, String parentDto) {
        java.util.Set<String> shadow = new java.util.HashSet<String>();

        if (parentDto != null && !parentDto.isEmpty()) {
            String pkg = componentPackage(parentDto);
            if (pkg != null) shadow.add(pkg + ".*");
        }

        String mode = spec.jsonViewMode();
        boolean expose = spec.hasMeta("expose");

        for (io.elasticore.base.model.pub.rules.FieldSpec fs : spec.ownFields()) {
            if (searchable) {
                // Only the fields the search DTO will emit reach its shadow:
                // conditioned ones, and the ones its own body declares.
                if (!fs.hasSearch() && !expose && !fs.declaredInDto() && !fs.searchedAsInherited()) continue;
                // A relation is searched by its flattened id and a collection
                // of them not at all, so neither names a package here - the
                // same two the search rule drops.
                if (fs.hasDsl("deferred") && fs.isEntityRef()) continue;
                if (io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.leftOutBy2x(spec, fs)) continue;
                if (fs.isList()
                        && !fs.isBaseItemType()
                        && !spec.isKnownEnum(fs.coreItemType())) continue;
                // The search DTO reads json names but not access markers.
                if (fs.dslValueAny("jsonproperty", "json") != null) {
                    shadow.add("com.fasterxml.jackson.annotation.*");
                }
            } else {
                if (io.elasticore.base.model.pub.rules.base.DtoBaseRules.jsonPropertyFires(fs)) {
                    shadow.add("com.fasterxml.jackson.annotation.*");
                }
                if (io.elasticore.base.model.pub.rules.base.DtoBaseRules.viewAnnotationFires(mode, fs)) {
                    shadow.add("com.fasterxml.jackson.annotation.JsonView");
                }
            }

            // A search DTO declares the model's type, as 2.x does (srchdto-type
            // in the 2.x-compatible output, the only one that reads this list).
            String declaredType = searchable ? null : fs.dtoTypeName();
            if (declaredType != null && !declaredType.isEmpty()) {
                String pkg = componentPackage(declaredType);
                if (pkg != null) shadow.add(pkg + ".*");
            } else if (!fs.raw().getTypeInfo().isBaseType()) {
                for (String t : fs.raw().getTypeInfo().getTypes()) {
                    String pkg = componentPackage(t);
                    if (pkg != null) shadow.add(pkg + ".*");
                }
            }
        }

        for (String ns : shadow) {
            spec.dtoImport(ns);
        }

        // File-level appends follow the set, in the 2.x sequence. The
        // JsonInclude pair and the sortable/pageable interfaces are appended
        // by the file rules after these.
        if (!searchable && !"false".equals(mode)) {
            spec.dtoImport("com.fasterxml.jackson.annotation.JsonView");
        }
    }

    /**
     * The package an enumeration of another domain is written in: its domain's enumeration namespace, or -
     * where that domain names none - its entity namespace, as the domain's own code places it.
     */
    private static String enumPackage(String typeName) {
        String declared = componentPackage(typeName);
        if (declared != null && !declared.isEmpty()) return declared;
        try {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            io.elasticore.base.model.DataModelComponent c = ctx == null ? null : ctx.findModelComponent(typeName);
            if (c == null) return null;
            return ctx.getDomain(c.getIdentity().getDomainId()).getModel().getNamespace("entity");
        } catch (RuntimeException notInTheModel) {
            return null;
        }
    }

    /**
     * The package a model type lives in, resolved the way the 2.x shadow
     * model resolves it - through the global context, so cross-domain and
     * cross-module references land on their declared namespaces.
     */
    private static String componentPackage(String typeName) {
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            if (ctx == null) return null;
            io.elasticore.base.model.DataModelComponent c = ctx.findModelComponent(typeName);
            if (c == null) return null;
            String domainId = c.getIdentity().getDomainId();
            return ctx.getDomain(domainId).getModel()
                    .getNamespace(c.getIdentity().getComponentType().getName());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The repositories the helper injects for entities of another domain.
     * 2.x records them while the entities render (storeRefEntityInfo): a
     * relation whose target lives in a different entity namespace is
     * external. A rolled-up target shares its parent's table and gets no
     * repository of its own.
     */
    private static void collectExternalRepositories(
            io.elasticore.base.model.pub.rules.DomainSpec spec, ECoreModel model,
            java.util.List<io.elasticore.base.model.pub.rules.EntitySpec> entitySpecs) {

        String ownNamespace = model.getNamespace("entity");
        if (ownNamespace == null) return;

        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (io.elasticore.base.model.pub.rules.EntitySpec e : entitySpecs) {
            for (io.elasticore.base.model.pub.rules.FieldSpec f : e.ownFields()) {
                if (f.isBaseType()) continue;
                String type = f.coreItemType();
                if (type == null || !seen.add(type)) continue;

                Entity target = globalEntity(type);
                if (target == null) continue;
                if (target.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
                if (target.getMetaInfo().hasMetaAnnotation("rollup")) continue;

                try {
                    io.elasticore.base.ECoreModelContext ctx =
                            io.elasticore.base.model.core.BaseECoreModelContext.getContext();
                    io.elasticore.base.ModelDomain d =
                            ctx.getDomain(target.getIdentity().getDomainId());
                    if (d == null) continue;
                    String targetNamespace = d.getModel().getNamespace("entity");
                    if (targetNamespace == null || ownNamespace.equals(targetNamespace)) continue;

                    String repoPkg = d.getModel().getNamespace("repository");
                    if (repoPkg != null) spec.externalEntity(type, repoPkg);
                    if (!writesRepository(target)) spec.externalWithoutRepository(type);
                } catch (Throwable ignore) {
                }
            }
        }
    }

    /** Whether the 3.0 code writes a repository for the entity (RulesGenRunner): one with a service or @repository. */
    private static boolean writesRepository(Entity target) {
        io.elasticore.base.model.MetaInfo meta = target.getMetaInfo();
        return meta.hasMetaAnnotation("expose")
                || meta.hasMetaAnnotation("service")
                || meta.hasMetaAnnotation("repository");
    }

    /** The mapper-owning class name: the configured domain name, camel-cased. */

    /**
     * Every namespace the domain declares, not a fixed list of them.
     *
     * A rule set that contributes an artifact names the namespace key that
     * places it, and that key can be one no built-in artifact uses. Copying
     * a hard-coded six meant such a key resolved to null in the rules while
     * the runner placed the file correctly - the file landed in one package
     * and declared another.
     */
    private static void copyNamespaces(EntitySpec spec, ECoreModel model) {
        for (java.util.Map.Entry<String, String> en : model.getNamespaceMap().entrySet()) {
            spec.pkg(en.getKey(), en.getValue());
        }
    }

    static String domainClassNameOf(ECoreModel model, String domainDirName) {
        return domainClassNameOf(model.getConfigDomainName(), domainDirName);
    }

    static String domainClassNameOf(String configName, String domainDirName) {
        String base = (configName == null || configName.isEmpty()) ? domainDirName : configName;
        return capitalize(io.elasticore.base.util.StringUtils.snakeToCamel(base, "-"));
    }

    /**
     * Wraps a declared transaction port for the rule engine: what it connects
     * to, and the operations it offers.
     */
    public static io.elasticore.base.model.pub.rules.PortSpec fromPort(
            io.elasticore.base.model.port.Port port, ECoreModel model) {

        io.elasticore.base.model.MetaInfo meta = port.getMetaInfo();
        io.elasticore.base.model.pub.rules.PortSpec spec =
                new io.elasticore.base.model.pub.rules.PortSpec(
                        port.getIdentity().getName(), port.getIdentity().getDomainId());

        String type = meta.getMetaAnnotationValue("type");
        spec.protocol(type == null ? null : type.toLowerCase(java.util.Locale.ROOT));
        spec.description(meta.getLabel());

        spec.url(meta.getMetaAnnotationValue(
                io.elasticore.base.model.port.PortAnnotation.META_URL));
        spec.authKey(meta.getMetaAnnotationValue(
                io.elasticore.base.model.port.PortAnnotation.META_AUTHORIZATION));
        checkTimeout(
                meta,
                String.format(
                        "[%s] %s",
                        model.getInternalDomainName(), port.getIdentity().getName()));
        timeout(spec, meta, "connectTimeout", "timeout.connect");
        timeout(spec, meta, "readTimeout", "timeout.read");
        timeout(spec, meta, "writeTimeout", "timeout.write");
        timeout(spec, meta, "responseTimeout", "timeout.response");

        spec.springHttp(springHttpPorts(model) && "http".equals(spec.protocol()));
        spec.domainClassName(domainClassNameOf(model, port.getIdentity().getDomainId()));
        spec.datasource(meta.getMetaAnnotationValue("datasource"));
        spec.sqlSource(meta.getMetaAnnotationValue("sqlsource"));

        ModelComponentItems<io.elasticore.base.model.repo.Method> methods = port.getItems();
        int count = methods.size();
        for (int i = 0; i < count; i++) {
            io.elasticore.base.model.repo.Method m = methods.get(i);
            // stream is a gRPC word: a port of another protocol has no way to send a
            // type many times. Said, not refused - the method still generates, returning
            // the type without the word, which is all such a port can return. A proto
            // port comes this way too, though its interface is not written (PortBaseRules).
            if (isServerStreaming(m.getReturnType()) && !"proto".equals(spec.protocol())) {
                io.elasticore.base.model.pub.rules.ModelCheck.warn(String.format(
                        "[elcore3] %s.%s returns %s, and %s is no proto port:"
                                + " stream is only read on a proto port.",
                        port.getIdentity().getName(),
                        m.getIdentity().getName(),
                        m.getReturnType().trim(),
                        port.getIdentity().getName()));
            }
            io.elasticore.base.model.pub.rules.PortSpec.Operation op =
                    spec.operation(m.getIdentity().getName(), withoutStream(m.getReturnType()));
            op.description(m.getDescription());

            io.elasticore.base.model.core.Items<Field> params = m.getParams();
            if (params != null) {
                for (Field f : params.getItemList()) {
                    String declaration = paramTypeName(f);
                    op.param(declaration, f.getName(), bareParamType(declaration));
                }
            }
            endpoint(
                    op,
                    m.getMetaInfo(),
                    String.format(
                            "[%s] %s.%s",
                            model.getInternalDomainName(),
                            port.getIdentity().getName(),
                            m.getIdentity().getName()));
            op.sql(m.getQuery());
        }
        spec.mode(String.valueOf(model.getConfig("mode", "jpa")));
        for (io.elasticore.base.model.pub.rules.PortSpec.Operation op : spec.operations()) {
            for (String[] param : op.params())
                teachBound(spec, io.elasticore.base.model.pub.rules.PortSpec.Operation.typeOf(param));
        }

        PortReferences.find(spec);
        // A port the Spring client cannot send as the runtime does stays on the runtime.
        if (spec.springHttp()) {
            String reason = io.elasticore.base.model.pub.rules.base.SpringHttpPorts.runtimeOnlyReason(spec);
            if (reason != null) {
                spec.springHttp(false);
                io.elasticore.base.util.ConsoleLog.printDslWarn(String.format(
                        "[elcore3] %s stays on the ElastiCORE port runtime (httpPort: spring): %s", spec.id(), reason));
            }
        }
        // The port imports each model package with a wildcard, so a package
        // goes in only when the domain has a model of that kind - as
        // PortSrcPublisher decides it. A namespace declared in env.yml says
        // where such classes would go, not that any exist: a domain of ports
        // and DTOs alone has no entity package for the import to find.
        spec.pkg("port", model.getNamespace("port"));
        // Where a MyBatis domain's adapter of a database port goes: with the other adapters.
        spec.pkg("repository", model.getNamespace("repository"));
        spec.pkg("persistence", model.getNamespace("persistence"));
        if (model.getEntityModels() != null && model.getEntityModels().getItems().size() > 0) {
            spec.pkg("entity", model.getNamespace("entity"));
        }
        if (model.getDataTransferModels() != null && model.getDataTransferModels().getItems().size() > 0) {
            spec.pkg("dto", model.getNamespace("dto"));
        }
        if (model.getEnumModels() != null && model.getEnumModels().getItems().size() > 0) {
            spec.pkg("enumeration", model.getNamespace("enumeration"));
        }
        return spec;
    }

    /**
     * What the SQL of a port may bind of a parameter's type: an enumeration by its code, and the enumerations and lists
     * the object holds. A MyBatis mapper sees a name in the SQL and must say how its value is bound.
     */
    private static void teachBound(io.elasticore.base.model.pub.rules.PortSpec spec, String typeName) {
        String type = coreType(typeName);
        io.elasticore.base.ECoreModelContext all = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
        if (all == null || type == null || teachEnumeration(spec, all, type)) return;
        java.util.Collection<Field> fields = null;
        io.elasticore.base.model.dto.DataTransfer dto =
                all.findModelComponent(type, io.elasticore.base.model.dto.DataTransfer.class);
        Entity entity = dto == null ? all.findModelComponent(type, Entity.class) : null;
        if (dto != null) fields = dto.getAllFieldListMap().getList();
        else if (entity != null) fields = entity.getAllFieldListMap().getList();
        if (fields == null) return;
        for (Field f : fields) {
            spec.field(type, f.getName());
            if (f.getTypeInfo() == null) continue;
            String core = f.getTypeInfo().getCoreItemType();
            boolean enumeration = teachEnumeration(spec, all, core);
            if (enumeration || f.getTypeInfo().isList()) {
                spec.property(type, f.getName(), f.getTypeInfo().isList() ? "List<" + core + ">" : core);
            }
        }
    }

    private static boolean teachEnumeration(
            io.elasticore.base.model.pub.rules.PortSpec spec, io.elasticore.base.ECoreModelContext all, String type) {
        if (type == null) return false;
        io.elasticore.base.model.enums.EnumModel found =
                all.findModelComponent(type, io.elasticore.base.model.enums.EnumModel.class);
        if (found == null) return false;
        String pkg = io.elasticore.base.model.pub.rules.base.RuleText.componentPackage(type);
        spec.enumeration(type, pkg == null || pkg.isEmpty() ? type : pkg + "." + type);
        return true;
    }

    /** The element of a list, the type itself otherwise, without its package. */
    private static String coreType(String typeName) {
        if (typeName == null) return null;
        String t = typeName.trim();
        if (t.endsWith("[]")) t = t.substring(0, t.length() - 2).trim();
        int open = t.indexOf('<');
        if (open >= 0 && t.endsWith(">") && t.indexOf(',') < 0)
            t = t.substring(open + 1, t.length() - 1).trim();
        return t.substring(t.lastIndexOf('.') + 1);
    }

    /**
     * Wraps a declared gRPC/proto port for the rule engine: one rpc entry per
     * method, plus every message and enum reachable from an rpc's input or
     * output type, collected the way ProtoSrcPublisher's makeMessage does -
     * except in declaration order, since that publisher's HashSet leaves
     * message order dependent on hash values rather than the DSL.
     *
     * A method type name with no matching DTO (2.x's "_Empty" convention for
     * a parameterless rpc) still gets an empty message, so the rpc's own
     * reference to it resolves; 2.x reaches the same empty body by falling
     * through every one of its special cases for an unrecognized type name.
     */
    public static io.elasticore.base.model.pub.rules.ProtoServiceSpec fromProtoService(
            io.elasticore.base.model.port.Port port, ECoreModel model) {

        io.elasticore.base.model.pub.rules.ProtoServiceSpec spec =
                new io.elasticore.base.model.pub.rules.ProtoServiceSpec(
                        port.getIdentity().getName(),
                        model.getNamespace(io.elasticore.base.model.ConstantParam.KEYNAME_PROTO));

        io.elasticore.base.model.MetaInfo meta = port.getMeta();
        spec.server(meta.hasMetaAnnotation("server"))
            .client(meta.hasMetaAnnotation("client"), meta.getMetaAnnotationValue("client"));

        java.util.LinkedHashSet<String> referencedTypes = new java.util.LinkedHashSet<String>();
        io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();

        ModelComponentItems<io.elasticore.base.model.repo.Method> methods = port.getItems();
        int count = methods.size();
        for (int i = 0; i < count; i++) {
            io.elasticore.base.model.repo.Method m = methods.get(i);
            String declared = protoParamType(m.getParams());
            String inputType = declared == null ? "_Empty" : declared;
            // A return type is taken as a .proto writes it: "stream X" is X, sent many
            // times. What follows must see X - the messages collected below, and the
            // DTO the client would take in place of the message.
            boolean serverStreaming = isServerStreaming(m.getReturnType());
            String outputType = withoutStream(m.getReturnType());
            // The client takes and returns what 2.x's did (issue 485): the dto: class
            // of a plain DTO, the message of one marked proto. A stream of a plain DTO
            // converts each message as it is read (issue 462).
            spec.rpc(
                    m.getIdentity().getName(),
                    inputType,
                    outputType,
                    m.getDescription(),
                    declared != null,
                    grpcClientDto(ctx, declared),
                    grpcClientDto(ctx, outputType),
                    serverStreaming);
            referencedTypes.add(inputType);
            referencedTypes.add(outputType);
        }

        java.util.Set<String> seenMessages = new java.util.HashSet<String>();
        java.util.Set<String> seenEnums = new java.util.HashSet<String>();
        for (String type : referencedTypes) {
            collectProtoMessage(spec, ctx, type, seenMessages, seenEnums);
        }

        return spec;
    }

    /** The word a .proto puts before a type that is sent many times. */
    private static final String STREAM = "stream ";

    /** Whether a declared return type is written as a .proto writes a server-streaming one. */
    private static boolean isServerStreaming(String returnType) {
        return returnType != null && returnType.trim().startsWith(STREAM);
    }

    /** The type itself: "stream FileChunk" is FileChunk, anything else is left as it is. */
    private static String withoutStream(String returnType) {
        if (!isServerStreaming(returnType)) return returnType;
        return returnType.trim().substring(STREAM.length()).trim();
    }

    /** A method's own single parameter type, or null for none (the rpc's input is 2.x's "_Empty"). */
    private static String protoParamType(io.elasticore.base.model.core.Items<Field> params) {
        if (params != null) {
            for (Field f : params.getItemList()) {
                return f.getTypeInfo().getDefaultTypeName();
            }
        }
        return null;
    }

    /**
     * The DTO class, by its full name, a gRPC client's method takes or returns
     * for a type, as ProtoSrcPublisher's client does: a dto: type. Null where
     * the method uses the protobuf message - a DTO marked proto (meta words
     * proto, grpc), a type that is no DTO - and for no type.
     */
    private static String grpcClientDto(io.elasticore.base.ECoreModelContext ctx, String typeName) {
        if (typeName == null || typeName.isEmpty() || ctx == null) return null;
        io.elasticore.base.model.dto.DataTransfer dto =
                ctx.findModelComponent(typeName, io.elasticore.base.model.dto.DataTransfer.class);
        if (dto == null
                || dto.getMeta().hasMetaAnnotation(io.elasticore.base.model.dto.DataTransferAnnotation.META_PROTO)) {
            return null;
        }
        return dto.getFullName();
    }

    private static void collectProtoMessage(io.elasticore.base.model.pub.rules.ProtoServiceSpec spec,
                                             io.elasticore.base.ECoreModelContext ctx, String typeName,
                                             java.util.Set<String> seenMessages, java.util.Set<String> seenEnums) {
        if (typeName == null || ctx == null || !seenMessages.add(typeName)) return;

        io.elasticore.base.model.dto.DataTransfer dto =
                ctx.findModelComponent(typeName, io.elasticore.base.model.dto.DataTransfer.class);
        if (dto == null) {
            spec.message(new EntitySpec(typeName));
            return;
        }

        EntitySpec msg = new EntitySpec(typeName);
        java.util.List<String> nestedTypes = new java.util.ArrayList<String>();

        io.elasticore.base.model.core.ListMap<String, Field> dtoFields = dto.getAllFieldListMap();
        for (Field f : dtoFields.getList()) {
            msg.addField(f);

            io.elasticore.base.model.entity.TypeInfo t = f.getTypeInfo();
            if (t.isBaseType()) continue;

            String itemType = t.isList() ? t.getCoreItemType() : t.getInitTypeInfo();
            if (ctx.findModelComponent(itemType, io.elasticore.base.model.dto.DataTransfer.class) != null) {
                nestedTypes.add(itemType);
            } else if (seenEnums.add(itemType)) {
                io.elasticore.base.model.enums.EnumModel enumModel =
                        ctx.findModelComponent(itemType, io.elasticore.base.model.enums.EnumModel.class);
                if (enumModel != null) addProtoEnum(spec, enumModel);
            }
        }

        spec.message(msg);
        for (String nestedType : nestedTypes) {
            spec.nest(typeName, nestedType);
            collectProtoMessage(spec, ctx, nestedType, seenMessages, seenEnums);
        }
    }

    private static void addProtoEnum(io.elasticore.base.model.pub.rules.ProtoServiceSpec spec,
                                     io.elasticore.base.model.enums.EnumModel enumModel) {
        java.util.List<io.elasticore.base.model.enums.EnumConstant> constants =
                enumModel.getEnumConstantItems().getItemList();
        String[] names = new String[constants.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = constants.get(i).getIdentity().getName();
        }
        spec.enumeration(enumModel.getIdentity().getName(), names);
    }

    /**
     * How a port operation declares one parameter: its type, and the multipart
     * content type when the parameter names one. A DSL list becomes a Java
     * List, with a base item type in its wrapper form.
     */
    private static String paramTypeName(Field f) {
        io.elasticore.base.model.entity.TypeInfo typeInfo = f.getTypeInfo();
        String type;
        if (typeInfo.isList()) {
            String itemType = typeInfo.getTypeParameterName();
            if (itemType == null || itemType.isEmpty()) {
                type = "List<?>";
            } else {
                io.elasticore.base.model.entity.BaseFieldType itemBase =
                        io.elasticore.base.model.entity.BaseFieldType.findByName(itemType);
                if (itemBase != null
                        && itemBase != io.elasticore.base.model.entity.BaseFieldType.UNKNOWN
                        && itemBase != io.elasticore.base.model.entity.BaseFieldType.LIST) {
                    itemType = itemBase.getWrapperClassName();
                } else if ("decimal".equalsIgnoreCase(itemType)
                        && io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes()) {
                    // The DSL's other word for BigDecimal, as in the return type of a method.
                    itemType = "java.math.BigDecimal";
                }
                type = String.format("List<%s>", itemType);
            }
        } else {
            type = typeInfo.getDefaultTypeName();
        }

        String contentType = f.getAnnotationValue("contenttype", "contentType");
        if (contentType != null && !contentType.isEmpty()) {
            return String.format("@MultipartContentType(%s) %s",
                    io.elasticore.base.util.StringUtils.quoteString(contentType), type);
        }
        return type;
    }

    /** A parameter's type without the @MultipartContentType a declaration may lead with. */
    private static String bareParamType(String declaration) {
        if (!declaration.startsWith("@")) return declaration;
        int close = declaration.indexOf(") ");
        return close < 0 ? declaration : declaration.substring(close + 2).trim();
    }

    /**
     * Whether the domain's HTTP ports are written as Spring HTTP service
     * clients: env.yml "config: httpPort: spring", on Spring Boot 4 - the
     * service registry (@ImportHttpServices, spring.http.serviceclient) is
     * Spring Framework 7's. Asked for on Boot 3, the ports stay as they were
     * and the build says why.
     */
    public static boolean springHttpPorts(ECoreModel model) {
        String v = model.getConfig("httpPort");
        if (v == null || !"spring".equalsIgnoreCase(v.trim())) return false;
        if (io.elasticore.base.model.pub.rules.RulesConfig.springBootMajor() >= 4) return true;
        if (io.elasticore.base.model.pub.rules.SourceCode.firstInRun(
                "httpPort", String.valueOf(model.getConfigDomainName()))) {
            io.elasticore.base.util.ConsoleLog.printWarn(String.format(
                    "[%s] httpPort: spring needs Spring Boot 4 (Spring Framework 7's HTTP service registry);"
                            + " the ports are generated for the ElastiCORE port runtime.", model.getConfigDomainName()));
        }
        return false;
    }

    /** A timeout that is not written, for want of a name or of a number of ms: the call would wait as long as before. */
    private static void checkTimeout(io.elasticore.base.model.MetaInfo meta, String where) {
        io.elasticore.base.model.core.Annotation said = meta.getMetaAnnotation("timeout");
        if (said == null) return;
        String how = " - @timeout(connect=3000, read=15000), in ms";
        if (said.getProperties() == null) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "%s: @timeout%s names none of connect, read, write, response, and sets none%s",
                    where, said.getValue() == null ? "" : "(" + said.getValue() + ")", how));
            return;
        }
        for (java.util.Map.Entry<Object, Object> each : said.getProperties().entrySet()) {
            String value = String.valueOf(each.getValue()).trim();
            if (value.matches("[+]?\\d{1,9}")) continue;
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "%s: @timeout(%s=%s): %s is no number of ms, and is not set%s",
                    where, each.getKey(), value, value, how));
        }
    }

    /** A declared timeout, ignored unless it reads as a non-negative count of ms. */
    private static void timeout(io.elasticore.base.model.pub.rules.PortSpec spec,
                                io.elasticore.base.model.MetaInfo meta,
                                String attribute, String annotationKey) {
        String val = meta.getMetaAnnotationValue(annotationKey);
        if (val == null) return;
        val = val.trim();
        if (val.isEmpty()) return;
        try {
            int ms = Integer.parseInt(val);
            if (ms >= 0) spec.timeout(attribute, Integer.valueOf(ms));
        } catch (NumberFormatException ignore) {
        }
    }

    /**
     * The endpoint an HTTP operation reaches. An explicit @httpEndpoint names
     * all three; the per-method shorthands name a url and imply the verb.
     */
    private static void endpoint(
            io.elasticore.base.model.pub.rules.PortSpec.Operation op,
            io.elasticore.base.model.MetaInfo meta,
            String where) {
        if (meta == null) return;

        String url = null;
        String httpMethod = null;
        String contentType = null;

        io.elasticore.base.model.core.Annotation declared = meta.getMetaAnnotation(
                io.elasticore.base.model.port.PortAnnotation.META_HTTP_ENDPOINT);
        if (declared != null) {
            try {
                java.util.Properties props = declared.getProperties();
                url = (String) props.get("url");
                contentType = (String) props.get("contentType");
                Object method = props.get("method");
                if (method != null) httpMethod = method.toString().toUpperCase(java.util.Locale.ROOT);
            } catch (RuntimeException ignore) {
            }
            if (url != null && httpMethod == null) {
                httpMethod = "GET";
                for (String[] param : op.params()) {
                    io.elasticore.base.model.entity.BaseFieldType type =
                            io.elasticore.base.model.entity.BaseFieldType.findByName(
                                    io.elasticore.base.model.pub.rules.PortSpec.Operation.typeOf(param));
                    if (type == null || type == io.elasticore.base.model.entity.BaseFieldType.UNKNOWN)
                        httpMethod = "POST";
                }
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                        "%s: @HttpEndpoint(url=\"%s\") names no method; %s is used - write method=\"%s\"",
                        where, url, httpMethod, httpMethod));
            }
        }
        if (contentType == null) {
            contentType = meta.getMetaAnnotationValue(
                    io.elasticore.base.model.port.PortAnnotation.META_CONTENT_TYPE);
        }

        String implied = null;
        if (url == null) {
            url = meta.getMetaAnnotationValue(
                    io.elasticore.base.model.port.PortAnnotation.META_GET_MAPPING);
            implied = "GET";
        }
        if (url == null) {
            url = meta.getMetaAnnotationValue(
                    io.elasticore.base.model.port.PortAnnotation.META_POST_MAPPING);
            implied = "POST";
        }
        if (url == null) {
            url = meta.getMetaAnnotationValue(
                    io.elasticore.base.model.port.PortAnnotation.META_PUT_MAPPING);
            implied = "PUT";
        }
        if (url == null) {
            url = meta.getMetaAnnotationValue(
                    io.elasticore.base.model.port.PortAnnotation.META_DELETE_MAPPING);
            implied = "DELETE";
        }
        if (url == null) return;

        if (httpMethod == null) httpMethod = implied;
        op.endpoint(url, httpMethod, contentType);
    }

    /** Whether the DTO is the one made of a command's parameters (EntityModelLoader.commandDtoName). */
    private static boolean holdsCommandParameters(String dtoName, ECoreModel model) {
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            if (entity.getCommands() == null) continue;
            for (String command : entity.getCommands().keySet()) {
                if (dtoName.equals(io.elasticore.base.model.loader.module.EntityModelLoader.commandDtoName(
                        entity.getIdentity().getName(), command))) return true;
            }
        }
        return false;
    }

    /**
     * The entity a DTO is a view of: its @template, or the entity @searchable
     * names, written @searchable(entity=X) or, as entity @dto declares its search
     * DTO, @searchable(X) - read as 2.x reads them (AbstractDataModel).
     */
    private static String viewedEntityOf(io.elasticore.base.model.dto.DataTransfer dto) {
        String template = io.elasticore.base.model.dto.TemplateList.namesOf(dto.getMetaInfo());
        if (template != null && !template.isEmpty()) return template;

        String searchable = dto.getMetaInfo()
                .getMetaAnnotationValue(io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE_NAME);
        if (searchable != null && !searchable.isEmpty()) return searchable;
        return null;
    }

    /** The entity a DTO generated for one shows: its own DTO, its search DTO and its @searchResult DTO. */
    static Entity shownBy(io.elasticore.base.model.dto.DataTransfer dto, ECoreModel model) {
        String name = viewedEntityOf(dto);
        if (name == null) {
            name = dto.getMetaInfo()
                    .getMetaAnnotationValue(
                            io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCH_RESULT_NAME);
        }
        return name == null ? null : model.getEntityModels().findByName(name.trim());
    }

    /**
     * @sort(orderDate-, name+): the order a search answers in when the
     * request names none - the search DTO's own, else its entity's. Each part
     * is a property and a direction (+ ascending, - descending; neither:
     * ascending). A property the entity does not have is a DSL warning and is
     * left out: sorting by it would answer every search with a 400.
     */
    static String defaultSortOf(io.elasticore.base.model.dto.DataTransfer dto, Entity entity, ECoreModel model) {
        String text = dto.getMetaInfo().getMetaAnnotationValue("sort");
        String owner = dto.getIdentity().getName();
        if ((text == null || text.trim().isEmpty()) && entity != null) {
            text = entity.getMetaInfo().getMetaAnnotationValue("sort");
            owner = entity.getIdentity().getName();
        }
        if (text == null || text.trim().isEmpty()) return null;

        StringBuilder out = new StringBuilder();
        for (String part : text.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            char last = p.charAt(p.length() - 1);
            boolean directed = last == '+' || last == '-';
            String property = directed ? p.substring(0, p.length() - 1).trim() : p;
            String root = property.contains(".") ? property.substring(0, property.indexOf('.')) : property;
            if (entity == null || entity.getAllFieldListMap() == null
                    || entity.getAllFieldListMap().get(root) == null) {
                io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                        "[%s] @sort(%s): %s is not a field of %s; it is left out of the default order.",
                        owner, text.trim(), property, entity == null ? owner : entity.getIdentity().getName()));
                continue;
            }
            String kept = valueListsInDto ? transientOnPath(entity, property, model) : null;
            if (kept != null) {
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        String.format(
                                "[%s] @sort(%s): %s is @transient, in no column to sort by; it is left out of the default order.",
                                owner, text.trim(), kept));
                continue;
            }
            if (out.length() > 0) out.append(',');
            out.append(property).append(directed ? last : '+');
        }
        return out.length() == 0 ? null : out.toString();
    }

    /**
     * The page size a search DTO declares, or the default when it only says
     * it pages. Null when the search does not page at all.
     */
    private static Integer searchPageSizeOf(io.elasticore.base.model.dto.DataTransfer dto) {
        String declared = dto.getMetaInfo().getMetaAnnotationValue("searchable.pageSize");
        if (declared != null && !declared.isEmpty()) {
            try {
                return Integer.valueOf(declared.trim());
            } catch (NumberFormatException ignore) {
                return Integer.valueOf(100);
            }
        }
        String pageable = dto.getMetaInfo().getMetaAnnotationValue("searchable.pageable");
        return "true".equals(pageable) ? Integer.valueOf(100) : null;
    }

    /**
     * The page size of a search DTO the model declares without one, where the entity's service searches by it: its page
     * methods take any (3.0 code). As the loader derives a search DTO: @expose(N), else 20. Null in the 2.x-compatible
     * output, where such a search answers a list.
     */
    private static Integer servedPageSizeOf(Entity entity) {
        if (!valueListsInDto || compatibleServer) return null;
        io.elasticore.base.model.MetaInfo meta = entity.getMetaInfo();
        if (!meta.hasMetaAnnotation("expose") && !meta.hasMetaAnnotation("service")) return null;
        io.elasticore.base.model.core.Annotation expose = meta.getMetaAnnotation(EntityAnnotation.META_EXPOSE);
        java.util.List<String> said = new java.util.ArrayList<String>();
        said.add(meta.getMetaAnnotationValue(EntityAnnotation.META_PAGEABLE));
        if (expose != null) {
            said.add(expose.getValue());
            // @expose(50, methods="..."): the number stands alone beside a named one.
            if (expose.getFlags() != null) said.addAll(expose.getFlags());
            if (expose.getProperties() != null) {
                for (String key : expose.getProperties().stringPropertyNames()) {
                    if ("pageSize".equalsIgnoreCase(key))
                        said.add(expose.getProperties().getProperty(key));
                }
            }
        }
        for (String size : said) {
            if (size != null && size.trim().matches("[1-9][0-9]{0,8}")) return Integer.valueOf(size.trim());
        }
        return Integer.valueOf(20);
    }

    /**
     * The largest page a search of the entity answers, as written: the entity's @expose(maxPageSize=N), else the
     * domain's env.yml config: maxPageSize; null when neither is a whole number 1 or more.
     */
    private static Integer declaredMaxPageSizeOf(Entity entity, ECoreModel model) {
        Integer own = entity == null ? null : maxPageSizeOf(entity);
        return own != null ? own : domainMaxPageSizeOf(model);
    }

    /**
     * The domain's env.yml config: maxPageSize (blueprint/env.yml's when the domain's says none), or null when it is
     * not set or not a whole number 1 or more.
     */
    static Integer domainMaxPageSizeOf(ECoreModel model) {
        return EntitySpec.maxPageSizeOf(
                java.util.Collections.singletonMap("maxPageSize", model.getConfig("maxPageSize")));
    }

    /** The DSL warning for an env.yml config: maxPageSize that is no whole number 1 or more; null when there is none. */
    static String domainMaxPageSizeProblem(String domainName, ECoreModel model) {
        String value = model.getConfig("maxPageSize");
        if (value == null || domainMaxPageSizeOf(model) != null) return null;
        return String.format(
                "[%s] env.yml config.maxPageSize=%s: maxPageSize is a whole number 1 or more; the searches answer pages"
                        + " of up to %d.",
                domainName, value, EntitySpec.DEFAULT_MAX_PAGE_SIZE);
    }

    /** The entity's @expose(maxPageSize=N), or null when it says none (or none that is a whole number 1 or more). */
    private static Integer maxPageSizeOf(Entity entity) {
        io.elasticore.base.model.core.Annotation expose =
                entity.getMetaInfo().getMetaAnnotation(EntityAnnotation.META_EXPOSE);
        if (expose == null || expose.getProperties() == null) return null;
        java.util.Map<String, String> props = new java.util.LinkedHashMap<String, String>();
        for (String key : expose.getProperties().stringPropertyNames()) {
            props.put(key, expose.getProperties().getProperty(key));
        }
        return EntitySpec.maxPageSizeOf(props);
    }

    /** Registers the DTOs of a domain, so a field's type can be recognised as one. */
    public static void registerDtos(EntitySpec spec, ECoreModel model) {
        if (model.getDataTransferModels() == null) return;
        ModelComponentItems<io.elasticore.base.model.dto.DataTransfer> dtos =
                model.getDataTransferModels().getItems();
        for (int i = 0; i < dtos.size(); i++) {
            io.elasticore.base.model.dto.DataTransfer d = dtos.get(i);
            if (model.meansAnothersEntity(d.getIdentity().getName())) continue;
            String template = io.elasticore.base.model.dto.TemplateList.namesOf(d.getMetaInfo());
            spec.knownDto(d.getIdentity().getName(), template);
        }
    }

    /**
     * env.yml {@code config: enumInputByName: true}: the domain's enumerations read a JSON value
     * by the code, then by the constant's name (query and path parameters are Spring's: by the name). Anything but "true" leaves it off (a value that is
     * neither true nor false is said by the runner).
     */
    public static boolean enumInputByName(ECoreModel model) {
        String value = model == null ? null : model.getConfig("enumInputByName");
        return value != null && "true".equals(value.trim());
    }

    /**
     * Wraps a loaded enumeration for the rule engine: its declared fields, the
     * constants and the values they pass, and the fields @json and @db name.
     */
    public static io.elasticore.base.model.pub.rules.EnumSpec fromEnum(
            io.elasticore.base.model.enums.EnumModel model, ECoreModel domainModel) {

        io.elasticore.base.model.pub.rules.EnumSpec spec =
                new io.elasticore.base.model.pub.rules.EnumSpec(model.getIdentity().getName());

        spec.pkg("enumeration", domainModel.getNamespace("enumeration"));

        for (Field f : model.getFieldItems().getItemList()) {
            spec.addField(f);
        }

        if (model.getEnumConstantItems() != null) {
            for (io.elasticore.base.model.enums.EnumConstant c
                    : model.getEnumConstantItems().getItemList()) {
                java.util.List<String> values = new java.util.ArrayList<String>();
                for (io.elasticore.base.model.enums.EnumConstant.ConstructParam p
                        : c.getConstructParamList()) {
                    values.add(String.valueOf(p));
                }
                spec.constant(c.getIdentity().getName(), values.toArray(new String[0]));
            }
        }

        spec.jsonField(model.getMetaInfo().getMetaAnnotationValue("json"));
        spec.dbField(model.getMetaInfo().getMetaAnnotationValue("db"));
        spec.inputByName(enumInputByName(domainModel));
        // label_en, label_ja: the label column the screen shows, in other languages.
        spec.labelTranslations(io.elasticore.base.model.pub.rules.EnumLabelColumns.translations(
                model,
                io.elasticore.base.model.pub.rules.EnumLabelColumns.labelColumn(
                        model.getFieldItems().getItemList(), spec.jsonFieldName())));
        return spec;
    }

    /**
     * Wraps a whole domain for the artifacts that exist once per domain: the
     * repository helper, the Q class, the Views class and the two support
     * interfaces.
     *
     * @param entitySpecs the entity specs already built for this domain, in
     *                    declaration order
     */
    public static io.elasticore.base.model.pub.rules.DomainSpec fromDomain(
            String domainDirName, ECoreModel model,
            java.util.List<io.elasticore.base.model.pub.rules.EntitySpec> entitySpecs) {

        // The class name follows the configured domain name, as 2.x names
        // BatchMapper for a blueprint directory called "management".
        String configName = model.getConfigDomainName();
        String base = (configName == null || configName.isEmpty()) ? domainDirName : configName;
        io.elasticore.base.model.pub.rules.DomainSpec spec =
                new io.elasticore.base.model.pub.rules.DomainSpec(
                        domainDirName,
                        capitalize(io.elasticore.base.util.StringUtils.snakeToCamel(base, "-")));

        for (io.elasticore.base.model.pub.rules.EntitySpec e : entitySpecs) {
            spec.entity(e);
        }

        spec.pkg("entity", model.getNamespace("entity"))
                .pkg("dto", model.getNamespace("dto"))
                .pkg("repository", model.getNamespace("repository"))
                .pkg("service", model.getNamespace("service"))
                .pkg("control", model.getNamespace("control"))
                .pkg("domainService", model.getNamespace("domainService"))
                .pkg("domainRepository", model.getNamespace("domainRepository"))
                .pkg("persistence", model.getNamespace("persistence"))
                .pkg("event", model.getNamespace("event"));
        // Every key the domain declares, for namespace(key) - base: expands
        // several, and a project's rule set may add one of its own. Kept
        // apart from pkg(), whose null for an undeclared key the built-in
        // rules read as "fall back".
        spec.namespaces(model.getNamespaceMap());
        for (String key : new String[]{"outbox", "table.prefix"}) {
            spec.config(key, model.getConfig(key));
        }
        spec.configSource(configOf(model));

        // The ports the DSL declares, for a rule set that names a domain's ports.
        if (model.getPortModels() != null) {
            io.elasticore.base.model.ModelComponentItems<io.elasticore.base.model.port.Port>
                    ports = model.getPortModels().getItems();
            for (int i = 0; i < ports.size(); i++) {
                String portName = ports.get(i).getIdentity().getName();
                // The port loader builds one of these per entity as well, and
                // the port rule declines for them: a name that is an entity is no port.
                if (model.getEntityModels().findByName(portName) != null) continue;
                spec.port(portName, model.getNamespace("port"));
            }
        }

        // Only a domain that declares enums names their package: 2.x leaves
        // enumPackageName null otherwise, and the mapper's import line with it.
        boolean declaresEnums = model.getEnumModels() != null
                && model.getEnumModels().getItems().size() > 0;
        spec.hasEnums(declaresEnums);
        if (declaresEnums) spec.pkg("enumeration", model.getNamespace("enumeration"));

        // Types the Q class names by their simple name have to be imported.
        // The same HashSet as 2.x: the import order of the file is that set's
        // iteration order. Types resolve across every loaded domain, in the
        // domain order 2.x searches, and a type of the Q class's own package
        // needs no import.
        java.util.Set<String> qImports = new java.util.HashSet<String>();
        String qPackage = model.getNamespace("entity");
        for (io.elasticore.base.model.pub.rules.EntitySpec e : entitySpecs) {
            if (e.isMappedSuperclass()) continue;
            for (io.elasticore.base.model.pub.rules.FieldSpec f : e.allFields()) {
                if (f.isBaseType()) continue;
                String type = f.coreItemType();
                if (type == null || type.isEmpty()) continue;
                String fq = fqcnAcrossDomains(type);
                if (fq == null) continue;
                int lastDot = fq.lastIndexOf('.');
                if (lastDot <= 0) continue;
                if (fq.substring(0, lastDot).equals(qPackage)) continue;
                qImports.add(fq);
            }
        }
        for (String imp : qImports) {
            spec.qImport(imp);
        }

        // The mapper's imports are the shadow set of the types its sections
        // referenced; the runner collects them while the sections are built.

        // Repositories the domain declares for entities of another domain:
        // 2.x walks the repository models, which carry those too.
        collectExternalRepositories(spec, model, entitySpecs);

        spec.jsonViewDeclared(dtoDeclaresViews(model));
        spec.jsonViewConfig(model.getConfig("jsonview", "false"))
            .customPageableInterface(model.getConfig("interface.pageable"))
            .customSortableInterface(model.getConfig("interface.sortable"));

        return spec;
    }

    /**
     * Makes domains whose Q is one file name each other's entities in it.
     *
     * @param domains in the order the Q names them; an entity of one name is in one of them only
     */
    static void shareQuery(String queryPackage, java.util.List<io.elasticore.base.model.pub.rules.DomainSpec> domains) {
        // By the simple name: an entity the Q names comes before a type of another domain with its name.
        java.util.Map<String, String> imports = new java.util.TreeMap<String, String>();
        for (io.elasticore.base.model.pub.rules.DomainSpec d : domains) {
            for (io.elasticore.base.model.pub.rules.EntitySpec e : d.entities()) {
                if (!e.isMappedSuperclass()) imports.put(e.getName(), d.pkg("entity") + "." + e.getName());
            }
        }
        for (io.elasticore.base.model.pub.rules.DomainSpec d : domains) {
            for (io.elasticore.base.model.pub.rules.EntitySpec e : d.entities()) {
                if (e.isMappedSuperclass()) continue;
                for (io.elasticore.base.model.pub.rules.FieldSpec f : e.allFields()) {
                    String type = f.isBaseType() ? null : f.coreItemType();
                    String whole = type == null || type.isEmpty() ? null : fqcnAcrossDomains(type);
                    if (whole != null) imports.putIfAbsent(type, whole);
                }
            }
        }
        java.util.List<String> others = new java.util.ArrayList<String>();
        for (String whole : imports.values()) {
            if (!whole.equals(queryPackage + whole.substring(whole.lastIndexOf('.')))) others.add(whole);
        }
        java.util.Collections.sort(others);
        for (io.elasticore.base.model.pub.rules.DomainSpec d : domains) d.queryDomains(domains, others);
    }

    /** Whether a DTO of the domain names the views: its own @jsonview is enough, with none on an entity. */
    private static boolean dtoDeclaresViews(ECoreModel model) {
        if (model.getDataTransferModels() == null) return false;
        ModelComponentItems<io.elasticore.base.model.dto.DataTransfer> dtos =
                model.getDataTransferModels().getItems();
        for (int i = 0; i < dtos.size(); i++) {
            if (!"false".equals(io.elasticore.base.model.pub.rules.base.JsonViews.mode(dtos.get(i), model)))
                return true;
        }
        return false;
    }

    /**
     * Registers the enums of a domain model onto a spec. Also used by the
     * verify runner to make enums of OTHER domains visible (2.x resolves
     * enum references across all loaded domains).
     */
    /**
     * Turns each deferred relation of a DTO into the two things the API needs:
     * the counterpart's DTO for the response, and the counterpart's id
     * flattened onto this DTO for the request. A search DTO takes only the id.
     */
    private static void resolveDeferredFields(io.elasticore.base.model.dto.DataTransfer dto,
                                              ECoreModel model) {
        ModelComponentItems<Field> items = dto.getItems();
        int count = items.size();
        for (int i = 0; i < count; i++) {
            Field f = items.get(i);
            if (!f.hasAnnotation(EntityAnnotation.META_DEFERRED)) continue;

            String typeName = f.getTypeInfo().getDefaultTypeName();
            Entity entity = model.getEntityModels().findByName(typeName);
            if (entity == null) entity = globalEntity(typeName);
            if (entity == null) continue;
            // An embeddable is a value, not a relation: no DTO counterpart
            // and no flattened id.
            if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) continue;

            boolean searchable = dto.getMetaInfo().hasMetaAnnotation(
                    io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE);
            if (!searchable) {
                java.util.Map<String, io.elasticore.base.model.core.Annotation> anno =
                        new java.util.HashMap<String, io.elasticore.base.model.core.Annotation>();
                put(anno, io.elasticore.base.model.core.Annotation.create(
                        io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE_BYPASS));
                // 2.x requires the nested object of a required relation. Where
                // the reference is required through its key instead, the
                // nested object is only the response's and stays optional.
                if (f.hasAnnotation(EntityAnnotation.NOT_NULL) && !referenceRequiredByKey) {
                    put(anno, io.elasticore.base.model.core.Annotation.create(EntityAnnotation.NOT_NULL[0]));
                }
                io.elasticore.base.model.core.Annotation label = f.getAnnotation("label");
                if (label != null) put(anno, label);
                keepAccess(f, anno);
                // The response carries the relation; the request sets it through
                // the flattened id, so the schema documents it as read-only.
                put(anno, io.elasticore.base.model.core.Annotation.create(
                        io.elasticore.base.model.dto.DataTransferAnnotation.META_AUTO_RELATION));
                // The search DTO reads the same list of fields.
                String whole = InheritedRelations.COMPARED_WHOLE;
                if (f.hasAnnotation(whole)) put(anno, io.elasticore.base.model.core.Annotation.create(whole));

                dto.addField(Field.builder()
                        .name(f.getName())
                        .parentMetaInfo(dto.getMetaInfo())
                        .type(typeName + "DTO")
                        .annotationMap(anno)
                        .build());
            }

            flattenIdentity(dto, entity, f, model, searchedRelation(f));
        }
    }

    /** Whether the DTO by that type's name is one of another domain's type of the name: the type has none itself. */
    private static boolean dtoOfAnother(String type) {
        io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
        return ctx != null
                && ctx.findModelComponent(type + "DTO", io.elasticore.base.model.dto.DataTransfer.class) != null
                && io.elasticore.base.model.core.BaseECoreModelContext.dtoOf(type) == null;
    }

    /**
     * A relation marked @writeonly is sent and never answered, one marked @readonly answered and never taken, one
     * marked @jsonignore neither: not the row, and not its key. The fields written into the DTO for it carry what its
     * marks and Jackson's own annotations say together (FieldAccess), in the 3.0 output (whose references are required by
     * their key); 2.x drops it. Joined on a field (@joinBy), that field says itself what is taken; not on the identity a DDD
     * reference is held by, which says what the relation does (IdReferences).
     */
    private static void keepAccess(
            Field relation, java.util.Map<String, io.elasticore.base.model.core.Annotation> anno) {
        if (!referenceRequiredByKey) return;
        io.elasticore.base.model.pub.rules.base.FieldAccess.handOn(relation, anno);
        if (relation.hasAnnotation("joinby", "joinfield") && !relation.hasAnnotation("idref")) anno.remove("readonly");
    }

    /**
     * The ids flattenIdentity added, by the field object, and whether their relation carries a @search of its own.
     * Kept beside the model rather than in it: the field's annotations are what every rule reading the DTO sees -
     * the 2.x-compatible output (jpa-springboot) among them - and they stay as they were. Weak, so a model that is
     * no longer used does not stay.
     */
    private static final java.util.Map<Field, Boolean> FLATTENED_IDS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<Field, Boolean>());

    /** Whether a relation carries a search alias of its own: @searchable, @search, @s, @srch, @filter. */
    private static boolean searchedRelation(Field relation) {
        for (String alias : new String[] {"searchable", "search", "s", "srch", "filter"}) {
            if (relation.hasAnnotation(alias)) return true;
        }
        return false;
    }

    /**
     * Whether the DTO's class has a property of that name. One that extends another DTO is written with its own fields
     * alone and inherits the other's, also one it takes out itself ("--").
     */
    private static boolean carries(
            io.elasticore.base.model.dto.DataTransfer dto, String name, ECoreModel model, java.util.Set<String> seen) {
        String extended = dto.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXTEND);
        if (extended == null || extended.trim().isEmpty()) {
            io.elasticore.base.model.core.ListMap<String, Field> all = dto.getAllFieldListMap();
            Field f = all == null ? null : all.get(name);
            return f != null && isProperty(f, model);
        }
        Field own = dto.getItems().findByName(name);
        if (own != null && isProperty(own, model)) return true;
        io.elasticore.base.model.dto.DataTransfer parent =
                seen.add(extended.trim()) ? SortablePaths.dtoNamed(extended.trim(), model) : null;
        return parent != null && carries(parent, name, model, seen);
    }

    /**
     * Whether fromDto writes a property for a field of a DTO. A relation is one as the DTO of its row: where @dtype names
     * it, or the loader deferred it (resolveDeferredFields) and the row has a DTO. One inherited from a parent is neither.
     */
    private static boolean isProperty(Field f, ECoreModel model) {
        if (f.hasAnnotation("disable")) return false;
        if (!namesAnEntity(f, model)) return enabledInDto(f) || (valueListsInDto && valueListItem(f) != null);
        if (f.getTypeInfo().isList()) return false;
        String type = f.getTypeInfo().getDefaultTypeName();
        // A value object as it is, or as its embeddable's DTO where the DTOs hold none (embeddedAsDto).
        if (isEmbeddable(type, model)) {
            return valueObjectsInDto
                    || (embeddedDtos == EmbeddedDtos.BOTH_WAYS && SortablePaths.dtoNamed(type + "DTO", model) != null);
        }
        return f.hasAnnotation(EntityAnnotation.META_DEFERRED) && SortablePaths.dtoNamed(type + "DTO", model) != null;
    }

    /**
     * The DTO's properties that say which row a relation of @access(admin) points at: its flattened key (teamTeamId), or a
     * field of the DTO's own that names it (@ref(team.teamId)). The same for a relation joined on a field that is the
     * owner or the administrator's: the mapper writes that field from them. None where the entity holds the relation by an
     * identity field, which has the mark itself (IdReferences).
     */
    private static void guardedRelations(
            EntitySpec spec, Entity entity, io.elasticore.base.model.dto.DataTransfer view, ECoreModel model) {
        io.elasticore.base.model.core.ListMap<String, Field> stored = entity.getAllFieldListMap();
        io.elasticore.base.model.core.ListMap<String, Field> shown = view.getAllFieldListMap();
        if (stored == null || shown == null) return;
        String owner = entity.getMetaInfo().getMetaAnnotationValue("owner");
        for (Field relation : stored.getList()) {
            if (relation.getTypeInfo() == null || relation.getTypeInfo().isBaseType()) continue;
            Field joined = joinField(relation, stored);
            boolean saysAGuardedField = joined != null
                    && (GuardMarks.adminOnly(joined)
                            || (owner != null && joined.getName().equals(owner.trim())));
            if (!saysAGuardedField && !GuardMarks.adminOnly(relation)) continue;
            if (relation.getTypeInfo().isList()) continue;
            Entity target = SortablePaths.entityNamed(relation.getTypeInfo().getDefaultTypeName(), model);
            if (target == null || target.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            String name = relation.getName();
            if (GuardMarks.identityOf(entity, relation) != null) continue;
            Field row = shown.get(name);
            for (String key : SortablePaths.keysOf(target, model, 0)) {
                for (Field f : shown.getList()) {
                    String ref = f.getAnnotationValue("ref");
                    // A capital first letter names the relation once lower-cased, as the mapper reads it (issue 479).
                    if (ref == null || ref.trim().isEmpty() || f.hasAnnotation("disable")) continue;
                    String path = ref.trim();
                    if (path.equals(name + "." + key)
                            || (Character.toLowerCase(path.charAt(0)) + path.substring(1)).equals(name + "." + key))
                        spec.knownRelationKey(name, f.getName(), key);
                }
                String flattened = name + io.elasticore.base.util.StringUtils.capitalize(key);
                if (row != null && row.hasAnnotation(EntityAnnotation.META_DEFERRED) && shown.get(flattened) == null)
                    spec.knownRelationKey(name, flattened, key);
            }
        }
    }

    /**
     * Mirrors isEnableInDTO for the DTO's field list: a non-base type without
     * a @dtype and without a @ref must resolve to some model component - a
     * DTO, an enum, or an entity - or the field is dropped.
     */
    private static boolean enabledInDto(Field f) {
        if (f.getTypeInfo().isBaseType()) return true;
        for (String alias : new String[]{"dtotype", "dtype", "dto"}) {
            String declared = f.getAnnotationValue(alias);
            if (declared != null && !declared.isEmpty()) return true;
        }
        String typeName = f.getTypeInfo().isList()
                ? f.getTypeInfo().getCoreItemType()
                : f.getTypeInfo().getDefaultTypeName();
        if (typeName == null || typeName.indexOf('.') >= 0) return true;
        if (f.getAnnotationValue("ref") != null) return true;
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            if (ctx == null) return true;
            // The DTO of a relation (resolveDeferredFields), by the name of its type.
            if (f.hasAnnotation(io.elasticore.base.model.dto.DataTransferAnnotation.META_AUTO_RELATION)
                    && typeName.endsWith("DTO")
                    && dtoOfAnother(typeName.substring(0, typeName.length() - "DTO".length()))) return false;
            return ctx.findModelComponent(typeName) != null;
        } catch (Throwable t) {
            return true;
        }
    }

    /** Tells a spec the level each entity with @access is read at. */
    static void registerReadLevels(EntitySpec spec, ECoreModel model) {
        if (model.getEntityModels() == null) return;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity candidate = all.get(i);
            io.elasticore.base.model.core.Annotation a = candidate.getMetaInfo().getMetaAnnotationMap() == null
                    ? null : candidate.getMetaInfo().getMetaAnnotationMap().get("access");
            if (a == null) continue;
            String text = a.getValue() != null ? a.getValue() : keyValues(a);
            spec.knownReadLevel(candidate.getIdentity().getName(),
                    io.elasticore.base.model.pub.rules.base.ServiceAccessRules.readLevel(text));
            if (candidate.getMetaInfo().hasMetaAnnotation("expose", "service")) {
                spec.knownGuardedWithApi(candidate.getIdentity().getName());
            }
        }
    }

    /** Tells a spec which entities of the model derive values (@snapshot, @compute). */
    static void registerDeriving(EntitySpec spec, ECoreModel model) {
        if (model.getEntityModels() == null) return;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity candidate = all.get(i);
            for (Field f : fieldsOf(candidate)) {
                if (f.hasAnnotation("snapshot") || f.hasAnnotation("compute")) {
                    spec.knownDeriving(candidate.getIdentity().getName());
                    break;
                }
            }
        }
    }

    /**
     * The domain's {@code @onDelete(cascade | restrict | setNull)} references, by the entity they point to
     * (issue 180). A misuse stops the build: the value, a field that is no single reference to an entity,
     * setNull on a required reference, the inverse side of a one-to-one, a target with no single key, a
     * target that is a member of an aggregate (its root deletes it), a cascade from a member of an aggregate.
     */
    static java.util.Map<String, java.util.List<io.elasticore.base.model.pub.rules.EntitySpec.OnDeleteRef>> onDeleteOf(
            ECoreModel model) {
        java.util.Map<String, java.util.List<io.elasticore.base.model.pub.rules.EntitySpec.OnDeleteRef>> out =
                new java.util.LinkedHashMap<
                        String, java.util.List<io.elasticore.base.model.pub.rules.EntitySpec.OnDeleteRef>>();
        if (model.getEntityModels() == null) return out;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            String name = entity.getIdentity().getName();
            // Not a table of its own: the entities that extend it carry the reference, each for its rows.
            if (entity.getMetaInfo().hasMetaAnnotation("abstract")
                    || entity.getMetaInfo().hasMetaAnnotation("embeddable")
                    || entity.getMetaInfo().hasMetaAnnotation("rollup")) continue;
            // A soft-deleting entity's deleted rows are out of what restrict sees and cascade takes.
            String deleted = deletedField(entity);
            boolean versioned = versioned(entity);
            boolean filtered = filtered(name, model);
            hiddenMembers(entity, model, out);
            for (Field f : fieldsOf(entity)) {
                String declared = f.getAnnotationValue("ondelete");
                if (declared == null && !f.hasAnnotation("ondelete")) continue;
                String mode = declared == null ? "" : declared.trim();
                String at = String.format(
                        "[%s] %s.%s @onDelete(%s)", entity.getIdentity().getDomainId(), name, f.getName(), mode);
                if ("setnull".equalsIgnoreCase(mode)) mode = "setNull";
                if (!"cascade".equals(mode) && !"restrict".equals(mode) && !"setNull".equals(mode)) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": say cascade, restrict or setNull");
                    continue;
                }
                Entity target = f.getTypeInfo().isList() || f.getTypeInfo().isBaseType()
                        ? null
                        : model.getEntityModels().findByName(f.getTypeInfo().getDefaultTypeName());
                if (target == null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(
                            at + ": it goes on a reference to one row of" + " an entity of the domain, as post: Post");
                    continue;
                }
                String mappedBy = f.getAnnotation("onetoone") == null
                                || f.getAnnotation("onetoone").getProperties() == null
                        ? null
                        : f.getAnnotation("onetoone").getProperties().getProperty("mappedBy");
                if (mappedBy != null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(
                            at + ": the other side holds this one-to-one" + " (mappedBy) - write @onDelete there");
                    continue;
                }
                if (declaredMember(target.getIdentity().getName(), model) != null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(
                            at + ": " + target.getIdentity().getName()
                                    + " is a member of an aggregate, deleted by its root - point to the root");
                    continue;
                }
                if ("cascade".equals(mode) && declaredMember(name, model) != null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": " + name + " is a member of an"
                            + " aggregate - its root removes it, so a cascade cannot; say restrict or setNull");
                    continue;
                }
                if ("setNull".equals(mode) && requiredField(f)) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": the reference is required, so it"
                            + " cannot be set to null - say cascade or restrict, or make it optional");
                    continue;
                }
                Field pk = singleKey(target);
                String joinBy = f.getAnnotationValue("joinby");
                if (pk == null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(
                            at + ": " + target.getIdentity().getName() + " has no single key to compare");
                    continue;
                }
                // A reference by id (ddd, hexagonal) is compared and cleared on its identity field; an object
                // relation (layered) through the relation.
                boolean byId = joinBy != null && !joinBy.trim().isEmpty() && joinBy.indexOf(',') < 0;
                String where = byId ? joinBy.trim() : f.getName() + "." + pk.getName();
                String set = byId ? joinBy.trim() : f.getName();
                String key = target.getIdentity().getName();
                if ("cascade".equals(mode) && deleted != null && !deletesSoftly(target)) {
                    // Its row stays, and so does its foreign key: the target's delete then meets it.
                    io.elasticore.base.model.pub.rules.ModelCheck.warn(at + ": " + name + " is deleted softly, so its"
                            + " rows and their " + f.getName() + " stay while " + key + " is deleted outright - where a"
                            + " foreign key holds them, the delete is refused; say setNull, or delete " + key
                            + " softly too");
                }
                if (!out.containsKey(key)) {
                    out.put(key, new java.util.ArrayList<io.elasticore.base.model.pub.rules.EntitySpec.OnDeleteRef>());
                }
                out.get(key)
                        .add(new io.elasticore.base.model.pub.rules.EntitySpec.OnDeleteRef(
                                name,
                                f.getName(),
                                where,
                                set,
                                mode,
                                pk.getName(),
                                deleted,
                                versioned,
                                filtered,
                                false));
            }
        }
        return out;
    }

    /** The entity's key, or null where it has none or one of several fields. */
    private static Field singleKey(Entity entity) {
        Field pk = null;
        for (Field g : fieldsOf(entity)) {
            if (!g.isPrimaryKey() && !g.hasAnnotation("pk") && !g.hasAnnotation("id")) continue;
            if (pk != null) return null;
            pk = g;
        }
        return pk;
    }

    private static String deletedField(Entity entity) {
        String deleted = null;
        for (Field g : fieldsOf(entity)) {
            if (g.hasAnnotation(io.elasticore.base.model.pub.rules.base.SoftDelete.DELETED)) deleted = g.getName();
        }
        return deleted;
    }

    private static boolean versioned(Entity entity) {
        for (Field g : fieldsOf(entity)) {
            if (new io.elasticore.base.model.pub.rules.EntitySpec(g.getName())
                    .specOf(g)
                    .version()) return true;
        }
        return false;
    }

    /**
     * The members the entity's delete takes along - of its aggregate under the domain rules, or by a cascade - that have a
     * row filter, or members that have one, and hold its key: JPA cascades to those the filter shows, and a hidden one
     * would refuse the delete.
     */
    private static void hiddenMembers(
            Entity holder,
            ECoreModel model,
            java.util.Map<String, java.util.List<io.elasticore.base.model.pub.rules.EntitySpec.OnDeleteRef>> out) {
        String name = holder.getIdentity().getName();
        Field key = singleKey(holder);
        for (Field f : fieldsOf(holder)) {
            if (key == null || f.getTypeInfo() == null || f.getTypeInfo().isBaseType()) continue;
            String type = f.getTypeInfo().getCoreItemType();
            Entity member = model.getEntityModels().findByName(type);
            if (member == null || !takenAlong(f, name, type, model)) continue;
            if (!reachesFiltered(type, model, new java.util.HashSet<String>())) continue;
            String mappedBy = property(f, f.getTypeInfo().isList() ? "onetomany" : "onetoone", "mappedBy");
            for (Field back : fieldsOf(member)) {
                if (!back.getName().equals(mappedBy)) continue;
                if (!out.containsKey(name)) {
                    out.put(name, new java.util.ArrayList<io.elasticore.base.model.pub.rules.EntitySpec.OnDeleteRef>());
                }
                out.get(name)
                        .add(new io.elasticore.base.model.pub.rules.EntitySpec.OnDeleteRef(
                                type,
                                mappedBy,
                                mappedBy + "." + key.getName(),
                                mappedBy,
                                "cascade",
                                key.getName(),
                                deletedField(member),
                                versioned(member),
                                filtered(type, model),
                                true));
            }
        }
    }

    /** Whether the entity has a row filter, or one of the members its delete takes along does, however far down. */
    private static boolean reachesFiltered(String type, ECoreModel model, java.util.Set<String> seen) {
        if (filtered(type, model)) return true;
        Entity entity = model.getEntityModels().findByName(type);
        if (entity == null || !seen.add(type)) return false;
        for (Field f : fieldsOf(entity)) {
            if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType()) continue;
            String member = f.getTypeInfo().getCoreItemType();
            if (model.getEntityModels().findByName(member) != null
                    && !property(f, f.getTypeInfo().isList() ? "onetomany" : "onetoone", "mappedBy")
                            .isEmpty()
                    && takenAlong(f, type, member, model)
                    && reachesFiltered(member, model, seen)) return true;
        }
        return false;
    }

    private static boolean takenAlong(Field f, String holder, String member, ECoreModel model) {
        if (f.hasAnnotation("cascade")) {
            String cascade = f.getAnnotationValue("cascade");
            return cascade == null
                    || cascade.trim().isEmpty()
                    || cascade.toUpperCase(java.util.Locale.ROOT).contains("ALL")
                    || cascade.toUpperCase(java.util.Locale.ROOT).contains("REMOVE");
        }
        if (!rootsSplitByDefault) return false;
        String aggregate = aggregateOf(member, model);
        String own = aggregateOf(holder, model);
        return aggregate != null && aggregate.equals(own == null ? holder : own);
    }

    /**
     * The root of an aggregate a domain model declares the entity a member of - {@code @aggregate} on it, or held
     * by a {@code @root} - or null. A layered model's {@code @cascade} relation makes no aggregate of it.
     */
    private static String declaredMember(String name, ECoreModel model) {
        String holder = aggregateOf(name, model);
        if (holder == null) return null;
        Entity member = model.getEntityModels().findByName(name);
        if (member != null && member.getMetaInfo().hasMetaAnnotation("aggregate")) return holder;
        Entity root = model.getEntityModels().findByName(holder);
        return root != null && root.getMetaInfo().hasMetaAnnotation("root") ? holder : null;
    }

    /**
     * A decimal code with more digits than its field says (EnumValues.room): the field takes the type every constant
     * fits, and the build says which to write. Done here, before any output is written, so the entity, the DDL, the
     * mapper, schema.yml and the semantic model read one type, as if the DSL had it.
     *
     * @param said whether another run of the same build has said it
     */
    static void prepareEnumCodes(ECoreModel model, boolean said) {
        if (model.getEnumModels() == null) return;
        ModelComponentItems<io.elasticore.base.model.enums.EnumModel> all =
                model.getEnumModels().getItems();
        io.elasticore.base.model.pub.rules.RulesConfig.Persistence store =
                io.elasticore.base.model.pub.rules.RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa"));
        for (int i = 0; i < all.size(); i++) {
            io.elasticore.base.model.pub.rules.EnumSpec spec = fromEnum(all.get(i), model);
            io.elasticore.base.model.pub.rules.EnumValues.Room room =
                    io.elasticore.base.model.pub.rules.EnumValues.room(model.getInternalDomainName(), spec, store);
            if (room != null)
                all.get(i).getFieldItems().findByName(spec.dbFieldName()).takeType(room.type);
            if (said) continue;
            for (String s : io.elasticore.base.model.pub.rules.EnumValues.uncounted(
                    model.getInternalDomainName(), fromEnum(all.get(i), model), store))
                io.elasticore.base.model.pub.rules.SourceCode.dslNoticeOnce(s);
            if (room == null) continue;
            if (room.kept) io.elasticore.base.model.pub.rules.SourceCode.dslNoticeOnce(room.said);
            else io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(room.said);
        }
    }

    /**
     * A {@code @count} field is the model's to write: no request sends it ({@code @readonly}), a save of its row
     * never writes it back ({@code @updatable(false)}), and a new row starts at 0. Said once, before any spec is
     * built, so every artifact sees the same field (issue 179).
     */
    static void prepareCounts(ECoreModel model) {
        if (model.getEntityModels() == null) return;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            for (Field f : fieldsOf(all.get(i))) {
                if (!f.hasAnnotation("count")) continue;
                java.util.Map<String, io.elasticore.base.model.core.Annotation> map = f.getAnnotationMap();
                if (!f.hasAnnotation("readonly"))
                    map.put("readonly", io.elasticore.base.model.core.Annotation.create("readonly", ""));
                if (!f.hasAnnotation("updatable")) {
                    map.put("updatable", io.elasticore.base.model.core.Annotation.create("updatable", "false"));
                }
                if (!f.hasAnnotation("default"))
                    map.put("default", io.elasticore.base.model.core.Annotation.create("default", "0"));
            }
        }
    }

    /**
     * An {@code html} field (issue 183): {@code @safe} names the jsoup safelist that cleans it before it is saved -
     * basic, the default, or relaxed - and {@code @plain(field)} a long text field of the same entity that keeps its
     * text without tags. That field is the model's to write: no request sends it ({@code @readonly}). The field is a
     * root's: a member is written through its root and a value object has no service, so neither would be cleaned. A
     * misuse stops the build. Said once, before any spec is built, so every artifact sees the same fields.
     */
    static void prepareHtml(ECoreModel model) {
        if (model.getEntityModels() == null) return;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            java.util.Map<String, Field> byName = new java.util.LinkedHashMap<String, Field>();
            for (Field f : fieldsOf(entity)) byName.put(f.getName(), f);
            for (Field f : byName.values()) {
                String at = String.format(
                        "[%s] %s.%s",
                        entity.getIdentity().getDomainId(), entity.getIdentity().getName(), f.getName());
                if (!f.hasAnnotation(io.elasticore.base.model.pub.rules.base.HtmlRules.HTML)) {
                    for (String only : new String[] {"safe", "plain"}) {
                        if (f.hasAnnotation(only)) {
                            io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": @" + only
                                    + " is for an html field (content: html @safe(basic) @plain(contentText))");
                        }
                    }
                    continue;
                }
                String name = entity.getIdentity().getName();
                if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": an html field is cleaned by the service"
                            + " that saves its entity, and a value object has none - put the field on the entity");
                    continue;
                }
                String root = aggregateOf(name, model);
                if (root != null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": an html field is cleaned by the service"
                            + " that saves its entity, and " + name + " is saved through " + root
                            + " - put the field on a root");
                    continue;
                }
                String safe = f.getAnnotationValue("safe");
                if (safe != null
                        && !safe.trim().isEmpty()
                        && io.elasticore.base.model.pub.rules.base.HtmlRules.safelist(safe) == null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(
                            at + ": @safe(" + safe.trim() + ") - the safelist is basic or relaxed");
                }
                if (!f.hasAnnotation("plain")) continue;
                String plain = f.getAnnotationValue("plain");
                Field target = plain == null ? null : byName.get(plain.trim());
                if (target == null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": @plain("
                            + (plain == null ? "" : plain.trim())
                            + ") names no field of " + entity.getIdentity().getName()
                            + " - name the text field that keeps the text without tags");
                } else if (target.hasAnnotation(io.elasticore.base.model.pub.rules.base.HtmlRules.HTML)
                        || !longText(target)) {
                    // The html field itself among them: it is html.
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": @plain(" + target.getName() + ") - "
                            + target.getName() + " is not a text field; the text without tags goes in one"
                            + " (" + target.getName() + ": text)");
                } else if (!target.hasAnnotation("readonly")) {
                    target.getAnnotationMap()
                            .put("readonly", io.elasticore.base.model.core.Annotation.create("readonly", ""));
                }
            }
        }
    }

    /** Reads a field line as the loader does, for a field the model derives. */
    private static final class FieldLines extends io.elasticore.base.model.loader.module.AbstractModelLoader {
        Field parse(String name, String line, Entity owner) {
            return super.parseFieldLine(name, line, owner.getMetaInfo());
        }
    }

    /**
     * An {@code @encrypt} field: kept encrypted in its column (EncryptRules). One that is searched by equality -
     * {@code @search(eq)}, {@code @s(eq)} or a bare {@code @search} - gets a companion field the model writes, its
     * blind index ({@code phoneBidx}, column {@code phone_bidx}), which the search compares instead: the encrypted
     * column holds a different text for the same value each time. No DTO carries the companion. A misuse stops the
     * build: a field that is no single string, a key or a unique column, a value object's field that is searched (it
     * has no blind index yet), a member's field that is searched (the root's service writes the index), and any other
     * search condition - a part of the value, a range, a list, ignoring case - which an encrypted column cannot
     * answer. Said once, before any spec is built, so every artifact sees the same fields; a second call finds the
     * companions already there.
     */
    static void prepareEncrypt(ECoreModel model) {
        if (model.getEntityModels() == null) return;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        FieldLines lines = null;
        java.util.Map<String, String> policies = new java.util.HashMap<String, String>();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            if (entity.getItems() == null) continue;
            java.util.List<Field> own = new java.util.ArrayList<Field>();
            for (int j = 0; j < entity.getItems().size(); j++)
                own.add(entity.getItems().get(j));
            String name = entity.getIdentity().getName();
            for (Field f : own) {
                if (!f.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.ENCRYPT)) continue;
                String at = String.format("[%s] %s.%s", entity.getIdentity().getDomainId(), name, f.getName());
                String refused = encryptRefused(f, entity);
                if (refused != null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": " + refused);
                    continue;
                }
                String policy = io.elasticore.base.model.pub.rules.base.EncryptRules.policy(f);
                if (policy != null) {
                    // Two names of one class - kms.pii and kms-pii, or a file system that knows no case.
                    String written = policies.putIfAbsent(
                            io.elasticore.base.model.pub.rules.base.EncryptRules.policyClass(policy)
                                    .toLowerCase(java.util.Locale.ROOT),
                            policy);
                    if (written != null && !written.equals(policy)) {
                        io.elasticore.base.model.pub.rules.ModelCheck.fail(
                                at + ": @encrypt(policy=" + policy + ") and" + " @encrypt(policy=" + written
                                        + ") are written as one class - name one bean otherwise");
                        continue;
                    }
                }
                if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) {
                    valueObjectFieldChecked(f, at);
                    continue;
                }
                String condition = io.elasticore.base.model.pub.rules.base.EncryptRules.searchCondition(f);
                if (condition == null) continue;
                if (!io.elasticore.base.model.pub.rules.base.EncryptRules.equality(condition)) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(
                            at + ": @search(" + condition + ") - an encrypted"
                                    + " column is searched by equality only (@search(eq)): its text differs for the same value"
                                    + " each time, so a part of it, a range, a list or a match ignoring case cannot be found");
                    continue;
                }
                String root = aggregateOf(name, model);
                if (root != null) {
                    // What the loader says for an @dto member's field (autosearch) is no search: no index, nothing
                    // said.
                    if (io.elasticore.base.model.pub.rules.base.EncryptRules.searchMark(f) == null) continue;
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": an encrypted field searched by equality"
                            + " keeps a blind index written with its row, and " + name + " is saved through " + root
                            + " (whose MyBatis code writes its members without it) - put the searched field on a root,"
                            + " or do not search it");
                    continue;
                }
                String index = io.elasticore.base.model.pub.rules.base.EncryptRules.indexName(f.getName());
                Object taken = entity.getAllFieldListMap().get(index);
                if (taken instanceof Field) {
                    Field there = (Field) taken;
                    if (!there.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_OF)) {
                        io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": its blind index is the field "
                                + index + ", and " + name + " already has one of that name - rename it");
                    }
                    continue;
                }
                String column = f.getAnnotationValue("column", "col", "db");
                if (column == null || column.trim().isEmpty())
                    column = io.elasticore.base.util.StringUtils.camelToSnake(f.getName());
                if (lines == null) lines = new FieldLines();
                Field derived = lines.parse(
                        index,
                        String.format(
                                "string(%d) @db(%s_bidx) @%s(%s)%s",
                                io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_LENGTH,
                                column.trim(),
                                io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_OF,
                                f.getName(),
                                io.elasticore.base.model.pub.rules.base.EncryptRules.digits(f)
                                        ? " @" + io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_DIGITS
                                        : ""),
                        entity);
                entity.addDerivedField(derived);
            }
        }
    }

    /**
     * An encrypted field of a value object is kept encrypted, in the column of each place the value is embedded, and
     * is not searched: its blind index would be the value object's own field, written with the row of whatever embeds
     * it, which nothing does yet. The search the model says stops the build; what the loader says for an {@code @dto}
     * entity's field (autosearch) is no search, so no index is made and nothing is said. No search DTO carries the
     * field (the DTO's fields, below).
     */
    private static void valueObjectFieldChecked(Field f, String at) {
        String said = io.elasticore.base.model.pub.rules.base.EncryptRules.searchMark(f);
        if (said != null) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": a search (" + said + ") of an encrypted field of"
                    + " a value object is not written yet - its blind index is written with an entity's row only - do"
                    + " not search it, or put the searched field on the entity");
        }
    }

    /** Why a field cannot be encrypted, or null. */
    private static String encryptRefused(Field f, Entity entity) {
        boolean string = f.getTypeInfo() != null
                && !f.getTypeInfo().isList()
                && f.getTypeInfo().getBaseFieldType() == io.elasticore.base.model.entity.BaseFieldType.STRING;
        if (!string) {
            return "@encrypt is for a string field (phone: string(20) @encrypt), and "
                    + (f.getTypeInfo() == null ? "this one" : f.getTypeInfo().getDefaultTypeName())
                    + " is none - a number or a date is not encrypted";
        }
        if (f.isPrimaryKey() || f.hasAnnotation("id") || f.hasAnnotation("pk")) {
            return "a key is not encrypted: it is compared and joined by its value";
        }
        if (f.hasAnnotation("unique")
                && !"false"
                        .equals(String.valueOf(f.getAnnotationValue("unique")).trim())) {
            return "@unique on an encrypted column holds nothing back - the same value is stored differently each time"
                    + "; drop @unique (a unique index on the blind index is the application's own migration)";
        }
        if (f.hasAnnotation("formula"))
            return "a @formula is computed by the database, not stored - nothing to encrypt";
        return io.elasticore.base.model.pub.rules.base.EncryptRules.optionRefused(f);
    }

    /** A plain @abstract: a frame with no table, whose columns are in the table of what extends it. */
    static boolean isFrame(Entity entity) {
        if (!entity.getMetaInfo().hasMetaAnnotation("abstract")) return false;
        String kind = entity.getMetaInfo().getMetaAnnotationValue("abstract");
        return !(kind != null && "entity".equalsIgnoreCase(kind.trim()));
    }

    /** The entity's own fields and those of the frames above it (@extend), whose columns its table holds. */
    private static java.util.List<Field> ownAndFrameFields(Entity entity, ECoreModel model) {
        java.util.List<Field> out = new java.util.ArrayList<Field>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        boolean first = true;
        for (Entity at = entity; at != null && seen.add(at.getIdentity().getName()); first = false) {
            if (!first && !isFrame(at)) break;
            if (at.getItems() != null) {
                for (int i = 0; i < at.getItems().size(); i++)
                    out.add(at.getItems().get(i));
            }
            String parent = extendOf(at);
            if (parent == null || parent.trim().isEmpty()) break;
            Entity next = model.getEntityModels().findByName(parent.trim());
            at = next != null ? next : globalEntity(parent.trim());
        }
        return out;
    }

    /**
     * The encrypted field a search path reaches through a relation (customer.phone), or null. A search through a
     * relation compares the related row's column, never its blind index, so it would find nothing (EncryptRules).
     */
    static String encryptedOnPath(Entity entity, String path, ECoreModel model) {
        if (entity == null || path == null || path.indexOf('.') < 0) return null;
        String[] parts = path.trim().split("\\.", -1);
        Entity at = entity;
        for (int i = 0; i < parts.length; i++) {
            Object found = at.getAllFieldListMap() == null
                    ? null
                    : at.getAllFieldListMap().get(parts[i].trim());
            if (!(found instanceof Field)) return null;
            Field g = (Field) found;
            if (i == parts.length - 1) {
                return g.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.ENCRYPT)
                        ? at.getIdentity().getName() + "." + g.getName()
                        : null;
            }
            String type = g.getTypeInfo().isList()
                    ? g.getTypeInfo().getCoreItemType()
                    : g.getTypeInfo().getDefaultTypeName();
            Entity next = model.getEntityModels().findByName(type);
            at = next != null ? next : globalEntity(type);
            if (at == null) return null;
        }
        return null;
    }

    /**
     * Whether a field of a declared search DTO is a value object that holds an encrypted field and is left out of it.
     * The search by the value compares its columns one by one, the encrypted ones with a ciphertext no other equals,
     * and finds nothing. As the same model without {@code @encrypt} does it:
     * <ul>
     * <li>a search mark the model wrote (the DTO's {@code @search}, or the entity's {@code @s} carried in), or a field
     *     the DTO declares itself in an {@code @expose} DTO, which derives the search: the build stops;
     * <li>a field the loader carried in (autosearch), or the entity's own carried into an {@code @expose} DTO: left
     *     out, with no message;
     * <li>any other: false - no condition is made of it, and the loop below treats it as it treats the plain value
     *     (dropped when carried in, a plain property when declared).
     * </ul>
     */
    private static boolean searchesEncryptedValue(
            Field f, io.elasticore.base.model.dto.DataTransfer dto, ECoreModel model) {
        if (dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.AUTOGENERATED)
                || f.getTypeInfo().isList()) return false;
        String type = f.getTypeInfo().getDefaultTypeName();
        if (!isEmbeddable(type, model)) return false;
        Entity value = model.getEntityModels().findByName(type);
        if (value == null) value = globalEntity(type);
        java.util.List<String> encrypted = new java.util.ArrayList<String>();
        for (int i = 0; value.getItems() != null && i < value.getItems().size(); i++) {
            Field part = value.getItems().get(i);
            if (part.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.ENCRYPT)) {
                encrypted.add(part.getName());
            }
        }
        if (encrypted.isEmpty()) return false;
        boolean exposed = dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.META_EXPOSE);
        if (io.elasticore.base.model.pub.rules.base.EncryptRules.searchMark(f) != null
                || (exposed && declaredBy(dto, f))) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[%s] %s.%s: a search by the whole %s compares its encrypted columns (%s), whose text differs each"
                            + " time, and finds nothing - search another field",
                    dto.getIdentity().getDomainId(),
                    dto.getIdentity().getName(),
                    f.getName(),
                    type,
                    String.join(", ", encrypted)));
        }
        return exposed || f.hasAnnotation(EntityAnnotation.AUTOSEARCH);
    }

    /**
     * Whether a search DTO's field looks in a field no row has (@transient), and is left out of it. One the loader
     * carried in goes without a word; a search the model wrote stops the build: it would narrow nothing. The 3.0 code.
     */
    private static boolean searchesTransient(
            Field f, io.elasticore.base.model.dto.DataTransfer dto, Entity entity, ECoreModel model) {
        if (!valueListsInDto) return false;
        java.util.List<String> paths = new java.util.ArrayList<String>();
        String ref = f.getAnnotationValue("ref");
        paths.add(ref == null ? f.getName() : ref);
        String search = f.getAnnotationValue("search", "s", "srch", "filter", "searchable");
        if (search != null && search.trim().regionMatches(true, 0, "words:", 0, 6)) {
            paths.clear();
            for (String p : search.trim().substring(6).split(",", -1)) paths.add(p.trim());
        }
        String found = null;
        for (String path : paths) if (found == null) found = transientOnPath(entity, path, model);
        if (found == null) return false;
        boolean said = f.hasAnnotation("search", "s", "srch", "filter", "searchable");
        // A property the DTO declares and no condition is made of: the application's own to read.
        if (!said
                && declaredBy(dto, f)
                && !dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.AUTOGENERATED)
                && !dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.META_EXPOSE)) return false;
        // The key of a relation that carries no @search has one of the generator's (flattenedUnsearched).
        if (said && !f.hasAnnotation(EntityAnnotation.AUTOSEARCH) && !Boolean.FALSE.equals(FLATTENED_IDS.get(f))) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[%s] %s.%s: the search looks in %s, which is @transient - no column holds it, so there is nothing to"
                            + " search. Take @transient off the field to store it, or the search off this one.",
                    dto.getIdentity().getDomainId(), dto.getIdentity().getName(), f.getName(), found));
        }
        return true;
    }

    /** What a search request says of its order and its page, which every search DTO declares. */
    private static final java.util.Set<String> OF_THE_REQUEST = new java.util.HashSet<String>(java.util.Arrays.asList(
            "sortCode", "sortColumn", "sortAscending", "sort", "pageNumber", "pageSize", "maxPageSize", "pageable"));

    private static final java.util.Set<io.elasticore.base.model.entity.BaseFieldType> RANGES = java.util.EnumSet.of(
            io.elasticore.base.model.entity.BaseFieldType.DATE, io.elasticore.base.model.entity.BaseFieldType.DATETIME);

    /**
     * Whether a search DTO's field would be a property the request has for its order or its page - an entity's pageSize
     * beside the pageSize of the search - and is left out: one the loader carried in with a warning, one the model wrote
     * stops the build. A search DTO searches it by another name, {@code sheetSize: int @ref(pageSize) @search(eq)}. The
     * 3.0 code.
     */
    private static boolean namedAsThePage(Field f, io.elasticore.base.model.dto.DataTransfer dto, boolean hidden) {
        if (!valueListsInDto) return false;
        String name = null;
        for (String each : requestNames(f, hidden)) if (OF_THE_REQUEST.contains(each)) name = each;
        if (name == null) return false;
        String message = String.format(
                "[%s] %s.%s: a search request has a %s of its own, for the order and the page, so the field is not searched"
                        + " by that name - declare it in the search DTO under another: %sValue: %s @ref(%s) @search(eq)",
                dto.getIdentity().getDomainId(),
                dto.getIdentity().getName(),
                f.getName(),
                name,
                name,
                f.getTypeInfo().getInitTypeInfo(),
                name);
        if (searchWritten(f, dto)) io.elasticore.base.model.pub.rules.ModelCheck.fail(message);
        else io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(message);
        return true;
    }

    /** Whether the model wrote the field into this search DTO, or wrote its search; else the loader carried it in. */
    private static boolean searchWritten(Field f, io.elasticore.base.model.dto.DataTransfer dto) {
        return (declaredBy(dto, f) && !dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.AUTOGENERATED))
                || (f.hasAnnotation("search", "s", "srch", "filter", "searchable")
                        && !f.hasAnnotation(EntityAnnotation.AUTOSEARCH));
    }

    /**
     * The properties a request has for a search DTO's field: its name or the one its condition gives it, or for a range,
     * an emptiness check and one element of a list, that name with an ending.
     */
    private static java.util.List<String> requestNames(Field f, boolean hidden) {
        String search = f.getAnnotationValue("search", "s", "srch", "filter", "searchable");
        String[] said = search == null ? new String[] {""} : search.split(",", 2);
        // "words: name, memo" lists the fields one search box looks in, and names nothing.
        boolean named = said.length > 1
                && !said[1].trim().isEmpty()
                && !said[0].trim().toLowerCase(java.util.Locale.ROOT).startsWith("words:");
        String name = named ? said[1].trim() : f.getName();
        String condition = said[0].trim();
        if (condition.equals("isnull")) return java.util.Collections.singletonList(name + "Empty");
        // A date asks by a range where nothing is said of it, but for one no answer shows (SearchDtoBaseRules).
        boolean derived = search == null || f.hasAnnotation(EntityAnnotation.AUTOSEARCH);
        boolean range = condition.equals("between")
                || condition.equals("~")
                || ((condition.isEmpty() || condition.equals("auto"))
                        && RANGES.contains(f.getTypeInfo().getBaseFieldType()));
        if (range && !(hidden && derived)) return java.util.Arrays.asList(name + "From", name + "To");
        if (f.getTypeInfo().isList() && (condition.equals("eq") || condition.equals("=")))
            return java.util.Collections.singletonList(name + "Item");
        return java.util.Collections.singletonList(name);
    }

    /**
     * A search DTO's fields without those a request could not tell from another: boughtAtFrom beside
     * {@code boughtAt @search(between)}, which asks by boughtAtFrom and boughtAtTo. The class declared the property
     * twice and did not compile. The one with a property of a single value goes, as a range is no range without an end:
     * with a warning where the loader carried it in, and one the model wrote stops the build, as with the names of the
     * page. The 3.0 code.
     */
    private static java.util.List<Field> withoutTheNamesOfOthers(
            java.util.List<Field> fields, io.elasticore.base.model.dto.DataTransfer dto, java.util.Set<String> hidden) {
        if (!valueListsInDto) return fields;
        java.util.List<Field> kept = new java.util.ArrayList<Field>(fields);
        // The ranges first: they keep their names.
        java.util.List<Field> order = new java.util.ArrayList<Field>(fields);
        order.sort(java.util.Comparator.comparingInt(
                f -> -requestNames(f, hidden.contains(f.getName())).size()));
        java.util.Map<String, Field> taken = new java.util.HashMap<String, Field>();
        for (Field f : order) {
            java.util.List<String> names = requestNames(f, hidden.contains(f.getName()));
            String twice = null;
            for (String name : names) if (twice == null && taken.containsKey(name)) twice = name;
            if (twice == null) {
                for (String name : names) taken.put(name, f);
                continue;
            }
            Field other = taken.get(twice);
            String message = String.format(
                    "[%s] %s.%s: the search of %s has the property %s already (%s), and a request could not tell the two"
                            + " apart - leave this one out, or give it a name of its own: @search(eq, %sValue)",
                    dto.getIdentity().getDomainId(),
                    dto.getIdentity().getName(),
                    f.getName(),
                    other.getName(),
                    twice,
                    String.join(" and ", requestNames(other, hidden.contains(other.getName()))),
                    twice);
            if (searchWritten(f, dto)) io.elasticore.base.model.pub.rules.ModelCheck.fail(message);
            else io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(message);
            kept.remove(f);
        }
        return kept;
    }

    /** The first field on an entity's path (typed, home.typed, clerk.name) that is @transient, as Entity.field, or null. */
    static String transientOnPath(Entity entity, String path, ECoreModel model) {
        Entity at = entity;
        for (String part : path == null ? new String[0] : path.trim().split("\\.", -1)) {
            Object found = at == null || at.getAllFieldListMap() == null
                    ? null
                    : at.getAllFieldListMap().get(part.trim());
            if (!(found instanceof Field)) return null;
            Field f = (Field) found;
            if (f.hasAnnotation(io.elasticore.base.model.pub.rules.FieldSpec.TRANSIENT))
                return at.getIdentity().getName() + "." + f.getName();
            String type = f.getTypeInfo().isList()
                    ? f.getTypeInfo().getCoreItemType()
                    : f.getTypeInfo().getDefaultTypeName();
            Entity next = model.getEntityModels().findByName(type);
            at = next != null ? next : globalEntity(type);
        }
        return null;
    }

    /**
     * The words that say something of a column, on a field that has none ({@code @transient}): refused, for each of them
     * would be said and not kept. The 3.0 code; 2.x reads no @transient.
     */
    private static final String[] OF_A_COLUMN = {
        "id", "pk", "sequence", "genid", "unique", "encrypt", "deleted", "formula", "count", "statefield"
    };

    static void prepareTransient(ECoreModel model) {
        if (model.getEntityModels() == null) return;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            for (int j = 0; entity.getItems() != null && j < entity.getItems().size(); j++) {
                Field f = entity.getItems().get(j);
                if (!f.hasAnnotation(io.elasticore.base.model.pub.rules.FieldSpec.TRANSIENT)) continue;
                for (String word : OF_A_COLUMN) {
                    if (!f.hasAnnotation(word)) continue;
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                            "[%s] %s.%s: @%s needs a column, and a @transient field has none - take one of the two off",
                            entity.getIdentity().getDomainId(),
                            entity.getIdentity().getName(),
                            f.getName(),
                            word));
                }
            }
        }
    }

    /** A list of value objects the entity's DTO has nothing of: said, for a request that sends it is answered all the same. */
    static void prepareValueLists(ECoreModel model) {
        if (model.getEntityModels() == null || model.getDataTransferModels() == null) return;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            String name = entity.getIdentity().getName();
            io.elasticore.base.model.dto.DataTransfer dto =
                    model.getDataTransferModels().findByName(name + "DTO");
            if (dto == null || entity.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            for (Field f : fieldsOf(entity)) {
                if (f.getTypeInfo() == null || !f.getTypeInfo().isList()) continue;
                Entity value = SortablePaths.entityNamed(f.getTypeInfo().getCoreItemType(), model);
                if (value == null || !value.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
                // Named by its @dtype, or taken out in so many words (spots: --).
                if (f.hasAnnotation("dtype")
                        || (declaredBy(dto, f) && !dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.AUTOGENERATED)))
                    continue;
                String item = value.getIdentity().getName();
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s: a list of value objects is in no DTO by itself, so no answer shows it and no request writes"
                                + " it - give %s a @dto and the field @dtype(List<%sDTO>), or take it out of the DTO: %sDTO,"
                                + " %s: --",
                        entity.getIdentity().getDomainId(), name, f.getName(), item, item, name, f.getName()));
            }
        }
    }

    /** Whether the DTO's own body declares the field (the fields it carried in from its entity are not). */
    private static boolean declaredBy(io.elasticore.base.model.dto.DataTransfer dto, Field f) {
        for (int i = 0; dto.getItems() != null && i < dto.getItems().size(); i++) {
            if (f.getName().equals(dto.getItems().get(i).getName())) return true;
        }
        return false;
    }

    /**
     * An encrypted field of a value object, or of an aggregate's member, that has no blind index to be searched by: its
     * search DTO has none of it.
     */
    private static boolean encryptedWithoutIndex(Field f, Entity entity, ECoreModel model) {
        if (entity == null || !f.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.ENCRYPT))
            return false;
        if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) return true;
        String index = io.elasticore.base.model.pub.rules.base.EncryptRules.indexName(f.getName());
        return aggregateOf(entity.getIdentity().getName(), model) != null
                && entity.getAllFieldListMap().get(index) == null;
    }

    /**
     * A row or a value object a declared search DTO took over from an @dto entity, whose fields the loader marks as
     * searched (autosearch): only JPA compares a row with a row, so another store's search DTO has no such property, as
     * it has none without the @dto. One the model marks or declares itself is kept, and refused where the store cannot
     * compare it.
     */
    private static boolean comparedByJpaAlone(
            Field f, io.elasticore.base.model.dto.DataTransfer dto, ECoreModel model) {
        return valueListsInDto
                && f.hasAnnotation(EntityAnnotation.AUTOSEARCH)
                && !dto.getMetaInfo().hasMetaAnnotation(EntityAnnotation.AUTOGENERATED)
                && !declaredBy(dto, f)
                && io.elasticore.base.model.pub.rules.RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa"))
                        != io.elasticore.base.model.pub.rules.RulesConfig.Persistence.JPA;
    }

    /**
     * A search field of a search DTO that reads an encrypted column as text: words over the entity's own field or its
     * blind index, and @ref(a.b) or words through a relation.
     */
    private static void encryptedPathsChecked(
            Field f, String domainId, String dtoName, Entity entity, ECoreModel model) {
        java.util.List<String> paths = new java.util.ArrayList<String>();
        String ref = f.getAnnotationValue("ref");
        if (ref != null) paths.add(ref);
        String search = f.getAnnotationValue("search", "s", "srch", "filter", "searchable");
        if (search != null && search.trim().regionMatches(true, 0, "words:", 0, 6)) {
            for (String p : search.trim().substring(6).split(",", -1)) {
                paths.add(p.trim());
                Object own = entity == null ? null : entity.getAllFieldListMap().get(p.trim());
                if (!(own instanceof Field)
                        || !((Field) own)
                                .hasAnnotation(
                                        io.elasticore.base.model.pub.rules.base.EncryptRules.ENCRYPT,
                                        io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_OF)) continue;
                io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                        "[%s] %s.%s: @search(words:...) looks in %s, which is encrypted - a word is a part of the text,"
                                + " and an encrypted column is found by equality only; leave it out of the words, and"
                                + " search it by its own @search(eq)",
                        domainId, dtoName, f.getName(), p.trim()));
            }
        }
        for (String path : paths) {
            String encrypted = encryptedOnPath(entity, path, model);
            if (encrypted == null) continue;
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[%s] %s.%s: the search through %s reaches %s, which is encrypted - a search through a relation"
                            + " compares the column, whose text differs each time, and finds nothing; search %s by"
                            + " its own @search(eq), on its entity",
                    domainId, dtoName, f.getName(), path, encrypted, encrypted));
        }
    }

    /** A string field kept as a long text: text, longtext or clob. */
    private static boolean longText(Field f) {
        return f.getTypeInfo() != null
                && f.getTypeInfo().getBaseFieldType() == io.elasticore.base.model.entity.BaseFieldType.STRING
                && (f.hasAnnotation("text") || f.hasAnnotation("longtext") || f.hasAnnotation("lob"));
    }

    /**
     * The domain's {@code @count(Comment.post[, status == PUBLISHED and ...])} fields, by the entity whose rows they
     * count (issue 179). A misuse stops the build.
     */
    static java.util.Map<String, java.util.List<io.elasticore.base.model.pub.rules.EntitySpec.CountRef>> countsOf(
            ECoreModel model) {
        java.util.Map<String, java.util.List<io.elasticore.base.model.pub.rules.EntitySpec.CountRef>> out =
                new java.util.LinkedHashMap<
                        String, java.util.List<io.elasticore.base.model.pub.rules.EntitySpec.CountRef>>();
        if (model.getEntityModels() == null) return out;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity counter = all.get(i);
            if (counter.getMetaInfo().hasMetaAnnotation("abstract")
                    || counter.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            String name = counter.getIdentity().getName();
            for (Field f : fieldsOf(counter)) {
                if (!f.hasAnnotation("count")) continue;
                String declared = f.getAnnotationValue("count");
                String at = String.format(
                        "[%s] %s.%s @count(%s)",
                        counter.getIdentity().getDomainId(), name, f.getName(), declared == null ? "" : declared);
                if (declared == null || declared.trim().isEmpty()) {
                    // A condition with a single "=" reads as key=value pairs and loses the rest: say "==".
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": say what it counts, as"
                            + " @count(Comment.post) or @count(Comment.post, status == PUBLISHED) - a condition"
                            + " compares with ==, not =");
                    continue;
                }
                String type = f.getTypeInfo().getDefaultTypeName();
                if (f.getTypeInfo().isList()
                        || type == null
                        || !java.util.Arrays.asList(
                                        "long", "Long", "int", "Integer", "java.lang.Long", "java.lang.Integer")
                                .contains(type.trim())) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": a count is a long or an int");
                    continue;
                }
                int comma = declared.indexOf(',');
                String path = (comma < 0 ? declared : declared.substring(0, comma)).trim();
                String condition =
                        comma < 0 ? "" : declared.substring(comma + 1).trim();
                int dot = path.indexOf('.');
                Entity counted = dot < 0
                        ? null
                        : model.getEntityModels()
                                .findByName(path.substring(0, dot).trim());
                Field ref = counted == null
                        ? null
                        : (Field) counted.getAllFieldListMap()
                                .get(path.substring(dot + 1).trim());
                if (ref == null
                        || ref.getTypeInfo().isList()
                        || !name.equals(ref.getTypeInfo().getDefaultTypeName())) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": " + path + " is no reference of an"
                            + " entity of the domain to " + name + " - name it as Comment.post");
                    continue;
                }
                Field pk = null;
                for (Field g : fieldsOf(counter)) {
                    if (g.isPrimaryKey() || g.hasAnnotation("pk") || g.hasAnnotation("id")) {
                        if (pk != null) {
                            pk = null;
                            break;
                        }
                        pk = g;
                    }
                }
                if (pk == null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": " + name + " has no single key");
                    continue;
                }
                StringBuilder where = new StringBuilder();
                String problem = countCondition(model, counted, condition, where);
                if (problem != null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": " + problem);
                    continue;
                }
                String countedName = counted.getIdentity().getName();
                // Written by its root, or by a cascade of another row: not through its own service, so not counted.
                String carrier = cascadedInto(model, countedName);
                if (declaredMember(countedName, model) != null || carrier != null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(at + ": " + countedName + " is written "
                            + (carrier != null ? "by a cascade of " + carrier : "by its aggregate's root")
                            + ", not by a service of its own - count it with @compute(sum(...)) on the row that holds"
                            + " it, or point to it from a root");
                    continue;
                }
                for (Field g : fieldsOf(counted)) {
                    // A deleted row (@deleted) is not counted.
                    if (g.hasAnnotation(io.elasticore.base.model.pub.rules.base.SoftDelete.DELETED)) {
                        where.append(" and c.").append(g.getName()).append(" is null");
                    }
                }
                String joinBy = ref.getAnnotationValue("joinby");
                boolean byId = joinBy != null && !joinBy.trim().isEmpty() && joinBy.indexOf(',') < 0;
                String pointer = byId ? joinBy.trim() : ref.getName() + "." + pk.getName();
                String jpql = String.format(
                        "update %s x set x.%s = (select count(c) from %s c where c.%s = x.%s%s) where x.%s = :id",
                        name, f.getName(), countedName, pointer, pk.getName(), where, pk.getName());
                if (!out.containsKey(countedName)) {
                    out.put(
                            countedName,
                            new java.util.ArrayList<io.elasticore.base.model.pub.rules.EntitySpec.CountRef>());
                }
                out.get(countedName)
                        .add(new io.elasticore.base.model.pub.rules.EntitySpec.CountRef(
                                jpql,
                                String.format("select x from %s x where x.%s = :id", name, pk.getName()),
                                byId ? joinBy.trim() : null,
                                ref.getName(),
                                pk.getName(),
                                name + "." + f.getName()));
            }
        }
        return out;
    }

    /** "status == PUBLISHED and hidden == false" as JPQL over c; null when it reads, else what is wrong. */
    private static String countCondition(ECoreModel model, Entity counted, String condition, StringBuilder where) {
        if (condition.isEmpty()) return null;
        for (String part : condition.split("(?i)\\s+and\\s+", -1)) {
            String[] sides = part.trim().split("\\s*==\\s*", -1);
            if (sides.length != 2) return "\"" + part.trim() + "\" is not field == value";
            String field = sides[0].trim();
            String value = sides[1].trim();
            Field g = (Field) counted.getAllFieldListMap().get(field);
            if (g == null) return counted.getIdentity().getName() + " has no field " + field;
            String type = g.getTypeInfo().getDefaultTypeName();
            String kind = type == null ? "" : type.trim().toLowerCase(java.util.Locale.ROOT);
            boolean isBoolean = kind.equals("boolean") || kind.equals("java.lang.boolean");
            boolean isNumber = java.util.Arrays.asList(
                            "int",
                            "integer",
                            "long",
                            "short",
                            "byte",
                            "double",
                            "float",
                            "bigdecimal",
                            "java.lang.integer",
                            "java.lang.long",
                            "java.math.bigdecimal")
                    .contains(kind);
            boolean isText = g.getTypeInfo().isStringType();
            String literal;
            io.elasticore.base.model.enums.EnumModel en =
                    model.getEnumModels() == null ? null : model.getEnumModels().findByName(type);
            if (en != null) {
                if (en.getEnumConstantItems() == null
                        || en.getEnumConstantItems().findByName(value) == null) {
                    return type + " has no " + value;
                }
                String pkg = model.getNamespace("enumeration");
                if (pkg == null || pkg.isEmpty()) pkg = model.getNamespace("entity");
                literal = pkg + "." + type + "." + value;
            } else if (isBoolean && (value.equals("true") || value.equals("false"))) {
                literal = value;
            } else if (isNumber && value.matches("-?\\d+(\\.\\d+)?")) {
                literal = value;
            } else if (isText
                    && value.startsWith("'")
                    && value.endsWith("'")
                    && value.length() >= 2
                    && value.indexOf('"') < 0
                    && value.indexOf('\\') < 0) {
                literal = value;
            } else {
                return value + " is not a value of " + field + " (" + type + "): "
                        + (isBoolean
                                ? "true or false"
                                : isNumber ? "a number" : isText ? "'text'" : "no condition reads it");
            }
            where.append(" and c.").append(field).append(" = ").append(literal);
        }
        return null;
    }

    /** The entity whose collection of these rows cascades (writes them with itself), or null. */
    private static String cascadedInto(ECoreModel model, String name) {
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            for (Field g : fieldsOf(all.get(i))) {
                String item = g.getTypeInfo().isList()
                        ? g.getTypeInfo().getCoreItemType()
                        : g.getTypeInfo().getDefaultTypeName();
                if (!name.equals(item)) continue;
                if (cascades(g)) return all.get(i).getIdentity().getName();
            }
        }
        return null;
    }

    /** Whether the relation is saved with its holder: marked cascade, or by the relation itself (cascade, orphanRemoval). */
    static boolean cascades(Field g) {
        String said = property(g, "onetomany", "cascade")
                + property(g, "onetoone", "cascade")
                + property(g, "manytoone", "cascade");
        boolean orphans = "true".equalsIgnoreCase(property(g, "onetomany", "orphanRemoval"))
                || "true".equalsIgnoreCase(property(g, "onetoone", "orphanRemoval"));
        return g.hasAnnotation("cascade") || orphans || !said.trim().isEmpty();
    }

    /** A reference to another aggregate that its {@code @cascade} keeps an object: the entity asks for its row too. */
    private static boolean cascadesToNoRow(Entity holder, Field f, ECoreModel model) {
        io.elasticore.base.model.pub.rules.ValueReference reference =
                CascadeToOne.unread(f) ? ValueReferences.ofRow(f, model) : null;
        if (reference == null) return false;
        String name = holder.getIdentity().getName();
        // A member's way back is the root being saved.
        return !CascadeToOne.member(name, reference.simpleType(), model)
                && !reference.simpleType().equals(aggregateOf(name, model));
    }

    static String property(Field f, String annotation, String name) {
        io.elasticore.base.model.core.Annotation a = f.getAnnotation(annotation);
        String value = a == null || a.getProperties() == null
                ? null
                : a.getProperties().getProperty(name);
        return value == null ? "" : value;
    }

    private static boolean deletesSoftly(Entity entity) {
        for (Field g : fieldsOf(entity)) {
            if (g.hasAnnotation(io.elasticore.base.model.pub.rules.base.SoftDelete.DELETED)) return true;
        }
        return false;
    }

    /**
     * Tells a spec which entities name rows of other aggregates by identity
     * (an @idof field, written by the id-reference rewrite) - directly, in a value
     * object, or through a collection of members of their own aggregate that do.
     */
    static void registerReferencing(EntitySpec spec, ECoreModel model) {
        for (String name : facts(model).referencing) spec.knownReferencing(name);
        for (String name : facts(model).namingFiltered) spec.knownNamingFiltered(name);
        Entity entity = model.getEntityModels().findByName(spec.getName());
        if (entity == null) return;
        for (Field f : fieldsOf(entity)) {
            spec.valueReferences(f.getName(), ValueReferences.of(f, model));
            spec.rowReference(f.getName(), ValueReferences.ofRow(f, model));
        }
    }

    /**
     * The references of the domain's classes, Loan.card, that the DSL requires and whose class leaves NOT NULL to the field
     * of the key (HiddenReference). The schema is read off the classes, and which of two fields of one column it meets first
     * says nothing of the column.
     */
    static java.util.Set<String> requiredByTheirKeys(ECoreModel model, java.util.Set<String> optionalValues) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        if (model.getEntityModels() == null) return out;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            boolean any = false;
            for (Field f : fieldsOf(entity)) any |= namesFiltered(f, model);
            if (!any) continue;
            EntitySpec e = fromEntity(entity, model, model.getInternalDomainName());
            knownOptionalEmbeddables(e, optionalValues);
            if (e.isOptionalValue()) continue;
            for (io.elasticore.base.model.pub.rules.FieldSpec f : e.allFields()) {
                if (f.required() && io.elasticore.base.model.pub.rules.base.HiddenReference.isSaidByItsKey(e, f)) {
                    out.add(e.getName() + "." + f.name());
                    // And in the generated half of a root that is split.
                    out.add(e.getName() + "Base." + f.name());
                }
            }
        }
        return out;
    }

    /** Tells the spec which of the entities it refers to have a row filter, and whether it has one itself. */
    private static void registerFiltered(EntitySpec spec, Entity entity, ECoreModel model) {
        String own = entity.getIdentity().getName();
        if (filtered(own, model)) spec.knownFiltered(own);
        for (Field f : fieldsOf(entity)) {
            if (namesFiltered(f, model)) spec.knownFiltered(f.getTypeInfo().getCoreItemType());
            Entity value = valueOf(f, name -> SortablePaths.entityNamed(name, model));
            if (value == null) continue;
            for (io.elasticore.base.model.pub.rules.ValuePart part : io.elasticore.base.model.pub.rules.ValuePart.of(
                    value, name -> SortablePaths.entityNamed(name, model))) {
                if (namesFiltered(part.field, model)) {
                    spec.knownFiltered(part.field.getTypeInfo().getCoreItemType());
                }
            }
        }
    }

    /** The value object the field holds, one or a list of them; null for any other field. */
    private static Entity valueOf(Field f, java.util.function.Function<String, Entity> entities) {
        if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType()) return null;
        Entity value = entities.apply(f.getTypeInfo().getCoreItemType());
        return value != null && value.getMetaInfo().hasMetaAnnotation("embeddable") ? value : null;
    }

    /** Whether the field is a to-one reference to an entity with a row filter that Hibernate applies: over JPA. */
    static boolean namesFiltered(Field f, ECoreModel model) {
        return f.getTypeInfo() != null
                && !f.getTypeInfo().isList()
                && !f.getTypeInfo().isBaseType()
                && filtered(f.getTypeInfo().getCoreItemType(), model);
    }

    /** Whether a value object in the field names a row that may be hidden, or one by a field of the value's own. */
    private static boolean valueLetsStoredPass(Field f, ECoreModel model) {
        for (io.elasticore.base.model.pub.rules.ValueReference reference : ValueReferences.of(f, model)) {
            if (reference.joined() || filtered(reference.simpleType(), model)) return true;
        }
        return false;
    }

    private static boolean overJpa(ECoreModel model) {
        return RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa")) == RulesConfig.Persistence.JPA;
    }

    private static boolean filtered(String type, ECoreModel model) {
        if (type == null) return false;
        ECoreModel its = model.getEntityModels().findByName(type) == null ? modelOf(type) : model;
        if (its == null || !overJpa(its)) return false;
        Entity root = its.getEntityModels().findByName(type);
        for (Entity above : above(root, its)) {
            if (!io.elasticore.base.model.pub.rules.EntityTable.isFrame(above)) root = above;
        }
        return ClassLines.of(root, above(root, its)).filter() != null;
    }

    /**
     * What the model-wide registrations find, worked out once per model:
     * every entity's spec asks the same question of the same model, and a
     * fixed point over all entities for each of them grew with the cube.
     */
    private static final class ModelFacts {
        final java.util.Set<String> referencing;
        final java.util.Set<String> namingFiltered;
        final java.util.Set<String> optionalEmbeddables;
        final java.util.Set<String> inSeveralPlaces;
        final java.util.Set<String> inAHistory;

        ModelFacts(
                java.util.Set<String> referencing,
                java.util.Set<String> namingFiltered,
                java.util.Set<String> optionalEmbeddables,
                java.util.Set<String> inSeveralPlaces,
                java.util.Set<String> inAHistory) {
            this.referencing = referencing;
            this.namingFiltered = namingFiltered;
            this.optionalEmbeddables = optionalEmbeddables;
            this.inSeveralPlaces = inSeveralPlaces;
            this.inAHistory = inAHistory;
        }
    }

    private static ECoreModel factsModel;
    private static int factsFingerprint;
    private static ModelFacts modelFacts;

    /**
     * Cached per model and per its shape - the id-reference rewrite adds fields
     * to the same model object, and facts taken before it would be stale.
     */
    private static synchronized ModelFacts facts(ECoreModel model) {
        int fingerprint = fingerprint(model);
        if (model != factsModel || fingerprint != factsFingerprint || modelFacts == null) {
            modelFacts = new ModelFacts(
                    referencing(model, false),
                    referencing(model, true),
                    optionalEmbeddables(model),
                    inSeveralPlaces(java.util.Collections.singletonList(model)),
                    inAHistory(java.util.Collections.singletonList(model)));
            factsModel = model;
            factsFingerprint = fingerprint;
        }
        return modelFacts;
    }

    private static int fingerprint(ECoreModel model) {
        if (model.getEntityModels() == null) return 0;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        int fields = all.size();
        for (int i = 0; i < all.size(); i++) fields = 31 * fields + fieldsOf(all.get(i)).size();
        return fields;
    }

    /**
     * @signin entities of the application the model's controllers belong to,
     * said by the runner before each model; -1 when not said.
     */
    private static int applicationSignIns = -1;

    /** The application's other @login + @password entities, said with it; null when not said. */
    private static java.util.List<String> applicationOtherLogins;

    static void applicationSignIns(int count, java.util.List<String> otherLogins) {
        applicationSignIns = count;
        applicationOtherLogins = otherLogins;
        applicationRoles = null;
        applicationRolesSaid = false;
    }

    /** The application's role enum, said with its sign-ins: its name, then its constants; null when none. */
    private static java.util.List<String> applicationRoles;

    private static boolean applicationRolesSaid;

    static void applicationRoles(java.util.List<String> roles) {
        applicationRoles = roles;
        applicationRolesSaid = true;
    }

    /** What a spec is told: the application's role enum when the runner said it, this model's otherwise. */
    private static java.util.List<String> rolesFor(ECoreModel model) {
        if (applicationRolesSaid) return applicationRoles;
        return roleEnumOf(java.util.Collections.singletonList(model));
    }

    /**
     * The role enum of the one entity of these models that says @signin: its
     * name, then its constants - the role names @access may use (issue 269).
     * The role field is the one marked @role, else the one named role, and
     * only an administrator writes it (@access(admin)), as the sign-in reads
     * it. Null when there is no such entity, more than one, or its role is no
     * enum of the model (a string, say): there is nothing to check a name by.
     */
    static java.util.List<String> roleEnumOf(java.util.List<ECoreModel> models) {
        Entity signIn = null;
        ECoreModel holder = null;
        for (ECoreModel model : models) {
            if (model.getEntityModels() == null) continue;
            ModelComponentItems<Entity> all = model.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                if (!all.get(i).getMetaInfo().hasMetaAnnotation("signin")) continue;
                if (signIn != null) return null;
                signIn = all.get(i);
                holder = model;
            }
        }
        if (signIn == null) return null;
        Field role = null;
        for (Field f : fieldsOf(signIn)) {
            if (role == null && f.hasAnnotation("role")) role = f;
        }
        for (Field f : fieldsOf(signIn)) {
            if (role == null && "role".equals(f.getName())) role = f;
        }
        if (role == null
                || role.getTypeInfo() == null
                || role.getTypeInfo().isList()
                || !"admin"
                        .equalsIgnoreCase(String.valueOf(role.getAnnotationValue("access"))
                                .trim())) return null;
        String type = role.getTypeInfo().getDefaultTypeName();
        if (type == null) return null;
        type = type.substring(type.lastIndexOf('.') + 1);
        io.elasticore.base.model.enums.EnumModel em =
                holder.getEnumModels() == null ? null : holder.getEnumModels().findByName(type);
        if (em == null) {
            try {
                io.elasticore.base.ECoreModelContext ctx =
                        io.elasticore.base.model.core.BaseECoreModelContext.getContext();
                em = ctx == null ? null : ctx.findModelComponent(type, io.elasticore.base.model.enums.EnumModel.class);
            } catch (Throwable t) {
                em = null;
            }
        }
        if (em == null || em.getEnumConstantItems() == null) return null;
        java.util.List<String> out = new java.util.ArrayList<String>();
        out.add(em.getIdentity().getName());
        for (io.elasticore.base.model.enums.EnumConstant c :
                em.getEnumConstantItems().getItemList()) {
            out.add(c.getIdentity().getName());
        }
        return out;
    }

    /** What a spec is told: the application's count when the runner said it, this model's otherwise. */
    private static int signInsFor(ECoreModel model) {
        return applicationSignIns >= 0 ? applicationSignIns : signInEntities(model).size();
    }

    private static java.util.List<String> otherLoginsFor(ECoreModel model) {
        return applicationOtherLogins != null ? applicationOtherLogins : otherLoginEntities(model);
    }

    /** The entities of this model that say @signin - counted from the meta lines, nothing else worked out. */
    static java.util.List<String> signInEntities(ECoreModel model) {
        java.util.List<String> names = new java.util.ArrayList<String>();
        if (model.getEntityModels() == null) return names;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).getMetaInfo().hasMetaAnnotation("signin")) names.add(all.get(i).getIdentity().getName());
        }
        return names;
    }

    /**
     * The entities of this model with a @login and one @password that do not
     * say @signin - they sign in some other way, and the generated sign-in's
     * session key could be read as theirs.
     */
    static java.util.List<String> otherLoginEntities(ECoreModel model) {
        java.util.List<String> names = new java.util.ArrayList<String>();
        if (model.getEntityModels() == null) return names;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            if (entity.getMetaInfo().hasMetaAnnotation("signin", "readonly", "abstract")) continue;
            boolean login = false;
            int passwords = 0;
            for (Field f : fieldsOf(entity)) {
                if (f.hasAnnotation("login")) login = true;
                if (f.hasAnnotation("password")) passwords++;
            }
            if (login && passwords == 1) names.add(entity.getIdentity().getName());
        }
        return names;
    }

    /**
     * With filtered, those alone that let a row pass they are stored with, themselves or through a member: they name rows of
     * an entity with a row filter, or any by a field of their own (@joinBy).
     */
    private static java.util.Set<String> referencing(ECoreModel model, boolean filtered) {
        java.util.Set<String> referencing = new java.util.HashSet<String>();
        if (model.getEntityModels() == null) return referencing;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        java.util.List<Entity> entities = new java.util.ArrayList<Entity>();
        for (int i = 0; i < all.size(); i++) entities.add(all.get(i));
        java.util.Map<String, String> roots = new java.util.HashMap<String, String>();
        for (Entity candidate : entities) {
            String name = candidate.getIdentity().getName();
            String root = aggregateOfModel(name, model);
            roots.put(name, root == null ? name : root);
        }
        for (Entity candidate : entities) {
            if (candidate.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            for (Field f : fieldsOf(candidate)) {
                boolean joined = f.hasAnnotation("joinkey");
                if (filtered
                        ? (joined && overJpa(model))
                                || (f.hasAnnotation("idref") && namesFiltered(f, model))
                                || valueLetsStoredPass(f, model)
                                || (namesFiltered(f, model) && cascadesToNoRow(candidate, f, model))
                        : joined
                                || f.hasAnnotation("idof")
                                || !ValueReferences.of(f, model).isEmpty()
                                || cascadesToNoRow(candidate, f, model)) {
                    referencing.add(candidate.getIdentity().getName());
                    break;
                }
            }
        }
        // A root whose lines name items checks them too: until nothing changes.
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Entity candidate : entities) {
                String name = candidate.getIdentity().getName();
                if (referencing.contains(name)) continue;
                String root = roots.get(name);
                for (Field f : fieldsOf(candidate)) {
                    if (f.getTypeInfo() == null || !f.getTypeInfo().isList()) continue;
                    String member = f.getTypeInfo().getCoreItemType();
                    if (member == null || !referencing.contains(member)) continue;
                    if (!root.equals(roots.get(member)) && !f.hasAnnotation("cascade")) continue;
                    referencing.add(name);
                    grew = true;
                    break;
                }
            }
        }
        return referencing;
    }

    /**
     * Tells a spec which value types (@embeddable) an entity embeds without
     * requiring them - an order's optional delivery address. Their columns
     * live in that entity's table, so a field the value requires when it is
     * there cannot be NOT NULL in the database.
     */
    static void registerOptionalEmbeddables(EntitySpec spec, ECoreModel model) {
        for (String name : facts(model).optionalEmbeddables) spec.knownOptionalEmbeddable(name);
        knownInSeveralPlaces(spec, facts(model).inSeveralPlaces);
        knownInAHistory(spec, facts(model).inAHistory);
    }

    /**
     * The value objects an @audited entity holds, with the classes they extend, over every model of the run: Envers keeps
     * each field of theirs, whatever their own class says.
     */
    public static java.util.Set<String> inAHistory(java.util.List<ECoreModel> models) {
        java.util.Map<String, Entity> all = new java.util.HashMap<String, Entity>();
        for (Entity e : entitiesOf(models)) all.put(e.getIdentity().getName(), e);
        java.util.Set<String> out = new java.util.HashSet<String>();
        for (Entity e : all.values()) {
            boolean audited = false;
            java.util.Set<String> seen = new java.util.HashSet<String>();
            for (Entity x = e;
                    x != null && seen.add(x.getIdentity().getName());
                    x = all.get(String.valueOf(extendOf(x))))
                audited |= x.getMetaInfo().hasMetaAnnotation("audited");
            if (!audited) continue;
            for (Field f : fieldsOf(e)) {
                Entity value = valueOf(f, all::get);
                if (value == null) continue;
                for (io.elasticore.base.model.pub.rules.ValuePart part :
                        io.elasticore.base.model.pub.rules.ValuePart.of(value, all::get)) out.add(part.declaredBy);
            }
        }
        return out;
    }

    public static void knownInAHistory(EntitySpec spec, java.util.Set<String> names) {
        for (String name : names) spec.knownInAHistory(name);
    }

    /**
     * The classes without a table that are in more than one place, over every model of the run: a value object two entities
     * embed or one embeds twice, an @abstract class two extend, entities and value objects alike. What such a class names -
     * a table for a list - is one for them all.
     */
    public static java.util.Set<String> inSeveralPlaces(java.util.List<ECoreModel> models) {
        java.util.Map<String, Entity> all = new java.util.HashMap<String, Entity>();
        for (Entity e : entitiesOf(models)) all.put(e.getIdentity().getName(), e);
        java.util.Set<String> once = new java.util.HashSet<String>();
        java.util.Set<String> several = new java.util.HashSet<String>();
        for (Entity e : all.values()) {
            if (withoutTable(e)) continue;
            java.util.Set<String> above = new java.util.HashSet<String>();
            above.add(e.getIdentity().getName());
            for (Field f : ownFieldsOf(e)) placed(f, all, above, once, several);
            placedAbove(e, all, above, once, several);
        }
        return several;
    }

    /** Counts the classes without a table above the one given, and the values each of them holds. */
    private static void placedAbove(
            Entity of,
            java.util.Map<String, Entity> all,
            java.util.Set<String> around,
            java.util.Set<String> once,
            java.util.Set<String> several) {
        Entity x = all.get(String.valueOf(extendOf(of)));
        while (x != null && withoutTable(x) && around.add(x.getIdentity().getName())) {
            if (!once.add(x.getIdentity().getName()))
                several.add(x.getIdentity().getName());
            for (Field f : ownFieldsOf(x)) placed(f, all, around, once, several);
            x = all.get(String.valueOf(extendOf(x)));
        }
    }

    /** The fields the class declares itself, without those it takes over from the class above. */
    private static java.util.List<Field> ownFieldsOf(Entity entity) {
        java.util.List<Field> own = new java.util.ArrayList<Field>();
        ModelComponentItems<Field> items = entity.getItems();
        for (int i = 0; items != null && i < items.size(); i++) own.add(items.get(i));
        return own;
    }

    private static boolean withoutTable(Entity e) {
        return e.getMetaInfo().hasMetaAnnotation("embeddable") || isFrame(e);
    }

    /** Counts the value object the field holds, those it extends and those inside it; {@code around}: those it is in. */
    private static void placed(
            Field f,
            java.util.Map<String, Entity> all,
            java.util.Set<String> around,
            java.util.Set<String> once,
            java.util.Set<String> several) {
        if (f.getTypeInfo() == null || f.getTypeInfo().isList() || f.hasAnnotation("transient")) return;
        java.util.Set<String> inside = new java.util.HashSet<String>(around);
        Entity value = all.get(f.getTypeInfo().getBaseTypeName());
        if (value == null
                || !value.getMetaInfo().hasMetaAnnotation("embeddable")
                || !inside.add(value.getIdentity().getName())) return;
        if (!once.add(value.getIdentity().getName()))
            several.add(value.getIdentity().getName());
        for (Field part : ownFieldsOf(value)) placed(part, all, inside, once, several);
        placedAbove(value, all, inside, once, several);
    }

    public static void knownInSeveralPlaces(EntitySpec spec, java.util.Set<String> names) {
        for (String name : names) spec.knownInSeveralPlaces(name);
    }

    /**
     * The same over every model of the run: a value type declared in one
     * domain is embedded in another, and its columns are written on its own
     * class, which the domain declaring it generates. Worked out once for each
     * domain (the id-reference rewrite does not touch embedded values) and handed
     * to each spec with {@link #knownOptionalEmbeddables}. A name means the value
     * type of the domain that writes it, and another domain's where it has none.
     */
    private static java.util.List<Entity> entitiesOf(java.util.List<ECoreModel> models) {
        java.util.List<Entity> entities = new java.util.ArrayList<Entity>();
        for (ECoreModel model : models) {
            if (model == null || model.getEntityModels() == null) continue;
            ModelComponentItems<Entity> all = model.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) entities.add(all.get(i));
        }
        return entities;
    }

    public static java.util.Set<String> optionalEmbeddables(java.util.List<ECoreModel> models, ECoreModel own) {
        java.util.List<Entity> entities = new java.util.ArrayList<Entity>();
        java.util.IdentityHashMap<Entity, java.util.Map<String, Entity>> meant =
                new java.util.IdentityHashMap<Entity, java.util.Map<String, Entity>>();
        for (ECoreModel model : models) {
            if (model == null || model.getEntityModels() == null) continue;
            java.util.Map<String, Entity> values = valueTypes(models, model);
            ModelComponentItems<Entity> all = model.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                entities.add(all.get(i));
                meant.put(all.get(i), values);
            }
        }
        java.util.Set<Entity> optional = optionalAmong(entities, meant);
        java.util.Set<String> names = new java.util.HashSet<String>();
        for (java.util.Map.Entry<String, Entity> e : valueTypes(models, own).entrySet()) {
            if (optional.contains(e.getValue())) names.add(e.getKey());
        }
        return names;
    }

    /** What the name of a value type means in a domain: its own of that name, else the first other domain's. */
    private static java.util.Map<String, Entity> valueTypes(java.util.List<ECoreModel> models, ECoreModel own) {
        java.util.List<ECoreModel> ownFirst = new java.util.ArrayList<ECoreModel>();
        ownFirst.add(own);
        ownFirst.addAll(models);
        java.util.Map<String, Entity> out = new java.util.HashMap<String, Entity>();
        for (ECoreModel model : ownFirst) {
            if (model == null || model.getEntityModels() == null) continue;
            ModelComponentItems<Entity> all = model.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).getMetaInfo().hasMetaAnnotation("embeddable") && !meansAnother(own, model, all.get(i)))
                    out.putIfAbsent(all.get(i).getIdentity().getName(), all.get(i));
            }
        }
        return out;
    }

    /** Tells a spec which value types the run embeds without requiring them. */
    public static void knownOptionalEmbeddables(EntitySpec spec, java.util.Set<String> names) {
        if (names == null) return;
        for (String name : names) spec.knownOptionalEmbeddable(name);
    }

    private static java.util.Set<String> optionalEmbeddables(ECoreModel model) {
        return optionalEmbeddables(java.util.Collections.singletonList(model), model);
    }

    /**
     * An embedding is required only when the field says so - "!", @required
     * or @nn, the words FieldSpec.required reads. A value inside a value
     * embedded optionally is optional too, required inside it or not: when the
     * outer one is absent, so are the inner one's columns. So is a value the
     * optional one extends: its fields are columns of the same value.
     */
    private static java.util.Set<Entity> optionalAmong(
            java.util.List<Entity> entities, java.util.IdentityHashMap<Entity, java.util.Map<String, Entity>> meant) {
        java.util.Set<Entity> optional =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Entity, Boolean>());
        for (Entity candidate : entities) {
            for (Field f : fieldsOf(candidate)) {
                Entity type = embeddedType(f, meant.get(candidate));
                if (type != null && !requiredField(f)) optional.add(type);
            }
        }
        boolean grew = !optional.isEmpty();
        while (grew) {
            grew = false;
            for (Entity outer : new java.util.ArrayList<Entity>(optional)) {
                for (Field f : fieldsOf(outer)) {
                    Entity type = embeddedType(f, meant.get(outer));
                    if (type != null && optional.add(type)) grew = true;
                }
                Entity parent = meant.get(outer).get(extendOf(outer));
                if (parent != null && optional.add(parent)) grew = true;
            }
        }
        return optional;
    }

    /** The value type a single field embeds, or null. */
    private static Entity embeddedType(Field f, java.util.Map<String, Entity> embeddables) {
        if (f.getTypeInfo() == null || f.getTypeInfo().isList()) return null;
        return embeddables.get(f.getTypeInfo().getBaseTypeName());
    }

    private static boolean requiredField(Field f) {
        return f.hasAnnotation("notnull") || f.hasAnnotation("required") || f.hasAnnotation("nn");
    }

    /**
     * An @extend parent declared in another domain: whether its class checks
     * references (and so has requireReferences, which the child inherits) is a
     * fact of that domain's model, not of this one - registerReferencing
     * holds only this model's entities.
     */
    public static void registerParentReferencing(EntitySpec spec, ECoreModel model, java.util.List<ECoreModel> models) {
        String parent = spec.rowsAbove();
        if (parent == null) return;
        if (model.getEntityModels() != null && model.getEntityModels().findByName(parent) != null) return;
        for (ECoreModel other : models) {
            if (other == null || other == model || other.getEntityModels() == null) continue;
            Entity theirs = other.getEntityModels().findByName(parent);
            if (theirs == null || meansAnother(model, other, theirs)) continue;
            if (referencing(other, false).contains(parent)) spec.knownReferencing(parent);
            return;
        }
    }

    private static Field relationOf(Entity entity, String name) {
        io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
        return fields.get(name);
    }

    /** Every field of an entity, inherited and derived ones included. */
    static java.util.Collection<Field> fieldsOf(Entity entity) {
        io.elasticore.base.model.core.ListMap<String, Field> fields = entity.getAllFieldListMap();
        return fields == null ? java.util.Collections.<Field>emptyList() : fields.values();
    }

    /** Each key=value parameter of a meta annotation, value as the loader read it (quotes off). */
    private static void metaPropertiesOf(EntitySpec spec, String name, io.elasticore.base.model.core.Annotation a) {
        java.util.Properties p = a.getProperties();
        if (p == null) return;
        for (String key : new java.util.TreeSet<String>(p.stringPropertyNames())) {
            spec.metaProperty(name, key, p.getProperty(key));
        }
    }

    /** An annotation's key=value pairs as written, joined: "read=public, ship=admin"; null when it has none. */
    public static String keyValues(io.elasticore.base.model.core.Annotation a) {
        java.util.Properties p = a.getProperties();
        if (p == null || p.isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        for (String key : new java.util.TreeSet<String>(p.stringPropertyNames())) {
            if (out.length() > 0) out.append(", ");
            out.append(key).append('=').append(p.getProperty(key));
        }
        return out.toString();
    }

    /**
     * Whether a search DTO lists what its sort may name - what the search's response shows (the 3.0
     * Java and Kotlin output; the 2.x-compatible one sorts by any property, as 2.x did).
     */
    private static volatile boolean sortsShownOnly;

    public static void sortsShownOnly(boolean on) {
        sortsShownOnly = on;
    }

    /** Whether DTOs carry a list of values, List<Long> (v3, Kotlin, TypeScript; 2.x does not). */
    private static volatile boolean valueListsInDto;

    public static void valueListsInDto(boolean on) {
        valueListsInDto = on;
    }

    /**
     * The Java type of a list field's item when it is a value - Long for
     * List<Long> and List<long>, String for List<string> - or null when the
     * field is no list, or its item names no value type.
     */
    static String valueListItem(Field f) {
        if (f.getTypeInfo() == null || !f.getTypeInfo().isList()) return null;
        String item = f.getTypeInfo().getCoreItemType();
        if (item == null || item.isEmpty()) return null;
        io.elasticore.base.model.entity.BaseFieldType base =
                io.elasticore.base.model.entity.BaseFieldType.findByName(item);
        if (base == io.elasticore.base.model.entity.BaseFieldType.UNKNOWN
                || base == io.elasticore.base.model.entity.BaseFieldType.LIST
                || base == io.elasticore.base.model.entity.BaseFieldType.OBJECT
                || base.getName().endsWith("[]")) {
            return null;
        }
        return base.getWrapperClassName();
    }

    /**
     * How a DTO that holds no value objects (layered JPA) holds an entity's embedded value whose embeddable has a DTO
     * (issue 484).
     */
    public enum EmbeddedDtos {
        /** Left out, without a word: over MyBatis and MongoDB, whose DTOs hold the value as its class. */
        LEFT_OUT,
        /**
         * As 2.x: an entity's own DTO holds it as that DTO, documented read-only, and the mapper copies it toward the
         * DTO only (the 2.x-compatible output).
         */
        TOWARD_DTO,
        /** Every DTO holds it as that DTO, as @dtype would declare it, mapped both ways (the 3.0 code). */
        BOTH_WAYS
    }

    private static volatile EmbeddedDtos embeddedDtos = EmbeddedDtos.TOWARD_DTO;

    /** Whether the run says an embedded value it leaves out of a DTO (the 3.0 server code). */
    private static volatile boolean embeddedLeftOutSaid;

    public static void embeddedDtos(EmbeddedDtos how, boolean sayLeftOut) {
        embeddedDtos = how;
        embeddedLeftOutSaid = sayLeftOut;
    }

    public static EmbeddedDtos embeddedDtos() {
        return embeddedDtos;
    }

    /**
     * An entity's embedded value in a DTO that holds no value objects, as its embeddable's DTO - AddressDTO for
     * Address, found in any domain as 2.x finds it - or null when the DTO leaves it out.
     *
     * The 3.0 code declares it as @dtype(AddressDTO) would, so it is written and mapped both ways as that, and says
     * when the embeddable has no DTO. The 2.x-compatible output writes 2.x's field
     * (SrcFilePublisher.processDeferredField): only in the entity's own DTO, and documented read-only, because the
     * 2.x mapper copies it toward the DTO only.
     */
    private static Field embeddedAsDto(Field f, io.elasticore.base.model.dto.DataTransfer dto, String entityName) {
        String type = f.getTypeInfo().getDefaultTypeName();
        String dtoType = type + "DTO";
        boolean hasDto = io.elasticore.base.model.core.BaseECoreModelContext.dtoOf(type) != null;
        boolean searchResult = dto.getMetaInfo()
                .hasMetaAnnotation(io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCH_RESULT);
        if (embeddedDtos == EmbeddedDtos.BOTH_WAYS) {
            if (hasDto) {
                // A change elcoreMigrationCheck lists where the mapper writes the value both ways: a DTO of an
                // entity, not its @searchResult DTO (read only) or a DTO of no entity (no mapper).
                if (entityName != null && !searchResult) {
                    io.elasticore.base.model.pub.rules.UpgradeNotes.record(
                            io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.EMBEDDED_DTO,
                            "["
                                    + io.elasticore.base.util.StringUtils.capitalize(
                                            dto.getIdentity().getDomainId()) + "] "
                                    + dto.getIdentity().getName() + "." + f.getName(),
                            dtoType);
                }
                return dtypeCopyOf(f, dto, dtoType);
            }
            if (embeddedLeftOutSaid) {
                // The entity the DTO shows, however the spec is asked for: a @searchResult DTO is read
                // for its file without it and for the mapper with it.
                String owner = entityName != null
                        ? entityName
                        : dto.getMetaInfo()
                                .getMetaAnnotationValue(
                                        io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCH_RESULT);
                String where = owner == null || owner.isEmpty()
                        ? String.format("%s.%s is left out", dto.getIdentity().getName(), f.getName())
                        : String.format(
                                "%s.%s is left out of %s",
                                owner, f.getName(), dto.getIdentity().getName());
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                        "[%s] %s: %s has no @dto", dto.getIdentity().getDomainId(), where, type));
            }
            return null;
        }
        if (embeddedDtos != EmbeddedDtos.TOWARD_DTO || !hasDto) return null;
        // 2.x turns the field of an entity's own DTO alone, and leaves a DTO type out of an entity's
        // @searchResult DTO (isEnableInDTO).
        if (!f.hasAnnotation(EntityAnnotation.META_DEFERRED)) return null;
        if (searchResult
                && "entity"
                        .equals(dto.getMetaInfo()
                                .getMetaAnnotationValue(
                                        io.elasticore.base.model.dto.DataTransferAnnotation.META_TYPE))) {
            return null;
        }
        java.util.Map<String, io.elasticore.base.model.core.Annotation> anno =
                new java.util.HashMap<String, io.elasticore.base.model.core.Annotation>();
        put(
                anno,
                io.elasticore.base.model.core.Annotation.create(
                        io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE_BYPASS));
        if (f.hasAnnotation(EntityAnnotation.NOT_NULL)) {
            put(anno, io.elasticore.base.model.core.Annotation.create(EntityAnnotation.NOT_NULL[0]));
        }
        io.elasticore.base.model.core.Annotation label = f.getAnnotation("label");
        if (label != null) put(anno, label);
        put(
                anno,
                io.elasticore.base.model.core.Annotation.create(
                        io.elasticore.base.model.dto.DataTransferAnnotation.META_AUTO_RELATION));
        return Field.builder()
                .name(f.getName())
                .parentMetaInfo(dto.getMetaInfo())
                .type(dtoType)
                .annotationMap(anno)
                .build();
    }

    /** The field with @dtype naming that DTO, as a copy: the field is shared with the entity's search DTO. */
    private static Field dtypeCopyOf(Field f, io.elasticore.base.model.dto.DataTransfer dto, String dtoType) {
        java.util.Map<String, io.elasticore.base.model.core.Annotation> anno =
                new java.util.LinkedHashMap<String, io.elasticore.base.model.core.Annotation>();
        if (f.getAnnotationMap() != null) anno.putAll(f.getAnnotationMap());
        // A bare @dto or @dtype names nothing; the one put here names the DTO.
        for (String alias : EntityAnnotation.DTO_TYPE) anno.remove(alias);
        put(anno, io.elasticore.base.model.core.Annotation.create("dtype", dtoType));
        return Field.builder()
                .name(f.getName())
                .parentMetaInfo(f.getParentMetaInfo() != null ? f.getParentMetaInfo() : dto.getMetaInfo())
                .type(f.getTypeInfo().getInitTypeInfo())
                .description(f.getDescription())
                .annotationMap(anno)
                .build();
    }

    /** Whether DTOs carry an entity's embedded value objects (v3 and Kotlin; 2.x does not). */
    private static volatile boolean valueObjectsInDto;

    public static void valueObjectsInDto(boolean on) {
        valueObjectsInDto = on;
    }

    public static boolean valueObjectsInDto() {
        return valueObjectsInDto;
    }

    /**
     * Whether a required to-one reference ("post: Post!") is required through
     * its flattened key in an auto-generated DTO (v3, Kotlin, TypeScript).
     * 2.x requires the nested object instead, and the key not at all.
     */
    private static volatile boolean referenceRequiredByKey;

    public static void referenceRequiredByKey(boolean on) {
        referenceRequiredByKey = on;
    }

    public static boolean referenceRequiredByKey() {
        return referenceRequiredByKey;
    }

    /**
     * Whether a DTO field is the flattened key of a required to-one relation:
     * postPostId with @ref(post.postId), where the entity's "post" is required
     * and postId is the key of Post. A @ref to anything else on the relation -
     * its title - is not, and neither is a field already required.
     */
    private static boolean flattensRequiredReference(Field f, Entity entity, ECoreModel model) {
        if (f.hasAnnotation(EntityAnnotation.NOT_NULL)) return false;
        String ref = f.getAnnotationValue("ref");
        if (ref == null) return false;
        int dot = ref.indexOf('.');
        if (dot <= 0 || dot == ref.length() - 1 || ref.indexOf('.', dot + 1) >= 0) return false;
        String relationName = ref.substring(0, dot);
        String keyName = ref.substring(dot + 1);
        // The name flattenIdentity gives it: a field the DSL declared under
        // another name is the DSL's to make required.
        if (!f.getName().equals(relationName + io.elasticore.base.util.StringUtils.capitalize(keyName))) {
            return false;
        }

        io.elasticore.base.model.core.ListMap<String, Field> entityFields = entity.getAllFieldListMap();
        Field relation = entityFields == null ? null : entityFields.get(relationName);
        if (relation == null || relation.getTypeInfo().isList()) return false;
        if (!relation.hasAnnotation(EntityAnnotation.NOT_NULL)) return false;

        String targetName = relation.getTypeInfo().getDefaultTypeName();
        Entity target = model.getEntityModels().findByName(targetName);
        if (target == null) target = globalEntity(targetName);
        if (target == null || target.getMetaInfo().hasMetaAnnotation("embeddable")) return false;
        return isKeyOf(target, keyName, model);
    }

    /** Whether a field of this name is an @id of the entity or of an entity it extends. */
    private static boolean isKeyOf(Entity entity, String fieldName, ECoreModel model) {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        while (entity != null && seen.add(entity.getIdentity().getName())) {
            ModelComponentItems<Field> fields = entity.getItems();
            for (int i = 0; i < fields.size(); i++) {
                Field field = fields.get(i);
                if (field.getName().equals(fieldName) && field.hasAnnotation(EntityAnnotation.META_ID)) return true;
            }
            String parentNm = entity.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXTEND);
            if (parentNm == null) return false;
            Entity parent = model.getEntityModels().findByName(parentNm);
            entity = parent != null ? parent : globalEntity(parentNm);
        }
        return false;
    }

    /**
     * The field with @notnull added, as a copy: the flattened key is shared
     * with the entity's search DTO, which must not become required with it.
     */
    private static Field requiredCopyOf(Field f, io.elasticore.base.model.dto.DataTransfer dto) {
        java.util.Map<String, io.elasticore.base.model.core.Annotation> anno =
                new java.util.LinkedHashMap<String, io.elasticore.base.model.core.Annotation>();
        if (f.getAnnotationMap() != null) anno.putAll(f.getAnnotationMap());
        put(anno, io.elasticore.base.model.core.Annotation.create(EntityAnnotation.NOT_NULL[0]));
        return Field.builder()
                .name(f.getName())
                .parentMetaInfo(f.getParentMetaInfo() != null ? f.getParentMetaInfo() : dto.getMetaInfo())
                .type(f.getTypeInfo().getInitTypeInfo())
                .description(f.getDescription())
                .annotationMap(anno)
                .build();
    }

    /** An entity's field with a list of values in Java's types, as its DTO has it. The 3.0 code. */
    private static Field inJava(Field f, Entity entity) {
        String item = valueListsInDto ? valueListItem(f) : null;
        return item == null ? f : valueListCopy(f, entity.getMetaInfo(), item);
    }

    /** The field as a list of the value's Java type: List<string> is List<String>, Set<long> is Set<Long>. */
    private static Field valueListCopy(Field f, io.elasticore.base.model.MetaInfo owner, String item) {
        String declared = f.getTypeInfo().getInitTypeInfo();
        int lt = declared.indexOf('<');
        String outer = lt > 0 ? declared.substring(0, lt).trim() : "List";
        if (item.startsWith("java.lang.")) item = item.substring("java.lang.".length());
        String type = outer + "<" + item + ">";
        if (type.equals(declared)) return f;
        return Field.builder()
                .name(f.getName())
                .parentMetaInfo(f.getParentMetaInfo() != null ? f.getParentMetaInfo() : owner)
                .type(type)
                .description(f.getDescription())
                .annotationMap(f.getAnnotationMap())
                .build();
    }

    /** Whether a root is split for its behaviour without saying @behavior (the DDD bundles). */
    private static volatile boolean rootsSplitByDefault;

    public static void rootsSplitByDefault(boolean on) {
        rootsSplitByDefault = on;
    }

    /** Whether the run's server - a client's, too - is written by the domain rules: ddd or hexagonal. */
    public static boolean domainModel() {
        return rootsSplitByDefault;
    }

    /** Whether the server's controllers drop update where a root has nothing editable (ddd-command). */
    private static volatile boolean commandOnlyRoots;

    public static void commandOnlyRoots(boolean on) {
        commandOnlyRoots = on;
    }

    public static boolean commandOnlyRoots() {
        return commandOnlyRoots;
    }

    /**
     * Whether the fields of the @expose search DTOs are collected once per generation run (issue 376):
     * on only between RulesGenRunner.run's start and its end, which forgets them, so nothing collected
     * outlives the run. Off, every call collects them again - a direct use of fromDto outside a run.
     */
    private static boolean exposedSearchPerRun;

    /** The run's collection, and the model context it was collected from; null until asked. */
    private static java.util.Set<java.util.Map<String, io.elasticore.base.model.core.Annotation>> exposedSearch;

    private static io.elasticore.base.ECoreModelContext exposedSearchOf;

    /** Starts (true) or ends (false) a generation run's collection of the @expose search DTOs' fields. */
    static void exposedSearchPerRun(boolean on) {
        exposedSearchPerRun = on;
        exposedSearch = null;
        exposedSearchOf = null;
    }

    /**
     * The annotation maps of every @expose search DTO's fields (AutoSearch): collected once per run,
     * again when the context is another one. A contract test builds a search DTO's spec once per field,
     * which walked every DTO of every domain each time.
     */
    // Identity, not equality: each model load is a new context object, and only that very object's
    // collection may be reused.
    @SuppressWarnings("ReferenceEquality")
    private static java.util.Set<java.util.Map<String, io.elasticore.base.model.core.Annotation>>
            exposedSearchAnnotationMaps(io.elasticore.base.ECoreModelContext ctx) {
        if (!exposedSearchPerRun) return io.elasticore.base.model.pub.jpa.AutoSearch.exposedSearchAnnotationMaps(ctx);
        if (exposedSearch == null || exposedSearchOf != ctx) {
            exposedSearch = io.elasticore.base.model.pub.jpa.AutoSearch.exposedSearchAnnotationMaps(ctx);
            exposedSearchOf = ctx;
        }
        return exposedSearch;
    }

    /** Whether a TypeScript run's server renders the 2.x-compatible skeletons (no v3, no Kotlin). */
    private static volatile boolean compatibleServer;

    public static void compatibleServer(boolean on) {
        compatibleServer = on;
    }

    public static boolean compatibleServer() {
        return compatibleServer;
    }

    private static boolean isEmbeddable(String typeName, ECoreModel model) {
        if (typeName == null) return false;
        Entity e = model.getEntityModels().findByName(typeName);
        if (e == null) e = globalEntity(typeName);
        return e != null && e.getMetaInfo().hasMetaAnnotation("embeddable");
    }

    /** The entities whose class is right below the entity's: a row of the one may be a row of theirs. */
    static java.util.List<Entity> entitiesBelow(Entity entity) {
        java.util.List<Entity> below = new java.util.ArrayList<Entity>();
        String name = entity.getIdentity().getName();
        io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
        for (String domain : ctx.getAllDomainNames()) {
            ECoreModel model =
                    ctx.getDomain(domain) == null ? null : ctx.getDomain(domain).getModel();
            if (model == null || model.getEntityModels() == null) continue;
            ModelComponentItems<Entity> all = model.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                Entity above = entityAbove(all.get(i));
                if (above != null && name.equals(above.getIdentity().getName())) below.add(all.get(i));
            }
        }
        return below;
    }

    /** The entity whose class is right above the entity's, or null. */
    static Entity entityAbove(Entity entity) {
        String above = extendOf(entity);
        ECoreModel model = modelOf(entity.getIdentity().getName());
        if ((above == null || above.isEmpty()) && model != null) above = rollupParentOf(entity, model);
        return above == null || above.isEmpty() ? null : globalEntity(above);
    }

    private static boolean namesAnEntity(Field f, ECoreModel model) {
        if (f.getTypeInfo().isBaseType()) return false;
        for (String alias : new String[]{"dtotype", "dtype", "dto"}) {
            String declared = f.getAnnotationValue(alias);
            if (declared != null && !declared.isEmpty()) return false;
        }
        // A list of entities is a relation too: 2.x resolves the element type
        // before deciding (isEntityReturnType).
        String typeName = f.getTypeInfo().isList()
                ? f.getTypeInfo().getCoreItemType()
                : f.getTypeInfo().getDefaultTypeName();
        if (model.getEntityModels().findByName(typeName) != null) return true;
        return globalEntity(typeName) != null;
    }

    /** An entity by name anywhere in the loaded context, as 2.x resolves it. */
    private static final String[] SEARCH_ALIASES = {"searchable", "search", "s", "srch", "filter"};

    /**
     * {@code @search(words: title, author.nickname)}: each path must name a text field of the entity, through
     * relations. One that does not is said and left out, so the search does not fail at its first query
     * (issue 182).
     */
    private static void wordsChecked(Field f, String domainId, String dtoName, Entity entity, ECoreModel model) {
        for (String alias : SEARCH_ALIASES) {
            String declared = f.getAnnotationValue(alias);
            if (declared == null) continue;
            String text = declared.trim();
            if (!text.regionMatches(true, 0, "words:", 0, 6)) return;
            java.util.List<String> kept = new java.util.ArrayList<String>();
            boolean dropped = false;
            for (String path : text.substring(6).split(",", -1)) {
                if (path.trim().isEmpty()) continue;
                String why = wordsPathProblem(entity, path.trim(), model);
                if (why == null) {
                    kept.add(path.trim());
                    continue;
                }
                dropped = true;
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                        "[%s] %s.%s @search(words: ...): %s - %s, so the search does not look there",
                        domainId, dtoName, f.getName(), path.trim(), why));
            }
            if (kept.isEmpty()) {
                // Searching by nothing, the property would match every row - and a delete or an
                // update by the search condition would act on every row.
                io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                        "[%s] %s.%s @search(words:...) names no text field of the entity to search - name one,"
                                + " as @search(words:name, description)",
                        domainId, dtoName, f.getName()));
            }
            if (dropped) {
                f.getAnnotationMap()
                        .put(
                                alias,
                                io.elasticore.base.model.core.Annotation.create(
                                        alias, "words: " + String.join(", ", kept)));
            }
            return;
        }
    }

    /** Why a words path names no text field of the entity, or null when it does. */
    private static String wordsPathProblem(Entity entity, String path, ECoreModel model) {
        if (entity == null) return "the DTO names no entity";
        String[] parts = path.split("\\.", -1);
        Entity at = entity;
        for (int i = 0; i < parts.length; i++) {
            Field g = at.getAllFieldListMap() == null
                    ? null
                    : (Field) at.getAllFieldListMap().get(parts[i]);
            if (g == null) return at.getIdentity().getName() + " has no field " + parts[i];
            if (i == parts.length - 1) {
                return g.getTypeInfo().isStringType() ? null : parts[i] + " is not text";
            }
            // A relation the DTO carries as another type (@dtype(List<LineDTO>)) is still a relation of the entity.
            if (g.getTypeInfo().isBaseType()) return parts[i] + " is not a relation";
            String type = g.getTypeInfo().isList()
                    ? g.getTypeInfo().getCoreItemType()
                    : g.getTypeInfo().getDefaultTypeName();
            Entity next = model.getEntityModels().findByName(type);
            at = next != null ? next : globalEntity(type);
            if (at == null) return parts[i] + " is not a relation";
        }
        return null;
    }

    /** Whether a model type - entity, DTO, enum - is declared by a domain other than the component's. */
    static boolean ofAnotherDomain(String typeName, io.elasticore.base.model.DataModelComponent of) {
        return of != null && ofAnotherDomain(typeName, of.getIdentity().getDomainId());
    }

    /**
     * Whether a model type is declared by a domain other than the given one: the own domain is asked
     * first, as the generator resolves a name, so a name two domains declare is the own domain's. A
     * name written with its domain (common:Office) is that domain's.
     */
    public static boolean ofAnotherDomain(String typeName, String ownDomainId) {
        if (typeName == null || ownDomainId == null) return false;
        try {
            io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            if (ctx == null) return false;
            String name = typeName.trim();
            int colon = name.indexOf(':');
            if (colon > 0) {
                io.elasticore.base.model.DataModelComponent named = ctx.findModelComponent(name);
                return named != null && !ownDomainId.equals(named.getIdentity().getDomainId());
            }
            io.elasticore.base.ModelDomain own = ctx.getDomain(ownDomainId);
            if (own != null && own.getModel() != null && own.getModel().findModelByName(name) != null) return false;
            return ctx.findModelComponent(name) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static Entity globalEntity(String typeName) {
        if (typeName == null) return null;
        try {
            io.elasticore.base.ECoreModelContext ctx =
                    io.elasticore.base.model.core.BaseECoreModelContext.getContext();
            return ctx == null ? null : ctx.findModelComponent(typeName, Entity.class);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * What a subclass's @deleted needs of the @abstract(entity) above it: the root's
     * {@code @jpa:Inheritance}, its table, and whether the root has the @deleted field.
     */
    private static void teachAbstractEntityRoot(EntitySpec spec, ECoreModel model) {
        String rootName = spec.abstractEntityAbove();
        if (rootName == null) return;
        Entity root = model.getEntityModels().findByName(rootName);
        // A root of another domain: its table is named by that domain's settings (table.prefix, tableSchema).
        ECoreModel rootModel = root != null ? model : modelOf(rootName);
        if (root == null && rootModel != null)
            root = rootModel.getEntityModels().findByName(rootName);
        if (root == null || rootModel == null) return;
        StringBuilder inheritance = new StringBuilder();
        java.util.Map<String, io.elasticore.base.model.core.Annotation> meta =
                root.getMetaInfo().getMetaAnnotationMap();
        if (meta != null) {
            for (java.util.Map.Entry<String, io.elasticore.base.model.core.Annotation> en : meta.entrySet()) {
                // The same lines the root's own checks read: @jpa:... and the env.yml @entity:... mappings.
                if (en.getKey().contains("jpa:") || en.getKey().contains("entity:")) {
                    inheritance.append(' ').append(en.getValue());
                }
            }
        }
        EntitySpec table = new EntitySpec(rootName).tablePrefix(rootModel.getConfig("table.prefix", ""));
        String named = root.getMetaInfo().getMetaAnnotationValue("table");
        if (named != null && !named.isEmpty()) table.meta("table", named);
        String schema = root.getMetaInfo().getMetaAnnotationValue("schema");
        table.schema(schema == null || schema.isEmpty() ? rootModel.getConfig("tableSchema") : schema);
        spec.abstractEntityRoot(
                inheritance.toString(),
                io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.table(table),
                deletedFieldOf(root, rootModel) != null);
    }

    /** The name of the domain that declares an entity of that name, or null. */
    static String domainOfEntity(String entityName) {
        Entity found = globalEntity(entityName);
        return found == null ? null : found.getIdentity().getDomainId();
    }

    /** The model of the domain that declares an entity of that name, or null. */
    static ECoreModel modelOf(String entityName) {
        String domain = domainOfEntity(entityName);
        io.elasticore.base.ModelDomain found = domain == null
                ? null
                : io.elasticore.base.model.core.BaseECoreModelContext.getContext()
                        .getDomain(domain);
        return found == null ? null : found.getModel();
    }

    /**
     * The @abstract(entity) above an entity, through the classes it extends (parentOf), of this domain or another;
     * null when there is none.
     */
    private static String abstractEntityAbove(Entity entity, ECoreModel model) {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        String parent = parentOf(entity, model);
        while (parent != null && seen.add(parent)) {
            Entity above = model.getEntityModels().findByName(parent);
            if (above == null) above = globalEntity(parent);
            if (above == null) return null;
            String kind = above.getMetaInfo().getMetaAnnotationValue("abstract");
            if (kind != null && "entity".equalsIgnoreCase(kind.trim())) return parent;
            parent = parentOf(above, model);
        }
        return null;
    }

    /** An entity that extends one with a table, over JPA: its rows lie there, and the indexes it asks for are on it. */
    private static void teachSubclassTable(EntitySpec spec, Entity entity, ECoreModel model) {
        if (io.elasticore.base.model.pub.rules.RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa"))
                != io.elasticore.base.model.pub.rules.RulesConfig.Persistence.JPA) return;
        spec.tableOf(tableRootOf(entity, model));
        boolean ofAnEntity = false;
        for (Entity above : above(entity, model)) {
            ofAnEntity |= !isFrame(above);
            if (ofAnEntity) for (Field f : fieldsOf(above)) spec.knownOfEntityAbove(f.getName());
        }
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity below = all.get(i);
            if (!spec.getName().equals(tableRootOf(below, model))) continue;
            io.elasticore.base.model.core.Annotation index = below.getMetaInfo().getMetaAnnotation("index");
            if (index == null || index.getSiblings() == null) continue;
            for (io.elasticore.base.model.core.Annotation one : index.getSiblings()) {
                java.util.Properties said = one.getProperties();
                if (said == null) continue;
                spec.subclassIndex(
                        said.getProperty("name"), said.getProperty("columnList"), said.getProperty("unique"));
            }
        }
    }

    /** The classes above one, the nearest first. */
    private static java.util.List<Entity> above(Entity entity, ECoreModel model) {
        java.util.List<Entity> out = new java.util.ArrayList<Entity>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        String parent = parentOf(entity, model);
        while (parent != null && seen.add(parent)) {
            Entity above = model.getEntityModels().findByName(parent);
            if (above == null) above = globalEntity(parent);
            if (above == null) break;
            out.add(above);
            parent = parentOf(above, model);
        }
        return out;
    }

    /**
     * The uppermost entity above one, when the rows of both lie in its table: JPA's SINGLE_TABLE, which is what a
     * hierarchy has that says no other. Null for an entity with a table of its own, and for a @rollup, which says it.
     */
    private static String tableRootOf(Entity entity, ECoreModel model) {
        if (entity.getMetaInfo() == null
                || entity.getMetaInfo().hasMetaAnnotation("rollup")
                || entity.getMetaInfo().hasMetaAnnotation("embeddable")
                || isFrame(entity)) return null;
        Entity root = null;
        for (Entity above : above(entity, model)) if (!isFrame(above)) root = above;
        if (root == null) return null;
        java.util.Map<String, io.elasticore.base.model.core.Annotation> said =
                root.getMetaInfo().getMetaAnnotationMap();
        if (said != null) {
            for (java.util.Map.Entry<String, io.elasticore.base.model.core.Annotation> en : said.entrySet()) {
                if (!en.getKey().contains("jpa:") && !en.getKey().contains("entity:")) continue;
                String line = String.valueOf(en.getValue());
                if (line.contains("JOINED") || line.contains("TABLE_PER_CLASS")) return null;
            }
        }
        return root.getIdentity().getName();
    }

    /**
     * The class an entity's 3.0 code extends: what its @extend names or, without one, the entity its rollup target
     * folds into (rollupParentOf); null for neither. extendOf stays the one of @extend alone, for the readings that
     * follow 2.x's walk through it - the key flattened onto a DTO, the deleted field (@deleted) of a parent.
     */
    public static String parentOf(Entity entity, ECoreModel model) {
        String parent = extendOf(entity);
        return parent != null && !parent.isEmpty() ? parent : rollupParentOf(entity, model);
    }

    /**
     * The entity a @rollup(entity=X) - or target=X - folds into, which the 3.0 code of an entity without @extend
     * extends, as 2.x writes it (EntitySrcFilePublisher.getExtendInfo, issue 478); null without one. Not for an
     * entity that declares a key of its own: 2.x's subclass of it does not start (a subclass of a single-table
     * hierarchy has its root's key) or, in Kotlin, does not compile, and the 3.0 code kept it a class of its own.
     * Not over MongoDB either: 2.x's document follows @extend alone (DocEntitySrcFilePublisher), and so does the
     * 3.0 one.
     */
    static String rollupParentOf(Entity entity, ECoreModel model) {
        if (entity == null || entity.getMetaInfo() == null || declaresKey(entity)) return null;
        if (model != null && io.elasticore.base.model.pub.rules.RulesConfig.mongo(model.getConfig("mode", "jpa")))
            return null;
        return rollupParentName(entity.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_ROLL_UP_TARGET));
    }

    /** Whether one of the entity's own fields is a key (@id, @pk) - what EntitySpec.pkField() finds. */
    private static boolean declaresKey(Entity entity) {
        ModelComponentItems<Field> items = entity.getItems();
        for (int i = 0; items != null && i < items.size(); i++) {
            if (items.get(i).hasAnnotation(EntityAnnotation.META_ID, "pk")) return true;
        }
        return false;
    }

    /**
     * A rollup target by its simple name (billing:Payment is Payment), or null. One that names several
     * (entity="A,B") is read by its first: a class extends one, and 2.x's "extends A,B" does not compile.
     */
    static String rollupParentName(String target) {
        if (target == null) return null;
        int comma = target.indexOf(',');
        String first = simpleParent(comma < 0 ? target : target.substring(0, comma));
        return first == null || first.isEmpty() ? null : first;
    }

    /**
     * The parent an entity's @extend names, by its simple name: a parent of another domain may be named with its
     * domain, as other references are (@extend(common:AuditEntity)), and is the class AuditEntity, imported from that
     * domain (issue 331). A full class name (com.acme.Base) is kept as written; null without @extend.
     */
    public static String extendOf(Entity entity) {
        if (entity == null || entity.getMetaInfo() == null) return null;
        return simpleParent(entity.getMetaInfo().getMetaAnnotationValue("extend"));
    }

    /** "common:AuditEntity" is AuditEntity; any other value is kept, trimmed. */
    static String simpleParent(String declared) {
        return io.elasticore.base.model.pub.rules.base.RuleText.simpleModelName(declared);
    }

    /** Copies the entity's id onto the DTO as "<relation><Id>", searchable by equality. */
    private static void flattenIdentity(
            io.elasticore.base.model.dto.DataTransfer dto,
            Entity entity,
            Field relation,
            ECoreModel model,
            boolean relationSearched) {
        String baseFieldNm = relation.getName();
        String parentNm = extendOf(entity);
        if (parentNm != null) {
            Entity parent = model.getEntityModels().findByName(parentNm);
            if (parent == null) parent = globalEntity(parentNm);
            if (parent != null) flattenIdentity(dto, parent, relation, model, relationSearched);
        }

        ModelComponentItems<Field> fields = entity.getItems();
        int count = fields.size();
        for (int i = 0; i < count; i++) {
            Field entityField = fields.get(i);
            if (!entityField.hasAnnotation(EntityAnnotation.META_ID)) continue;

            String newFieldNm = baseFieldNm
                    + io.elasticore.base.util.StringUtils.capitalize(entityField.getName());
            if (dto.getAllFieldListMap().containsKey(newFieldNm)) continue;

            java.util.Map<String, io.elasticore.base.model.core.Annotation> anno =
                    new java.util.HashMap<String, io.elasticore.base.model.core.Annotation>();
            put(anno, io.elasticore.base.model.core.Annotation.create(
                    "ref", baseFieldNm + "." + entityField.getName()));
            put(anno, io.elasticore.base.model.core.Annotation.create(
                    io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE, "eq"));
            keepAccess(relation, anno);
            // One of several that no request can name the row by: shown, and not taken.
            if (referenceRequiredByKey
                    && !dto.getMetaInfo()
                            .hasMetaAnnotation(io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE)
                    && keyFieldsOf(relation.getTypeInfo().getDefaultTypeName()).size() > 1
                    && keyClassOf(relation.getTypeInfo().getDefaultTypeName()) == null) {
                put(anno, io.elasticore.base.model.core.Annotation.create("readonly"));
            }

            Field flattened = Field.builder()
                    .name(newFieldNm)
                    .parentMetaInfo(dto.getMetaInfo())
                    .type(entityField.getTypeInfo().getDefaultTypeName())
                    .annotationMap(anno)
                    .build();
            FLATTENED_IDS.put(flattened, relationSearched);
            dto.addField(flattened);
        }
    }

    private static void put(java.util.Map<String, io.elasticore.base.model.core.Annotation> map,
                            io.elasticore.base.model.core.Annotation a) {
        map.put(a.getName(), a);
    }

    public static void registerEnums(EntitySpec spec, ECoreModel model) {
        registerEnums(spec, model, false);
    }

    /**
     * @param withConstants also carry each enum's constants, which a field of
     *                      that type documents itself with
     */
    public static void registerEnums(EntitySpec spec, ECoreModel model, boolean withConstants) {
        registerEnums(spec, model, withConstants, null);
    }

    /** What every domain has, for the spec of one: the others give the names its own domain does not have. */
    public static void registerEnums(EntitySpec spec, java.util.List<ECoreModel> models, ECoreModel own) {
        for (ECoreModel m : models) registerEnums(spec, m, false, own);
    }

    /** Whether the domain of a spec means another type than this one of another domain by its name. */
    private static boolean meansAnother(
            ECoreModel own, ECoreModel other, io.elasticore.base.model.DataModelComponent type) {
        return own != null
                && !own.equals(other)
                && !io.elasticore.base.model.core.BaseECoreModelContext.means(own, type);
    }

    private static void registerEnums(EntitySpec spec, ECoreModel model, boolean withConstants, ECoreModel own) {
        if (model.getEnumModels() == null) return;
        ModelComponentItems<io.elasticore.base.model.enums.EnumModel> enums =
                model.getEnumModels().getItems();
        for (int i = 0; i < enums.size(); i++) {
            io.elasticore.base.model.enums.EnumModel em = enums.get(i);
            String enumName = em.getIdentity().getName();
            if (meansAnother(own, model, em)) continue;
            boolean hasDb = em.getMetaInfo().hasMetaAnnotation("db");
            String length = null;
            if (hasDb) {
                String dbFieldNm = em.getMetaInfo().getMetaAnnotationValue("db");
                if (dbFieldNm != null) {
                    Field enumField = em.getFieldItems().findByName(dbFieldNm);
                    if (enumField != null) {
                        length = enumField.getAnnotationValue("length");
                        spec.enumCode(enumName, enumField);
                    }
                }
            }
            if (withConstants) {
                spec.knownEnum(fromEnum(em, model), length, hasDb);
            } else {
                spec.knownEnum(enumName, length, hasDb);
            }
            // The names alone, for what checks a constant is real (a lifecycle's states).
            java.util.List<String> names = new java.util.ArrayList<String>();
            if (em.getEnumConstantItems() != null) {
                for (io.elasticore.base.model.enums.EnumConstant c : em.getEnumConstantItems().getItemList()) {
                    names.add(c.getIdentity().getName());
                }
            }
            if (!names.isEmpty()) spec.enumConstantNames(enumName, names);
        }
    }

    /**
     * Registers every loaded domain's @embeddable entities, because a value
     * type can be declared in one domain and embedded in another.
     */
    public static void registerAllEmbeddables(EntitySpec spec, java.util.List<ECoreModel> models, ECoreModel own) {
        for (ECoreModel m : models) {
            registerEmbeddables(spec, m, own);
        }
    }

    /** Registers @embeddable entities so @Embedded / @AttributeOverrides resolve. */
    public static void registerEmbeddables(EntitySpec spec, ECoreModel model) {
        registerEmbeddables(spec, model, null);
    }

    private static void registerEmbeddables(EntitySpec spec, ECoreModel model, ECoreModel own) {
        if (model.getEntityModels() == null) return;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity candidate = all.get(i);
            if (!candidate.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
            if (meansAnother(own, model, candidate)) continue;

            java.util.List<String> names = new java.util.ArrayList<String>();
            ModelComponentItems<Field> fields = candidate.getItems();
            for (int j = 0; j < fields.size(); j++) {
                names.add(fields.get(j).getName());
                spec.knownEmbeddedColumn(
                        candidate.getIdentity().getName(),
                        fields.get(j).getName(),
                        fields.get(j).getEmbeddedColumn());
            }
            spec.knownEmbeddable(candidate.getIdentity().getName(), names);
            spec.knownValueParts(
                    candidate.getIdentity().getName(),
                    io.elasticore.base.model.pub.rules.ValuePart.all(
                            candidate, name -> SortablePaths.entityNamed(name, model)));
            java.util.Set<String> above = new java.util.HashSet<String>();
            for (Entity at = candidate; at != null; ) {
                String parent = extendOf(at);
                if (parent == null || !above.add(parent)) break;
                spec.knownExtendedValue(parent);
                at = SortablePaths.entityNamed(parent, model);
            }
        }
    }

    static String capitalize(String s) {
        return (s == null || s.isEmpty()) ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /**
     * The search DTO of an entity: the conventionally named one, or else the
     * first DTO declared @searchable(entity=...) of it, as 2.x finds it.
     */
    static io.elasticore.base.model.dto.DataTransfer searchDtoOf(Entity entity, ECoreModel model) {
        if (model.getDataTransferModels() == null) return null;
        String name = entity.getIdentity().getName();
        io.elasticore.base.model.dto.DataTransfer byName = model.getDataTransferModels().getItems()
                .findByName(String.format("%sSrchDTO", name));
        if (byName != null) return byName;
        java.util.List<io.elasticore.base.model.relation.ModelRelationship> rels =
                io.elasticore.base.model.core.RelationshipManager.getInstance(entity.getIdentity().getDomainId())
                        .findByToNameAndType(name, io.elasticore.base.model.relation.RelationType.SEARCHABLE);
        for (io.elasticore.base.model.relation.ModelRelationship r : rels) {
            io.elasticore.base.model.dto.DataTransfer d = model.getDataTransferModels().getItems().findByName(r.getFromName());
            if (d != null) return d;
        }
        return null;
    }

    /**
     * The DTO a search answers with: the first @searchResult(entity) DTO of
     * the entity, as 2.x finds it (SrcFilePublisher.findSearchResultDTOName),
     * when the model has it. The entity's own DTO is no result DTO of its own:
     * the search already answers with it.
     */
    static String searchResultDtoOf(Entity entity, ECoreModel model) {
        if (model.getDataTransferModels() == null) return null;
        String name = entity.getIdentity().getName();
        java.util.List<io.elasticore.base.model.relation.ModelRelationship> rels =
                io.elasticore.base.model.core.RelationshipManager.getInstance(
                                entity.getIdentity().getDomainId())
                        .findByFromNameAndType(name, io.elasticore.base.model.relation.RelationType.SEARCH_RESULT);
        for (io.elasticore.base.model.relation.ModelRelationship r : rels) {
            String dto = r.getToName();
            if (dto == null || dto.equals(String.format("%sDTO", name))) continue;
            if (model.getDataTransferModels().getItems().findByName(dto) != null) return dto;
        }
        return null;
    }

    /**
     * The entity a DTO declared @searchResult(entity) without a @template
     * answers for, when the model has it; null otherwise. The mapper writes
     * the DTO's to-method from this entity, as 2.x does.
     */
    static String searchResultEntityOf(io.elasticore.base.model.dto.DataTransfer dto, ECoreModel model) {
        if (viewedEntityOf(dto) != null) return null;
        String entity = dto.getMetaInfo()
                .getMetaAnnotationValue(io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCH_RESULT_NAME);
        if (entity == null || entity.trim().isEmpty()) return null;
        entity = entity.trim();
        return model.getEntityModels().findByName(entity) != null ? entity : null;
    }
}
