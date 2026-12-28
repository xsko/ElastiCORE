package io.elasticore.base.model.pub.rules.lang.kotlin;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinSource.Declared;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinSource.Member;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinSource.NotUnderstood;
import io.elasticore.base.model.pub.rules.mongo.MongoDocs;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code open} of a Kotlin JPA entity: its class, its properties and its functions.
 *
 * A lazy reference is an object of a class Hibernate makes below the entity's, which reads the row when it is first
 * asked something. Kotlin's classes and members are final unless they say otherwise. Of a final class Hibernate makes
 * none and says nothing, of a class with one final getter none and says HHH000305 in the log, and reads each reference to
 * it at once, a statement for each; and a final member of one it does make reads the fields of that object, which stay
 * empty. So the generated code says it, whether or not the build has the all-open plugin, which leaves alone what is open
 * already.
 *
 * A class that was there before with code of the developer's in it stays as it was (verify.ClosedEntities), and one that
 * others extend keeps its properties so: a proxy is of the class the reference names, and {@code loan.pay is CardPay}
 * was true of the row.
 *
 * MyBatis makes nothing below an entity. MongoDB does for a reference, and there the project's all-open plugin opens
 * the documents (elasticore-env-guide.md, mode: mongo): nothing is written here for either.
 */
public final class KotlinOpen {

    /** EntitySpec.config of a class that is not opened, or not whole: one of the two below. */
    public static final String CONFIG = "kotlinOpen";

    /** Written as before the word, class and members. */
    public static final String AS_BEFORE = "asBefore";

    /** Its class and functions are open, its properties as before: no proxy is made of it, and others can extend it. */
    public static final String PROPERTIES_AS_BEFORE = "propertiesAsBefore";

    /** A property or a function: its modifiers, the keyword, and the rest. */
    private static final Pattern MEMBER = Pattern.compile("^((?:[a-z]+ )*)(var|val|fun)\\b(.*)", Pattern.DOTALL);

    /** What says already whether the member is open, or cannot stand beside it. */
    private static final Set<String> DECIDED =
            new HashSet<String>(Arrays.asList("open", "override", "abstract", "final", "private", "const", "inline"));

    /** The indentation of a class's own members in a generated file. */
    private static final String INDENT = "    ";

    private KotlinOpen() {}

    /** Whether the entity's class says open: over JPA, and not one of a value object, which has no proxy. */
    public static boolean applies(EntitySpec e) {
        return ctx(e).syntax() == Syntax.KOTLIN
                && !e.hasMeta("embeddable")
                && !AS_BEFORE.equals(e.config(CONFIG))
                && !MyBatisSql.applies(e)
                && !MongoDocs.applies(e);
    }

    /** Whether a reference or a list is open, with a protected setter, and not final with a private one. */
    public static boolean opensReferences(EntitySpec e) {
        return applies(e) && opensProperties(e);
    }

    static boolean opensProperties(EntitySpec e) {
        return !PROPERTIES_AS_BEFORE.equals(e.config(CONFIG));
    }

    /** The modifier of the class. */
    public static String modifier(EntitySpec e) {
        return applies(e) ? "open" : "";
    }

    /** The line with open before var, val or fun, where it starts a member that says nothing of it. */
    static String member(String line) {
        Matcher m = MEMBER.matcher(line);
        if (!m.matches()) return line;
        for (String modifier : m.group(1).split(" ", -1)) if (DECIDED.contains(modifier)) return line;
        return m.group(1) + "open " + m.group(2) + m.group(3);
    }

    /** The same of a function alone. */
    static String function(String line) {
        Matcher m = MEMBER.matcher(line);
        return m.matches() && m.group(2).equals("fun") ? member(line) : line;
    }

    // ---- a file that is edited -----------------------------------------------------------------------------------

