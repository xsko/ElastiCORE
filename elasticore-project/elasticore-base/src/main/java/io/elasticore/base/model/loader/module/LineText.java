package io.elasticore.base.model.loader.module;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;

/**
 * The text after "--" on a line of the DSL.
 *
 * <p>The 3.0 code takes it for what it is, a description: "-- not @expose" says so and exposes nothing. 2.x takes a text for
 * one only where it holds no '@'; with one, it reads the rest of the line for annotations as it reads the line. The code
 * 2.x generates, and the 2.x-compatible output, keep that reading.
 *
 * <p>A word of the DSL in such a text did something until 3.1.0-rc5, so each line with one is said ({@link #warnings}).
 */
public final class LineText {

    /** In every warning of this class: what elcoreMigrationCheck lists them by. */
    public static final String SAID = "the text after -- is a description";

    /** Of the thread that loads: an application may load two models at once (DslLoader). */
    private static final ThreadLocal<Boolean> DESCRIPTION = new ThreadLocal<Boolean>();

    /** Whether a line was read since the reading was chosen that 2.x reads otherwise. */
    private static volatile boolean readOtherwise;

    private static final Set<String> WARNINGS = new LinkedHashSet<String>();

    /** Annotations a line may have several of: a second one counted. Of any other the first of the line does. */
    private static final Set<String> SEVERAL =
            new HashSet<String>(java.util.Arrays.asList("index", "length", "searchflag"));

    /** What is so without the annotation, on the meta: line of an entity: %s is the entity. */
    private static final String[][] WITHOUT_ON_META = {
        {"expose|expose\\.+", "%s has no REST API by it"},
        {"service|service\\.+", "%s has no service by it"},
        {"dto", "%s has no DTO by it"},
        {"abstract", "%s is an entity with rows of its own"},
        {"access", "it guards nothing"},
        {"owner", "it holds no caller to the rows of his own"},
        {"readonly", "it keeps no request from writing"},
        {"signin", "nobody signs in by it"},
        {"jpa:(where|sqlrestriction|filter).*", "every row is read"}
    };

    /** The same on a field. */
    private static final String[][] WITHOUT_ON_FIELD = {
        {"password", "the value is stored and answered as it is sent"},
        {"encrypt", "the column has the value as it is"},
        {"access", "it keeps nobody from writing the value"},
        {"owner", "it holds no caller to the rows of his own"},
        {"readonly|noinput", "a request writes the value"},
        {"writeonly|nooutput|jsonignore", "answers show the value"},
        {"view", "it takes the value out of no answer and no request"},
        {"html|safe", "its markup is stored as it is sent"},
        {"(env|dto):.*mask.*", "answers show the whole value"},
        {"unique", "two rows may have the same value"},
        {"updatable|immutable", "an update changes the value"},
        {"notnull|nn|required|notblank", "the value may be missing"},
        {"id|pk", "it is no key"},
        {"transient", "it has a column"}
    };

    private LineText() {}

    /** Chooses how the lines loaded from now on are read: as a description (the 3.0 code), or as 2.x does. */
    public static void description(boolean on) {
        if (on) DESCRIPTION.set(Boolean.TRUE);
        else DESCRIPTION.remove();
        readOtherwise = false;
        synchronized (WARNINGS) {
            WARNINGS.clear();
        }
    }

    /** Whether the text is a description, and nothing in it is read. */
    public static boolean description() {
        return DESCRIPTION.get() != null;
    }

    /** Whether 2.x would have read a line otherwise than it was read. */
    public static boolean readOtherwise() {
        return readOtherwise;
    }

    /** Where the text of a line begins, at its "--" or the space before it; -1 for a line without one. */
    static int at(String line) {
        if (line.startsWith("--")) return 0;
        int at = line.indexOf(" --");
        if (at < 0) return at;
        // A "--" inside an annotation's brackets is part of its value: @default("a -- b").
        Matcher m = AnnotationWords.ANNOTATION.matcher(line);
        while (at >= 0 && m.find() && m.start() < at) {
            if (at < m.end() && (quoted(line, m.start(), at) || line.indexOf('@', m.end()) >= 0)) {
                at = line.indexOf(" --", m.end());
            }
        }
        return at;
    }

