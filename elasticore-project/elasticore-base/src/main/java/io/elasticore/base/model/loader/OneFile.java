package io.elasticore.base.model.loader;

import io.elasticore.base.model.loader.DeclaredTwice.Written;
import io.elasticore.base.model.loader.DslLocations.Domain;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A type name that domains of one blueprint declare for one package, Customer in pet and in xyz: both write the same
 * source files, and of each file one domain's text is left. A DSL warning for each such type. (In packages of their own
 * each domain has its files: ModelExtractor says those.)
 *
 * Which files they are is asked of the run, as OneGetter asks its classes: what a type is generated with depends on the
 * store, the language, the architecture and the annotations.
 */
public final class OneFile {

    /** A file of the run. */
    private static final class Output {
        final String name;
        final int text;

        /** The domains that wrote it. */
        final Set<String> domains = new LinkedHashSet<String>();

        /** Whether one of them wrote another text than the first. */
        boolean another;

        Output(String name, int text) {
            this.name = name;
            this.text = text;
        }
    }

    /** A type with the declarations that are one file, a domain each, in the order the domains are loaded. */
    private static final class Shared {
        final Map<Domain, Written> by = new LinkedHashMap<Domain, Written>();

        /** The entity each of them is generated with; else the type itself, as a DTO one domain declares is. */
        String type() {
            Written first = by.values().iterator().next();
            for (Written w : by.values()) if (w.of == null || !w.of.equals(first.of)) return nameOf(first);
            return first.of;
        }

        Set<String> domains() {
            Set<String> out = new LinkedHashSet<String>();
            for (Domain d : by.keySet()) out.add(d.name);
            return out;
        }
    }

    private final Map<String, Output> files = new LinkedHashMap<String, Output>();

    /**
     * A domain wrote a source file.
     *
     * @param name the file without its folder and its ending: the class
     */
    public void wrote(String domain, File file, String name, String text) {
        String path = file.getPath().toLowerCase(Locale.ROOT);
        Output out = files.get(path);
        if (out == null) {
            out = new Output(name, text.hashCode());
            files.put(path, out);
        }
        out.domains.add(domain);
        out.another |= out.text != text.hashCode();
    }

    /** Says each type once, after the run wrote its files. */
    public void say() {
        List<Shared> types = shared();
        Map<Shared, List<String>> also = new LinkedHashMap<Shared, List<String>>();
        for (Shared type : types) also.put(type, new ArrayList<String>());
        Set<Shared> twoTexts = new HashSet<Shared>();
        for (Output out : files.values()) {
            if (!out.another || out.domains.size() < 2) continue;
            Shared of = null;
            for (Shared type : types) {
                if (!out.name.toLowerCase(Locale.ROOT).contains(type.type().toLowerCase(Locale.ROOT))) continue;
                if (!type.domains().containsAll(out.domains)) continue;
                // CustomerCardService is of CustomerCard, where both have that one too.
                if (of == null || type.type().length() > of.type().length()) of = type;
            }
            if (of == null) continue;
            twoTexts.add(of);
            if (out.name.equals(nameOf(of.by.values().iterator().next()))) continue;
            // A mapper is two files of one name, the interface and its XML.
            if (!also.get(of).contains(out.name)) also.get(of).add(out.name);
        }
        for (Shared type : types) say(type, also.get(type), twoTexts.contains(type));
    }

    /**
     * At the declaration of the domain loaded last: "... are written as one file, com.acme.Customer, and ...".
     *
     * @param twoTexts whether the run wrote one of its files with two texts: the project is then never up to date, as
     *     whichever text is left is not what the other domain writes
     */
    private static void say(Shared type, List<String> also, boolean twoTexts) {
        List<Map.Entry<Domain, Written>> all = new ArrayList<Map.Entry<Domain, Written>>(type.by.entrySet());
        Map.Entry<Domain, Written> here = all.remove(all.size() - 1);
        StringBuilder text = new StringBuilder(DslLocations.place(here.getValue().line))
                .append(": [")
                .append(here.getKey().name)
                .append("] ")
                .append(here.getValue().what)
                .append(" here");
        for (Map.Entry<Domain, Written> there : all) {
            text.append(there.equals(all.get(all.size() - 1)) ? " and [" : ", [")
                    .append(there.getKey().name)
                    .append("] ")
                    .append(there.getValue().what)
                    .append(" in ")
                    .append(DslLocations.place(there.getValue().line));
        }
        text.append(" are written as one file, ")
                .append(here.getValue().file)
                .append(", and only one of them is left; ");
        if (!also.isEmpty())
            text.append("the same goes for ").append(String.join(", ", also)).append("; ");
        text.append(all.size() == 1 ? "rename one" : "rename all but one");
        if (twoTexts) text.append(" - elcoreValidate does not pass with both");
        DeclaredTwice.store(text.toString());
    }

    /** The types, each once: not a DTO beside the entity it is generated with, where the same domains have both. */
    private static List<Shared> shared() {
        Map<String, Shared> byFile = new LinkedHashMap<String, Shared>();
        for (Domain domain : DslLocations.all()) {
            for (Written w : domain.written.values()) {
                if (isPort(w)) continue;
                String file = blueprint(domain) + ' ' + w.file;
                Shared type = byFile.get(file);
                if (type == null) {
                    type = new Shared();
                    byFile.put(file, type);
                }
                type.by.put(domain, w);
            }
        }
        List<Shared> out = new ArrayList<Shared>();
        for (Shared type : byFile.values()) {
            boolean said = type.by.size() < 2;
            for (Shared before : out) {
                said |= before.type().equals(type.type()) && before.by.keySet().containsAll(type.by.keySet());
            }
            if (!said) out.add(type);
        }
        return out;
    }

    /**
     * How many source files these domains write a type of one name into: one each in packages of their own, one in all
     * where they share the package - then say() says it; 0 when it is not known of each.
     */
    public static int filesOf(String type, List<String> domains) {
        Set<String> out = new LinkedHashSet<String>();
        int known = 0;
        for (Domain domain : DslLocations.all()) {
            if (!domains.contains(domain.name)) continue;
            for (Written w : domain.written.values()) {
                if (isPort(w) || !nameOf(w).equals(type)) continue;
                known++;
                out.add(blueprint(domain) + ' ' + w.file);
            }
        }
        if (known == domains.size()) return out.size();
        // A TypeScript client has none for the entity itself, and says it of the DTOs.
        for (Shared shared : known == 0 ? shared() : new ArrayList<Shared>()) {
            if (shared.type().equals(type) && shared.domains().containsAll(domains)) return 1;
        }
        return 0;
    }

    /** A port is no type, and DeclaredTwice says it. */
    private static boolean isPort(Written w) {
        return w.what.startsWith("port ");
    }

    /** Domains of another module have files of their own. */
    private static String blueprint(Domain domain) {
        return domain.dir.getAbsoluteFile().getParent();
    }

    /** The type a file is named after: a class, or a file of a TypeScript client. */
    private static String nameOf(Written w) {
        String name = w.file.endsWith(".ts") ? w.file.substring(0, w.file.length() - 3) : w.file;
        return name.substring(name.lastIndexOf('.') + 1);
    }
}
