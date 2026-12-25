package io.elasticore.base.model.loader;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.RemovedDeclaration;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.loader.module.EntityModelLoader;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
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
 * Where a DSL warning points: the blueprint file and the line, put in front of its text (issue 527) -
 * "src/main/resources/blueprint/shop/model.yml:12: [shop] Order.status: ...".
 *
 * A warning names what it is about: the domain, the entity and the field. A run knows the files each domain
 * was loaded from, so the line is looked up from the text, here, where the warning is stored - not passed on
 * by each of the rules that say one. The files are read a second time for it, for their lines, and for what they
 * declare twice (DeclaredTwice); what is loaded does not change.
 *
 * A wrong line is worse than none. A name two declarations have, or a line without the annotation the warning
 * quotes, is not certain, and the warning is then said without a location.
 *
 * On during a run of a generator only (start to stop): a model an application loads (DslLoader) leaves nothing here.
 */
public final class DslLocations {

    /** One key of a YAML file: its line, its value when it is a text, and the keys below it. */
    static final class Line {
        final File file;
        final int number;
        String text;
        final Map<String, Line> below = new LinkedHashMap<String, Line>();

        /** Whether the keys below are the places in a list. */
        boolean list;

        /** The same key written before in the same mapping, which YAML drops for this one; null when there is none. */
        Line replaced;

        Line(File file, int number) {
            this.file = file;
            this.number = number;
        }

        boolean hasValue() {
            return text != null || !below.isEmpty();
        }
    }

    /**
     * A loaded domain: its name, its folder, and its model files in the order the loader read them - one of resource:
     * twice, first and again in its place in the folder (_resource/), which decides what is kept of a name.
     */
    static final class Domain {
        final String name;
        final File dir;
        final List<File> files = new ArrayList<File>();

        /** The packages it is generated into. */
        final Set<String> packages = new HashSet<String>();

        /** The source files of its types and ports, by their names in lower case. */
        final Map<String, DeclaredTwice.Written> written = new LinkedHashMap<String, DeclaredTwice.Written>();

        Domain(String name, File dir) {
            this.name = name;
            this.dir = dir;
        }
    }

    /** The annotation a warning quotes right after what it is about: "Order.name @search(likee) is not ...". */
    private static final class Quoted {
        private final Pattern written;
        private final String arguments;

        Quoted(String word, String arguments) {
            this.written = Pattern.compile("@(?:" + sameAs(word) + ")(?![\\w:.])", Pattern.CASE_INSENSITIVE);
            String plain = arguments == null ? "" : plain(arguments);
            // "words: ..." stands for what is written there.
            this.arguments = plain.endsWith("...") ? plain.substring(0, plain.length() - 3) : plain;
        }

        /** 2: on the line with these arguments, 1: on the line, 0: not there. */
        int on(Line line) {
            if (line.text == null) return 0;
            Matcher m = written.matcher(line.text);
            int found = 0;
            while (m.find()) {
                found = 1;
                if (!arguments.isEmpty() && plain(line.text.substring(m.end())).startsWith("(" + arguments)) return 2;
            }
            return found;
        }

        private static String plain(String text) {
            return text.replaceAll("[\\s\"']", "");
        }

        /** The names one annotation goes by, as a pattern: a warning says @search, the line may say @s. */
        private static String sameAs(String word) {
            String w = word.toLowerCase(Locale.ROOT);
            for (String[] names : ALIASES) if (Arrays.asList(names).contains(w)) return String.join("|", names);
            return Pattern.quote(w);
        }
    }

    private static final String[][] ALIASES = {
        EntityAnnotation.SEARCH,
        EntityAnnotation.REFERENCE,
        EntityAnnotation.FK,
        EntityAnnotation.LENGTH,
        EntityAnnotation.COLUMN_NAME,
        {"default", "def"}
    };

    /** A declared name, in any script Java takes one in: Order. One ends where the next character is no part of it. */
    private static final String NAME = "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*";

    private static final String PATH = NAME + "(?:\\." + NAME + ")*";

    /** The name of an annotation, which the loader reads in these letters only. */
    private static final String WORD = "[A-Za-z_$][\\w$]*";

    /** A location in front of a text, as located() writes it. */
    private static final Pattern LOCATED = Pattern.compile("((?:[A-Za-z]:)?[^:\\[\\]]+\\.ya?ml):(\\d+): ");