    private static boolean quoted(String line, int from, int at) {
        char open = 0;
        for (int i = from; i < at; i++) {
            char c = line.charAt(i);
            if (open == 0 && (c == '"' || c == '\'')) open = c;
            else if (c == open) open = 0;
        }
        return open != 0 && line.indexOf(open, at) >= 0;
    }

    /** A line without its text, where the text is a description; the whole line as 2.x reads it. */
    static String annotations(String line) {
        int at = description() ? at(line) : -1;
        return at < 0 ? line : line.substring(0, at);
    }

    /** The text of a line that is a description, with the "--" before it; empty as 2.x reads the line. */
    static String text(String line) {
        int at = description() ? at(line) : -1;
        return at < 0 ? "" : line.substring(at);
    }

    /** Notes a line with an '@' in its text, which 2.x reads for annotations. */
    static void read(String line) {
        if (description() && text(line).indexOf('@') >= 0) readOtherwise = true;
    }

    /**
     * The annotations a text names that were read there until it was a description, as written with their brackets. A word
     * that is none of the DSL's (an address, @2x) is text, and so is one the line has before the text as well.
     *
     * @param declared the annotations env.yml declares, lower case
     */
    static List<String> named(String line, boolean meta, Set<String> declared) {
        List<String> out = new ArrayList<String>();
        int at = at(line);
        if (at < 0) return out;
        Set<String> before = new HashSet<String>();
        Matcher m = AnnotationWords.ANNOTATION.matcher(line.substring(0, at));
        while (m.find()) before.add(m.group(1).toLowerCase(Locale.ROOT));
        m = AnnotationWords.ANNOTATION.matcher(line.substring(at));
        while (m.find()) {
            String name = m.group(1).toLowerCase(Locale.ROOT);
            if (before.contains(name) && !SEVERAL.contains(name)) continue;
            int colon = name.indexOf(':');
            boolean read;
            if (colon > 0) {
                read = name.startsWith("env:")
                        ? declared != null && declared.contains(name.substring(colon + 1))
                        : name.matches("(jpa|dto|entity):\\w.*");
            } else {
                // "never @expose." at the end of a sentence was found in the line, and its DTOs were written.
                read = AnnotationWords.KNOWN.contains(name) || (meta && name.matches("(expose|service)\\.+"));
            }
            if (read && !out.contains(m.group())) out.add(m.group());
        }
        return out;
    }

    /**
     * Keeps the warning for a line whose text names annotations of the DSL.
     *
     * @param where  the entity, DTO, enumeration or port and the field ("Category.name"), or its meta: line
     *     ("Category meta")
     * @param entity whether the line is an entity's: what is so without the annotation is said of its lines and of fields
     */
    static void check(String domain, String where, Object line, Set<String> declared, boolean entity) {
        if (!description() || !(line instanceof String)) return;
        boolean meta = where.endsWith(" meta");
        List<String> named = named((String) line, meta, declared);
        if (named.isEmpty()) return;
        String of = meta ? where.substring(0, where.length() - " meta".length()) : where;
        String[][] without = !meta ? WITHOUT_ON_FIELD : entity ? WITHOUT_ON_META : new String[0][];
        List<String> so = new ArrayList<String>();
        for (String each : named) {
            String name = each.substring(1).replaceAll("\\(.*", "").toLowerCase(Locale.ROOT);
            for (String[] one : without) {
                if (!name.matches(one[0])) continue;
                String text = String.format(one[1], of);
                if (!so.contains(text)) so.add(text);
            }
        }
        boolean one = named.size() == 1;
        String warning = String.format(
                "[%s] %s: %s: %s in it %s not read (%s until 3.1.0-rc5)%s. If %s meant, write %s before the --, else"
                        + " without the @",
                domain,
                where,
                SAID,
                String.join(", ", named),
                one ? "is" : "are",
                one ? "it was" : "they were",
                so.isEmpty() ? "" : ", so " + String.join(", ", so),
                one ? "it is" : "they are",
                one ? "it" : "them");
        synchronized (WARNINGS) {
            WARNINGS.add(warning);
        }
    }

    /** The warnings of the lines read since the reading was chosen. */
    public static Collection<String> warnings() {
        synchronized (WARNINGS) {
            return new ArrayList<String>(WARNINGS);
        }
    }
}
