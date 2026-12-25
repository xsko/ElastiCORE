package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.SourceCode;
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
        boolean ignored = f.hasDslAny("jsonignore", "ignore");
        boolean shown = !ignored
                && !f.hasDslAny("writeonly", "nooutput", "password")
                && (views == null || views.contains(JsonViews.READ));
        boolean set = !ignored && !f.hasDslAny("readonly", "noinput");
        for (String line : nativeLines(f)) {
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
        List<String> lines = new ArrayList<String>(f.dtoNativeAnnotationLines());
        if (f.entity() != null && f.entity().hasMeta("embeddable")) lines.addAll(f.nativeAnnotationLines());
        return lines;
    }

    /**
     * The field's name in the JSON as the annotation has it, a literal or a constant: @json, or the one a native
     * annotation gives; null where it is the field's own.
     */
    static String nameOf(FieldSpec f) {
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
        if (!shown && !set) {
            c.field(f).ensure(AnnoCode.of(IGNORE));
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
        c.field(f)
                .ensure(AnnoCode.raw(
                        PROPERTY, inside.length() == 0 ? "@JsonProperty" : "@JsonProperty(" + inside + ")"));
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
}
