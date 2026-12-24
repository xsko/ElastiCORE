package io.elasticore.base.model.loader;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.loader.DslLocations.Line;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Two fields of one class whose names differ in case only, itemNo and itemno: Lombok writes a getter for one of them (it
 * asks for the name in any case), so the value of the other is lost or the code does not compile. Of two that differ in
 * the first letter alone (name, Name) the getter is one in Kotlin too, and in a class and its parent.
 *
 * Asked of the classes a run wrote and not of the model: what a DTO has of its entity depends on the kind of the field,
 * on how the DTO names the entity and on the mode, and the class is the one answer to all of that.
 */
public final class OneGetter {

    /** A class of the run. */
    private static final class Written {
        final String domain;
        final String name;

        /** The entity it is written for, or the class itself. */
        final String of;

        /** The class it extends, or null. */
        final String parent;

        /** Its fields, each with the name of the model's. */
        final Map<String, String> fields;

        final boolean kotlin;

        Written(String domain, String name, String of, String parent, Map<String, String> fields, boolean kotlin) {
            this.domain = domain;
            this.name = name;
            this.of = of;
            this.parent = parent;
            this.fields = fields;
            this.kotlin = kotlin;
        }
    }

    private final List<Written> classes = new ArrayList<Written>();
    private final Map<String, Written> byName = new HashMap<String, Written>();

    /** The pairs of lines said: an entity's is not said again of each DTO that has both. */
    private final Set<String> said = new HashSet<String>();

    /**
     * A class was written.
     *
     * @param name   the class
     * @param of     the entity it is written for, or the class itself
     * @param text   the file
     * @param fields the fields it declares, each with the name of the model's field
     */
    public void wrote(String domain, String name, String of, String text, Map<String, String> fields, boolean kotlin) {
        Matcher m = Pattern.compile("(?m)^[\\w ]*\\bclass +" + Pattern.quote(name)
                        + " *(?:extends +|(?:\\([^)]*\\) *)?: *)([^\\s(<{,]+)")
                .matcher(text);
        String parent = m.find() ? m.group(1).substring(m.group(1).lastIndexOf('.') + 1) : null;
        Written written = new Written(domain, name, of, parent, fields, kotlin);
        classes.add(written);
        byName.put(name, written);
    }

    /** Says the pairs, as DSL warnings, once every class is written. */
    public void say() {
        try {
            // Where one of the two is declared, before a DTO that only takes both.
            say(true);
            say(false);
        } catch (RuntimeException e) {
            // A help, as a location is: what it cannot read never fails a build.
        }
    }

    private void say(boolean declared) {
        for (Written w : classes) {
            Map<String, String> names = new HashMap<String, String>();
            for (String name : w.fields.keySet()) {
                String getter = w.kotlin ? withoutTheFirst(name) : name.toLowerCase(Locale.ROOT);
                String other = names.get(getter);
                if (other == null) names.put(getter, name);
                else say(declared, w, other, w.fields.get(other), name, w.fields.get(name));
            }
            Set<Written> seen = new HashSet<Written>();
            for (Written p = byName.get(w.parent); p != null && seen.add(p); p = byName.get(p.parent)) {
                for (Map.Entry<String, String> theirs : p.fields.entrySet()) {
                    for (Map.Entry<String, String> own : w.fields.entrySet()) {
                        if (own.getKey().equals(theirs.getKey())) continue;
                        if (!withoutTheFirst(own.getKey()).equals(withoutTheFirst(theirs.getKey()))) continue;
                        say(declared, w, theirs.getKey(), theirs.getValue(), own.getKey(), own.getValue());
                    }
                }
            }
        }
    }

    /** The same for two names with one getter whatever writes it: name and Name. */
    private static String withoutTheFirst(String name) {
        return name.isEmpty() ? name : name.substring(0, 1).toLowerCase(Locale.ROOT) + name.substring(1);
    }

    /** At the line of the class's own field, the second when both are; at the declaration when neither is. */
    private void say(boolean declared, Written w, String one, String oneField, String two, String twoField) {
        // The name the DSL has for the class: its own when it is declared, else the entity's it is generated for.
        String name = DslLocations.declaration(w.domain, w.name) != null ? w.name : w.of;
        Line type = DslLocations.declaration(w.domain, name);
        Line first = DslLocations.field(w.domain, name, oneField);
        Line second = DslLocations.field(w.domain, name, twoField);
        boolean own = isBelow(type, second);
        if (!own && isBelow(type, first)) {
            say(declared, w, two, twoField, one, oneField);
            return;
        }
        if (own != declared) return;
        String a = first == null ? name + "." + one : DslLocations.place(first) + " " + one;
        String b = second == null ? name + "." + two : DslLocations.place(second) + " " + two;
        if (!said.add(a.compareTo(b) < 0 ? a + " " + b : b + " " + a)) return;
        Line at = own ? second : type;
        String text = "[" + w.domain + "] " + name + "." + (own ? two + " here and " + one : one + where(at, first))
                + (own ? where(at, first) : " and " + two + where(at, second))
                + " differ in case only: the generated class has one getter for the two, so a value is lost or the code"
                + " does not compile; "
                + (own || at == null ? "rename one" : "leave one out (" + two + ": --)");
        DeclaredTwice.store(at == null ? text : DslLocations.place(at) + ": " + text);
    }

    private static String where(Line from, Line to) {
        return from == null || to == null ? "" : " " + DeclaredTwice.where(from, to);
    }

    /** Whether a line is a field of the declaration, or a parameter of the command a DTO is of. */
    private static boolean isBelow(Line declaration, Line line) {
        if (declaration == null || line == null) return false;
        Line fields = DslLocations.at(declaration, ConstantParam.PROPERTY_FIELDS);
        return declaration.below.containsValue(line) || (fields != null && fields.below.containsValue(line));
    }
}