    /** Who says it, then the domain: "[shop] ", "[elcore3] context: [shop] ". */
    private static final Pattern HEAD =
            Pattern.compile("(?:\\[(?:elcore3|ossie|ddd)\\] )?(?:(?:context|ddl): )?(?:\\[([^\\]]+)\\] )?");

    /** What a warning is about: Order, Order.status, shop.Order.status, Order.@event. */
    private static final Pattern SUBJECT = Pattern.compile("(?:port )?(" + PATH + ")(?=[:\\s(]|\\.@|$)");

    /** An annotation and its arguments - not one written in full, which is code (@io.acme.Mask), not a word of the DSL. */
    private static final Pattern ANNOTATION =
            Pattern.compile("@(" + WORD + "(?::" + WORD + ")?)(?!\\w|[:.]\\w)(?:\\(([^)]*)\\))?");

    private static final Pattern QUOTED = Pattern.compile("(?:: | |\\.)" + ANNOTATION.pattern());
    private static final Pattern STATES =
            Pattern.compile(" ?states(?:(?:\\.| names )(" + NAME + ")(?:\\.(" + NAME + "))?)?");
    private static final Pattern DTO_FIELD = Pattern.compile(" DTO field (" + NAME + ") is left out(?=: @)");
    private static final Pattern PARAMETER = Pattern.compile("\\(([^)]*)\\)");
    private static final Pattern METRIC = Pattern.compile("(?:metric (\\S+?):? |metrics: )");
    private static final Pattern REMOVED = Pattern.compile(
            "(" + RemovedDeclaration.DOMAIN_SERVICE + "|" + RemovedDeclaration.PROCESS_MANAGER + ")(?: (\\S+) |: )");
    private static final Pattern ENUM = Pattern.compile(
            "enum (" + NAME + ")(?:\\.(" + NAME + "))?(?:: column '(" + NAME + ")'(?: of (" + NAME + ") )?)?");
    private static final Pattern REPOSITORY =
            Pattern.compile("(?:\\[repository\\] |(?:(\\S+) )?repository )(" + NAME + ")(?:\\.(" + NAME + "))?");

    /** A name the sentence comes to later: the type two domains have, the entity a search or its order is of. */
    private static final Pattern LATER = Pattern.compile(
            "(?:duplicate type '|the search of |@(sort)\\(.*?\\) of )(" + NAME + ")(?:' is defined| answers| orders)");

    /** The field a count is on, when the rows it counts come first and it is the only one. */
    private static final Pattern COUNTED = Pattern.compile("@count of " + NAME + " rows \\((" + PATH + ")\\)");

    /** A setting of env.yml: "testCode: ", "env.yml config.schemaInfo 'x'", "namespace.processManager (". */
    private static final Pattern SETTING =
            Pattern.compile("(?:env\\.yml )?(?:config: )?(?:config\\.)?(" + PATH + ")(?=[:=\\s(])");

    /** What a declaration takes its fields from: @template(Order[note], shop:Item), @searchable(entity=Order). */
    private static final Pattern MADE_FROM =
            Pattern.compile("@(?:template|searchable|searchresult|extend)\\s*\\(([^)]*)\\)", Pattern.CASE_INSENSITIVE);

    /** The ends of the names of the DTOs an entity is generated with: OrderSrchDTO. */
    private static final String[] GENERATED = {"SrchDTO", "ResultDTO", "DTO"};

    private static final YAMLFactory YAML = new YAMLFactory();

    /** The project the paths are relative to; null outside a run, when nothing is located. */
    private static File project;

    private static final Map<File, Domain> DOMAINS = new LinkedHashMap<File, Domain>();
    private static final Map<File, Line> LINES = new HashMap<File, Line>();

    /** The file whose entries the loader is reading: what it says then is about that file. */
    private static File reading;

    private DslLocations() {}

    /** A run of a generator starts: its warnings are located, relative to the project's folder. */
    public static synchronized void start(String projectPath) {
        stop();
        DeclaredTwice.forget();
        project = new File(projectPath);
    }

    /** The run is over. */
    public static synchronized void stop() {
        project = null;
        reading = null;
        DOMAINS.clear();
        LINES.clear();
    }

    /** Whether a generator runs, rather than an application that loads a model. */
    static synchronized boolean running() {
        return project != null;
    }

