package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.MetaInfo;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.dto.DataTransferAnnotation;
import io.elasticore.base.model.dto.TemplateList;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.verify.SpecFactory;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Which operations a DTO's field takes part in - {@code @jsonview} on a meta line or in env.yml, {@code @view} on the
 * field - as the 3.0 output reads them. The 2.x-compatible output keeps 2.x's reading (DtoBaseRules, ViewsBaseRules).
 *
 * <p>What the views decide holds without a Jackson setting:
 * <ul>
 *   <li>a field without the read view is {@code WRITE_ONLY}: in no answer, whoever writes it - a read, a search, what a
 *       create, an update or a command answers, the sign-in, the export, GraphQL;</li>
 *   <li>what a create or an update does not read, the controller takes out of the request: it hands the request on
 *       through the runtime's {@code RequestView}.</li>
 * </ul>
 * A {@code @JsonView} on the controller's methods would do the same only where Jackson's default-view-inclusion is on.
 * It is off in Spring Boot, and then every field that names no view is left out of the answer and the request: a page
 * answers {}, a nested DTO nothing, and a create loses the name it was sent. The controllers of a domain whose env.yml
 * says {@code config: jsonview} name the views, as before, and need the setting.
 */
public final class JsonViews {

    public static final String CREATE = "Views.Create";
    public static final String READ = "Views.Read";
    public static final String UPDATE = "Views.Update";

    private static final Pattern COMMAS = Pattern.compile(",", Pattern.LITERAL);

    private JsonViews() {}

    /**
     * The views an @view value names, in the order written: the names create, read and update, one or several with
     * commas, or their first letters (cru). Null when a part of the value names none - or there is no value.
     */
    // An empty part names no view, a trailing one included: split as it is.
    @SuppressWarnings("StringSplitter")
    public static Set<String> named(String value) {
        if (value == null) return null;
        Set<String> views = new LinkedHashSet<String>();
        for (String part : COMMAS.split(unquoted(value), -1)) {
            String name = unquoted(part).toLowerCase(Locale.ROOT);
            if ("create".equals(name)) {
                views.add(CREATE);
            } else if ("read".equals(name)) {
                views.add(READ);
            } else if ("update".equals(name)) {
                views.add(UPDATE);
            } else {
                if (name.isEmpty()) return null;
                for (int i = 0; i < name.length(); i++) {
                    char letter = name.charAt(i);
                    if (letter == 'c') views.add(CREATE);
                    else if (letter == 'r') views.add(READ);
                    else if (letter == 'u') views.add(UPDATE);
                    else return null;
                }
            }
        }
        return views;
    }

    /**
     * What turns the views on for a DTO - "false", "true" (only where @view says so) or "auto": its own @jsonview, else
     * the one of the entity it shows, else env.yml's. 2.x reads the DTO's own and env.yml's.
     */
    public static String mode(DataTransfer dto, ECoreModel model) {
        if (says(dto.getMetaInfo())) return mode(dto.getMetaInfo());
        for (Entity entity : entitiesOf(dto, model)) {
            if (says(entity.getMetaInfo())) return mode(entity.getMetaInfo());
        }
        return configured(model.getConfig("jsonview", "false"));
    }

    /** Whether the model says the mode in so many words, @jsonview(false) and config: jsonview: false included. */
    public static boolean modeSaid(DataTransfer dto, ECoreModel model) {
        if (says(dto.getMetaInfo()) || model.getConfig("jsonview") != null) return true;
        for (Entity entity : entitiesOf(dto, model)) {
            if (says(entity.getMetaInfo())) return true;
        }
        return false;
    }

    /** The mode of a value object, which is sent and answered as its own class: its own @jsonview, else env.yml's. */
    public static String mode(Entity valueObject, ECoreModel model) {
        return says(valueObject.getMetaInfo())
                ? mode(valueObject.getMetaInfo())
                : configured(model.getConfig("jsonview", "false"));
    }

