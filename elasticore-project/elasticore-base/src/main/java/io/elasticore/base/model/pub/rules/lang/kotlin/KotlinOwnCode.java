package io.elasticore.base.model.pub.rules.lang.kotlin;

import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinSource.Declared;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinSource.Member;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinSource.NotUnderstood;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinSource.Supertype;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether there is code of the developer's in the Kotlin file of an entity's class, and whether the class says open.
 *
 * What the code does is not asked: whether it answers the same behind one of Hibernate's proxies is more than a reader
 * can be sure of (KotlinOpen). A file whose form is not known counts as one with code of the developer's.
 */
public final class KotlinOwnCode {

    private KotlinOwnCode() {}

    /**
     * Whether the file has other code than was written into it: more than another layout, the word open, comments, and
     * an import that a formatter takes away.
     */
    public static boolean in(String file, String written) {
        if (file.equals(written)) return false;
        try {
            KotlinSource yours = KotlinSource.of(file);
            KotlinSource then = KotlinSource.of(written);
            return !yours.packageName().equals(then.packageName())
                    || !then.imported().containsAll(yours.imported())
                    || !yours.code().equals(then.code());
        } catch (NotUnderstood e) {
            return true;
        }
    }

    /** Whether the file is the developer's half of a split class and has nothing in it. */
    public static boolean isBare(String file, String name) {
        try {
            KotlinSource source = KotlinSource.of(file);
            Declared d = source.type(name);
            return d != null
                    && source.declarations() == 1
                    && d.supertypes.size() == 1
                    && d.parameters.isEmpty()
                    && source.members(d).isEmpty();
        } catch (NotUnderstood e) {
            return false;
        }
    }

    /** Whether the class in the file is written as the developer's half of a split one: below the generated Base. */
    public static boolean isSplit(String file, String name) {
        try {
            Declared d = KotlinSource.of(file).type(name);
            if (d != null) for (Supertype s : d.supertypes) if (simple(s.name).equals(name + "Base")) return true;
            return false;
        } catch (NotUnderstood e) {
            return file.contains(name + "Base");
        }
    }

    /** Whether the class in the file says open. */
    public static boolean saysOpen(String file, String name) {
        try {
            Declared d = KotlinSource.of(file).type(name);
            return d != null && d.openAt >= 0;
        } catch (NotUnderstood e) {
            return Pattern.compile("(?m)^(?!\\s*(?://|/?\\*)).*\\bopen\\b[\\w\\s]*\\bclass\\s+" + name + "\\b")
                    .matcher(file)
                    .find();
        }
    }

    /** Whether a property or a function of the class says open, as the generator writes them where it opens the class. */
    public static boolean hasOpenMember(String file, String name) {
        try {
            KotlinSource source = KotlinSource.of(file);
            Declared d = source.type(name);
            if (d != null) for (Member m : source.members(d)) if (m.openAt >= 0) return true;
            return false;
        } catch (NotUnderstood e) {
            return false;
        }
    }

    /** Whether a property of the class says final: Hibernate makes no proxy of an entity with one. */
    public static boolean hasFinalProperty(String file, String name) {
        try {
            KotlinSource source = KotlinSource.of(file);
            Declared d = source.type(name);
            if (d == null) return true;
            for (Member m : source.members(d)) if (m.kind.equals("property") && m.has("final")) return true;
            return false;
        } catch (NotUnderstood e) {
            return true;
        }
    }

    /** Whether the class in the file has one of the annotations, by their simple names; false where it is not understood. */
    public static boolean hasAnnotation(String file, String name, Collection<String> simpleNames) {
        try {
            Declared d = KotlinSource.of(file).type(name);
            return d != null && !Collections.disjoint(d.annotations, simpleNames);
        } catch (NotUnderstood e) {
            return false;
        }
    }

    // ---- classes that extend an entity ---------------------------------------------------------------------------

    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)");
    private static final Pattern JAVA_EXTENDS = Pattern.compile("\\bextends\\s+([\\w.]+)");

    /** Of the classes with these full names those that a class in the file extends. */
    public static Set<String> extendedIn(String file, boolean kotlin, Collection<String> fullNames) {
        Set<String> out = new HashSet<String>();
        if (!kotlin) {
            Matcher m = JAVA_EXTENDS.matcher(file);
            while (m.find()) {
                for (String full : fullNames) if (namesInJava(file, m.group(1), full)) out.add(full);
            }
            return out;
        }
        try {
            KotlinSource source = KotlinSource.of(file);
            for (Declared d : source.allTypes()) {
                for (Supertype s : d.supertypes) {
                    for (String full : source.fullNames(s.name)) if (fullNames.contains(full)) out.add(full);
                }
            }
        } catch (NotUnderstood e) {
            // Rather one too many: what others extend keeps its references as they were.
            for (String full : fullNames) {
                Pattern below = Pattern.compile(
                        "\\b(?:class|object)\\b[^{]*[:,]\\s*(?:[\\w`]+\\.)*" + simple(full) + "\\b\\s*[(<{]");
                if (below.matcher(file).find()) out.add(full);
            }
        }
        return out;
    }

    private static boolean namesInJava(String file, String name, String full) {
        if (name.equals(full)) return true;
        if (!name.equals(simple(full))) return false;
        String in = full.substring(0, Math.max(0, full.length() - name.length() - 1));
        Matcher own = PACKAGE.matcher(file);
        return (own.find() ? own.group(1) : "").equals(in)
                || file.contains("import " + full + ";")
                || file.contains("import " + in + ".*;");
    }

    private static String simple(String fullName) {
        return fullName.substring(fullName.lastIndexOf('.') + 1);
    }
}
