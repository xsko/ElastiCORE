package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.entity.Field;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What a rule reads about one entity - or one dto.yml DTO, or one search
 * DTO - as the DSL declares it: its name, meta words (hasMeta, metaValue),
 * fields, events, commands, repository.yml queries and env.yml settings
 * (config). The file being built for it is {@code Ctx.ctx(entity)}.
 *
 * A rule set's tests build one directly: new EntitySpec("Pet").meta("root", "")
 * .field("name", "string(30)! @search(like)").
 */
public final class EntitySpec {

    private final String name;
    private final List<FieldSpec> fields = new ArrayList<FieldSpec>();

    /** Names of entities known to the model, used to detect relation fields. */
    private final Set<String> knownEntities = new HashSet<String>();

    /** Parent entity name from @extend, or null. */
    private String parentName;

    /** The entity a @rollup(entity=X) without @extend extends, or null; parentName() falls back to it. */
    private String rollupParent;

    /** Enum models of the domain: name -> db-column length ("" when none). */
    private final java.util.Map<String, String> enumDbLength = new java.util.HashMap<String, String>();

    /** Enum models whose meta carries @db (they get an EntityConverter). */
    private final Set<String> enumWithDb = new HashSet<String>();

    /** Domain identifiers: lower form for paths, Pascal form for class names. */
    private String domainName;
    private String domainClassName;

    /** Package roots per artifact, e.g. package("entity", "io.elasticore...entity"). */
    private final java.util.Map<String, String> packages = new java.util.HashMap<String, String>();

    private SourceCode code;

    public EntitySpec(String name) {
        this.name = name;
        this.knownEntities.add(name);
    }

    public EntitySpec knownEntity(String entityName) {
        this.knownEntities.add(entityName);
        return this;
    }

    /**
     * The names of the model's own types this spec knows - its entities, its
     * enums and itself. Generated files write them by simple name, from their
     * own package or an import, so an annotation of the same name has to be
     * written in full: an entity named Comment and Hibernate's @Comment.
     */
    public Set<String> modelTypeNames() {
        Set<String> names = new HashSet<String>(knownEntities);
        names.addAll(enumDbLength.keySet());
        names.add(name);
        return names;
    }

    public EntitySpec addField(Field field) {
        this.fields.add(new FieldSpec(field, this));
        return this;
    }

    /** A business command the DSL declares on the entity: its name and parameters. */
    public static final class CommandSpec {
        private final String name;
        private final List<FieldSpec> params;
        private final String dtoName;

        CommandSpec(String name, List<FieldSpec> params, String dtoName) {
            this.name = name;
            this.params = params;
            this.dtoName = dtoName;
        }

        public String name() {
            return name;
        }

        public List<FieldSpec> params() {
            return params;
        }

        /** The DTO the parameters are sent as, or null when there are none. */
        public String dtoName() {
            return params.isEmpty() ? null : dtoName;
        }
    }

    private final List<CommandSpec> commands = new ArrayList<CommandSpec>();

    // ---- lifecycles ("states:") ------------------------------------------

    /** One command's move: from any of these states to that one. */
    public static final class Move {
        private final String command;
        private final List<String> from;
        private final String to;

        Move(String command, List<String> from, String to) {
            this.command = command;
            this.from = from;
            this.to = to;
        }

        public String command() {
            return command;
        }

        public List<String> from() {
            return from;
        }

        public String to() {
            return to;
        }
    }

    /** A field's lifecycle: where it starts and how each command moves it. */
    public static final class StateMachine {
        private final String field;
        private final String initial;
        private final List<Move> moves;
        private final List<String> deletable;

        StateMachine(String field, String initial, List<Move> moves, List<String> deletable) {
            this.field = field;
            this.initial = initial;
            this.moves = moves;
            this.deletable = deletable;
        }

        /**
         * The states a row may be deleted in ("delete: CANCELLED, PLACED"),
         * or null when the lifecycle does not say - deleting is then not its
         * business, as before.
         */
        public List<String> deletable() {
            return deletable;
        }

        public String field() {
            return field;
        }

        /** The state a new row starts in, or null when the DSL names none. */
        public String initial() {
            return initial;
        }

        public List<Move> moves() {
            return moves;
        }

        /** This lifecycle's move for the command, or null. */
        public Move moveOf(String command) {
            for (Move move : moves) {
                if (move.command().equals(command)) return move;
            }
            return null;
        }
    }

    private final List<StateMachine> stateMachines = new ArrayList<StateMachine>();