    /** The files a domain is made from, in the order they were read; what they declare twice is said here. */
    public static synchronized void loaded(ModelLoaderContext context, List<FileSource> sources) {
        if (project == null) return;
        Domain d = new Domain(context.getDomainId(), new File(context.getBaseFilePath()));
        for (FileSource s : sources) if (s.getInfoMap() != null) d.files.add(new File(s.getFilepath()));
        if (context.getNsMap() != null) d.packages.addAll(context.getNsMap().values());
        d.packages.remove(null);
        DOMAINS.put(d.dir, d);
        try {
            DeclaredTwice.check(d, context);
        } catch (RuntimeException e) {
            // A help, as a location is: what it cannot read never fails a build.
            LINES.clear();
        }
    }

    /** The domains of the run, in the order they are loaded. */
    static synchronized List<Domain> all() {
        return new ArrayList<Domain>(DOMAINS.values());
    }

    /** The other domains loaded so far. */
    static List<Domain> loadedBefore(Domain domain) {
        List<Domain> out = new ArrayList<Domain>(DOMAINS.values());
        out.remove(domain);
        return out;
    }

    /** The loader reads the entries of this file next, or - null - of none any more. */
    public static synchronized void reading(String file) {
        reading = project == null || file == null ? null : new File(file);
    }

    /** The text with "file:line: " in front when it points at one line that is certain; else the text as it is. */
    public static synchronized String located(String text) {
        if (text == null || DOMAINS.isEmpty() || LOCATED.matcher(text).lookingAt()) return text;
        Line line;
        try {
            line = find(text);
        } catch (RuntimeException e) {
            // The location is a help: what it cannot read never fails a build.
            line = null;
        }
        return line == null ? text : place(line) + ": " + text;
    }

    /** A line of a file as a warning names it, "file:line" - "file" alone where the line is not known (0). */
    public static synchronized String place(File file, int line) {
        return path(file) + (line > 0 ? ":" + line : "");
    }

    /** The place of the last of these keys the file has, each below the one before: entity, Order, fields, status. */
    public static synchronized String place(File file, String... keys) {
        Line line = lines(file);
        for (String key : keys) {
            Line below = line.below.get(key);
            if (below == null) break;
            line = below;
        }
        return place(file, line.number);
    }

    /** The text the file has after the last of these keys, as it is written (01, not the number 1), or null. */
    public static synchronized String textAt(File file, String... keys) {
        Line line = at(lines(file), keys);
        return line == null ? null : line.text;
    }

    /** A text without the location in front of it. */
    public static String textOf(String text) {
        Matcher m = LOCATED.matcher(text);
        return m.lookingAt() ? text.substring(m.end()) : text;
    }

    /** The file of the location in front of a text, or null. */
    public static String fileOf(String text) {
        Matcher m = LOCATED.matcher(text);
        return m.lookingAt() ? m.group(1) : null;
    }

    /**
     * A domain name that modules of the run share: the domains of a run are known by their names, so what is generated
     * for one module is made from the model of the other. A warning for each but the last, which is the one used, with
     * both places.
     */
    public static synchronized List<String> oneNameInTwoModules() {
        Map<String, Domain> last = new HashMap<String, Domain>();
        for (Domain d : DOMAINS.values()) last.put(d.name, d);
        List<String> out = new ArrayList<String>();
        for (Domain d : DOMAINS.values()) {
            Domain used = last.get(d.name);
            File blueprint = d.dir.getAbsoluteFile().getParentFile();
            if (blueprint.equals(used.dir.getAbsoluteFile().getParentFile())) continue;
            out.add(nameOf(d) + ": [" + d.name + "] env.yml config.domainName is the name of two domains, here and in "
                    + nameOf(used) + " - modules generated together are one project, and the DTOs, the search and the"
                    + " mapper of this one are made from the model of the other; give each a name of its own, or"
                    + " generate with one of the two modules at a time");
        }
        return out;
    }

    /** Where a domain is given its name; the first line of its env.yml when it has its folder's. */
    private static String nameOf(Domain d) {
        File env = new File(d.dir, RootEnv.FILE_NAME);
        Line name = at(lines(env), "env", "config", "domainName");
        if (name == null) name = at(lines(env), "elasticore", "config", "domainName");
        return path(env) + ":" + (name == null ? 1 : name.number);
    }