    private static boolean says(MetaInfo meta) {
        return meta.hasMetaAnnotation("jsonview");
    }

    private static String mode(MetaInfo meta) {
        String value = meta.getMetaAnnotationValue("jsonview");
        String v = value == null ? "" : value.trim();
        return "false".equalsIgnoreCase(v) ? "false" : "auto".equalsIgnoreCase(v) ? "auto" : "true";
    }

    private static String configured(String config) {
        return "auto".equalsIgnoreCase(config) ? "auto" : "true".equalsIgnoreCase(config) ? "true" : "false";
    }

    /** The fields of the entities a DTO shows, by name: their @view counts for a DTO field that says none. */
    public static Map<String, Field> entityFields(DataTransfer dto, ECoreModel model) {
        Map<String, Field> out = new LinkedHashMap<String, Field>();
        for (Entity entity : entitiesOf(dto, model)) {
            ListMap<String, Field> fields = entity.getAllFieldListMap();
            if (fields == null) continue;
            for (Field f : fields.getList()) {
                if (!out.containsKey(f.getName())) out.put(f.getName(), f);
            }
        }
        return out;
    }

    /** The entities a DTO shows: its @template's, the one whose searches it answers, else the one it is named after. */
    private static Set<Entity> entitiesOf(DataTransfer dto, ECoreModel model) {
        Set<Entity> out = new LinkedHashSet<Entity>();
        String names = TemplateList.namesOf(dto.getMetaInfo());
        if (names == null || names.trim().isEmpty()) {
            names = dto.getMetaInfo().getMetaAnnotationValue(DataTransferAnnotation.META_SEARCH_RESULT_NAME);
        }
        if (names == null || names.trim().isEmpty()) {
            String name = dto.getIdentity().getName();
            names = name.endsWith("DTO") ? name.substring(0, name.length() - 3) : "";
        }
        for (String name : Arrays.asList(COMMAS.split(names))) {
            Entity entity = entityNamed(name.substring(name.indexOf(':') + 1).trim(), model);
            if (entity != null) out.add(entity);
        }
        return out;
    }

    /**
     * The views the field is in, in the 3.0 output, or null for every view. A field that says nothing itself is in the
     * views the entity's field says: one the DTO declares again, the nested DTO of a relation and its flattened key.
     * What names no view stops the build, and @view where the views are off is said.
     */
    public static Set<String> of(EntitySpec e, FieldSpec f) {
        Map<String, Field> stored = storedFields(e);
        Field says = saying(f.raw(), stored);
        String mode = modeOf(e);
        if (says != null) checked(e, f, says, mode);
        return of(mode, f.raw(), stored);
    }

    /**
     * Whether the view takes the field, for what tells a screen about it (FieldFacts, the TypeScript client): nothing
     * is said or refused again. A value object is sent whole, so of its fields' views only read counts.
     */
    public static boolean in(String view, FieldSpec f) {
        EntitySpec e = f.entity();
        return e == null || (e.hasMeta("embeddable") && !READ.equals(view)) || in(view, e, f);
    }

    private static String modeOf(EntitySpec e) {
        return e.viewMode() == null ? e.jsonViewMode() : e.viewMode();
    }

    private static Map<String, Field> storedFields(EntitySpec e) {
        if (e.viewedFields() != null) return e.viewedFields();
        Map<String, Field> out = new LinkedHashMap<String, Field>();
        for (FieldSpec s : e.allFields()) out.put(s.name(), s.raw());
        return out;
    }