    /**
     * Declares a lifecycle: "initial" names the first state, "delete" the
     * states a row may be deleted in, every other key is a command and its
     * move, "PLACED -> SHIPPED" or "PLACED, PAID -> CANCELLED". A move that
     * does not read that way is left out, and said so.
     */
    public EntitySpec addStateMachine(String field, java.util.Map<String, String> declared) {
        String initial = null;
        List<String> deletable = null;
        List<Move> moves = new ArrayList<Move>();
        for (java.util.Map.Entry<String, String> en : declared.entrySet()) {
            if ("initial".equals(en.getKey())) {
                initial = en.getValue();
                continue;
            }
            if (DELETE.equals(en.getKey())) {
                // An empty list (delete: []) is a list: no state may be deleted.
                deletable = statesOf(en.getValue());
                if (en.getValue() != null && en.getValue().contains("->")) {
                    io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                            "[%s] states.%s.delete: '%s' is not a list of states (delete: CANCELLED, PLACED); deleting is left unguarded.",
                            name, field, en.getValue()));
                    deletable = null;
                }
                continue;
            }
            String text = en.getValue();
            int arrow = text == null ? -1 : text.indexOf("->");
            if (arrow <= 0) {
                io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                        "[%s] states.%s.%s: '%s' is not FROM -> TO; the move is left out.",
                        name, field, en.getKey(), text));
                continue;
            }
            List<String> from = new ArrayList<String>();
            for (String s : text.substring(0, arrow).split(",")) {
                if (!s.trim().isEmpty()) from.add(s.trim());
            }
            moves.add(new Move(en.getKey(), from, text.substring(arrow + 2).trim()));
        }
        stateMachines.add(new StateMachine(field, initial, moves, deletable));
        return this;
    }

    /** The key of a lifecycle that names the states a row may be deleted in, not a command. */
    public static final String DELETE = "delete";

    /** "CANCELLED, PLACED" or "[CANCELLED, PLACED]" - a YAML list arrives as the latter. */
    private static List<String> statesOf(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null) return out;
        String t = text.trim();
        if (t.startsWith("[") && t.endsWith("]")) t = t.substring(1, t.length() - 1);
        for (String s : t.split(",")) {
            if (!s.trim().isEmpty()) out.add(s.trim());
        }
        return out;
    }

    public List<StateMachine> stateMachines() {
        return stateMachines;
    }

    /**
     * Why a lifecycle cannot be written, or null when it can: its field must
     * be an enum of the model and every state it names a constant of that
     * enum. A command may move several lifecycles; it is then written only
     * when all of them can be (lifecycleAccepts).
     */
    public String lifecycleProblem(StateMachine m) {
        FieldSpec field = null;
        for (FieldSpec f : allFields()) {
            if (f.name().equals(m.field())) field = f;
        }
        String why = null;
        String type = field == null ? null : simpleTypeName(field.typeName());
        if (field == null) why = "names " + m.field() + ", which " + getName() + " has no field for";
        else if (!isKnownEnum(type)) why = "names " + m.field() + ", which is not an enum of the model";
        else {
            // A typo would otherwise reach the compiler as an unknown symbol.
            List<String> constants = enumConstantNamesOf(type);
            if (constants != null) {
                List<String> named = new ArrayList<String>();
                if (m.initial() != null) named.add(m.initial());
                if (m.deletable() != null) named.addAll(m.deletable());
                for (Move move : m.moves()) {
                    named.addAll(move.from());
                    named.add(move.to());
                }
                for (String state : named) {
                    if (!constants.contains(state)) {
                        StringBuilder all = new StringBuilder();
                        for (String c : constants) all.append(all.length() > 0 ? ", " : "").append(c);
                        why = "." + m.field() + " names " + state + ", which " + type + " does not have (it has " + all + ")";
                        break;
                    }
                }
            }
        }
        return why;
    }

    private static String simpleTypeName(String type) {
        if (type == null) return null;
        String t = type.trim();
        if (t.endsWith("?")) t = t.substring(0, t.length() - 1);
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    /** Every lifecycle this command moves, in the order the DSL declares them. */
    public List<StateMachine> machinesOf(String command) {
        List<StateMachine> out = new ArrayList<StateMachine>();
        for (StateMachine m : stateMachines) {
            if (m.moveOf(command) != null) out.add(m);
        }
        return out;
    }

    /** Whether the command is a move of at least one lifecycle, and every lifecycle it moves can be written. */
    public boolean lifecycleAccepts(String command) {
        List<StateMachine> machines = machinesOf(command);
        if (machines.isEmpty()) return false;
        for (StateMachine m : machines) {
            if (lifecycleProblem(m) != null) return false;
        }
        return true;
    }

    /** The first lifecycle that holds this command's move, or null. */
    public StateMachine machineOf(String command) {
        for (StateMachine m : stateMachines) {
            for (Move move : m.moves()) {
                if (move.command().equals(command)) return m;
            }
        }
        return null;
    }

    /** The move a command makes, or null when it makes none. */
    public Move moveOf(String command) {
        for (StateMachine m : stateMachines) {
            for (Move move : m.moves()) {
                if (move.command().equals(command)) return move;
            }
        }
        return null;
    }

    // ---- derived values (@snapshot, @compute) ----------------------------

    private final java.util.Set<String> derivingEntities = new java.util.HashSet<String>();

    private final java.util.Map<String, String> readLevels = new java.util.HashMap<String, String>();

    /** Registers the level an entity of the model is read at (@access), for DTOs that would carry a row of it. */
    public EntitySpec knownReadLevel(String entityName, String level) {
        readLevels.put(entityName, level);
        return this;
    }

    /** The level that entity is read at, or null when it declares no @access. */
    public String readLevelOf(String entityName) {
        return readLevels.get(entityName);
    }

    private final java.util.Set<String> leftOutOfDto = new java.util.HashSet<String>();

    /** Registers a field, own or inherited, that the entity's DTO does not carry: taken out with "--", or never in it. */
    public EntitySpec knownLeftOutOfDto(String fieldName) {
        leftOutOfDto.add(fieldName);
        return this;
    }

    /** Whether the entity's DTO has no property of that name, so no request brings it and no code can set it there. */
    public boolean leftOutOfDto(String fieldName) {
        return leftOutOfDto.contains(fieldName);
    }

    private final java.util.Map<String, java.util.Map<String, String>> relationKeys =
            new java.util.HashMap<String, java.util.Map<String, String>>();

    /**
     * Registers a property of the entity's DTO that holds a key field of the row a relation points at, where who it is is not
     * everyone's to say: the relation is @access(admin), or joined on the owner or on a field that is.
     */
    public EntitySpec knownRelationKey(String relation, String dtoField, String keyField) {
        java.util.Map<String, String> keys = relationKeys.get(relation);
        if (keys == null) {
            keys = new java.util.LinkedHashMap<String, String>();
            relationKeys.put(relation, keys);
        }
        keys.put(dtoField, keyField);
        return this;
    }

    /** Those properties of the relation, by the key field each holds; empty for any other field. */
    public java.util.Map<String, String> relationKeys(String relation) {
        java.util.Map<String, String> keys = relationKeys.get(relation);
        return keys == null ? java.util.Collections.<String, String>emptyMap() : keys;
    }

    private final java.util.Set<String> guardedWithApi = new java.util.HashSet<String>();

    /** Registers an entity with @access that has a service of its own (@expose, @service) to check it. */
    public EntitySpec knownGuardedWithApi(String entityName) {
        guardedWithApi.add(entityName);
        return this;
    }

    /** Whether an entity with @access is read through a service of its own, and not only through its root. */
    public boolean guardedWithApi(String entityName) {
        return guardedWithApi.contains(entityName);
    }

    /** Registers an entity of the model that has @snapshot or @compute fields. */
    public EntitySpec knownDeriving(String entityName) {
        derivingEntities.add(entityName);
        return this;
    }

    /** Whether that entity derives values of its own - and so has derive(). */
    public boolean derives(String entityName) {
        return derivingEntities.contains(entityName);
    }

    private final java.util.Set<String> referencingEntities = new java.util.HashSet<String>();

    /**
     * Registers an entity of the model that names rows of other aggregates by
     * their identity - itself, or through the members it owns.
     */
    public EntitySpec knownReferencing(String entityName) {
        referencingEntities.add(entityName);
        return this;
    }

    /** Whether that entity checks the rows it names - and so has requireReferences(). */
    public boolean references(String entityName) {
        return referencingEntities.contains(entityName);
    }

    private final java.util.Map<String, List<ValueReference>> valueReferences =
            new java.util.HashMap<String, List<ValueReference>>();

    /** Registers the references the value object in that field holds, at any depth. */
    public EntitySpec valueReferences(String fieldName, List<ValueReference> references) {
        if (!references.isEmpty()) valueReferences.put(fieldName, references);
        return this;
    }

    /** The references in the value object of that field whose rows have to be there; none for any other field. */
    public List<ValueReference> valueReferences(String fieldName) {
        List<ValueReference> references = valueReferences.get(fieldName);
        return references == null ? java.util.Collections.<ValueReference>emptyList() : references;
    }

    private final java.util.Set<String> filteredEntities = new java.util.HashSet<String>();
    private final java.util.Set<String> namingFiltered = new java.util.HashSet<String>();

    /** Registers an entity this one refers to, or itself, whose class has a row filter (ClassLines). */
    public EntitySpec knownFiltered(String entityName) {
        filteredEntities.add(entityName);
        return this;
    }

    /** Whether a reference to that entity may name a row Hibernate does not read: over JPA, one its row filter hides. */
    public boolean mayBeHidden(String entityName) {
        return entityName != null
                && filteredEntities.contains(entityName.replace("?", "").trim());
    }

    /** Registers one of the entities that references() says of, where a row it or its members name may be hidden. */
    public EntitySpec knownNamingFiltered(String entityName) {
        namingFiltered.add(entityName);
        return this;
    }

    /** Whether the check of that entity's references meets one to a row that may be hidden. */
    public boolean checksHidden(String entityName) {
        return namingFiltered.contains(entityName);
    }

    private final java.util.Map<String, ValueReference> rowReferences = new java.util.HashMap<String, ValueReference>();

    /** Registers the row that field refers to as an object, none of it written with the entity. */
    public EntitySpec rowReference(String fieldName, ValueReference reference) {
        if (reference != null) rowReferences.put(fieldName, reference);
        return this;
    }

    /** The row that field refers to as an object, none of it written with the entity; null for any other field. */
    public ValueReference rowReference(String fieldName) {
        return rowReferences.get(fieldName);
    }

    /**
     * A reference that says what becomes of it when the row it points to is deleted:
     * {@code post: Post @onDelete(cascade)} on Comment.
     */
    public static final class OnDeleteRef {
        /** The entity that points, Comment. */
        public final String entity;
        /** Its field, post. */
        public final String field;
        /** The JPQL attribute the pointed-to key is compared with: postId, or post.postId. */
        public final String where;
        /** The JPQL attribute set to null: postId, or post. */
        public final String set;
        /** cascade, restrict or setNull. */
        public final String mode;
        /** The key field of the entity pointed to, postId: what the row's id is read from. */
        public final String targetKey;
        /** The pointing entity's @deleted field, or null when its rows are deleted outright. */
        public final String deleted;
        /** Whether the pointing entity has a @Version: setNull then moves it, as a write through JPA would. */
        public final boolean versioned;
        /** Whether the pointing entity has a row filter (ClassLines), which no query of Hibernate's looks past. */
        public final boolean filtered;
        /** Whether the pointing rows are the members the row holds, which its delete takes along by the cascade of JPA. */
        public final boolean member;

        public OnDeleteRef(
                String entity,
                String field,
                String where,
                String set,
                String mode,
                String targetKey,
                String deleted,
                boolean versioned,
                boolean filtered,
                boolean member) {
            this.entity = entity;
            this.field = field;
            this.where = where;
            this.set = set;
            this.mode = mode;
            this.targetKey = targetKey;
            this.deleted = deleted;
            this.versioned = versioned;
            this.filtered = filtered;
            this.member = member;
        }
    }

    private java.util.Map<String, java.util.List<OnDeleteRef>> onDelete = java.util.Collections.emptyMap();

    /** The domain's @onDelete references, by the entity they point to. */
    public EntitySpec knownOnDelete(java.util.Map<String, java.util.List<OnDeleteRef>> byTarget) {
        this.onDelete =
                byTarget == null ? java.util.Collections.<String, java.util.List<OnDeleteRef>>emptyMap() : byTarget;
        return this;
    }

    /** The @onDelete references that point to that entity, in the order the model declares them. */
    public java.util.List<OnDeleteRef> onDeleteOf(String entityName) {
        java.util.List<OnDeleteRef> refs = onDelete.get(entityName);
        return refs == null ? java.util.Collections.<OnDeleteRef>emptyList() : refs;
    }

    /**
     * A count kept on a row of the rows of another entity that point to it:
     * {@code commentCount: long @count(Comment.post, status == PUBLISHED)} on Post.
     */
    public static final class CountRef {
        /** The update that counts the row {@code :id} again. */
        public final String jpql;
        /** The select that locks the row {@code :id} before it is counted. */
        public final String lock;
        /** The counted entity's reference: its identity field (postId), or null for a relation. */
        public final String joinBy;
        /** The relation (post) and the key of the counting entity (postId), for an object relation. */
        public final String relation;

        public final String key;
        /** Post.commentCount, for what is said. */
        public final String counter;

        public CountRef(String jpql, String lock, String joinBy, String relation, String key, String counter) {
            this.jpql = jpql;
            this.lock = lock;
            this.joinBy = joinBy;
            this.relation = relation;
            this.key = key;
            this.counter = counter;
        }

        /** The key of the row a counted row points to, read off it as the language does; null when none. */
        public String idOf(String row, boolean kotlin) {
            if (joinBy != null) return kotlin ? row + "." + joinBy : row + ".get" + cap(joinBy) + "()";
            return kotlin
                    ? row + "." + relation + "?." + key
                    : "(" + row + ".get" + cap(relation) + "() == null ? null : " + row + ".get" + cap(relation)
                            + "().get" + cap(key) + "())";
        }

        private static String cap(String s) {
            return Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
    }

    private java.util.Map<String, java.util.List<CountRef>> counts = java.util.Collections.emptyMap();

    /** The domain's @count fields, by the entity whose rows they count. */
    public EntitySpec knownCounts(java.util.Map<String, java.util.List<CountRef>> byCounted) {
        this.counts =
                byCounted == null ? java.util.Collections.<String, java.util.List<CountRef>>emptyMap() : byCounted;
        return this;
    }

    /** The @count fields that count rows of that entity. */
    public java.util.List<CountRef> countsOf(String entityName) {
        java.util.List<CountRef> refs = counts.get(entityName);
        return refs == null ? java.util.Collections.<CountRef>emptyList() : refs;
    }

    private int signInEntities;

    /** How many entities of the application say @signin - the generated sign-in is written for one only. */
    public EntitySpec knownSignInEntities(int count) {
        this.signInEntities = count;
        return this;
    }

    public int signInEntities() {
        return signInEntities;
    }

    private java.util.List<String> otherLoginEntities = java.util.Collections.emptyList();

    /** The application's entities with @login and @password that do not say @signin. */
    public EntitySpec knownOtherLoginEntities(java.util.List<String> names) {
        this.otherLoginEntities = names == null ? java.util.Collections.<String>emptyList() : names;
        return this;
    }

    public java.util.List<String> otherLoginEntities() {
        return otherLoginEntities;
    }

    private String roleEnum;
    private java.util.List<String> roleConstants;

    /**
     * The enum the application's @signin entity holds its role in, and its
     * constants - the role names @access may use. Null when there is none to
     * check a name against: no @signin entity, or a string role.
     */
    public EntitySpec knownRoles(String enumName, java.util.List<String> constants) {
        this.roleEnum = enumName;
        this.roleConstants = constants;
        return this;
    }

    public String roleEnum() {
        return roleEnum;
    }

    public java.util.List<String> roleConstants() {
        return roleConstants;
    }

    private final java.util.Set<String> optionalEmbeddables = new java.util.HashSet<String>();

    /** Registers a value type (@embeddable) some entity of the model embeds without requiring it. */
    public EntitySpec knownOptionalEmbeddable(String embeddableName) {
        optionalEmbeddables.add(embeddableName);
        return this;
    }

    /**
     * Whether that value type is embedded somewhere as optional - so its columns
     * may be empty there, whatever its own fields require when it is present.
     */
    public boolean embeddedOptionally(String embeddableName) {
        return optionalEmbeddables.contains(embeddableName);
    }

    /** Whether this is a value object a field holds without being required. */
    public boolean isOptionalValue() {
        return hasMeta("embeddable") && embeddedOptionally(getName());
    }

    private final java.util.Set<String> ofEntityAbove = new java.util.HashSet<String>();

    /** Registers a field an entity above this one has, or an @abstract class above that: it is of that entity's row. */
    public EntitySpec knownOfEntityAbove(String field) {
        ofEntityAbove.add(field);
        return this;
    }

    public boolean ofEntityAbove(String field) {
        return ofEntityAbove.contains(field);
    }

    private final java.util.Set<String> inSeveralPlaces = new java.util.HashSet<String>();

    /** Registers a class without a table - a value object, an @abstract one - that is in more than one place. */
    public EntitySpec knownInSeveralPlaces(String className) {
        inSeveralPlaces.add(className);
        return this;
    }

    public boolean inSeveralPlaces(String className) {
        return inSeveralPlaces.contains(className);
    }

    private final java.util.Set<String> inAHistory = new java.util.HashSet<String>();

    /** Registers a value object, or a class one extends, that an @audited entity holds. */
    public EntitySpec knownInAHistory(String className) {
        inAHistory.add(className);
        return this;
    }

    /** Whether Envers keeps the fields of that class: all those of a value object an @audited entity holds. */
    public boolean inAHistory(String className) {
        return inAHistory.contains(className);
    }

    /** Declares a business command; its parameters are parsed like fields. */
    public EntitySpec addCommand(String name, List<Field> params) {
        List<FieldSpec> specs = new ArrayList<FieldSpec>();
        if (params != null) {
            for (Field f : params) specs.add(new FieldSpec(f, this));
        }
        String dto = getName() + Character.toUpperCase(name.charAt(0)) + name.substring(1) + "Command";
        commands.add(new CommandSpec(name, java.util.Collections.unmodifiableList(specs), dto));
        return this;
    }

    private final java.util.Map<String, String> typePackages = new java.util.HashMap<String, String>();

    /** Where a type a command names lives, so a file that does not import it can write it in full. */
    public EntitySpec typePackage(String simpleName, String pkg) {
        if (simpleName != null && pkg != null && !pkg.isEmpty()) typePackages.put(simpleName, pkg);
        return this;
    }

    public String typePackageOf(String simpleName) {
        return typePackages.get(simpleName);
    }

    /** The business commands, in the order the DSL declares them. */
    public List<CommandSpec> commands() {
        return java.util.Collections.unmodifiableList(commands);
    }

    /**
     * Adds a field written as the DSL writes it - field("orderId", "string(36) @id").
     * For a rule set's own tests, which build a model without a project.
     */
    public EntitySpec field(String name, String dsl) {
        return addField(DslFieldLine.PARSER.parse(name, dsl));
    }

    /** The DSL loader's own field parser, reached from here. */
    private static final class DslFieldLine extends io.elasticore.base.model.loader.module.AbstractModelLoader {
        static final DslFieldLine PARSER = new DslFieldLine();

        Field parse(String name, String dsl) {
            return parseFieldLine(name, dsl, null);
        }
    }

    /** Adds a field inherited from the parent entity (@extend). */
    public EntitySpec addParentField(Field field) {
        this.fields.add(new FieldSpec(field, this, true));
        return this;
    }

    public EntitySpec parent(String parentEntityName) {
        this.parentName = parentEntityName;
        return this;
    }

    public EntitySpec domain(String lowerName, String pascalName) {
        this.domainName = lowerName;
        this.domainClassName = pascalName;
        return this;
    }

    public EntitySpec pkg(String artifact, String packageName) {
        this.packages.put(artifact, packageName);
        return this;
    }

    /**
     * The entity a @rollup(entity=X) without @extend folds into, when the 3.0 code extends it (SpecFactory decides:
     * an entity without a key of its own, over JPA and MyBatis, not MongoDB); null otherwise.
     */
    public EntitySpec rollupParent(String entityName) {
        this.rollupParent = entityName;
        return this;
    }

    /**
     * The class the entity extends: the one its @extend names, or else the entity its @rollup(entity=X) folds into
     * (rollupParent). 2.x reads the parent so (EntitySrcFilePublisher.getExtendInfo), and the model gives the entity
     * X's fields on that reading (AbstractDataModel), so its DTO and its mapper have them (issue 478). Every 3.0
     * artifact that asks for the parent gets this answer.
     */
    public String parentName() {
        return parentName != null ? parentName : rollupParent;
    }

    /**
     * The parent set by parent(...) - the @extend - alone. The 2.x-compatible entity reads a @rollup target after
     * it, its own way.
     */
    public String declaredParentName() {
        return parentName;
    }

    public String domainName() {
        return domainName;
    }

    public String domainClassName() {
        return domainClassName;
    }

    public String pkg(String artifact) {
        return packages.get(artifact);
    }

    /** Entity name with the first letter lower-cased, e.g. Comment -> comment. */
    public String varName() {
        return name.isEmpty() ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    /** The primary key field (first field with @id/@pk), or null. */
    public FieldSpec pkField() {
        for (FieldSpec f : fields) {
            if (f.hasDsl("id") || f.hasDsl("pk")) return f;
        }
        return null;
    }

    /** The type of the related entity's key and its package (null for a type of no package), by the key that is a relation. */
    private final java.util.Map<String, String[]> relatedKeys = new java.util.HashMap<String, String[]>();

    /** Registers what a key that is a relation is in the entity's key class: the related entity's key. */
    public EntitySpec relatedKey(String fieldName, String type, String pkg) {
        relatedKeys.put(fieldName, new String[] {type, pkg});
        return this;
    }

    /**
     * The type of a key field in the key class (&lt;Entity&gt;Identity): the field's own, or, for a relation
     * (bill: Bill @id @ManyToOne), the related entity's key's. JPA asks for that: the row is found by the key's
     * value, and with the entity in its place Hibernate kept a serialized entity in a column of its own.
     */
    public String keyTypeName(FieldSpec f) {
        String[] related = relatedKeys.get(f.name());
        return related == null ? f.typeName() : related[0];
    }

    /** The class to import for keyTypeName, or null for none; for a key that is a relation. */
    public String relatedKeyImport(FieldSpec f) {
        String[] related = relatedKeys.get(f.name());
        return related == null || related[1] == null ? null : related[1] + "." + related[0];
    }

    /** Whether the key field is a relation, whose key stands for it in the key class. */
    public boolean isRelatedKey(FieldSpec f) {
        return relatedKeys.containsKey(f.name());
    }

    /** Number of primary key fields; more than one means an @IdClass composite key. */
    public int pkCount() {
        int n = 0;
        for (FieldSpec f : fields) {
            if (f.hasDsl("id") || f.hasDsl("pk")) n++;
        }
        return n;
    }

    /** Every primary key field, in declaration order - the order the generated <Entity>Identity class lists them in. */
    public List<FieldSpec> pkFields() {
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (FieldSpec f : fields) {
            if (f.hasDsl("id") || f.hasDsl("pk")) out.add(f);
        }
        return out;
    }

    /**
     * The key 2.x finds for the entity (Entity.getPkField): its own primary key
     * fields or, when it declares none, those it inherits through @extend, so
     * that a child of an entity with a key is addressed by that key.
     */
    public List<FieldSpec> pkFieldsOrInherited() {
        List<FieldSpec> own = pkFields();
        if (!own.isEmpty()) return own;
        List<FieldSpec> inherited = new ArrayList<FieldSpec>();
        for (FieldSpec f : allFields()) {
            if (f.hasDsl("id") || f.hasDsl("pk")) inherited.add(f);
        }
        return inherited;
    }

    /**
     * The key the 3.0 code writes the entity's repository, service and controller by: its own or, over JPA, the one
     * it inherits through @extend or from its @rollup target, as 2.x serves such a child (issue 475). Empty for a
     * subclass of an @abstract(entity), whose rows are served through that root, and for such a child over MyBatis
     * and MongoDB, which read and write a row by a key of the entity's own.
     */
    public List<FieldSpec> servedKey() {
        RulesConfig.Persistence store = RulesConfig.persistenceOfMode(config("mode"));
        boolean byOwnKeyOnly = abstractEntityAbove != null
                || store == RulesConfig.Persistence.MYBATIS
                || store == RulesConfig.Persistence.MONGO;
        return byOwnKeyOnly ? pkFields() : pkFieldsOrInherited();
    }

    /** The first field of servedKey(), or null when there is none. */
    public FieldSpec servedKeyField() {
        List<FieldSpec> key = servedKey();
        return key.isEmpty() ? null : key.get(0);
    }

    /** Whether the 3.0 code has a key to serve the entity by (servedKey). */
    public boolean served() {
        return !servedKey().isEmpty();
    }

    /**
     * The class a composite key is written as: the entity's own &lt;Entity&gt;Identity, or, for an entity without a key
     * of its own (an @extend or @rollup child), that of the model that declared every key field it inherits -
     * Hibernate gives a child its root's id type, and only the root's class is written. 2.x named a
     * &lt;Child&gt;Identity, wrote it without fields, and the project did not compile (issue 509).
     */
    public String identityClassName() {
        String owner = null;
        if (pkCount() == 0) {
            for (FieldSpec f : allFields()) {
                if (!f.hasDsl("id") && !f.hasDsl("pk")) continue;
                String declaring = f.declaringName();
                if (declaring == null || (owner != null && !owner.equals(declaring))) {
                    owner = null;
                    break;
                }
                owner = declaring;
            }
        }
        return (owner == null ? name : owner) + "Identity";
    }

    // ---- entity meta annotations (meta: entity @expose @readonly ...) ----

    private final java.util.Map<String, String> metaAnnotations =
            new java.util.LinkedHashMap<String, String>();

    /** Registers a meta annotation (name lowercase, value may be null). */
    public EntitySpec meta(String name, String value) {
        metaAnnotations.put(name.toLowerCase(java.util.Locale.ROOT), value);
        return this;
    }

    public boolean hasMeta(String name) {
        return metaAnnotations.containsKey(name.toLowerCase(java.util.Locale.ROOT));
    }

    public String metaValue(String name) {
        return metaAnnotations.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    private final java.util.Map<String, String> metaKeyValues = new java.util.LinkedHashMap<String, String>();

    /** Records a meta annotation written as key=value pairs: @access(read=public, ship=admin). */
    public EntitySpec metaKeyValues(String name, String text) {
        if (name != null && text != null) metaKeyValues.put(name.toLowerCase(java.util.Locale.ROOT), text);
        return this;
    }

    /**
     * A meta annotation as written: its value, or its key=value pairs joined
     * as "read=public, ship=admin" - which metaValue answers null for, since
     * the loader keeps pairs apart from a value.
     */
    public String metaText(String name) {
        String value = metaValue(name);
        return value != null ? value : metaKeyValues.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    private final java.util.Map<String, java.util.Map<String, String>> metaProperties =
            new java.util.LinkedHashMap<String, java.util.Map<String, String>>();

    /**
     * Records one key=value parameter of a meta annotation as the loader
     * parsed it: @expose(20, methods="read,search") has the parameter
     * methods = read,search. Kept apart from metaKeyValues, which joins the
     * pairs into one text and so cannot hold a value with a comma.
     */
    public EntitySpec metaProperty(String name, String key, String value) {
        if (name == null || key == null || value == null) return this;
        String annotation = name.toLowerCase(java.util.Locale.ROOT);
        java.util.Map<String, String> props = metaProperties.get(annotation);
        if (props == null) {
            props = new java.util.LinkedHashMap<String, String>();
            metaProperties.put(annotation, props);
        }
        props.put(key, value);
        return this;
    }

    /** One key=value parameter of a meta annotation, or null when it was not written. */
    public String metaProperty(String name, String key) {
        java.util.Map<String, String> props = metaProperties.get(name.toLowerCase(java.util.Locale.ROOT));
        return props == null ? null : props.get(key);
    }

    /** The key=value parameters of a meta annotation, in the order written; empty when none. */
    public java.util.Map<String, String> metaProperties(String name) {
        java.util.Map<String, String> props = metaProperties.get(name.toLowerCase(java.util.Locale.ROOT));
        return props == null
                ? java.util.Collections.<String, String>emptyMap()
                : java.util.Collections.unmodifiableMap(props);
    }

    /**
     * The meta label in other languages, meta: entity @label(en="Pet") -- ...:
     * language -> text, by language in name order; empty when none is written.
     */
    public java.util.Map<String, String> labelTranslations() {
        return labelTranslations;
    }

    private java.util.Map<String, String> labelTranslations = java.util.Collections.emptyMap();

    /** The meta label's translations, as the loader read them (LabelTranslations.of). */
    public EntitySpec labelTranslations(java.util.Map<String, String> translations) {
        this.labelTranslations = translations == null
                ? java.util.Collections.<String, String>emptyMap()
                : java.util.Collections.unmodifiableMap(new java.util.TreeMap<String, String>(translations));
        return this;
    }

    private final java.util.Map<String, java.util.List<String>> metaFlags =
            new java.util.LinkedHashMap<String, java.util.List<String>>();

    /** Records the values a meta annotation holds without '=' beside its pairs. */
    public EntitySpec metaFlags(String name, java.util.List<String> flags) {
        if (name == null || flags == null || flags.isEmpty()) return this;
        metaFlags.put(
                name.toLowerCase(java.util.Locale.ROOT),
                java.util.Collections.unmodifiableList(new java.util.ArrayList<String>(flags)));
        return this;
    }

    /**
     * The values a meta annotation holds without '=' beside its key=value pairs, in
     * order: {@code @ui(menu=sales, order=30, staff)} -> [staff], and its pairs in
     * {@link #metaProperties(String)}. Empty when there are none.
     */
    public java.util.List<String> metaFlags(String name) {
        java.util.List<String> flags = metaFlags.get(name.toLowerCase(java.util.Locale.ROOT));
        return flags == null ? java.util.Collections.<String>emptyList() : flags;
    }

    private final java.util.Map<String, java.util.List<String>> repeatedMeta =
            new java.util.LinkedHashMap<String, java.util.List<String>>();

    /**
     * Registers one occurrence of a meta annotation that may be written more
     * than once on the same entity.
     *
     * The single-valued map above answers with the first occurrence, which is
     * all any 2.x annotation ever needed: writing @expose twice says nothing
     * the first did not. An invariant is the opposite - an aggregate holds
     * several, and each is a separate statement - so the occurrences are kept
     * side by side as well rather than the last one silently winning.
     */
    public EntitySpec metaOccurrence(String name, String value) {
        String key = name.toLowerCase(java.util.Locale.ROOT);
        java.util.List<String> values = repeatedMeta.get(key);
        if (values == null) {
            values = new java.util.ArrayList<String>();
            repeatedMeta.put(key, values);
        }
        values.add(value);
        return this;
    }

    /** Every occurrence of a meta annotation, in declaration order. */
    public java.util.List<String> metaValues(String name) {
        java.util.List<String> values = repeatedMeta.get(name.toLowerCase(java.util.Locale.ROOT));
        if (values != null && !values.isEmpty()) {
            return java.util.Collections.unmodifiableList(values);
        }
        String single = metaValue(name);
        return single == null
                ? java.util.Collections.<String>emptyList()
                : java.util.Collections.singletonList(single);
    }

    /**
     * Annotation lines the DSL carries for the class itself: "jpa:" entries
     * and the env.yml annotation mappings the loader resolved. Rendered as
     * 2.x setNativeAnnotation renders them, in declaration order.
     */
    private final List<String> nativeClassAnnotations = new ArrayList<String>();

    public EntitySpec nativeClassAnnotation(String line) {
        nativeClassAnnotations.add(line);
        return this;
    }

    public List<String> nativeClassAnnotationLines() {
        return nativeClassAnnotations;
    }

    /**
     * Extra imports the DTO carries. Kept as given rather than deduplicated:
     * 2.x repeats an import that two field annotations both ask for, and the
     * committed files show it.
     */
    private final List<String> dtoImports = new ArrayList<String>();

    private boolean testCode;

    /**
     * Whether the domain asks for generated tests. JPACodePublisher reads
     * env.yml's testCode and defaults it to false, so a domain that says
     * nothing gets none.
     */
    public EntitySpec testCode(boolean enabled) {
        this.testCode = enabled;
        return this;
    }

    private String containedIn;

    /**
     * The aggregate this entity belongs to, when it is not one of its own.
     *
     * An entity another entity holds by a cascading relation lives and dies
     * with that one - the DSL already says so for JPA's sake, and it is the
     * same statement a domain model makes when it draws an aggregate.
     */
    public EntitySpec containedIn(String rootName) {
        this.containedIn = rootName;
        return this;
    }

    /**
     * The aggregate this entity belongs to, as the DSL says or as the model
     * implies.
     *
     * Two annotations, each saying one thing: @root is a root, and
     * @aggregate(Order) is part of Order. Either one wins over the boundary
     * read off cascade, which is a persistence decision that usually
     * coincides with the domain one and sometimes does not.
     *
     * A bare @aggregate is read as @root. It is the same statement and
     * someone will write it.
     */
    public String containedIn() {
        if (hasMeta("root")) return null;

        if (hasMeta("aggregate")) {
            String declared = metaValue("aggregate");
            return (declared == null || declared.trim().isEmpty()) ? null : declared.trim();
        }
        return containedIn;
    }

    /**
     * Whether this entity is reached directly or only through another.
     *
     * A root is what a repository loads and a transaction is drawn around; a
     * member is reached by navigating from one. An @embeddable has no identity
     * at all, so it is neither.
     */
    public boolean aggregateRoot() {
        return containedIn() == null && !hasMeta("embeddable");
    }

    /**
     * The domain events this root declares with @event, by name as the class
     * carries it: @event(Confirmed(totalAmount), Shipped) answers
     * [Confirmed, Shipped]. Empty for a member, an embeddable, or an entity
     * without an identity - only a root raises events.
     */
    public List<String> events() {
        String declared = metaValue("event");
        if (!hasMeta("event") || !aggregateRoot() || pkField() == null
                || declared == null || declared.trim().isEmpty()) {
            return java.util.Collections.emptyList();
        }
        return eventNames(declared);
    }

    /**
     * The event names of an @event value, payloads dropped and capitalised:
     * "placed(total), Shipped" answers [Placed, Shipped]. Shared with the
     * context map, which reads other contexts' events off their entities.
     */
    public static List<String> eventNames(String declared) {
        List<String> out = new ArrayList<String>();
        if (declared == null) return out;
        int depth = 0;
        StringBuilder cur = new StringBuilder();
        for (char ch : (declared + ",").toCharArray()) {
            if (ch == '(') depth++;
            if (ch == ')') depth--;
            if (ch == ',' && depth == 0) {
                String name = cur.toString().trim();
                int paren = name.indexOf('(');
                if (paren >= 0) name = name.substring(0, paren).trim();
                if (!name.isEmpty()) out.add(Character.toUpperCase(name.charAt(0)) + name.substring(1));
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        return out;
    }

    /** The class generated for one of {@link #events()}: SalesOrderShippedEvent. */
    public String eventClassName(String event) {
        return String.format("%s%sEvent", getName(), event);
    }

    /** Where the event classes are generated: namespace event, else the entity's. */
    public String eventPackage() {
        String pkg = pkg("event");
        return (pkg == null || pkg.isEmpty()) ? pkg("entity") : pkg;
    }

    public boolean testCode() {
        return testCode;
    }

    private final java.util.Map<String, String> configValues = new java.util.HashMap<String, String>();
    private ConfigSource configSource;

    /** Where config(key) reads the domain's env.yml; set by the generator. */
    public EntitySpec configSource(ConfigSource source) {
        this.configSource = source;
        return this;
    }

    /** A setting for this spec alone - for a rule set's own tests. */
    public EntitySpec config(String key, String value) {
        if (value != null) configValues.put(key, value);
        return this;
    }

    /**
     * A setting from the domain's env.yml config section, by dotted key:
     * config("acme.topicPrefix") reads elasticore.config.acme.topicPrefix.
     * Null when it is not set.
     */
    public String config(String key) {
        String v = configValues.get(key);
        if (v == null && configSource != null) v = configSource.get(key);
        return v;
    }

    private boolean searchPageable;

    /**
     * Whether the entity's search DTO declares a page size. The service
     * returns a Page when it does and a List when it does not, so the test
     * has to read the same signal - @expose alone is not it.
     */
    public EntitySpec searchPageable(boolean pageable) {
        this.searchPageable = pageable;
        return this;
    }

    public boolean searchPageable() {
        return searchPageable;
    }

    private int mapperOrdinal = 1;

    /**
     * Which DTO of the entity this spec is, counting from one within the
     * domain. The reverse mapper methods of the second and later DTOs carry
     * the ordinal, because their list overloads erase to the same signature.
     */
    public EntitySpec mapperOrdinal(int ordinal) {
        this.mapperOrdinal = ordinal;
        return this;
    }

    public int mapperOrdinal() {
        return mapperOrdinal;
    }

    private String keyDtoClassName;

    /**
     * The key DTO is the same file as the DTO with only the key fields in it,
     * so it is rendered by the same rules with this name set. Null means the
     * spec is rendering the DTO itself.
     */
    public EntitySpec keyDtoClassName(String name) {
        this.keyDtoClassName = name;
        return this;
    }

    public String keyDtoClassName() {
        return keyDtoClassName;
    }

    private String dtoClassName;

    /**
     * The DTO's own declared name. A DTO of an entity is conventionally
     * <Entity>DTO, but one declared in its own right is whatever it says.
     */
    public EntitySpec dtoClassName(String name) {
        this.dtoClassName = name;
        return this;
    }

    public String dtoClassName() {
        return dtoClassName == null ? String.format("%sDTO", name) : dtoClassName;
    }

    private String searchDtoClassName;

    /** The search DTO's own declared name. */
    public EntitySpec searchDtoClassName(String name) {
        this.searchDtoClassName = name;
        return this;
    }

    public String searchDtoClassName() {
        return searchDtoClassName == null ? String.format("%sSrchDTO", name) : searchDtoClassName;
    }

    private final List<String> nativeEntityAnnotations = new ArrayList<String>();

    /** An annotation the DSL hands to the entity class as written. */
    public EntitySpec nativeEntityAnnotation(String line) {
        nativeEntityAnnotations.add(line);
        return this;
    }

    public List<String> nativeEntityAnnotationLines() {
        return nativeEntityAnnotations;
    }

    private ClassLines classLines;

    /** The lines the 3.0 code of the entity has, those of its frames with them (ClassLines). */
    public EntitySpec classLines(ClassLines lines) {
        this.classLines = lines;
        return this;
    }

    /** Null for a spec no model made. */
    public ClassLines classLines() {
        return classLines;
    }

    /** As nativeEntityAnnotationLines, of the 3.0 code: what the class of the entity has, or its two halves. */
    public List<String> writtenClassLines() {
        return classLines == null ? nativeEntityAnnotations : classLines.written();
    }

    private String docLabel;
    private String docDescription;
    private String parentImport;

    /** The label text of the class javadoc, as MetaInfo carries it. */
    public EntitySpec docLabel(String label) { this.docLabel = label; return this; }
    public String docLabel() { return docLabel; }

    /** The description text of the class javadoc. */
    public EntitySpec docDescription(String description) { this.docDescription = description; return this; }
    public String docDescription() { return docDescription; }

    private String describedAs;

    /** What the model says about the entity beside its label (MetaInfo.describedAs), or null (issue 569). */
    public EntitySpec describedAs(String text) {
        this.describedAs = text;
        return this;
    }

    public String describedAs() {
        return describedAs;
    }

    /** The FQCN a cross-domain parent is imported by, or null. */
    public EntitySpec parentImport(String fqcn) { this.parentImport = fqcn; return this; }
    public String parentImport() { return parentImport; }

    private Integer searchPageSize;

    /**
     * Page size of a search DTO: from @searchable(pageSize=N), or the default
     * 100 when it only says pageable. Null when the search does not page.
     */
    public EntitySpec searchPageSize(Integer size) {
        this.searchPageSize = size;
        return this;
    }

    public Integer searchPageSize() {
        return searchPageSize;
    }

    /** The largest page a search answers when neither @expose(maxPageSize=N) nor env.yml config: maxPageSize says one. */
    public static final int DEFAULT_MAX_PAGE_SIZE = 1000;

    /** The runtime library's pageable interface, which carries maxPageSize() as the generated one does. */
    public static final String RUNTIME_PAGEABLE_INTERFACE = "io.elasticore.springboot3.dto.PageableObject";

    private Integer declaredMaxPageSize;

    /**
     * The {@code @expose(maxPageSize=N)} of the entity a search DTO searches, else the domain's env.yml
     * {@code config: maxPageSize}: copied onto the search DTO's spec, and onto the entity's for its export.
     */
    public EntitySpec declaredMaxPageSize(Integer size) {
        this.declaredMaxPageSize = size;
        return this;
    }

    /**
     * The maximum copied from the searched entity (its {@code @expose(maxPageSize=N)}, else the domain's), else this
     * spec's own. Null when none says one, or what it says is not a whole number 1 or more.
     */
    public Integer declaredMaxPageSize() {
        if (declaredMaxPageSize != null) return declaredMaxPageSize;
        Integer exposed = maxPageSizeOf(metaProperties("expose"));
        return exposed != null ? exposed : maxPageSizeOf(metaProperties("service"));
    }

    /** maxPageSize=N among an @expose's parameters, as a whole number 1 or more; null otherwise. */
    public static Integer maxPageSizeOf(java.util.Map<String, String> expose) {
        String text = maxPageSizeText(expose);
        if (text == null) return null;
        try {
            int n = Integer.parseInt(text);
            return n >= 1 ? Integer.valueOf(n) : null;
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /** The maxPageSize=... text among an @expose's parameters, quotes taken off; null when it is not there. */
    public static String maxPageSizeText(java.util.Map<String, String> expose) {
        for (java.util.Map.Entry<String, String> en : expose.entrySet()) {
            if ("maxPageSize".equalsIgnoreCase(en.getKey()) && en.getValue() != null) {
                String v = en.getValue().trim();
                if (v.length() >= 2 && (v.startsWith("\"") || v.startsWith("'"))) v = v.substring(1, v.length() - 1);
                return v.trim();
            }
        }
        return null;
    }

    /**
     * The largest page this search answers: @expose(maxPageSize=N), else the domain's config: maxPageSize, else
     * 1000 - and never less than the search's own default page size, so a search that names no page size still
     * answers. Null when the search does not page.
     */
    public Integer maxPageSize() {
        if (searchPageSize == null) return null;
        Integer declared = declaredMaxPageSize();
        int max = declared != null ? declared.intValue() : DEFAULT_MAX_PAGE_SIZE;
        return Math.max(max, searchPageSize.intValue());
    }

    /**
     * Whether the search DTO's pageable interface has maxPageSize(): the generated PageableObject, or the runtime
     * library's. An interface the project wrote itself bounds its pages itself.
     */
    public boolean pageableHasMaxPageSize() {
        String p = pageableInterface;
        return p == null || p.isEmpty() || RUNTIME_PAGEABLE_INTERFACE.equals(p);
    }

    /**
     * Whether the search DTO overrides maxPageSize(): it pages, its interface has the method, and its maximum is
     * not the interface's own - 1000 for the generated PageableObject. The runtime library's has no bound of its
     * own, so the 2.x-compatible search DTOs on it page as before, and every 3.0 one on it says its maximum.
     */
    public boolean overridesMaxPageSize() {
        Integer max = maxPageSize();
        if (max == null || !pageableHasMaxPageSize()) return false;
        return max.intValue() != DEFAULT_MAX_PAGE_SIZE || RUNTIME_PAGEABLE_INTERFACE.equals(pageableInterface);
    }

    private String defaultSort;

    /**
     * The order a search answers in when the request names none: @sort on
     * the entity or the search DTO, as a sortCode ("orderDate-,name+").
     * Null when neither says one - the search is unsorted, as before.
     */
    public EntitySpec defaultSort(String sortCode) {
        this.defaultSort = sortCode;
        return this;
    }

    public String defaultSort() {
        return defaultSort;
    }

    private String pageableInterface;
    private String sortableInterface;

    /** env.yml config.interface.pageable, when the project owns one. */
    public EntitySpec pageableInterface(String name) {
        this.pageableInterface = name;
        return this;
    }

    public String pageableInterface() {
        return pageableInterface;
    }

    /** env.yml config.interface.sortable, when the project owns one. */
    public EntitySpec sortableInterface(String name) {
        this.sortableInterface = name;
        return this;
    }

    public String sortableInterface() {
        return sortableInterface;
    }

    public EntitySpec dtoImport(String packageName) {
        dtoImports.add(packageName);
        return this;
    }

    /** Adds the import unless the spec already carries it. */
    public EntitySpec dtoImportOnce(String packageName) {
        if (!dtoImports.contains(packageName)) dtoImports.add(packageName);
        return this;
    }

    public List<String> dtoImports() {
        return dtoImports;
    }

    // ---- env.yml config values relevant to emission ----

    private String apiPath;
    private boolean jsonView;
    private String tablePrefix = "";

    public EntitySpec tablePrefix(String prefix) {
        this.tablePrefix = prefix == null ? "" : prefix;
        return this;
    }

    /** env.yml config.table.prefix, e.g. "cms_"; empty when unset. */
    public String tablePrefix() {
        return tablePrefix;
    }

    /**
     * The table the entity maps to: the prefix, then what @table names or the
     * snake-cased name - as 2.x names it, so a project keeps its tables.
     */
    public String tableName() {
        String explicit = metaValue("table");
        String name = explicit != null && !explicit.isEmpty()
                ? explicit
                : io.elasticore.base.util.StringUtils.camelToSnake(getName());
        return tablePrefix + name;
    }

    public EntitySpec apiPath(String apiPath) {
        this.apiPath = apiPath;
        return this;
    }

    /** env.yml config.apiPath, default "/api" as in ControlSrcPublisher. */
    public String apiPath() {
        return apiPath == null ? "/api" : apiPath;
    }

    private boolean pageable;
    private String searchResultDtoName;

    /** True when the search DTO declares a page size, so search returns a Page. */
    public EntitySpec pageable(boolean pageable) {
        this.pageable = pageable;
        return this;
    }

    public boolean pageable() {
        return pageable;
    }

    /**
     * What a search DTO's sort may name - the properties the search's response shows, its key and
     * its default order - or null where the run did not work it out (the 2.x-compatible output, a
     * search DTO of no entity): then any.
     */
    private List<String> sortableProperties;

    public EntitySpec sortableProperties(List<String> properties) {
        this.sortableProperties = properties == null ? null : new ArrayList<String>(properties);
        return this;
    }

    public List<String> sortableProperties() {
        return sortableProperties == null ? null : java.util.Collections.unmodifiableList(sortableProperties);
    }

    /** Dedicated search-result DTO name, or null to fall back to the plain DTO. */
    public EntitySpec searchResultDtoName(String name) {
        this.searchResultDtoName = name;
        return this;
    }

    public String searchResultDtoName() {
        return searchResultDtoName;
    }

    public EntitySpec jsonView(boolean enabled) {
        this.jsonView = enabled;
        return this;
    }

    public boolean jsonView() {
        return jsonView;
    }

    private String jsonViewConfig = "false";

    /** env.yml config.jsonview: "false", "true" or "auto". */
    public EntitySpec jsonViewConfig(String value) {
        this.jsonViewConfig = value == null ? "false" : value;
        return this;
    }

    /**
     * Effective JsonView mode of the DTO, resolved as
     * {@code SrcFilePublisher.resolveJsonViewMode} does: the DTO's own
     * {@code @jsonview} meta wins over the env.yml config, and anything that
     * is neither "false" nor "auto" means manual mode.
     *
     * @return "false", "true" (manual) or "auto"
     */
    public String jsonViewMode() {
        if (hasMeta("jsonview")) {
            String v = metaValue("jsonview");
            // A bare @jsonview selects manual mode.
            if (v == null || v.isEmpty()) return "true";
            if ("false".equalsIgnoreCase(v)) return "false";
            if ("auto".equalsIgnoreCase(v)) return "auto";
            return "true";
        }
        if ("auto".equalsIgnoreCase(jsonViewConfig)) return "auto";
        if ("true".equalsIgnoreCase(jsonViewConfig)) return "true";
        return "false";
    }

    private String viewMode;
    private boolean viewModeSaid;
    private java.util.Map<String, Field> viewedFields;

    /**
     * How the 3.0 output reads a DTO's views (JsonViews): the mode, with the @jsonview of the entity the DTO shows
     * counted, whether the model says it in so many words, and the entity's fields, whose @view counts for a DTO field
     * that says none.
     */
    public EntitySpec viewed(String mode, boolean said, java.util.Map<String, Field> entityFields) {
        this.viewMode = mode;
        this.viewModeSaid = said;
        this.viewedFields = entityFields;
        return this;
    }

    /** "false", "true" or "auto", or null where nothing told the spec: then {@link #jsonViewMode()} is what it is. */
    public String viewMode() {
        return viewMode;
    }

    public boolean viewModeSaid() {
        return viewModeSaid;
    }

    public java.util.Map<String, Field> viewedFields() {
        return viewedFields;
    }

    public String getName() {
        return name;
    }

    /** Entity name in constant form, e.g. Bookmark -> BOOKMARK. */
    public String constantName() {
        return name.toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * The fields the spec is of: those an entity's class declares, without what it takes over from a class it extends;
     * those of a DTO, an enumeration or a message, which are all it has. A rule about what an entity is, stores, answers
     * or checks asks {@link #allFields()} or {@link #rowFields()} (OwnFieldsTest keeps the list of those that ask this).
     */
    public List<FieldSpec> ownFields() {
        return fields;
    }

    private boolean commandParameters;

    /** Says that the DTO holds a command's parameters, which the service hands to the entity one by one. */
    public EntitySpec commandParameters(boolean holds) {
        this.commandParameters = holds;
        return this;
    }

    /** Whether generated code reads the DTO's field: the mapper one its entity has, the service a command's. */
    public boolean readsDtoField(FieldSpec f) {
        return commandParameters || (viewedFields != null && viewedFields.containsKey(f.name()));
    }

    /** The same as ownFields(), by the name a project's own rule set calls it by. */
    public List<FieldSpec> fields() {
        return ownFields();
    }

    public boolean isKnownEntity(String typeName) {
        return knownEntities.contains(typeName);
    }

    // ---- DTO side of the mapper ----------------------------------------

    /**
     * Fields of the matching DTO. The mapper walks the fields of whichever
     * model it is writing INTO, so the forward direction follows this list and
     * the reverse direction follows the entity's own. They differ whenever the
     * DTO adds @ref fields or drops template fields with "--".
     */
    private final List<FieldSpec> dtoFields = new ArrayList<FieldSpec>();

    public EntitySpec addDtoField(Field field) {
        this.dtoFields.add(new FieldSpec(field, this));
        return this;
    }

    /** Adds a DTO field inherited through the template's parent entity. */
    public EntitySpec addParentDtoField(Field field) {
        this.dtoFields.add(new FieldSpec(field, this, true));
        return this;
    }

    /** DTO fields, falling back to the entity's own when none were declared. */
    public List<FieldSpec> dtoFields() {
        return dtoFields.isEmpty() ? fields : dtoFields;
    }

    /**
     * Every field the entity answers for, inherited ones included.
     *
     * The entity file declares only its own - the rest arrive through
     * extends - but anything describing the entity as a table, like the Q
     * class, has to name all of them.
     */
    private final List<FieldSpec> allFields = new ArrayList<FieldSpec>();

    public EntitySpec addAllField(Field field) {
        this.allFields.add(new FieldSpec(field, this));
        return this;
    }

    public List<FieldSpec> allFields() {
        return allFields.isEmpty() ? fields : allFields;
    }

    private final java.util.Set<String> takenOver = new java.util.HashSet<String>();

    /** A field an @abstract class above declares (SpecFactory.framesAbove). */
    public EntitySpec takesOver(String fieldName) {
        takenOver.add(fieldName);
        return this;
    }

    /** Whether the field comes from an @abstract class above, which has no rows: this entity's class answers for it. */
    public boolean takesOver(FieldSpec f) {
        return takenOver.contains(f.name());
    }

    private final java.util.Map<String, String> answeredAbove = new java.util.HashMap<String, String>();

    /** A field a class above with rows of its own answers for: one it declares, or takes over itself. */
    public EntitySpec answeredAbove(String fieldName, String entityName) {
        answeredAbove.put(fieldName, entityName);
        return this;
    }

    /** The class above that answers for the field, or null where this entity's own does. */
    public String answeredAbove(FieldSpec f) {
        return answeredAbove.get(f.name());
    }

    /** Whether the class above, or the entity's own (null), has the field: it answers for it, or extends what does. */
    public boolean isAtOrAbove(FieldSpec f, String above) {
        return classesWithRowsAbove.indexOf(answeredAbove(f)) >= classesWithRowsAbove.indexOf(above);
    }

    /**
     * The fields the entity's class answers for: its own, then those of the @abstract classes above it. A class above
     * with rows of its own answers for what it declares: its methods are called through super.
     */
    public List<FieldSpec> rowFields() {
        if (allFields.isEmpty()) return fields;
        java.util.Set<String> own = new java.util.HashSet<String>();
        for (FieldSpec f : fields) own.add(f.name());
        List<FieldSpec> out = new ArrayList<FieldSpec>();
        for (FieldSpec f : allFields) {
            if (own.contains(f.name()) || takesOver(f)) out.add(f);
        }
        return out;
    }

    /** A field as the entity's class reads it: one it takes over is private to the class that declares it, in Java. */
    public String held(FieldSpec f, boolean kotlin) {
        return kotlin || !isAbove(f) ? "this." + f.name() : "this.get" + f.capitalName() + "()";
    }

    /** Whether a class above declares the field: this one's own is read and written by its name. */
    private boolean isAbove(FieldSpec f) {
        for (FieldSpec own : fields) {
            if (own.name().equals(f.name())) return false;
        }
        return true;
    }

    /** The assignment of a field in the entity's class, as {@link #held} reads it. */
    public String hold(FieldSpec f, String value, boolean kotlin) {
        return kotlin || !isAbove(f)
                ? "this." + f.name() + " = " + value
                : "this.set" + f.capitalName() + "(" + value + ")";
    }

    private final List<String> classesWithRowsAbove = new ArrayList<String>();

    /** A class above with rows of its own, the nearest first. */
    public EntitySpec rowsAbove(String entityName) {
        classesWithRowsAbove.add(entityName);
        return this;
    }

    /** The first class above with rows of its own, or null. */
    public String rowsAbove() {
        return classesWithRowsAbove.isEmpty() ? null : classesWithRowsAbove.get(0);
    }

    private boolean ofNoEntity;

    /** Says that the spec is a DTO's that shows no entity: a request or an answer of its own, or a command's parameters. */
    public EntitySpec ofNoEntity(boolean none) {
        this.ofNoEntity = none;
        return this;
    }

    /** Whether the spec is that of a DTO that shows no entity. */
    public boolean ofNoEntity() {
        return ofNoEntity;
    }

    /**
     * Whether the spec carries its entity's own field list (addAllField) - a DTO's spec does, beside the DTO's
     * fields it walks - so that allFields() is the entity's and not a fallback to the fields walked.
     */
    public boolean knowsEntityFields() {
        return !allFields.isEmpty();
    }

    /** DTO names of the model, mapped to the entity of their @template ("" when none). */
    private final java.util.Map<String, String> knownDtos =
            new java.util.LinkedHashMap<String, String>();

    public EntitySpec knownDto(String dtoName, String templateEntityName) {
        knownDtos.put(dtoName, templateEntityName == null ? "" : templateEntityName);
        return this;
    }

    public boolean isKnownDto(String name) {
        return knownDtos.containsKey(name);
    }

    /** Entity behind a DTO's @template, or "" when the DTO declares none. */
    public String dtoTemplateEntity(String dtoName) {
        String v = knownDtos.get(dtoName);
        return v == null ? "" : v;
    }

    /**
     * Which aggregate each entity of the model belongs to, a root mapping to
     * itself.
     *
     * A rule looking at a field knows the type it points at and nothing else,
     * so without this it has to guess the boundary from whatever the relation
     * happens to declare - which is how three rules came to read @cascade
     * while a fourth read @aggregate, and a boundary the DSL stated plainly
     * was honoured in one place and ignored in the others.
     */
    private final java.util.Map<String, String> aggregateOfEntity =
            new java.util.LinkedHashMap<String, String>();

    public EntitySpec knownAggregate(String entityName, String rootName) {
        aggregateOfEntity.put(entityName, rootName == null ? entityName : rootName);
        return this;
    }

    /** The root of the aggregate this entity belongs to, or null if unknown. */
    public String aggregateOf(String entityName) {
        return aggregateOfEntity.get(entityName);
    }

    /** The root of this entity's own aggregate; its own name when it is one. */
    public String ownAggregate() {
        String root = aggregateOfEntity.get(getName());
        if (root != null) return root;
        String held = containedIn();
        return held == null ? getName() : held;
    }

    /** Whether anything is known about which aggregate a type belongs to. */
    public boolean knowsAggregateOf(String typeName) {
        return aggregateOfEntity.containsKey(typeName);
    }

    /**
     * Whether a type belongs to this entity's own aggregate instance.
     *
     * The single question every boundary rule asks, in one place, because
     * asking it three ways got three answers.
     *
     * Comparing which aggregate two types belong to is not enough: a root
     * pointing at its own type points at a DIFFERENT instance of it. A
     * category is not its own parent, and a category tree is not one
     * aggregate - read the other way it made every parent cascade deletes
     * into its children, which is not what the model said.
     *
     * An @abstract class has no aggregate: what it declares is in that of the
     * entity that extends it.
     */
    public boolean sameAggregate(String typeName) {
        String theirs = aggregateOf(typeName);
        for (String row : heirs) {
            String root = aggregateOf(row);
            if (theirs != null && theirs.equals(root == null ? row : root) && !typeName.equals(row)) return true;
        }
        if (theirs == null || !theirs.equals(ownAggregate())) return false;
        return !typeName.equals(getName());
    }

    private final List<String> heirs = new ArrayList<String>();

    public EntitySpec heir(String entityName) {
        if (!heirs.contains(entityName)) heirs.add(entityName);
        return this;
    }

    /** The entities with rows that extend an @abstract class; none for any other spec. */
    public List<String> heirs() {
        return heirs;
    }

    /** Primary key field name per entity, needed to resolve @ref(rel.pk). */
    private final java.util.Map<String, String> entityPkFields =
            new java.util.HashMap<String, String>();

    public EntitySpec knownEntityPk(String entityName, String pkFieldName) {
        entityPkFields.put(entityName, pkFieldName);
        return this;
    }

    public String pkFieldOf(String entityName) {
        return entityPkFields.get(entityName);
    }

    /**
     * The identity field of every entity in the model, for rules that write
     * into another entity - an aggregate member written through its root.
     *
     * Kept apart from {@link #pkFieldOf}, which the base mapper consults and
     * which is populated only where 2.x populated it: filling that one in for
     * every entity would change what the compatibility bundle writes.
     */
    private final java.util.Map<String, String> entityKeys = new java.util.HashMap<String, String>();

    public EntitySpec knownEntityKey(String entityName, String keyFieldName) {
        entityKeys.put(entityName, keyFieldName);
        return this;
    }

    public String keyFieldOf(String entityName) {
        return entityKeys.get(entityName);
    }

    /**
     * {@code @abstract(entity)}: an abstract {@code @Entity}, the root of a hierarchy that is
     * never stored as itself. Its rows are its subclasses', read together through its repository.
     */
    public boolean isAbstractEntity() {
        return hasMeta("abstract")
                && "entity"
                        .equalsIgnoreCase(String.valueOf(metaValue("abstract")).trim());
    }

    /** Plain {@code @abstract}: a frame for inheritance, with no table and nothing to query. */
    public boolean isMappedSuperclass() {
        return hasMeta("abstract") && !isAbstractEntity();
    }

    /** The {@code @abstract(entity)} this entity extends, through any number of {@code @extend}, or null. */
    private String abstractEntityAbove;

    public EntitySpec abstractEntityAbove(String rootName) {
        this.abstractEntityAbove = rootName;
        return this;
    }

    public String abstractEntityAbove() {
        return abstractEntityAbove;
    }

    private String hierarchyStrategy;
    private String hierarchyRootTable;
    private boolean hierarchyRootDeleted;

    /**
     * What a subclass needs of the {@code @abstract(entity)} above it: the root's
     * {@code @jpa:Inheritance} text (JOINED or TABLE_PER_CLASS), its table, and whether
     * it has the {@code @deleted} field (its own, or an {@code @abstract} frame's above it).
     */
    public EntitySpec abstractEntityRoot(String inheritance, String table, boolean deleted) {
        this.hierarchyStrategy = inheritance;
        this.hierarchyRootTable = table;
        this.hierarchyRootDeleted = deleted;
        return this;
    }

    /** The root's @jpa:Inheritance text as taught (abstractEntityRoot), or null. */
    public String abstractEntityRootInheritance() {
        return hierarchyStrategy;
    }

    /** The root's table as taught (abstractEntityRoot), or null. */
    public String abstractEntityRootTable() {
        return hierarchyRootTable;
    }

    /** Whether the root above has the @deleted field, as taught (abstractEntityRoot). */
    public boolean abstractEntityRootDeleted() {
        return hierarchyRootDeleted;
    }

    private final java.util.Set<String> abstractEntities = new java.util.HashSet<String>();

    public EntitySpec knownAbstractEntity(String entityName) {
        abstractEntities.add(entityName);
        return this;
    }

    /** For a DTO's or a mapper's spec, which carries the DTO's meta and cannot read the entity's. */
    public boolean isKnownAbstractEntity(String entityName) {
        return abstractEntities.contains(entityName);
    }

    /**
     * The entities this one's to-one relations point at, whole - for code
     * that reads their rows in the same statement (a MyBatis mapper's join),
     * which needs their table and columns rather than their name.
     */
    private final java.util.Map<String, EntitySpec> relatedSpecs = new java.util.HashMap<String, EntitySpec>();

    public EntitySpec knownRelated(String entityName, EntitySpec spec) {
        if (entityName != null && spec != null) relatedSpecs.put(entityName, spec);
        return this;
    }

    /**
     * A search DTO's spec under MyBatis or MongoDB: the entity it searches, related as the mapper XML or the
     * repository reads it - SearchFlags asks it whether that query can ask each @searchFlag. Null elsewhere.
     */
    private EntitySpec searchedEntity;

    public EntitySpec searchedEntity(EntitySpec entity) {
        this.searchedEntity = entity;
        return this;
    }

    public EntitySpec searchedEntity() {
        return searchedEntity;
    }

    /** The mapping of a row's own DTO, or of a value object's, by the type's name. Null outside of a mapper. */
    private java.util.function.Function<String, SourceCode> ownMappings;

    public EntitySpec ownMappings(java.util.function.Function<String, SourceCode> byType) {
        this.ownMappings = byType;
        return this;
    }

    /** How a request writes the type through its own DTO (SourceCode.takes), or null: nothing is known of it. */
    public SourceCode ownMappingOf(String type) {
        return ownMappings == null ? null : ownMappings.apply(type);
    }

    /** The entity a relation of this one points at, or null when it was not registered. */
    private final java.util.Map<String, String> softDeleteColumns = new java.util.HashMap<String, String>();

    /** Registers an entity of the model whose rows a delete keeps (@deleted), with the column that says when. */
    public EntitySpec knownSoftDeleted(String entityName, String column) {
        if (entityName != null && column != null) softDeleteColumns.put(entityName, column);
        return this;
    }

    /** The column of that entity's @deleted field, or null when its rows are deleted outright. */
    public String softDeleteColumnOf(String entityName) {
        return softDeleteColumns.get(entityName);
    }

    private final java.util.Map<String, String> keptBelowJoined = new java.util.HashMap<String, String>();

    /**
     * Registers a subclass of a JOINED @abstract(entity) root whose rows are kept: the
     * column is in the root's table, so a collection of the subclass cannot test it.
     */
    public EntitySpec knownKeptBelowJoined(String entityName, String rootName) {
        if (entityName != null && rootName != null) keptBelowJoined.put(entityName, rootName);
        return this;
    }

    /** The JOINED root above that kept entity, or null when it is not such a subclass. */
    public String joinedRootOfKept(String entityName) {
        return keptBelowJoined.get(entityName);
    }

    /** The column a field of the model is stored in, as the generated code names it. */
    public String columnOf(Field field) {
        return io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.column(new FieldSpec(field, this));
    }

    private String softDeleteField;

    /**
     * The field of the viewed entity that says when a row was deleted
     * (@deleted) - for a DTO or search spec, whose own fields need not hold
     * it. Null when its rows are deleted outright.
     */
    public EntitySpec softDeleteField(String fieldName) {
        this.softDeleteField = fieldName;
        return this;
    }

    public String softDeleteField() {
        return softDeleteField;
    }

    public EntitySpec related(String entityName) {
        return relatedSpecs.get(entityName);
    }

    /** Roots of the model that declare an @invariant, so their members can honour it too. */
    private final java.util.Set<String> rootsWithInvariants = new java.util.HashSet<String>();

    public EntitySpec rootWithInvariants(String rootName) {
        rootsWithInvariants.add(rootName);
        return this;
    }

    public boolean rootHasInvariants(String rootName) {
        return rootsWithInvariants.contains(rootName);
    }

    /** Roots that promise something about a list's size which one more member can break: lines.size < 10. */
    private final java.util.Set<String> rootsLimitingMembers = new java.util.HashSet<String>();

    public EntitySpec rootLimitingMembers(String rootName) {
        rootsLimitingMembers.add(rootName);
        return this;
    }

    public boolean rootLimitsMembers(String rootName) {
        return rootsLimitingMembers.contains(rootName);
    }

    /** Entities whose row another entity's save goes on to: @OneToOne with a cascade. */
    private final java.util.Set<String> rowsHeldByACascade = new java.util.HashSet<String>();

    public EntitySpec rowHeldByACascade(String entityName) {
        rowsHeldByACascade.add(entityName);
        return this;
    }

    public boolean isHeldByACascade(String entityName) {
        return rowsHeldByACascade.contains(entityName);
    }

    /** A field of the model as a rule reads it. */
    public FieldSpec specOf(Field f) {
        return new FieldSpec(f, this);
    }

    /** The lists that hold members of an aggregate, the ones inside a member too: {holder, list, member, mappedBy or null}. */
    private final List<String[]> memberLists = new ArrayList<String[]>();

    public EntitySpec memberList(String holder, String list, String member, String mappedBy) {
        memberLists.add(new String[] {holder, list, member, mappedBy});
        return this;
    }

    public List<String[]> memberLists() {
        return memberLists;
    }

    /** Whether some list of its aggregate holds the entity: then a to-one relation to it names one of that list's. */
    public boolean isListedMember(String entityName) {
        for (String[] list : memberLists) {
            if (list[2].equals(entityName)) return true;
        }
        return false;
    }

    /**
     * To-one relations between two entities of an aggregate: {entity, relation, the entity named, why no request says
     * which row that is - its own "cascade", or "readonly" - or null, the entity's field that holds the key (@joinBy) or
     * null, "one" for a @OneToOne or null}.
     */
    private final List<String[]> memberReferences = new ArrayList<String[]>();

    public EntitySpec memberReference(
            String entityName, String relation, String named, String givenBy, String joinField, boolean oneToOne) {
        memberReferences.add(new String[] {entityName, relation, named, givenBy, joinField, oneToOne ? "one" : null});
        return this;
    }

    public List<String[]> memberReferences() {
        return memberReferences;
    }

    /** Whether the entity holds the other one, by a list or by a to-one relation. */
    public boolean holdsMember(String holder, String entityName) {
        for (String[] list : memberLists) {
            if (list[0].equals(holder) && list[2].equals(entityName)) return true;
        }
        for (String[] reference : memberReferences) {
            if (reference[0].equals(holder) && reference[2].equals(entityName)) return true;
        }
        return false;
    }

    /** Roots with a member whose key the request gives - no database and no @genid makes it. */
    private final java.util.Set<String> rootsWithGivenMemberKeys = new java.util.HashSet<String>();

    public EntitySpec rootWithGivenMemberKeys(String rootName) {
        rootsWithGivenMemberKeys.add(rootName);
        return this;
    }

    public boolean rootHasGivenMemberKeys(String rootName) {
        return rootsWithGivenMemberKeys.contains(rootName);
    }

    /** Whether the request gives the key these fields of an entity make up. */
    public boolean givenKey(List<Field> key) {
        List<FieldSpec> specs = new ArrayList<FieldSpec>();
        for (Field f : key) specs.add(new FieldSpec(f, this));
        return io.elasticore.base.model.pub.rules.base.MembersByKey.given(specs);
    }

    /** Whether this DTO carries its entity's immutable value objects (decided per domain run). */
    private boolean valueObjectsInDto;

    public EntitySpec valueObjectsInDto(boolean on) {
        this.valueObjectsInDto = on;
        return this;
    }

    public boolean valueObjectsInDto() {
        return valueObjectsInDto;
    }

    /** Entities split into a regenerated base and a behaviour class (ddd-behavior). */
    private final java.util.Set<String> referencingById = new java.util.HashSet<String>();

    public EntitySpec aggregateReferencingById(String rootName) {
        referencingById.add(rootName);
        return this;
    }

    /** Whether the aggregate rooted here holds another aggregate by id, in any of its entities. */
    public boolean aggregateReferencesById(String rootName) {
        return referencingById.contains(rootName);
    }

    private final java.util.Set<String> splitForBehavior = new java.util.HashSet<String>();

    public EntitySpec entitySplitForBehavior(String entityName) {
        splitForBehavior.add(entityName);
        return this;
    }

    public boolean isSplitForBehavior(String entityName) {
        return splitForBehavior.contains(entityName);
    }

    /** The entities with a behaviour class each entity of the model extends, the nearest first. */
    private final java.util.Map<String, List<String>> splitAbove = new java.util.HashMap<String, List<String>>();

    /** Registers the entities with a behaviour class above one; the ones above that has one itself are extended. */
    public EntitySpec entitySplitAbove(String entityName, List<String> above) {
        splitAbove.put(entityName, above);
        return this;
    }

    /** The entities with a behaviour class this one extends (@extend, @rollup), the nearest first. */
    public List<String> splitAbove() {
        List<String> above = splitAbove.get(getName());
        return above == null ? java.util.Collections.<String>emptyList() : above;
    }

    private final java.util.Set<String> extendedBySplit = new java.util.HashSet<String>();

    public EntitySpec entityExtendedBySplit(String entityName) {
        extendedBySplit.add(entityName);
        return this;
    }

    /** Whether an entity with a behaviour class of its own extends this one. */
    public boolean isExtendedBySplit() {
        return extendedBySplit.contains(getName());
    }

    /** Each entity that extends one with rows of its own, by its name, with the nearest of those. */
    private final java.util.Map<String, String> rowsAbove = new java.util.HashMap<String, String>();

    /** Registers that an entity extends one that is no frame (@abstract). */
    public EntitySpec entityExtends(String entityName, String above) {
        rowsAbove.put(entityName, above);
        return this;
    }

    /** The entities that say @jpa:Inheritance themselves or are below one that does. */
    private final Set<String> inheritanceSaid = new HashSet<String>();

    public EntitySpec entityInHierarchyWithInheritance(String entityName) {
        inheritanceSaid.add(entityName);
        return this;
    }

    /** Whether the hierarchy the entity is in says how its tables are kept (@jpa:Inheritance). */
    public boolean hierarchySaysInheritance() {
        return inheritanceSaid.contains(getName());
    }

    /** The entity with rows of its own this one extends, frames between them left out; null for none. */
    public String entityAbove() {
        return entityAbove(getName());
    }

    /** The same of another entity of the domain. */
    public String entityAbove(String entityName) {
        return rowsAbove.get(entityName);
    }

    /** The entities that extend this one, which has rows of its own. */
    public List<String> extendedBy() {
        List<String> out = new ArrayList<String>();
        for (java.util.Map.Entry<String, String> below : rowsAbove.entrySet()) {
            if (below.getValue().equals(getName())) out.add(below.getKey());
        }
        return out;
    }

    /** Whether an entity extends this one, which has rows of its own. */
    public boolean isExtendedEntity() {
        return rowsAbove.containsValue(getName());
    }

    /**
     * The entities whose lifecycle (states:) the layered CoreService writes (ServiceStateRules, issue 320), each
     * with its state fields: a DTO's fields are read from the DSL again and do not carry the mark the entity's do.
     */
    private final java.util.Map<String, java.util.Set<String>> lifecycleInService =
            new java.util.HashMap<String, java.util.Set<String>>();

    public EntitySpec entityLifecycleInService(String entityName, java.util.Collection<String> stateFields) {
        lifecycleInService.put(entityName, new java.util.HashSet<String>(stateFields));
        return this;
    }

    public boolean isLifecycleInService(String entityName) {
        return lifecycleInService.containsKey(entityName);
    }

    /** The state fields of an entity whose lifecycle the layered CoreService writes; empty for any other. */
    public java.util.Set<String> lifecycleStateFields(String entityName) {
        java.util.Set<String> fields = lifecycleInService.get(entityName);
        return fields == null ? java.util.Collections.<String>emptySet() : fields;
    }

    /** A member's field that holds its root, per member entity. */
    private final java.util.Map<String, String> ownerFields = new java.util.HashMap<String, String>();

    public EntitySpec knownOwnerField(String memberName, String fieldName) {
        ownerFields.put(memberName, fieldName);
        return this;
    }

    /** The field of this member that points back at its root, or null when it has none. */
    public String ownerFieldOf(String memberName) {
        return ownerFields.get(memberName);
    }

    // ---- repository query methods --------------------------------------

    /** Declared query methods of the entity's repository, in order. */
    private final List<io.elasticore.base.model.repo.Method> queryMethods =
            new ArrayList<io.elasticore.base.model.repo.Method>();

    public EntitySpec addQueryMethod(io.elasticore.base.model.repo.Method method) {
        queryMethods.add(method);
        return this;
    }

    public List<io.elasticore.base.model.repo.Method> queryMethods() {
        return queryMethods;
    }

    /**
     * The methods repository.yml declares for this entity, as a rule reads
     * them. Empty for an entity repository.yml does not mention.
     */
    public List<QuerySpec> queries() {
        List<QuerySpec> out = new ArrayList<QuerySpec>();
        for (io.elasticore.base.model.repo.Method m : queryMethods) {
            if (!m.isEnable()) continue;
            // A conditional query (/* if: */) is assembled at runtime: the
            // repository declares no method for it, so none is listed.
            if (m.getQuery() != null && m.isNeedQueryAnnotation() && m.getQuery().indexOf("/* if:") > 0) continue;
            out.add(QuerySpec.of(name, m));
        }
        out.addAll(declaredQueries);
        return out;
    }

    private final List<QuerySpec> declaredQueries = new ArrayList<QuerySpec>();

    /** The queries declared through {@link #query} and {@link #nativeQuery} rather than loaded from YAML. */
    public List<QuerySpec> declaredQueries() {
        return declaredQueries;
    }

    /**
     * A repository.yml method, declared in a test the way the YAML declares
     * it. A query that starts with SELECT reads; one written with
     * nativeQuery goes through {@link #nativeQuery}.
     *
     *   new EntitySpec("SalesOrder").query("summarize", "List&lt;Object[]&gt;", "SELECT o FROM SalesOrder o")
     */
    public EntitySpec query(String name, String returnType, String sql) {
        return addQuery(name, returnType, sql, false);
    }

    /** A repository.yml method whose query is SQL for the database. */
    public EntitySpec nativeQuery(String name, String returnType, String sql) {
        return addQuery(name, returnType, sql, true);
    }

    private EntitySpec addQuery(String name, String returnType, String sql, boolean nativeQuery) {
        boolean select = sql == null || sql.trim().toLowerCase(java.util.Locale.ROOT).startsWith("select");
        declaredQueries.add(new QuerySpec(name, sql, nativeQuery, select, returnType,
                new java.util.LinkedHashMap<String, String>()));
        return this;
    }

    /** DTO names of the domain, used to decide a query's projection type. */
    public boolean hasDtoModels() {
        return !knownDtos.isEmpty();
    }

    /** Declared type of one of this entity's own fields, or null. */
    public String typeOfField(String fieldName) {
        for (FieldSpec f : fields) {
            if (f.name().equals(fieldName)) return f.typeName();
        }
        return null;
    }

    /** One @Index declaration of the entity meta. */
    public static final class IndexSpec {
        private final String name;
        private final String columnList;
        private final String unique;

        IndexSpec(String name, String columnList, String unique) {
            this.name = name;
            this.columnList = columnList;
            this.unique = unique;
        }

        public String name() { return name; }
        public String columnList() { return columnList; }
        public String unique() { return unique; }
    }

    private final java.util.List<IndexSpec> indexes = new ArrayList<IndexSpec>();
    private String schema;

    /** Registers an @Index(name=, columnList=, unique=) declaration, in order. */
    public EntitySpec index(String name, String columnList, String unique) {
        indexes.add(new IndexSpec(name, columnList, unique));
        return this;
    }

    public java.util.List<IndexSpec> indexes() {
        return indexes;
    }

    /** The entity whose table this one's rows lie in, a subclass of it with no table of its own; null for any other. */
    private String tableOf;

    public EntitySpec tableOf(String root) {
        this.tableOf = root;
        return this;
    }

    public String tableOf() {
        return tableOf;
    }

    /** The indexes of such subclasses: they are the root's table's, and are said on it. */
    private final java.util.List<IndexSpec> subclassIndexes = new ArrayList<IndexSpec>();

    public EntitySpec subclassIndex(String name, String columnList, String unique) {
        subclassIndexes.add(new IndexSpec(name, columnList, unique));
        return this;
    }

    public java.util.List<IndexSpec> subclassIndexes() {
        return subclassIndexes;
    }

    /** Table schema from the entity @schema meta or the env.yml tableSchema config. */
    public EntitySpec schema(String schema) {
        this.schema = schema;
        return this;
    }

    public String schema() {
        return schema;
    }

    /** Entity names marked @embeddable, and their field names in order. */
    private final java.util.Map<String, java.util.List<String>> embeddables =
            new java.util.LinkedHashMap<String, java.util.List<String>>();

    /** Registers an @embeddable type so @Embedded / @AttributeOverrides can resolve. */
    public EntitySpec knownEmbeddable(String typeName, java.util.List<String> fieldNames) {
        embeddables.put(typeName, new ArrayList<String>(fieldNames));
        return this;
    }

    /** The columns of an @embeddable's fields, without the prefix a relation puts before them: type.field -> column. */
    private final java.util.Map<String, String> embeddedColumns = new java.util.HashMap<String, String>();

    public EntitySpec knownEmbeddedColumn(String typeName, String fieldName, String column) {
        embeddedColumns.put(typeName + "." + fieldName, column);
        return this;
    }

    /** What follows an @embedded prefix in the column of an @embeddable's field. */
    public String embeddedColumn(String typeName, String fieldName) {
        String column = embeddedColumns.get(typeName + "." + fieldName);
        return column != null ? column : io.elasticore.base.util.StringUtils.camelToSnake(fieldName);
    }

    public boolean isEmbeddableType(String typeName) {
        return embeddables.containsKey(typeName);
    }

    /** What the @embeddable types have in the row that embeds them, inherited fields and values inside included. */
    private final java.util.Map<String, List<ValuePart>> valueParts = new java.util.HashMap<String, List<ValuePart>>();

    public EntitySpec knownValueParts(String typeName, List<ValuePart> parts) {
        valueParts.put(typeName, parts);
        return this;
    }

    /** The fields an @embeddable type has in the row that embeds it; empty when the run did not register them. */
    public List<ValuePart> valueParts(String typeName) {
        return ValuePart.stored(allValueParts(typeName));
    }

    /** The fields of an @embeddable type, those no row has (@transient) included. */
    public List<ValuePart> allValueParts(String typeName) {
        List<ValuePart> parts = valueParts.get(typeName);
        return parts == null ? java.util.Collections.<ValuePart>emptyList() : parts;
    }

    /** The types an @embeddable extends, all the way up. */
    private final Set<String> extendedValues = new HashSet<String>();

    /** Registers a type an @embeddable extends. */
    public EntitySpec knownExtendedValue(String typeName) {
        extendedValues.add(typeName);
        return this;
    }

    /** Whether an @embeddable takes over this one's fields. */
    public boolean isAboveValue() {
        return extendedValues.contains(getName());
    }

    /** Whether another @embeddable extends this one. */
    public boolean isExtendedValue() {
        return hasMeta("embeddable") && extendedValues.contains(getName());
    }

    /** The DTOs some DTO field holds as a list, mapped through to&lt;X&gt;List (ListMappedDtos). */
    private final java.util.Set<String> listMappedDtos = new java.util.HashSet<String>();

    /** Registers the DTOs some DTO field holds as a list. */
    public EntitySpec knownListMappedDtos(java.util.Collection<String> dtoNames) {
        listMappedDtos.addAll(dtoNames);
        return this;
    }

    /** Whether some DTO field holds the DTO as a list, so the mapper converts it through to&lt;X&gt;List. */
    public boolean isListMappedDto(String dtoName) {
        return listMappedDtos.contains(dtoName);
    }

    /** Field names of an @embeddable type, in declaration order. */
    public java.util.List<String> embeddableFieldNames(String typeName) {
        java.util.List<String> list = embeddables.get(typeName);
        return list == null ? java.util.Collections.<String>emptyList() : list;
    }

    /** DB column name of one of this entity's own fields, or null. */
    public String columnNameOfField(String fieldName) {
        for (FieldSpec f : fields) {
            if (f.name().equals(fieldName)) return f.dbColumnName();
        }
        return null;
    }

    /** Registers a domain enum: its @db column length ("" when none) and converter flag. */
    public EntitySpec knownEnum(String enumName, String dbLength, boolean hasDbAnnotation) {
        enumDbLength.put(enumName, dbLength == null ? "" : dbLength);
        if (hasDbAnnotation) enumWithDb.add(enumName);
        return this;
    }

    /** The field each enumeration with @db is stored by. */
    private final java.util.Map<String, FieldSpec> enumCodes = new java.util.HashMap<String, FieldSpec>();

    public EntitySpec enumCode(String enumName, Field code) {
        enumCodes.put(enumName, new FieldSpec(code, this));
        return this;
    }

    /** The field an enumeration is stored by; null for one stored by the constant's name, or no enumeration. */
    public FieldSpec enumCode(String typeName) {
        return enumCodes.get(typeName);
    }

    /** True when the domain declares any enum, which decides its import line. */
    public boolean hasEnums() {
        return !enumDbLength.isEmpty();
    }

    /** The enumerations that are a key of an entity of the domain, or of one it points at in another. */
    private final Set<String> keyEnums = new java.util.LinkedHashSet<String>();

    /** Registers an enumeration that is an entity's key. */
    public EntitySpec keyEnum(String typeName) {
        keyEnums.add(typeName);
        return this;
    }

    public Set<String> keyEnums() {
        return keyEnums;
    }

    public boolean isKnownEnum(String typeName) {
        return enumDbLength.containsKey(typeName);
    }

    /**
     * Constant names of the domain enums, which a lifecycle's states must be.
     * The first registration of a name wins: the entity's own domain is
     * registered first, so its enum is the one a same-named enum of another
     * domain cannot replace.
     */
    private final java.util.Map<String, List<String>> enumConstantNames =
            new java.util.HashMap<String, List<String>>();

    public EntitySpec enumConstantNames(String enumName, List<String> names) {
        if (!enumConstantNames.containsKey(enumName)) enumConstantNames.put(enumName, names);
        return this;
    }

    /** The constant names of a domain enum, or null when they are not known. */
    public List<String> enumConstantNamesOf(String enumName) {
        return enumConstantNames.get(enumName);
    }

    /** Full definitions of the domain's enums, for the ones that document them. */
    private final java.util.Map<String, EnumSpec> enumSpecs =
            new java.util.LinkedHashMap<String, EnumSpec>();

    /**
     * Registers an enum together with its constants, which a field of that
     * type documents as its example.
     */
    public EntitySpec knownEnum(EnumSpec spec, String dbLength, boolean hasDbAnnotation) {
        knownEnum(spec.getName(), dbLength, hasDbAnnotation);
        enumSpecs.put(spec.getName(), spec);
        return this;
    }

    /**
     * An enum of another domain, known only for what it documents: its
     * constants become the example of a field typed with it. Registered
     * apart from knownEnum, which decides mapping and imports and stays
     * with the spec's own domain. The first registration of a name wins.
     */
    public EntitySpec documentEnum(EnumSpec spec) {
        if (!enumSpecs.containsKey(spec.getName())) enumSpecs.put(spec.getName(), spec);
        return this;
    }

    public EnumSpec enumSpec(String typeName) {
        return enumSpecs.get(typeName);
    }

    /** Length of the enum's db column, or "" when the enum defines none. */
    public String enumDbLength(String typeName) {
        String v = enumDbLength.get(typeName);
        return v == null ? "" : v;
    }

    public boolean enumHasDb(String typeName) {
        return enumWithDb.contains(typeName);
    }

    void attach(SourceCode code) {
        this.code = code;
    }

    SourceCode code() {
        return code;
    }
}
