package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.FieldSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
 * An annotation the DSL hands to the DTO as it is ({@code @dto:...JsonIgnore}, one of env.yml's among them) says the same
 * two things.
 *
 * What the JSON says of the field ({@link DtoBaseRules}, for a DTO's field and for a part of a value object alike), what
 * is masked in an answer, what an update keeps ({@link MaskedFields}) and what the DTO of another row writes through a
 * {@code @ref} ({@link WriteGuardRules}) are read off these two. The create and update views are not among them: a request
 * is read by its view (JsonViews), and a value object the DTO holds itself is sent whole.
 */
final class FieldAccess {

    /** Whether an answer may show the field - masked or as it is. */
    final boolean shown;

    /** Whether a request may set it. */
    final boolean set;

    private FieldAccess(boolean shown, boolean set) {
        this.shown = shown;
        this.set = set;
    }

    private static final Pattern IGNORED = Pattern.compile("\\bJsonIgnore\\b(?!\\s*\\(\\s*(value\\s*=\\s*)?false)");

    /** {@code views}: the ones the field is in, null for every view (JsonViews.of). */
    static FieldAccess of(FieldSpec f, Set<String> views) {
        FieldAccess marked = ofTheMarks(f, views);
        boolean shown = marked.shown;
        boolean set = marked.set;
        List<String> written = new ArrayList<String>(f.dtoNativeAnnotationLines());
        // A value object the DTO holds itself is its own JSON.
        if (f.entity() != null && f.entity().hasMeta("embeddable")) written.addAll(f.nativeAnnotationLines());
        for (String line : written) {
            boolean ignored = IGNORED.matcher(line).find();
            shown &= !ignored && !line.contains("Access.WRITE_ONLY");
            set &= !ignored && !line.contains("Access.READ_ONLY");
        }
        return new FieldAccess(shown, set);
    }

    /** By the marks alone: what the DTO's field is to be given, beside the annotations it has already. */
    static FieldAccess ofTheMarks(FieldSpec f, Set<String> views) {
        boolean ignored = f.hasDslAny("jsonignore", "ignore");
        boolean shown = !ignored
                && !f.hasDslAny("writeonly", "nooutput", "password")
                && (views == null || views.contains(JsonViews.READ));
        return new FieldAccess(shown, !ignored && !f.hasDslAny("readonly", "noinput"));
    }

    /** The same of a field a request names a row by, which it says whatever the marks do. */
    FieldAccess named() {
        return new FieldAccess(shown, true);
    }
}