    /** The line of the location in front of a text; 0 without one. */
    public static int lineOf(String text) {
        Matcher m = LOCATED.matcher(text);
        return m.lookingAt() ? Integer.parseInt(m.group(2)) : 0;
    }

    /** The location of a line, as located() writes it. */
    static String place(Line line) {
        return path(line.file) + ":" + line.number;
    }

    /** As the build names a file: relative to the project - a module's folder first - or whole outside it or a run. */
    static String path(File file) {
        String path = file.getAbsolutePath().replace('\\', '/');
        if (project == null) return path;
        String root = project.getAbsolutePath().replace('\\', '/');
        if (path.startsWith(root + "/")) return path.substring(root.length() + 1);
        try {
            // One folder given in two ways: through a link, by a short name on Windows.
            String real = file.getCanonicalPath().replace('\\', '/');
            String realRoot = project.getCanonicalPath().replace('\\', '/');
            return real.startsWith(realRoot + "/") ? real.substring(realRoot.length() + 1) : path;
        } catch (IOException e) {
            return path;
        }
    }

    // ---- what a text is about ------------------------------------------------------

    private static Line find(String message) {
        Collection<Domain> all = DOMAINS.values();
        if (message.startsWith("[repository] ")) return repository(all, opening(REPOSITORY, message));
        Matcher head = HEAD.matcher(message);
        String bracket = head.lookingAt() ? head.group(1) : null;
        String text = message.substring(head.end());
        Collection<Domain> in = bracket == null ? all : domains(bracket);

        Matcher later = opening(LATER, text);
        if (later != null) {
            return subject(in, later.group(2) + (later.group(1) == null ? "" : " @" + later.group(1)), false);
        }
        Matcher counted = opening(COUNTED, text);
        if (counted != null) return subject(in, counted.group(1) + ": @count", false);
        if (text.startsWith("@")) return bracket == null ? writtenThere(text) : metaLineOf(bracket, text);
        // The entity stands where a domain does: "[Order] states.status.ship: ...", "[Order] Order.phone: ...".
        if (bracket != null && text.startsWith("states.")) return states(all, bracket, text);
        if (bracket != null && in.isEmpty()) {
            if (!text.startsWith(bracket + ".")) return null;
            in = all;
        }
        Matcher metric = opening(METRIC, text);
        if (metric != null) return only(declared(in, ConstantParam.KEYNAME_METRICS, metric.group(1)));
        Matcher removed = opening(REMOVED, text);
        if (removed != null) return only(declared(in, removed.group(1), removed.group(2)));
        Matcher enumeration = opening(ENUM, text);
        if (enumeration != null) return enumeration(in, enumeration);
        Matcher repository = opening(REPOSITORY, text);
        if (repository != null) return repository(in, repository);
        Line line = subject(in, text, bracket == null && reading != null);
        return line == null && bracket != null ? setting(in, text) : line;
    }

    /** The match at the start of the text, or null. */
    private static Matcher opening(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.lookingAt() ? m : null;
    }

    /** The domains of this name: as declared, as the folder, or as classes are named after it (my-shop, MyShop). */
    private static Collection<Domain> domains(String name) {
        List<Domain> out = new ArrayList<Domain>();
        for (Domain d : DOMAINS.values()) {
            if (plainName(d.name).equals(plainName(name))
                    || plainName(d.dir.getName()).equals(plainName(name))) out.add(d);
        }
        return out;
    }

    private static String plainName(String name) {
        return String.valueOf(name).replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(Locale.ROOT);
    }

    /** "@label(english=...): ..." of the loader, which names no field: the one line of the file it is written on. */
    private static Line writtenThere(String text) {
        Matcher quoted = ANNOTATION.matcher(text);
        if (reading == null || !quoted.lookingAt()) return null;
        List<Line> holding = new ArrayList<Line>();
        Deque<Line> todo = new ArrayDeque<Line>(lines(reading).below.values());
        while (!todo.isEmpty()) {
            Line line = todo.poll();
            if (line.text != null && line.text.contains(quoted.group())) holding.add(line);
            todo.addAll(line.below.values());
        }
        return only(holding);
    }