    /**
     * What a merge compares, with open, final and the setter's word where the text generated now has them, so that they
     * meet none of the developer's edits: on each member that is as it was generated, wherever a formatter has put it,
     * and on the class whatever has become of its line.
     *
     * @param text yours, or the base it was written from
     */
    public static String asGenerated(String text, String base, String generated, String name) {
        if (base.equals(generated)) return text;
        Declared then;
        Declared now;
        Map<String, Member> before;
        Map<String, Member> after;
        try {
            KotlinSource b = KotlinSource.of(base);
            KotlinSource g = KotlinSource.of(generated);
            then = b.type(name);
            now = g.type(name);
            if (then == null || now == null) return text;
            before = byName(b, then);
            after = byName(g, now);
        } catch (NotUnderstood e) {
            return text;
        }
        Map<Integer, String[]> edits = new TreeMap<Integer, String[]>(java.util.Collections.reverseOrder());
        try {
            KotlinSource source = KotlinSource.of(text);
            Declared yours = source.type(name);
            if (yours == null) return text;
            boolean asThen = (yours.openAt >= 0) == (then.openAt >= 0) && !yours.modifiers.contains("final");
            if (asThen && then.openAt < 0 && now.openAt >= 0) edits.put(yours.at, new String[] {"", "open "});
            if (asThen && then.openAt >= 0 && now.openAt < 0) edits.put(yours.openAt, new String[] {"open", ""});
            for (Member m : source.members(yours)) {
                Member b = before.get(key(m));
                Member g = after.get(key(m));
                if (b == null || g == null || !takesOpen(m, b)) continue;
                if (b.has("open") && !g.has("open")) edits.put(m.openAt, new String[] {"open", ""});
                if (b.has("final") && !g.has("final")) edits.put(m.finalAt, new String[] {"final", ""});
                if (!b.has("open") && g.has("open")) edits.put(m.at, new String[] {"", "open "});
                if (!b.has("final") && g.has("final")) edits.put(m.at, new String[] {"", "final "});
                if (m.setter.equals(b.setter)
                        && !m.setter.isEmpty()
                        && !g.setter.isEmpty()
                        && !g.setter.equals(m.setter)) {
                    edits.put(m.setterAt, new String[] {m.setter, g.setter});
                }
            }
        } catch (NotUnderstood e) {
            // A form the reader does not know, in a class that was open: the lines that are as they were generated.
            return lines(text, base, asGenerated(base, base, generated, name));
        }
        StringBuilder out = new StringBuilder(text);
        for (Map.Entry<Integer, String[]> e : edits.entrySet()) {
            int at = e.getKey();
            int end = at + e.getValue()[0].length();
            if (e.getValue()[1].isEmpty()) while (end < out.length() && Character.isWhitespace(out.charAt(end))) end++;
            out.replace(at, end, e.getValue()[1]);
        }
        return out.toString();
    }

    /** The members of a class that can be open, each by what it is known by. */
    static Map<String, Member> byName(KotlinSource source, Declared d) {
        Map<String, Member> out = new HashMap<String, Member>();
        for (Member m : source.members(d)) {
            if (m.kind.equals("property") || m.kind.equals("function")) out.put(key(m), m);
        }
        return out;
    }

    /** What a member is known by: a property by its name, whatever its type and value have become, a function by its head. */
    static String key(Member m) {
        return m.kind.equals("property") && !m.extended ? m.name : m.signature;
    }

    /** Whether the member of yours takes and gives back the words the generated one it was written as does. */
    static boolean takesOpen(Member yours, Member then) {
        if (yours.has("open") != then.has("open") || yours.has("final") != then.has("final")) return false;
        if (yours.has("private") != then.has("private") || yours.has("const")) return false;
        return yours.setter.equals(then.setter) || !yours.setter.equals("private");
    }

    /** The text with each line that is one of the first's as the same line of the second has it. */
    private static String lines(String text, String from, String to) {
        String[] then = from.split("\n", -1);
        String[] now = to.split("\n", -1);
        if (then.length != now.length) return text;
        Map<String, String> changed = new HashMap<String, String>();
        for (int i = 0; i < then.length; i++) {
            // A setter's line stands below many a property: it goes with the property above it.
            String key = then[i].startsWith(INDENT + INDENT) && i > 0 ? then[i - 1] + "\n" + then[i] : then[i];
            if (!then[i].equals(now[i])) changed.put(key, now[i]);
        }
        String[] yours = text.split("\n", -1);
        String[] out = yours.clone();
        for (int i = 0; i < yours.length; i++) {
            String line = changed.get(yours[i]);
            if (line == null && i > 0) line = changed.get(yours[i - 1] + "\n" + yours[i]);
            if (line != null) out[i] = line;
        }
        return String.join("\n", out);
    }
}
