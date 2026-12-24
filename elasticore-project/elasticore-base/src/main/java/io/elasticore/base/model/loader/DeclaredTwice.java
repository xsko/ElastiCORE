package io.elasticore.base.model.loader;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.loader.DslLocations.Domain;
import io.elasticore.base.model.loader.DslLocations.Line;
import io.elasticore.base.model.loader.module.EntityModelLoader;
import io.elasticore.base.util.ConsoleLog;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a domain declares twice. The loader keeps one of the two and drops the other: an entity in two files of the
 * domain, which a merge of two branches leaves without a conflict, and - since YAML takes the last of a key written
 * twice - a second "entity:", a field or a constant in one file. The build passed without a word, and the fields of
 * the one dropped were gone. Each is a DSL warning now, at the one that is not used, with the place of the one that
 * is. What is loaded and generated does not change.
 *
 * Not one: a DTO the DSL declares beside the one an entity is generated with, a field a DTO declares over its
 * &#64;template's, a move of states: whose command commands: gives parameters - and a type name two domains have, which
 * has a warning of its own.
 */
final class DeclaredTwice {

    /** The sections whose entries have a name, and what a warning calls one. */
    private static final Map<String, String> KINDS = new LinkedHashMap<String, String>();

    static {
        KINDS.put(ConstantParam.KEYNAME_ENTITY, "entity");
        KINDS.put(ConstantParam.KEYNAME_DTO, "DTO");
        KINDS.put(ConstantParam.KEYNAME_ENUMERATION, "enum");
        KINDS.put(ConstantParam.KEYNAME_PORT, "port");
        KINDS.put(ConstantParam.KEYNAME_REPOSITORY, "repository");
        KINDS.put(ConstantParam.KEYNAME_METRICS, "metric");
    }

    private static final String MERGE = "write them as one";
    private static final String TAKE_OUT = "rename one, or take it out";
    private static final String ONCE = "write it once";

    /** What this run said: the root env.yml is every domain's. */
    private static final Set<String> SAID = new HashSet<String>();

    private final Domain domain;
    private final ModelLoaderContext context;

    private DeclaredTwice(Domain domain, ModelLoaderContext context) {
        this.domain = domain;
        this.context = context;
    }

    /** A run starts: it says its own. */
    static void forget() {
        SAID.clear();
    }

    /** Says what the files of a loaded domain declare twice. */
    static void check(Domain domain, ModelLoaderContext context) {
        DeclaredTwice twice = new DeclaredTwice(domain, context);
        for (File file : domain.files) twice.sections(file);
        for (String section : KINDS.keySet()) twice.names(section);
        twice.oneClassForTwo();
        twice.oneNameForTwoDomains();
        String at = "[" + domain.name + "] env.yml";
        twice.settings(new File(domain.dir, RootEnv.FILE_NAME), at);
        File root = RootEnv.fileFor(domain.dir);
        if (root != null) twice.settings(root, "env.yml");
    }

    // ---- one mapping with a key twice ----------------------------------------------

    /** "entity:" twice in one file: the entities under the first are not read. */
    private void sections(File file) {
        for (String section : KINDS.keySet()) {
            Line kept = DslLocations.at(DslLocations.lines(file), section);
            if (kept != null) replaced(kept, bracket() + section + ":", "written", ONCE);
        }
    }

    private void settings(File env, String at) {
        Line whole = DslLocations.lines(env);
        for (Map.Entry<String, Line> section : whole.below.entrySet()) {
            if (!"env".equals(section.getKey()) && !"elasticore".equals(section.getKey())) continue;
            replaced(section.getValue(), at + " " + section.getKey(), "written", ONCE);
            keys(section.getValue(), at + " ");
        }
    }

    private void keys(Line line, String path) {
        for (Map.Entry<String, Line> e : line.below.entrySet()) {
            replaced(e.getValue(), path + e.getKey(), "written", ONCE);
            keys(e.getValue(), path + e.getKey() + ".");
        }
    }

    /**
     * The keys written twice under a declaration that is used.
     *
     * @param of    what a warning calls the declaration: Order, enum Status, port Pay
     * @param path  the keys from the declaration to the line, none for the declaration
     */
    private void under(Line line, String of, List<String> path) {
        for (Map.Entry<String, Line> e : line.below.entrySet()) {
            List<String> at = new ArrayList<String>(path);
            at.add(e.getKey());
            String member = member(of, at);
            if (member == null)
                replaced(e.getValue(), bracket() + e.getKey() + ": of " + owner(of, path), "written", ONCE);
            else replaced(e.getValue(), bracket() + member, "declared", TAKE_OUT);
            if (!e.getValue().list) under(e.getValue(), of, at);
            else if (path.isEmpty() && ConstantParam.PROPERTY_METHODS.equals(e.getKey())) methods(e.getValue(), of);
        }
    }