    /** "[Order] @expose(size=1): ...": the meta line of that entity or DTO, when the annotation is on it. */
    private static Line metaLineOf(String name, String text) {
        Line meta = at(only(models(DOMAINS.values(), name)), ConstantParam.PROPERTY_META);
        Matcher quoted = ANNOTATION.matcher(text);
        if (meta == null || !quoted.lookingAt()) return null;
        return new Quoted(quoted.group(1), quoted.group(2)).on(meta) > 0 ? meta : null;
    }

    /** "states.status.ship: ...", "states names status, which ...": the lifecycle's line, or the move's. */
    private static Line states(Collection<Domain> in, String entity, String text) {
        Matcher m = STATES.matcher(text);
        if (!m.lookingAt()) return null;
        Line of = only(declared(in, ConstantParam.KEYNAME_ENTITY, entity));
        Line states = at(of, EntityModelLoader.PROPERTY_STATES);
        if (m.group(1) == null) return states;
        Line field = at(states, m.group(1));
        return m.group(2) == null ? field : at(field, m.group(2));
    }

    private static Line enumeration(Collection<Domain> in, Matcher m) {
        Line of = only(declared(in, ConstantParam.KEYNAME_ENUMERATION, m.group(1)));
        String constant = m.group(2) != null ? m.group(2) : m.group(4);
        if (constant != null) return at(of, ConstantParam.PROPERTY_ENUM, constant);
        return m.group(3) != null ? at(of, ConstantParam.PROPERTY_FIELDS, m.group(3)) : of;
    }

    /** "repository Order.findByName: ...": the method in the list of that repository, or the repository. */
    private static Line repository(Collection<Domain> in, Matcher m) {
        if (m == null) return null;
        Collection<Domain> of = m.group(1) == null ? in : domains(m.group(1));
        Line repository = only(declared(of, ConstantParam.KEYNAME_REPOSITORY, m.group(2)));
        if (m.group(3) == null) return repository;
        List<Line> found = new ArrayList<Line>();
        for (Line method : below(at(repository, ConstantParam.PROPERTY_METHODS))) {
            Line name = at(method, "name") != null ? at(method, "name") : at(method, "id");
            if (name != null && m.group(3).equals(name.text)) found.add(method);
        }
        return only(found);
    }

    /** A setting of the domain's env.yml, or of the root env.yml it takes the setting from. */
    private static Line setting(Collection<Domain> in, String text) {
        Matcher m = SETTING.matcher(text);
        if (in.size() != 1 || !m.lookingAt()) return null;
        File dir = in.iterator().next().dir;
        String[] key = m.group(1).split("\\.");
        for (File env : new File[] {new File(dir, RootEnv.FILE_NAME), RootEnv.fileFor(dir)}) {
            if (env == null) continue;
            Line section = at(lines(env), "env");
            if (section == null || !section.hasValue()) section = at(lines(env), "elasticore");
            for (Line from : new Line[] {at(section, "config"), section}) {
                Line line = at(from, key);
                if (line != null && line.hasValue()) return line;
            }
        }
        return null;
    }

    /** "Order.status: ...", "Order @access: ...", "shop.Order.status: ..." - an entity, DTO, enum or port. */
    private static Line subject(Collection<Domain> in, String text, boolean parameters) {
        Matcher m = SUBJECT.matcher(text);
        if (!m.lookingAt()) return null;
        List<String> path = Arrays.asList(m.group(1).split("\\."));
        String rest = text.substring(m.end());
        if (rest.startsWith(": env.yml ") || rest.startsWith(": config: ")) return setting(in, rest.substring(2));
        Line line = subject(in, path, rest, parameters);
        if (line != null || path.size() == 1) return line;
        return subject(domains(path.get(0)), path.subList(1, path.size()), rest, parameters);
    }