    /** The same, of the model: the mode of the DTO, its field, and the entity's fields (null when there are none). */
    public static Set<String> of(String mode, Field f, Map<String, Field> entityFields) {
        if ("false".equals(mode)) return null;
        Field says = saying(f, entityFields);
        Set<String> views =
                says != null ? named(says.getAnnotationValue("view")) : "auto".equals(mode) ? inferred(f) : null;
        if (views == null) return null;
        // An update finds the row by its key and compares its version, whatever they say - @view(read) on them means
        // that no request changes them, and none does - and a create has to be given a key nothing generates.
        Field stored = entityFields == null ? null : entityFields.get(f.getName());
        if (stored == null) stored = f;
        boolean key = stored.hasAnnotation("id", "pk");
        boolean update = views.contains(UPDATE) || key || stored.hasAnnotation("jpa:version");
        boolean create = views.contains(CREATE) || (key && !generated(stored));
        if (update == views.contains(UPDATE) && create == views.contains(CREATE)) return views;
        return ordered(create, update, views.contains(READ));
    }

    private static Set<String> ordered(boolean create, boolean update, boolean read) {
        Set<String> views = new LinkedHashSet<String>();
        if (create) views.add(CREATE);
        if (update) views.add(UPDATE);
        if (read) views.add(READ);
        return views;
    }

    private static boolean generated(Field key) {
        return key.hasAnnotation("genid", "sequence", "identity", "autoincrement", "generated", "jpa:generatedvalue");
    }

    /** The field that says @view for this one: itself, or the entity's field it shows; null when none does. */
    private static Field saying(Field f, Map<String, Field> entityFields) {
        if (f.hasAnnotation("view")) return f;
        if (entityFields == null) return null;
        String name = f.getName();
        String ref = f.getAnnotationValue("ref");
        if (ref != null && !ref.trim().isEmpty()) {
            // Of a relation, its key alone, by whatever name: teamTeamId or teamNo of @ref(team.teamId). Another value
            // of
            // the related row (@ref(team.title)) is a field of its own, declared to be shown.
            String path = ref.trim();
            int dot = path.indexOf('.');
            String head = dot < 0 ? path : path.substring(0, dot);
            Field relation = dot < 0 ? null : entityFields.get(head);
            if (dot < 0
                    || name.equals(head + RuleText.capital(path.substring(dot + 1)))
                    || (relation != null
                            && MapperBaseRules.readsTheKey(
                                    path,
                                    MapperBaseRules.globalPkOf(
                                            relation.getTypeInfo().getDefaultTypeName())))) name = head;
        }
        Field stored = entityFields.get(name);
        if (stored == null) return null;
        if (stored.hasAnnotation("view")) return stored;
        // The identity that stands for a relation in a domain model: teamId of team.
        String relation = stored.getAnnotationValue("idof");
        Field related = relation == null ? null : entityFields.get(relation.trim());
        return related != null && related.hasAnnotation("view") ? related : null;
    }

    /** The auto mode: every field in every view, but where another word says that the server sets it or keeps it. */
    private static Set<String> inferred(Field f) {
        boolean serverSet = f.hasAnnotation(
                "jpa:createddate",
                "jpa:lastmodifieddate",
                "jpa:createdby",
                "jpa:lastmodifiedby",
                "jpa:version",
                "formula",
                "readonly",
                "noinput");
        boolean create = !serverSet && !(f.hasAnnotation("id") && f.hasAnnotation("genid", "sequence"));
        boolean update = !serverSet && !"false".equals(f.getAnnotationValue("updatable"));
        boolean read = !f.hasAnnotation("writeonly", "nooutput");
        return create == update && update == read ? null : ordered(create, update, read);
    }

