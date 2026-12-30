package io.elasticore.base.model.loader.module;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.loader.DslKeys;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;

/** The annotations that take one of a few words: read in any case, and another word is said. The 3.0 code's alone. */
final class AnnotationValues {

    /** The words of each, the one a wrong value is read as last. */
    private static final Map<String, List<String>> VALUES = new HashMap<String, List<String>>();

    private static final String PLAIN_ABSTRACT = "a class without rows, as a plain @abstract";

    static {
        VALUES.put("updatable", Arrays.asList("true", "false", "true"));
        VALUES.put("abstract", Arrays.asList("entity", PLAIN_ABSTRACT));
        VALUES.put("jsonview", Arrays.asList("true", "false", "auto", "true"));
    }

    private AnnotationValues() {}

    private static List<String> of(String name) {
        List<String> all = VALUES.get(name.toLowerCase(Locale.ROOT));
        return all == null ? null : all.subList(0, all.size() - 1);
    }

    /** The annotation with its value as the readers compare it: false for FALSE. */
    static Annotation canonical(Annotation annotation) {
        List<String> values = of(annotation.getName());
        String value =
                values == null || annotation.getType() != Annotation.TYPE_SINGLE_VALUE ? null : annotation.getValue();
        if (value == null) return annotation;
        String word = value.trim().toLowerCase(Locale.ROOT);
        return word.equals(value) || !values.contains(word)
                ? annotation
                : Annotation.create(annotation.getName(), word);
    }

    static List<String> warnings(String domain, String where, String line) {
        List<String> out = new ArrayList<String>();
        Matcher m = AnnotationWords.ANNOTATION.matcher(AnnotationWords.beforeText(line));
        while (m.find()) {
            List<String> values = of(m.group(1));
            if (values == null || m.group(2) == null) continue;
            String value = m.group(2).trim().replaceAll("^['\"]|['\"]$", "");
            if (value.isEmpty() || values.contains(value.toLowerCase(Locale.ROOT))) continue;
            String close = DslKeys.closest(value, values);
            List<String> all = VALUES.get(m.group(1).toLowerCase(Locale.ROOT));
            out.add(String.format(
                    "[%s] %s: @%s(%s): %s is none of its values (%s)%s; it is read as %s",
                    domain,
                    where,
                    m.group(1),
                    value,
                    value,
                    String.join(", ", values),
                    close == null ? "" : " - did you mean " + close + "?",
                    all.get(all.size() - 1)));
        }
        return out;
    }
}