    /** The first name is the declaration's; the next, when there is one, its field's or command's. */
    private static Line subject(Collection<Domain> in, List<String> path, String rest, boolean parameters) {
        String name = path.get(0);
        String member = path.size() > 1 ? path.get(1) : null;
        if (member == null && rest.startsWith(" states")) return states(in, name, rest);
        Matcher more = opening(member == null ? DTO_FIELD : PARAMETER, rest);
        String after = more == null ? rest : rest.substring(more.end());
        String parameter = member == null || more == null ? null : more.group(1);
        if (member == null && more != null) member = more.group(1);
        Matcher q = opening(QUOTED, after);
        Quoted quoted = q == null ? null : new Quoted(q.group(1), q.group(2));

        List<Line> own = models(in, name);
        Line command = own.isEmpty() ? commandOf(in, name) : null;
        if (command != null) return member == null ? command : at(command, member);
        if (member == null) {
            if (!rest.startsWith(" meta:")) {
                return declaration(own.isEmpty() ? generatedFrom(in, name) : own, quoted, after);
            }
            List<Line> metas = new ArrayList<Line>();
            for (Line o : own)
                if (at(o, ConstantParam.PROPERTY_META) != null) metas.add(at(o, ConstantParam.PROPERTY_META));
            return certain(metas, Collections.<Line>emptyList(), quoted);
        }
        // What a command's parameter is written with is on the parameter's line, not on the command's.
        Line line = certain(
                members(own, member, parameters),
                members(shownBy(in, name, own), member, false),
                parameter == null ? quoted : null);
        Line of = parameter == null ? null : at(line, parameter);
        return of != null ? of : line;
    }

    /**
     * What a warning about a whole declaration points at: the line with the annotation it quotes - the meta line or
     * the one field that has it - or the meta line when that has the first annotation it names, else the name's line.
     */
    private static Line declaration(List<Line> own, Quoted quoted, String rest) {
        Line line = only(own);
        Line meta = at(line, ConstantParam.PROPERTY_META);
        if (quoted != null) {
            if (meta != null && quoted.on(meta) > 0) return meta;
            List<Line> with = new ArrayList<Line>();
            for (Line f : below(at(line, ConstantParam.PROPERTY_FIELDS))) if (quoted.on(f) > 0) with.add(f);
            return with.size() == 1 ? with.get(0) : line;
        }
        Matcher first = ANNOTATION.matcher(rest);
        return meta != null && first.find() && new Quoted(first.group(1), null).on(meta) > 0 ? meta : line;
    }

    /** The one line of those with the quoted annotation - with its arguments before without - the closest first. */
    private static Line certain(List<Line> closest, List<Line> others, Quoted quoted) {
        for (int need : quoted == null ? new int[] {0} : new int[] {2, 1}) {
            for (List<Line> lines : Arrays.asList(closest, others)) {
                List<Line> found = new ArrayList<Line>();
                for (Line line : lines) if (quoted == null || quoted.on(line) == need) found.add(line);
                if (!found.isEmpty()) return only(found);
            }
        }
        return null;
    }

    /**
     * The lines of a name in these declarations: a field, a command, a constant, a port's method - or a move of a
     * lifecycle, which declares a command commands: leaves out.
     *
     * @param parameters the commands' parameters too: the loader names one as a field of its entity
     */
    private static List<Line> members(List<Line> declarations, String name, boolean parameters) {
        List<Line> out = new ArrayList<Line>();
        for (Line d : declarations) {
            List<Line> found = new ArrayList<Line>();
            for (String key : new String[] {
                ConstantParam.PROPERTY_FIELDS,
                EntityModelLoader.PROPERTY_COMMANDS,
                ConstantParam.PROPERTY_ENUM,
                ConstantParam.PROPERTY_METHODS
            }) {
                found.add(at(d, key, name));
            }
            if (parameters) {
                for (Line command : below(at(d, EntityModelLoader.PROPERTY_COMMANDS))) found.add(at(command, name));
            }
            found.removeAll(Collections.singleton(null));
            if (found.isEmpty()) {
                for (Line states : below(at(d, EntityModelLoader.PROPERTY_STATES))) found.add(at(states, name));
                found.removeAll(Collections.singleton(null));
            }
            out.addAll(found);
        }
        return out;
    }

    /** The command a DTO of parameters is generated from (OrderShipCommand), or null. */
    private static Line commandOf(Collection<Domain> in, String dto) {
        List<Line> found = new ArrayList<Line>();
        for (Map.Entry<String, Line> entity : declared(in, ConstantParam.KEYNAME_ENTITY)) {
            Line commands = at(entity.getValue(), EntityModelLoader.PROPERTY_COMMANDS);
            if (commands == null) continue;
            for (Map.Entry<String, Line> c : commands.below.entrySet()) {
                if (!c.getKey().isEmpty()
                        && EntityModelLoader.commandDtoName(entity.getKey(), c.getKey())
                                .equals(dto)) {
                    found.add(c.getValue());
                }
            }
        }
        return only(found);
    }