    /** A field, a constant, a command and its parameter, a lifecycle and its move, a method; null for any other key. */
    private static String member(String of, List<String> path) {
        String part = path.get(0);
        String name = path.get(path.size() - 1);
        boolean commands = EntityModelLoader.PROPERTY_COMMANDS.equals(part);
        if (EntityModelLoader.PROPERTY_STATES.equals(part)) {
            return path.size() == 1 ? null : of + " " + String.join(".", path);
        }
        if (commands && path.size() == 3) return of + "." + path.get(1) + "(" + name + ")";
        boolean named = commands
                || ConstantParam.PROPERTY_FIELDS.equals(part)
                || ConstantParam.PROPERTY_ENUM.equals(part)
                || ConstantParam.PROPERTY_METHODS.equals(part);
        return named && path.size() == 2 ? of + "." + name : null;
    }

    private static String owner(String of, List<String> path) {
        return path.size() < 2 ? of : of + "." + path.get(1);
    }

    /** The methods of a repository, a list: two of one id, or two without an id, are one to the loader. */
    private void methods(Line list, String of) {
        Map<String, Line> kept = new HashMap<String, Line>();
        for (Line method : list.below.values()) kept.put(text(method, "id"), method);
        for (Line method : list.below.values()) {
            String id = text(method, "id");
            if (kept.get(id) != method) {
                String what = id == null ? of + " has a method without an id:" : of + "." + id + " is declared";
                String todo = "give each an id: of its own (name: may be the same)";
                say(method, kept.get(id), bracket() + what, used(method, kept.get(id)), todo);
            }
            under(method, id == null ? of + " method without an id:" : of + "." + id, new ArrayList<String>());
        }
    }

    private static String text(Line line, String key) {
        Line value = DslLocations.at(line, key);
        return value == null ? null : value.text;
    }

    private void replaced(Line kept, String what, String verb, String todo) {
        for (Line line = kept.replaced; line != null; line = line.replaced) {
            say(line, kept, what + " is " + verb, used(line, kept), todo);
        }
    }

    // ---- one name twice ------------------------------------------------------------

    /** The names of a section: each declaration the loader does not keep, in whichever file. */
    private void names(String section) {
        for (String name : DslLocations.names(domain, section)) {
            List<Line> all = DslLocations.declarations(domain, section, name);
            Line kept = DslLocations.kept(section, all);
            for (Line line : all) {
                // The methods: an entity gives its repository are said under the entity.
                boolean own = DslLocations.at(DslLocations.lines(line.file), section, name) == line;
                for (Line one = line; one != null; one = own ? one.replaced : null) {
                    if (one == kept || samePlace(one, kept) || saidByTheLoader(section, one, kept)) continue;
                    boolean entities = ConstantParam.KEYNAME_ENTITY.equals(section) && !one.file.equals(kept.file);
                    // The DTOs generated with an entity are the first one's, its relations and page size with them.
                    String used = entities
                            ? "the entity is " + theOther(one, kept) + ", without the fields of this one"
                            : used(one, kept);
                    // A repository has its entity's name: there is no other to give it.
                    String todo = ConstantParam.KEYNAME_REPOSITORY.equals(section) ? MERGE : "rename one, or " + MERGE;
                    say(one, kept, bracket() + KINDS.get(section) + " " + name + " is declared", used, todo);
                }
            }
            if (DslLocations.at(DslLocations.lines(kept.file), section, name) != kept) continue;
            boolean plain = ConstantParam.KEYNAME_ENTITY.equals(section) || ConstantParam.KEYNAME_DTO.equals(section);
            under(kept, plain ? name : KINDS.get(section) + " " + name, new ArrayList<String>());
        }
    }

    /** A metric in two files stops a 2.x build, which fails on it: DomainLevelModelLoader says that one. */
    private static boolean saidByTheLoader(String section, Line line, Line kept) {
        return ConstantParam.KEYNAME_METRICS.equals(section)
                && !BaseFieldType.ruleEngineTypes()
                && !line.file.equals(kept.file);
    }

    /** One file read as two: a model file of the domain that resource: names as well. */
    private static boolean samePlace(Line a, Line b) {
        if (a.number != b.number) return false;
        try {
            return a.file.getCanonicalPath().equals(b.file.getCanonicalPath());
        } catch (IOException e) {
            return a.file.equals(b.file);
        }
    }