    /** Says what is wrong with a @view: a name that is none, a view not in force, one a value object cannot hold. */
    private static void checked(EntitySpec e, FieldSpec f, Field says, String mode) {
        String value = says.getAnnotationValue("view");
        String written = "@view" + (value == null ? "" : "(" + value + ")");
        Set<String> views = named(value);
        if ("false".equals(mode)) {
            // Turned off in so many words it is meant, and a word that names no view may be another rule set's.
            if (views == null || e.hasMeta("jsonview") || e.viewModeSaid()) return;
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s: the @view of its fields is not in force - nothing turns the views on, so every request and"
                            + " every answer has them. Write @jsonview on the meta line of the entity or of the DTO, or"
                            + " config: jsonview in env.yml; @jsonview(false) says it is meant.",
                    e.domainClassName(), e.hasMeta("embeddable") ? e.getName() : e.dtoClassName()));
            return;
        }
        if (views == null) {
            ModelCheck.fail(String.format(
                    "[%s] %s.%s: %s names no view, so the field would be in every request and every answer. The views are"
                            + " create, read and update: @view(create), @view(read,update), or their letters, @view(cu)."
                            + " Who may set a field is @access(admin).",
                    e.domainClassName(), e.getName(), says.getName(), written));
            return;
        }
        // The layered JPA code holds the value as its DTO, whose fields follow all three.
        if (e.hasMeta("embeddable")
                && SpecFactory.valueObjectsInDto()
                && !(views.contains(CREATE) && views.contains(UPDATE))) {
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s.%s: %s - a value object is sent and stored whole, so a create and an update both read this"
                            + " field; of its views only read counts. Write @view on the field that holds the %s.",
                    e.domainClassName(), e.getName(), f.name(), written, e.getName()));
        }
    }

    /** A DTO writes itself alike everywhere: a port that sends it leaves out of its request what no answer has. */
    static void leftOutOfPorts(EntitySpec e, FieldSpec f) {
        for (String port : PortRequests.sending(e.dtoClassName())) {
            SourceCode.dslWarnOnce(String.format(
                    "[%s] %s sends %s, and leaves out %s: a field without the read view is written into no JSON of the"
                            + " DTO. Give the port a DTO of its own.",
                    e.domainClassName(), port, e.dtoClassName(), f.name()));
        }
    }

    /**
     * The package of the Views class whose view the controller of this DTO names when it hands a request on, or null
     * when the operation reads the whole of it. A field out of the view makes the difference - of the DTO, or of one it
     * carries: the lines of an order are read with it, and so is the row of a relation, which may be written with it too
     * (DddMapperRules: a member held as one). A member an update adds is read as a create reads it.
     */
    public static String narrowedBy(String dtoName, String view) {
        ECoreModelContext context = loaded();
        return context == null ? null : narrowedBy(dtoName, view, context, new HashSet<String>());
    }

    /** Whether the DTO carries others - members, rows, the entries of a list - that a create and an update read differently. */
    static boolean carriesNarrowed(String dtoName) {
        ECoreModelContext context = loaded();
        DataTransfer dto = context == null ? null : context.findModelComponent(dtoName, DataTransfer.class);
        ListMap<String, Field> fields = dto == null ? null : dto.getAllFieldListMap();
        if (fields == null) return false;
        for (Field f : fields.getList()) {
            String carried = carriedType(f);
            if (narrowedBy(carried, CREATE) != null || narrowedBy(carried, UPDATE) != null) return true;
        }
        return false;
    }

    private static String narrowedBy(String dtoName, String view, ECoreModelContext context, Set<String> seen) {
        if (dtoName == null || !seen.add(view + " " + dtoName)) return null;
        DataTransfer dto = context.findModelComponent(dtoName, DataTransfer.class);
        // A relation the model names by its entity is carried as that entity's DTO.
        if (dto == null) dto = context.findModelComponent(dtoName + "DTO", DataTransfer.class);
        ListMap<String, Field> fields = dto == null ? null : dto.getAllFieldListMap();
        if (fields == null) return null;
        ECoreModel model = context.getDomain(dto.getIdentity().getDomainId()).getModel();
        String mode = mode(dto, model);
        Map<String, Field> entityFields = entityFields(dto, model);
        String carried = null;
        for (Field f : fields.getList()) {
            Set<String> views = of(mode, f, entityFields);
            if (views != null && !views.contains(view)) return model.getNamespace("dto");
            if (carried == null) carried = narrowedBy(carriedType(f), view, context, seen);
            if (carried == null && UPDATE.equals(view)) carried = narrowedBy(carriedType(f), CREATE, context, seen);
        }
        return carried;
    }

    /**
     * The check of an update's request before it is written: of what it sends, where the rest stays as it is, and
     * else of all the update reads. Before it, that the request says which row it is for.
     */
    public static String validateUpdate(SourceCode c, EntitySpec e, boolean isSkipNull) {
        String values = validateValues(c, e, isSkipNull);
        String key = keyRequired(c, e);
        return key.isEmpty() ? values : key + "\n        " + values;
    }

    /** The check that a request says which row it is for (400), of an update and of each row of a delete. */
    public static String keyRequired(SourceCode c, EntitySpec e) {
        java.util.List<String> key = new java.util.ArrayList<String>();
        for (FieldSpec f : e.servedKey()) {
            key.add(RuleText.quote(f.name()));
            key.add(c.syntax().getter("dto", f.name()));
        }
        if (c.compatible() || key.isEmpty()) return "";
        return c.syntax()
                .statement("io.elasticore.springboot3.validation.RowKey.required(" + String.join(", ", key) + ")");
    }

    private static String validateValues(SourceCode c, EntitySpec e, boolean isSkipNull) {
        if (isSkipNull) return "BeanValidation.validatePresent(dto)";
        String views = c.compatible() ? null : narrowedBy(e.getName() + "DTO", UPDATE);
        return views == null
                ? "BeanValidation.validate(dto)"
                : "BeanValidation.validate(dto, " + ControllerBaseRules.viewLiteral(c, e, views, UPDATE) + ")";
    }

    /**
     * The call that reads a member the root does not hold as a create reads it and checks it whole, or null where a
     * create and an update read all of it: then the check of the request has seen it as it is.
     */
    public static String newMember(String dtoName, String variable) {
        String readAsNew = readAsNew(dtoName, variable);
        return readAsNew == null
                ? null
                : "io.elasticore.springboot3.validation.BeanValidation.validate(" + readAsNew + ")";
    }

    /** The call that reads what the row does not hold as a create reads it, or null where that is all of it. */
    public static String readAsNew(String dtoName, String variable) {
        return narrowedBy(dtoName, CREATE) == null && narrowedBy(dtoName, UPDATE) == null
                ? null
                : "io.elasticore.springboot3.view.RequestView.asNew(" + variable + ")";
    }

    /** Whether the view takes the field of the DTO - nothing is said or refused of what @view says (of, which does). */
    static boolean in(String view, EntitySpec e, FieldSpec f) {
        Set<String> views = of(modeOf(e), f.raw(), storedFields(e));
        return views == null || views.contains(view);
    }

    /** The type a DTO field is declared with, or its items': HexLineDTO of List<HexLineDTO>. */
    static String carriedType(Field f) {
        String declared = f.getAnnotationValue("dtotype", "dtype", "dto");
        if (declared == null || declared.trim().isEmpty())
            return f.getTypeInfo().getCoreItemType();
        String type = declared.trim();
        int open = type.indexOf('<');
        return open < 0 || !type.endsWith(">")
                ? type
                : type.substring(open + 1, type.length() - 1).trim();
    }

    /** The models of the run, or null outside of one - a rule tried on a spec alone. */
    static ECoreModelContext loaded() {
        // A DTO's inherited fields are read through the second of the two.
        return BaseECoreModelContext.getTempContext() == null ? null : BaseECoreModelContext.getContext();
    }

    private static Entity entityNamed(String name, ECoreModel model) {
        if (name.isEmpty()) return null;
        Entity own =
                model.getEntityModels() == null ? null : model.getEntityModels().findByName(name);
        if (own != null) return own;
        ECoreModelContext context = loaded();
        return context == null ? null : context.findModelComponent(name, Entity.class);
    }

    private static String unquoted(String value) {
        String v = value.trim();
        boolean quoted = v.length() >= 2
                && (v.charAt(0) == '"' || v.charAt(0) == '\'')
                && v.charAt(v.length() - 1) == v.charAt(0);
        return quoted ? v.substring(1, v.length() - 1).trim() : v;
    }
}