    /** The entity a DTO no file declares is generated from: Order for OrderSrchDTO. */
    private static List<Line> generatedFrom(Collection<Domain> in, String dto) {
        for (String end : GENERATED) {
            if (!dto.endsWith(end)) continue;
            return declared(in, ConstantParam.KEYNAME_ENTITY, dto.substring(0, dto.length() - end.length()));
        }
        return Collections.emptyList();
    }

    /** The other declarations whose fields a warning may name as this one's: its DTOs, its models, its parents. */
    private static List<Line> shownBy(Collection<Domain> in, String name, List<Line> own) {
        Set<Line> out = new LinkedHashSet<Line>();
        if (own.isEmpty()) out.addAll(generatedFrom(in, name));
        for (Map.Entry<String, Line> dto : declared(in, ConstantParam.KEYNAME_DTO)) {
            if (madeFrom(dto.getValue()).contains(name)) out.add(dto.getValue());
        }
        Deque<Line> todo = new ArrayDeque<Line>(own);
        todo.addAll(out);
        Set<String> seen = new HashSet<String>(Collections.singleton(name));
        while (!todo.isEmpty()) {
            for (String of : madeFrom(todo.poll())) {
                if (!seen.add(of)) continue;
                List<Line> found = models(in, of);
                if (found.isEmpty()) found = models(DOMAINS.values(), of);
                out.addAll(found);
                todo.addAll(found);
            }
        }
        out.removeAll(own);
        return new ArrayList<Line>(out);
    }

    /** The names a declaration takes its fields from, without the domain and the fields they list. */
    private static List<String> madeFrom(Line declaration) {
        Line meta = at(declaration, ConstantParam.PROPERTY_META);
        List<String> out = new ArrayList<String>();
        if (meta == null || meta.text == null) return out;
        Matcher m = MADE_FROM.matcher(meta.text);
        while (m.find()) {
            for (String part : m.group(1).replaceAll("\\[[^\\]]*\\]", "").split(",", -1)) {
                String of = part.replaceFirst("^\\s*entity\\s*=", "");
                out.add(of.substring(of.indexOf(':') + 1).trim());
            }
        }
        return out;
    }

    // ---- the declarations ----------------------------------------------------------

    /** The entities, DTOs and enums of this name; a port when there is none. */
    private static List<Line> models(Collection<Domain> in, String name) {
        List<Line> out = new ArrayList<Line>(declared(in, ConstantParam.KEYNAME_ENTITY, name));
        out.addAll(declared(in, ConstantParam.KEYNAME_DTO, name));
        out.addAll(declared(in, ConstantParam.KEYNAME_ENUMERATION, name));
        return out.isEmpty() ? declared(in, ConstantParam.KEYNAME_PORT, name) : out;
    }

    /** The entity, DTO or enum of a name in a domain, or the command a DTO of that name is of; null unless certain. */
    static synchronized Line declaration(String domain, String type) {
        List<Line> own = models(domains(domain), type);
        return own.isEmpty() ? commandOf(domains(domain), type) : only(own);
    }

    /** The line of a field a class has: of the declaration itself, or of what it is made from; null unless certain. */
    static synchronized Line field(String domain, String type, String name) {
        Line own = at(declaration(domain, type), ConstantParam.PROPERTY_FIELDS, name);
        return own != null ? own : subject(domains(domain), Arrays.asList(type, name), "", false);
    }

    /** Where a field is written, file and line; null unless certain. */
    public static synchronized String fieldPlace(String domain, String type, String name) {
        Line line = field(domain, type, name);
        return line == null ? null : place(line);
    }

    /** The declarations of a name in a section, one a domain; with no name the section's own line. */
    private static List<Line> declared(Collection<Domain> in, String section, String name) {
        List<Line> out = new ArrayList<Line>();
        for (Domain d : in) {
            Line kept = kept(section, declarations(d, section, name));
            if (kept != null) out.add(kept);
        }
        return out;
    }

    /** Every name a section declares, with the declaration the loader keeps. */
    private static List<Map.Entry<String, Line>> declared(Collection<Domain> in, String section) {
        List<Map.Entry<String, Line>> out = new ArrayList<Map.Entry<String, Line>>();
        for (Domain d : in) {
            Map<String, Line> kept = new LinkedHashMap<String, Line>();
            for (String name : names(d, section)) {
                Line line = kept(section, declarations(d, section, name));
                if (line != null) kept.put(name, line);
            }
            out.addAll(kept.entrySet());
        }
        return out;
    }

