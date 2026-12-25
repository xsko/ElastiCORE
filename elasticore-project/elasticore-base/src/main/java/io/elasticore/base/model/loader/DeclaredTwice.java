package io.elasticore.base.model.loader;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.loader.DslLocations.Domain;
import io.elasticore.base.model.loader.DslLocations.Line;
import io.elasticore.base.model.loader.module.EntityModelLoader;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.RulesConfig.Language;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a domain declares twice. The loader keeps one of the two and drops the other: an entity in two files of the
 * domain, which a merge of two branches leaves without a conflict, and - since YAML takes the last of a key written
 * twice - a second "entity:", a field or a constant in one file. The build passed without a word, and the fields of
 * the one dropped were gone. Each is a DSL warning now, at the one that is not used, with the place of the one that
 * is. What is loaded and generated does not change.
 *
 * And what is declared once and generated as one all the same: two names of one source file, which Order and order are
 * on Windows and macOS. (Two fields of one getter: OneGetter.)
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

    /** The annotations that give an entity DTOs. */
    private static final String DTOS = "dto|expose|service";

    /** What an entity is generated with: the annotations that ask for it, its package, and the ends of the names. */
    private static final String[][] GENERATED = {
        {DTOS, ConstantParam.KEYNAME_DTO, "DTO", "SrchDTO"},
        {"searchresult", ConstantParam.KEYNAME_DTO, "ResultDTO"},
        {"expose|service", "service", "Service", "CoreService"}
    };

    /** The one model a DTO is made from: @template(Order), @template(shop:Order[note]). */
    private static final Pattern TEMPLATE = Pattern.compile(
            "@template\\s*\\(\\s*(?:[^\\s,:()]+\\s*:)?\\s*([^\\s,:()\\[\\]]+)\\s*(?:\\[[^\\]]*\\]\\s*)?\\)",
            Pattern.CASE_INSENSITIVE);

    /** What this run said: the root env.yml is every domain's. */
    private static final Set<String> SAID = new HashSet<String>();

    private final Domain domain;
    private final ModelLoaderContext context;

    /** The entities a DTO is made from alone, which gives each a key DTO beside it. */
    private final Set<String> keyed = new HashSet<String>();

    private DeclaredTwice(Domain domain, ModelLoaderContext context) {
        this.domain = domain;
        this.context = context;
        Set<String> declared = DslLocations.names(domain, ConstantParam.KEYNAME_DTO);
        for (String name : declared) {
            String meta = meta(kept(ConstantParam.KEYNAME_DTO, name));
            Matcher template = TEMPLATE.matcher(meta);
            if (template.find() && !marked(meta, "searchable")) keyed.add(template.group(1));
        }
        for (String entity : DslLocations.names(domain, ConstantParam.KEYNAME_ENTITY)) {
            if (!declared.contains(entity + "DTO") && marked(meta(kept(ConstantParam.KEYNAME_ENTITY, entity)), DTOS)) {
                keyed.add(entity);
            }
        }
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
        twice.oneFileForTwo();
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

    /** A source file that something of the model is written as. */
    static final class Written {

        /** What declares it: an entity, for the DTOs it is generated with. */
        final Line line;

        /** As a warning names it: "entity Order", "OrderDTO of Order". */
        final String what;

        /** The entity it is generated with; null for what the DSL declares by its name. */
        final String of;

        /** Its class, or the file of a TypeScript client. */
        final String file;

        Written(Line line, String what, String of, String file) {
            this.line = line;
            this.what = what;
            this.of = of;
            this.file = file;
        }
    }

    /**
     * Two things written as one source file, of which the one written last is left: an entity and an enum of one name
     * in one package - the enum's is the entity's in the layout of namespace.base - and names that differ in case only,
     * which are one file on Windows and macOS. Said on any system: a team has more than one.
     */
    private void oneFileForTwo() {
        for (Written w : files()) {
            String key = w.file.toLowerCase(Locale.ROOT);
            Written first = domain.written.get(key);
            if (first != null) {
                oneFile(first, w);
                continue;
            }
            domain.written.put(key, w);
            for (Domain other : besides()) {
                Written there = other.written.get(key);
                // A type name two domains have is OneFile's, after the run; a port is no type.
                boolean said = there != null && there.file.equals(w.file) && !w.what.startsWith("port ");
                if (there != null && !said) oneFile(w, there);
            }
        }
    }

    private void oneFile(Written one, Written other) {
        boolean alike = one.file.equals(other.file);
        // The DTOs of two entities that differ in case only: said of the entities, where those are files.
        boolean entities = one.of != null && !one.of.equals(other.of) && one.of.equalsIgnoreCase(other.of);
        if (entities && !writes(Language.TYPESCRIPT)) return;
        store(DslLocations.place(one.line) + ": " + bracket() + one.what + " here and " + other.what + " "
                + where(one.line, other.line)
                + (alike ? " are" : " differ in case only: on Windows and macOS they are")
                + " written as one file, " + one.file + ", and only one of them is left; rename one");
    }

    /** The entities, DTOs, enums and ports, then what is generated for them under a name of its own. */
    private List<Written> files() {
        List<Written> out = new ArrayList<Written>();
        for (String section : Arrays.asList(
                ConstantParam.KEYNAME_ENTITY,
                ConstantParam.KEYNAME_DTO,
                ConstantParam.KEYNAME_ENUMERATION,
                ConstantParam.KEYNAME_PORT)) {
            for (String name : DslLocations.names(domain, section)) {
                Line line = kept(section, name);
                if (!DslLocations.isRead(section, line)) continue;
                file(out, section, name, line, KINDS.get(section) + " " + name, null);
            }
        }
        Set<String> declared = DslLocations.names(domain, ConstantParam.KEYNAME_DTO);
        for (String entity : DslLocations.names(domain, ConstantParam.KEYNAME_ENTITY)) {
            Line line = kept(ConstantParam.KEYNAME_ENTITY, entity);
            String meta = meta(line);
            for (String[] with : GENERATED) {
                if (!marked(meta, with[0])) continue;
                for (String end : Arrays.asList(with).subList(2, with.length)) {
                    // A DTO the DSL declares takes the place of the one of that name.
                    if (declared.contains(entity + end)) continue;
                    file(out, with[1], entity + end, line, entity + end + " of " + entity, entity);
                }
            }
            if (keyed.contains(entity)) {
                String key = entity + "KeyDTO";
                file(out, ConstantParam.KEYNAME_DTO, key, line, key + " of " + entity, entity);
            }
            Line commands = DslLocations.at(line, EntityModelLoader.PROPERTY_COMMANDS);
            if (commands == null) continue;
            for (Map.Entry<String, Line> c : commands.below.entrySet()) {
                if (c.getKey().isEmpty() || c.getValue().below.isEmpty()) continue;
                String dto = EntityModelLoader.commandDtoName(entity, c.getKey());
                if (declared.contains(dto)) continue;
                String what = dto + " of " + entity + "." + c.getKey();
                file(out, ConstantParam.KEYNAME_DTO, dto, c.getValue(), what, entity);
            }
        }
        return out;
    }

    private Line kept(String section, String name) {
        return DslLocations.kept(section, DslLocations.declarations(domain, section, name));
    }

    private static String meta(Line declaration) {
        return String.valueOf(text(declaration, ConstantParam.PROPERTY_META));
    }

    /** Whether a meta line has one of these annotations. */
    private static boolean marked(String meta, String words) {
        return Pattern.compile("@(?:" + words + ")(?!\\w)", Pattern.CASE_INSENSITIVE)
                .matcher(meta)
                .find();
    }

    /** A TypeScript client keeps every type in one folder, and has no file for an entity or a port. */
    private void file(List<Written> out, String section, String name, Line line, String what, String of) {
        String home = context.getNamespace(section);
        String file = home == null ? null : home + "." + name;
        if (writes(Language.TYPESCRIPT)) {
            boolean client =
                    ConstantParam.KEYNAME_DTO.equals(section) || ConstantParam.KEYNAME_ENUMERATION.equals(section);
            file = client ? name + ".ts" : null;
        }
        if (file != null) out.add(new Written(line, what, of, file));
    }

    /** Whether this run writes code in this language. */
    private static boolean writes(Language language) {
        return Boolean.getBoolean(RulesConfig.languageSwitch(language)) || RulesConfig.declaredLanguage() == language;
    }

    /** The domains loaded before this one from the same blueprint: another module's are files of its own. */
    private List<Domain> besides() {
        List<Domain> out = new ArrayList<Domain>();
        File blueprint = domain.dir.getAbsoluteFile().getParentFile();
        for (Domain other : DslLocations.loadedBefore(domain)) {
            if (blueprint.equals(other.dir.getAbsoluteFile().getParentFile())) out.add(other);
        }
        return out;
    }

    /**
     * Two folders of a blueprint with one domainName and a package in common - a folder copied for a new domain: what
     * is named after the domain (ShopMapper), and an entity both declare, is one source file.
     */
    private void oneNameForTwoDomains() {
        for (Domain other : besides()) {
            Set<String> shared = new HashSet<String>(domain.packages);
            shared.retainAll(other.packages);
            if (shared.isEmpty() || !domain.name.equals(other.name)) continue;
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

    // ---- the warning ---------------------------------------------------------------

    private String bracket() {
        return "[" + domain.name + "] ";
    }

    static String where(Line from, Line to) {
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
    static void store(String text) {
        if (!SAID.add(text)) return;
        if (!BaseFieldType.ruleEngineTypes()) ConsoleLog.printWarn(text);
        else if (!ConsoleLog.storedLogs("DSL_WARN").contains(text)) ConsoleLog.storeLog("DSL_WARN", text);
    }
}