    /**
     * An entity and an enum of one name in one package - the enum's is the entity's in the layout of namespace.base -
     * are one source file, and the one written last is left. A TypeScript client keeps every type in one folder.
     */
    private void oneClassForTwo() {
        boolean typescript = Boolean.getBoolean("elasticore.rules.ts");
        Map<String, String> sections = new HashMap<String, String>();
        for (String section : Arrays.asList(
                ConstantParam.KEYNAME_ENTITY,
                ConstantParam.KEYNAME_DTO,
                ConstantParam.KEYNAME_ENUMERATION,
                ConstantParam.KEYNAME_PORT)) {
            boolean client =
                    ConstantParam.KEYNAME_DTO.equals(section) || ConstantParam.KEYNAME_ENUMERATION.equals(section);
            String home = typescript ? (client ? "" : null) : context.getNamespace(section);
            if (home == null) continue;
            for (String name : DslLocations.names(domain, section)) {
                String file = typescript ? name + ".ts" : home + "." + name;
                Line line = DslLocations.kept(section, DslLocations.declarations(domain, section, name));
                if (!DslLocations.isRead(section, line)) continue;
                String first = sections.get(file);
                if (first == null) {
                    sections.put(file, section);
                    continue;
                }
                Line other = DslLocations.kept(first, DslLocations.declarations(domain, first, name));
                store(DslLocations.place(other) + ": " + bracket() + name + " is declared as "
                        + a(KINDS.get(first)) + " here and as " + a(KINDS.get(section)) + " " + where(other, line)
                        + " - both are written as " + file + ", and only one of them is left; rename one");
            }
        }
    }

    /**
     * Two folders of a blueprint with one domainName and a package in common - a folder copied for a new domain: what
     * is named after the domain (ShopMapper), and an entity both declare, is one source file.
     */
    private void oneNameForTwoDomains() {
        for (Domain other : DslLocations.loadedBefore(domain)) {
            Set<String> shared = new HashSet<String>(domain.packages);
            shared.retainAll(other.packages);
            boolean oneFolder = domain.dir
                    .getAbsoluteFile()
                    .getParentFile()
                    .equals(other.dir.getAbsoluteFile().getParentFile());
            if (!oneFolder || shared.isEmpty() || !domain.name.equals(other.name)) continue;
            Line here = nameOf(domain);
            Line there = nameOf(other);
            // A domain without a domainName has its folder's name, so one of the two has the line.
            if (here == null && there == null) continue;
            String second = here == null
                    ? DslLocations.path(domain.dir)
                    : there == null ? DslLocations.path(other.dir) : DslLocations.place(there);
            store(DslLocations.place(here == null ? there : here) + ": " + bracket()
                    + "env.yml config.domainName is the name of two domains, here and in " + second
                    + " - what is named after the domain, and what both declare, is written into one file and left once;"
                    + " give each a name and packages of its own");
        }
    }

    private static Line nameOf(Domain domain) {
        Line whole = DslLocations.lines(new File(domain.dir, RootEnv.FILE_NAME));
        Line name = DslLocations.at(whole, "env", "config", "domainName");
        return name != null ? name : DslLocations.at(whole, "elasticore", "config", "domainName");
    }

    private static String a(String kind) {
        return ("entity".equals(kind) || "enum".equals(kind) ? "an " : "a ") + kind;
    }

    // ---- the warning ---------------------------------------------------------------

    private String bracket() {
        return "[" + domain.name + "] ";
    }

    private static String where(Line from, Line to) {
        return from.file.equals(to.file) ? "on line " + to.number : "in " + DslLocations.place(to);
    }

    private static boolean onOneLine(Line line, Line kept) {
        return line.file.equals(kept.file) && line.number == kept.number;
    }

    private static String theOther(Line line, Line kept) {
        if (line.file.equals(kept.file)) return line.number > kept.number ? "the one there" : "the last";
        String name = kept.file.getName();
        return line.file.getName().equals(name) ? "the other" : "the one in " + name;
    }

    private static String used(Line line, Line kept) {
        return theOther(line, kept) + " is used and " + (onOneLine(line, kept) ? "the one before it" : "this one")
                + " is not" + (line.below.isEmpty() ? "" : ", nor what is under it");
    }

    /** At the one that is not used: "a.yml:12: [shop] enum Status is declared twice, here and in b.yml:30 - ...". */
    private static void say(Line line, Line kept, String what, String used, String todo) {
        store(DslLocations.place(line) + ": " + what + " twice"
                + (onOneLine(line, kept) ? " on this line" : ", here and " + where(line, kept)) + " - " + used + "; "
                + todo);
    }

    /** A DSL warning of the 3.0 code. The 2.x generator fails a build on one, and this DSL built there: only said. */
    private static void store(String text) {
        if (!SAID.add(text)) return;
        if (!BaseFieldType.ruleEngineTypes()) ConsoleLog.printWarn(text);
        else if (!ConsoleLog.storedLogs("DSL_WARN").contains(text)) ConsoleLog.storeLog("DSL_WARN", text);
    }
}