    /** The names a section of a domain's files declares. */
    static Set<String> names(Domain domain, String section) {
        Set<String> out = new LinkedHashSet<String>();
        for (File f : domain.files) {
            Line all = at(lines(f), section);
            if (all != null) out.addAll(all.below.keySet());
        }
        return out;
    }

    /**
     * The declarations of a name in a section, one a file, in the order they are read - of the file being read alone
     * while one is. The methods: list of an entity or a DTO declares the repository of that name as repository: does.
     */
    static List<Line> declarations(Domain domain, String section, String name) {
        List<Line> out = new ArrayList<Line>();
        for (File f : domain.files) {
            if (reading != null && !f.equals(reading)) continue;
            Line line = name == null ? at(lines(f), section) : at(lines(f), section, name);
            if (line != null) out.add(line);
            if (name == null || !ConstantParam.KEYNAME_REPOSITORY.equals(section)) continue;
            for (String other : new String[] {ConstantParam.KEYNAME_ENTITY, ConstantParam.KEYNAME_DTO}) {
                Line holder = at(lines(f), other, name);
                if (isRead(section, holder)) out.add(holder);
            }
        }
        return out;
    }

    /**
     * The one of several declarations of a name the loader keeps: the first DTO and metric, the last of the others,
     * of those it reads at all.
     */
    static Line kept(String section, List<Line> declarations) {
        boolean first = ConstantParam.KEYNAME_DTO.equals(section) || ConstantParam.KEYNAME_METRICS.equals(section);
        Line kept = null;
        for (Line line : declarations) if (isRead(section, line) && (kept == null || !first)) kept = line;
        return kept != null || declarations.isEmpty() ? kept : declarations.get(declarations.size() - 1);
    }

    /** Whether the loader makes something of a declaration: not of a port without methods:, nor an enum of nothing. */
    static boolean isRead(String section, Line line) {
        if (line == null) return false;
        Line methods = at(line, ConstantParam.PROPERTY_METHODS);
        if (ConstantParam.KEYNAME_PORT.equals(section)) return methods != null && methods.hasValue();
        if (ConstantParam.KEYNAME_REPOSITORY.equals(section)) return methods != null && methods.list;
        return !ConstantParam.KEYNAME_ENUMERATION.equals(section) || line.hasValue();
    }

    private static Line only(List<Line> lines) {
        return lines.size() == 1 ? lines.get(0) : null;
    }

    static Line at(Line from, String... keys) {
        Line line = from;
        for (String key : keys) line = line == null ? null : line.below.get(key);
        return line;
    }

    private static Collection<Line> below(Line line) {
        return line == null ? Collections.<Line>emptyList() : line.below.values();
    }

    // ---- the lines -----------------------------------------------------------------

    /** The keys of a file with their lines; none for a file that cannot be read. */
    static Line lines(File file) {
        Line known = LINES.get(file);
        if (known != null) return known;
        Line whole = new Line(file, 1);
        // Kept for the run: an application that loads a model later reads the file as it is then.
        if (project != null) LINES.put(file, whole);
        if (!file.isFile()) return whole;
        try (JsonParser parser = YAML.createParser(file)) {
            if (parser.nextToken() == JsonToken.START_OBJECT) read(parser, whole);
        } catch (IOException e) {
            whole.below.clear();
        }
        return whole;
    }

    /** The entries of a map - of a key written twice the last, as the loader keeps it - or of a list. */
    private static void read(JsonParser parser, Line into) throws IOException {
        boolean map = parser.currentToken() == JsonToken.START_OBJECT;
        into.list = !map;
        JsonToken t = parser.nextToken();
        while (t != null && !t.isStructEnd()) {
            Line line = new Line(into.file, parser.currentTokenLocation().getLineNr());
            line.replaced = into.below.put(map ? parser.currentName().trim() : String.valueOf(into.below.size()), line);
            if (map) t = parser.nextToken();
            if (t.isStructStart()) read(parser, line);
            else if (t != JsonToken.VALUE_NULL) line.text = parser.getText();
            t = parser.nextToken();
        }
    }
}
