package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.ddd.DddBehaviorRules;
import io.elasticore.base.model.pub.rules.ddd.DddMapperRules;
import io.elasticore.base.model.pub.rules.mongo.MongoDocs;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperMemberRules;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import io.elasticore.base.model.pub.rules.verify.SpecFactory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The two things a field's marks say together, whatever marks they are: whether an answer may show it, and whether a
 * request may set it. Each mark says something of one of the two or of both, and none takes back what another says:
 *
 * <pre>
 * &#64;writeonly, &#64;nooutput, &#64;password, &#64;view without read    not shown
 * &#64;readonly, &#64;noinput                                   not set
 * &#64;jsonignore                                           neither
 * </pre>
 *
 * An annotation of Jackson's the DSL hands on as it is ({@code @dto:...JsonIgnore}, one of env.yml's among them) says the
 * same two things. The class has one annotation that says what all of them do ({@link #writeOn}), never one of each.
 *
 * What the JSON says of the field ({@link DtoBaseRules}, for a DTO's field and for a part of a value object alike), what
 * is masked in an answer, what an update keeps ({@link MaskedFields}) and what the DTO of another row writes through a
 * {@code @ref} ({@link WriteGuardRules}) are read off these two. The create and update views are not among them: a request
 * is read by its view (JsonViews), and a value object the DTO holds itself is sent whole.
 *
 * <p>What the documents say of a DTO's field - the OpenAPI document, GET /schema/info, the TypeScript client, the
 * semantic model - is {@link #shown} and {@link #setBy}: the marks, and beside them what the generated code does with
 * the value a request sends for the field. A document that has a rule of its own says something else than the next one.
 */
public final class FieldAccess {

    /** Whether an answer may show the field - masked or as it is. */
    final boolean shown;

    /** Whether a request may set it. */
    final boolean set;

    private FieldAccess(boolean shown, boolean set) {
        this.shown = shown;
        this.set = set;
    }

    private static final String PROPERTY = "com.fasterxml.jackson.annotation.JsonProperty";
    private static final String IGNORE = "com.fasterxml.jackson.annotation.JsonIgnore";

    private static final Pattern NATIVE = Pattern.compile(
            "@?(?:com\\.fasterxml\\.jackson\\.annotation\\.)?(JsonProperty|JsonIgnore)\\s*(?:\\((.*)\\))?",
            Pattern.DOTALL);

    /** {@code views}: the ones the field is in, null for every view (JsonViews.of). */
    static FieldAccess of(FieldSpec f, Set<String> views) {
        return of(f, inAValue(f), views);
    }

    private static FieldAccess of(FieldSpec f, boolean inAValue, Set<String> views) {
        boolean ignored = f.hasDslAny("jsonignore", "ignore");
        boolean shown = !ignored
                && !f.hasDslAny("writeonly", "nooutput", "password")
                && (views == null || views.contains(JsonViews.READ));
        boolean set = !ignored && !f.hasDslAny("readonly", "noinput");
        for (String line : nativeLines(f, inAValue)) {
            Map<String, String> says = arguments(line);
            if (says == null) continue;
            String access = String.valueOf(says.get("access"));
            boolean out = isIgnore(line) && !"false".equals(says.get("value"));
            shown &= !out && !access.endsWith("WRITE_ONLY");
            set &= !out && !access.endsWith("READ_ONLY");
        }
        return new FieldAccess(shown, set);
    }

    /**
     * Says the two of what stands for the field elsewhere: the key and the nested row of a relation. Its views are not
     * in it. Hidden by Jackson's annotation alone, it is that one: a search goes on by such a field, and not by one that
     * says @writeonly.
     */
    public static void handOn(Field f, Map<String, Annotation> to) {
        FieldAccess access = of(new EntitySpec(f.getName()).specOf(f), null);
        if (f.hasAnnotation("writeonly", "nooutput")) put(to, Annotation.create("writeonly"));
        else if (!access.shown && access.set)
            put(
                    to,
                    Annotation.create(
                            "dto:" + PROPERTY, "@" + PROPERTY + "(access = " + PROPERTY + ".Access.WRITE_ONLY)"));
        if (!access.set) put(to, Annotation.create(access.shown ? "readonly" : "jsonignore"));
    }

    /**
     * What leaves the field out of the answers without a mark a DTO that declares it again takes over (GuardMarks), as the
     * model writes it: @jsonignore, or one of Jackson's annotations. Null where there is none.
     */
    public static String leftOutBy(Field f) {
        if (f.hasAnnotation("jsonignore", "ignore")) return "@jsonignore";
        for (String line : nativeLines(new EntitySpec(f.getName()).specOf(f))) {
            Map<String, String> says = arguments(line);
            if (says == null) continue;
            if (isIgnore(line)) {
                if (!"false".equals(says.get("value"))) return "@dto:JsonIgnore";
            } else if (String.valueOf(says.get("access")).endsWith("WRITE_ONLY")) {
                return "@dto:JsonProperty(access = WRITE_ONLY)";
            }
        }
        return null;
    }

    private static void put(Map<String, Annotation> to, Annotation said) {
        to.put(said.getName(), said);
    }

    /** Whether the line is one of the two annotations of Jackson's that writeOn writes for the field. */
    static boolean isJacksons(String line) {
        return arguments(line) != null;
    }

    private static boolean isIgnore(String line) {
        Matcher m = NATIVE.matcher(line.trim());
        return m.matches() && "JsonIgnore".equals(m.group(1));
    }

    /** What the annotation of Jackson's says, by name; null for any other line, and for one that cannot be read. */
    private static Map<String, String> arguments(String line) {
        Matcher m = NATIVE.matcher(line.trim());
        if (!m.matches()) return null;
        return MaskedFields.arguments(m.group(2) == null ? "" : m.group(2));
    }

    /** What the DSL hands on as it is to the class the JSON is of: the DTO, or a value object a DTO holds itself. */
    private static List<String> nativeLines(FieldSpec f) {
        return nativeLines(f, inAValue(f));
    }

    /**
     * A value no answer shows a part of is written as {}: Jackson refuses a class with nothing to write unless it
     * carries an annotation at run time, and outside JPA the class had none.
     */
    public static void answerable(EntitySpec e, SourceCode c) {
        if (!e.hasMeta("embeddable")) return;
        for (FieldSpec f : e.allFields()) if (of(f, null).shown) return;
        c.ensureClassAnnotation(AnnoCode.of("com.fasterxml.jackson.annotation.JsonAutoDetect"));
    }

    private static boolean inAValue(FieldSpec f) {
        return f.entity() != null && f.entity().hasMeta("embeddable");
    }

    private static List<String> nativeLines(FieldSpec f, boolean inAValue) {
        List<String> lines = new ArrayList<String>(f.dtoNativeAnnotationLines());
        if (inAValue) lines.addAll(f.nativeAnnotationLines());
        return lines;
    }

    /**
     * The field's name in the JSON as the annotation has it, a literal or a constant: @json, the one a native
     * annotation gives, or the one Jackson 2 makes of it ({@link #ofItsAccessor}); null where it is the field's own.
     */
    static String nameOf(FieldSpec f) {
        String given = givenName(f);
        if (given != null) return given;
        String made = ofItsAccessor(f.name());
        return made == null ? null : RuleText.quote(made);
    }

    /**
     * The name Jackson 2 (Spring Boot 3) takes from the accessor where it is not the field's: getXCode and getURL are
     * xcode and url. Field and accessor are one property to it where the field gives that name itself. Null where the two
     * agree, as they always do for Jackson 3.
     */
    static String ofItsAccessor(String field) {
        return RulesConfig.springBootMajor() >= 4 ? null : byTheAccessor(field);
    }

    /**
     * Whether the accessors have to say too what Jackson is told of the field, in a class where Lombok does not copy it
     * to a setter: a value object, and any class in Kotlin. Jackson 3 puts field and accessor together by the field's own
     * name, but not where an annotation gives the field another one: the value had two names, plaqueTel and YNamed.
     */
    static boolean saidOnTheAccessors(FieldSpec f) {
        if (RulesConfig.springBootMajor() >= 4 && givenName(f) == null) return false;
        return byTheAccessor(f.name()) != null;
    }

    private static String byTheAccessor(String field) {
        if (field.length() < 2) return null;
        StringBuilder made = new StringBuilder(field);
        made.setCharAt(0, Character.toUpperCase(field.charAt(0)));
        for (int i = 0; i < made.length() && Character.isUpperCase(made.charAt(i)); i++) {
            made.setCharAt(i, Character.toLowerCase(made.charAt(i)));
        }
        return made.toString().equals(field) ? null : made.toString();
    }

    /** The name of the DTO's field in the JSON; its own where that is a constant of the project's. */
    public static String inTheJson(FieldSpec f) {
        String name = nameOf(f);
        boolean literal = name != null && name.length() > 2 && name.startsWith("\"") && name.endsWith("\"");
        return literal ? name.substring(1, name.length() - 1) : f.name();
    }

    /** The same of a property whose class says no name for it, as a search DTO's. */
    public static String inTheJson(String property) {
        String made = ofItsAccessor(property);
        return made == null ? property : made;
    }

    private static String givenName(FieldSpec f) {
        String named = f.dslValueAny("jsonproperty", "json");
        if (named != null && !named.isEmpty()) return RuleText.quote(named);
        for (String line : nativeLines(f)) {
            Map<String, String> says = isIgnore(line) ? null : arguments(line);
            if (says != null && says.containsKey("value")) return says.get("value");
        }
        return null;
    }

    /**
     * The one annotation that says the two on the field, with what else the model says of it there: its name, and
     * whatever a native annotation has beside the access.
     */
    void writeOn(SourceCode c, FieldSpec f) {
        // In no JSON, by no name.
        // Said of the field and of its accessors alike. Lombok copies it to a setter; a Kotlin property is told of
        // each, and
        // a value object has its getter written out (ValueObjectBoundaryRules).
        boolean accessors = c.syntax() == Syntax.KOTLIN && saidOnTheAccessors(f);
        if (!shown && !set) {
            c.field(f).ensure(AnnoCode.of(IGNORE));
            if (accessors) onTheAccessors(c, f, IGNORE, "JsonIgnore");
            return;
        }
        Map<String, String> says = new LinkedHashMap<String, String>();
        String name = nameOf(f);
        if (name != null) says.put("value", name);
        boolean property = name != null || !shown || !set;
        for (String line : nativeLines(f)) {
            Map<String, String> more = arguments(line);
            if (more == null) continue;
            if (isIgnore(line)) {
                // Not left out, in so many words: it takes back what a class above says.
                c.field(f).ensure(AnnoCode.raw(IGNORE, "@JsonIgnore(false)"));
                continue;
            }
            property = true;
            for (Map.Entry<String, String> one : more.entrySet()) says.putIfAbsent(one.getKey(), one.getValue());
        }
        if (!property) return;
        if (!shown || !set) {
            says.remove("access");
            says.put("access", "JsonProperty.Access." + (shown ? "READ_ONLY" : "WRITE_ONLY"));
        }
        StringBuilder inside = new StringBuilder();
        for (Map.Entry<String, String> one : says.entrySet()) {
            if (inside.length() > 0) inside.append(", ");
            if (says.size() > 1 || !"value".equals(one.getKey()))
                inside.append(one.getKey()).append('=');
            inside.append(one.getValue());
        }
        String said = inside.length() == 0 ? "JsonProperty" : "JsonProperty(" + inside + ")";
        c.field(f).ensure(AnnoCode.raw(PROPERTY, "@" + said));
        if (accessors) onTheAccessors(c, f, PROPERTY, said);
    }

    private static void onTheAccessors(SourceCode c, FieldSpec f, String type, String said) {
        c.field(f).add(AnnoCode.raw(type, "@get:" + said)).add(AnnoCode.raw(type, "@set:" + said));
    }

    /** The same of a field the domain writes, which no request sets whatever its marks say; in place of what is there. */
    static void writtenByTheDomain(SourceCode c, EntitySpec e, FieldSpec f) {
        c.field(f).removeAnnotation(PROPERTY).removeAnnotation(IGNORE);
        new FieldAccess(of(f, JsonViews.of(e, f)).shown, false).writeOn(c, f);
    }

    /** The same of a field a request names a row by, which it says whatever the marks do. */
    FieldAccess named() {
        return new FieldAccess(shown, true);
    }

    // ---- what the documents say ------------------------------------------------------------------

    /**
     * Whether an answer may show the field of an entity, masked or as it is; {@code inAValue}: the entity is a value
     * object, {@code views} as for {@link #of}.
     */
    public static boolean shown(Field f, boolean inAValue, Set<String> views) {
        return of(new EntitySpec(f.getName()).specOf(f), inAValue, views).shown;
    }

    /** Whether an answer may show the DTO's field, masked or as it is. */
    public static boolean shown(FieldSpec f) {
        return of(f, null).shown && JsonViews.in(JsonViews.READ, f);
    }

    /**
     * Whether the request of a create (JsonViews.CREATE) or of an update (JsonViews.UPDATE) may set the DTO's field. Not
     * one its marks or its view keep out of the request; not what the persistence layer, the lifecycle or the model
     * sets; and not what the mapper takes from no request: a row the holder does not write, a value read through a
     * relation where it is no way to write it.
     *
     * <p>Not whether a stored value may still change: that is the column's (&#64;updatable) or the root's.
     */
    public static boolean setBy(String view, FieldSpec f) {
        if (!of(f, null).set || !JsonViews.in(view, f)) return false;
        EntitySpec e = f.entity();
        if (e == null) return !f.systemManaged();
        // The mapper goes by the entity's field: a DTO that declares it again takes no mark away.
        FieldSpec own = MapperBaseRules.entityField(e, f.name());
        // @formula is a word of the entity's field: on one the DTO alone has, it is said to do nothing.
        if (own != null && !e.ofNoEntity() && own.hasDslAny("formula")) return false;
        if (setByTheApplication(e, f) || (own != null && setByTheApplication(e, own))) return false;
        String ref = f.dslValue("ref");
        if (ref != null && ref.indexOf('.') >= 0 && !e.ofNoEntity()) return throughARelation(view, e, f, own);
        // A path without a relation names nothing the mapper copies.
        if (ref != null && own == null && e.knowsEntityFields()) return false;
        return !WriteGuardRules.setByTheServer(e, f) && (f.isBaseType() || ofItsOwn(e, f, own));
    }

    /**
     * Whether the field is the version a request sends back as it read it: no value of the caller's, and none to leave
     * out of the request either.
     */
    public static boolean version(FieldSpec f) {
        EntitySpec e = f.entity();
        FieldSpec own = e == null ? null : MapperBaseRules.entityField(e, f.name());
        return (f.version() || (own != null && own.version())) && of(f, null).set && JsonViews.in(JsonViews.UPDATE, f);
    }

    /** Whether the DTO's field is a value of the row a relation points at, and not the key that names that row. */
    public static boolean ofARelatedRow(FieldSpec f) {
        EntitySpec e = f.entity();
        String ref = f.dslValue("ref");
        if (e == null || ref == null || ref.indexOf('.') < 0) return false;
        String name = MapperBaseRules.refRelation(e, f, false);
        FieldSpec relation = name == null ? null : MapperBaseRules.entityField(e, name);
        if (relation == null || relation.isBaseType() || MapperBaseRules.embeddable(e, relation.coreItemType()))
            return false;
        for (FieldSpec key : MembersByKey.keyOf(e, relation.coreItemType())) {
            if (MapperBaseRules.readsTheKey(ref, key.name())) return false;
        }
        String key = e.pkFieldOf(relation.coreItemType());
        return !MapperBaseRules.readsTheKey(
                ref, key == null ? MapperBaseRules.globalPkOf(relation.coreItemType()) : key);
    }

    /** What the persistence layer, the lifecycle and the domain model write: a request's value for it is not taken. */
    private static boolean setByTheApplication(EntitySpec e, FieldSpec f) {
        if (f.systemManaged() || WriteGuardRules.serverSet(f) || ServiceStateRules.lifecycleField(e, f)) return true;
        if (DddBehaviorRules.splits(e) && DddBehaviorRules.guarded(f)) return true;
        return SpecFactory.domainModel() && DddBehaviorRules.derived(f);
    }

    /** A field read through a relation: @ref(maker.makerId) names the row, @ref(maker.name) is a value of it. */
    private static boolean throughARelation(String view, EntitySpec e, FieldSpec f, FieldSpec own) {
        String name = MapperBaseRules.refRelation(e, f, false);
        if (name == null) return own != null;
        if (SearchDtoBaseRules.flattensAReferenceById(e, f) || MapperBaseRules.hasCascade(e, name)) return false;
        FieldSpec relation = MapperBaseRules.entityField(e, name);
        String type = relation == null ? e.typeOfField(name) : relation.coreItemType();
        boolean member = SpecFactory.domainModel()
                && type != null
                && e.isKnownEntity(type)
                && e.sameAggregate(type)
                && DddMapperRules.owns(e, name, type);
        String key = type == null ? null : e.pkFieldOf(type);
        if (key == null) key = MapperBaseRules.globalPkOf(type);
        String ref = f.dslValue("ref");
        if (key != null && ref.trim().equals(ref.substring(0, ref.indexOf('.')) + "." + key)) {
            // The row the root holds as its own is written, not pointed at.
            return !member
                    && (relation == null || JpaEntityAnnotationRules.inverseOneToOne(e, relation) == null)
                    && !WriteGuardRules.setByTheServer(e, f)
                    && !WriteGuardRules.keyOfAServersRelation(e, f);
        }
        if (member) return true;
        // A value of the row the relation points at. Layered JPA alone writes it there, when the row is read: an
        // update.
        Entity row = ServiceAccessRules.refEntity(e, f);
        return JsonViews.UPDATE.equals(view)
                && !SpecFactory.domainModel()
                && !MyBatisSql.applies(e)
                && !MongoDocs.applies(e)
                && row != null
                && !ServiceAccessRules.guarded(row);
    }

    /** Whether what the field holds is written with the row: a value, or a row that is the holder's own. */
    private static boolean ofItsOwn(EntitySpec e, FieldSpec f, FieldSpec own) {
        String[] row = f.isList() ? DddMapperRules.listedEntity(e, f) : DddMapperRules.carriedEntity(e, f);
        String type = row != null ? row[1] : own != null && own.isEntityRef() ? own.coreItemType() : null;
        if (type == null) return !f.hasDsl("autoRelation");
        if (MapperBaseRules.embeddable(e, type)) return true;
        if (row == null || own == null || ServiceAccessRules.nestedNotWritten(e, f)) return false;
        if (SpecFactory.domainModel()) return DddMapperRules.writesMember(e, f);
        if (MyBatisSql.applies(e) || MongoDocs.applies(e)) return MyBatisMapperMemberRules.writesMember(e, f);
        // Layered JPA: a list is written by the rows it holds. One row, whose DTO the entity's field names, is pointed
        // at
        // by the key sent in it, or saved with the holder by a cascade - not past the checks of its own service.
        Entity entity = ServiceAccessRules.entityNamed(type);
        return !f.isList()
                && own.hasDsl("dtype")
                && (!ServiceAccessRules.cascades(own) || entity == null || !ServiceAccessRules.guarded(entity));
    }
}
