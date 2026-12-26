package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.util.ConsoleLog;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Whether a word of the DSL does anything: many lines with a word in one model, each beside the same line without it,
 * generated once, and what the generator wrote and said of each compared.
 *
 * Every name a line brings into the model has the line's number in it (Px0012, mx0012); the line it is compared with has
 * a number of its own (Py0007, my0007). A file named after a line is that line's whole; of any other file its lines
 * with the number are, with the annotations and comments right above them.
 */
final class WordProbes {

    /** A line with a word at a place. What stands in braces is tried: the line with it, and the line without it. */
    static final class Probe {
        final Place place;
        final String form;
        final String word;
        /** Whether it stands in a model of its own at a place that takes many: it changes the whole of it. */
        final boolean alone;

        final String silent;
        final int at;
        private int number;
        private int plain;

        Probe(Place place, String written) {
            this(place, written, null, 0);
        }

        /**
         * @param silent where the line changes nothing on purpose and why, "mybatis mongo: ..."; null for nowhere
         * @param at     its line in dsl-words.txt
         */
        Probe(Place place, String written, String silent, int at) {
            this.place = place;
            this.silent = silent;
            this.at = at;
            this.alone = written.startsWith("!");
            this.form = alone ? written.substring(1) : written;
            int open = form.indexOf('{');
            Matcher m = Pattern.compile("@([\\w:.]+)").matcher(form);
            String named = null;
            // The word the braces start with, or - for a parameter - the one they stand in.
            while (m.find() && (named == null || m.start() <= open + 1)) named = m.group(1);
            // No annotation: a key of the DSL, pageable: true, or a setting, table.prefix=ab_.
            if (named == null) named = form.replaceAll("^.*?\\{([\\w.]*?)(\\w+)[:=].*$", "$2");
            this.word = named;
        }

        String with() {
            return form.replace("{", "").replace("}", "").trim();
        }

        String without() {
            return form.replaceAll("\\{[^}]*\\}", "").replaceAll("\\s+", " ").trim();
        }

        @Override
        public String toString() {
            return place + ": " + form;
        }
    }

    /**
     * Where a line stands, as a model: # is the number, % the line. A model with %% holds many lines, each a field of
     * one declaration.
     */
    static final class Place {
        final String name;
        final String model;

        Place(String name, String... model) {
            this.name = name;
            this.model = String.join("\n", model) + "\n";
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** What was found of one line. */
    enum Found {
        /** The files with it differ from the files without it. */
        WRITTEN,
        /** Only what describes the model differs: the semantic model, or what GET /schema/info answers. */
        DESCRIBED,
        /** A warning or a refusal names it. */
        SAID,
        SILENT
    }

    static final class Result {
        final Map<Probe, Found> found = new LinkedHashMap<Probe, Found>();
        /** The kinds of files that differ, or what was said. */
        final Map<Probe, String> why = new LinkedHashMap<Probe, String>();

        String log = "";
        int runs;
    }

    /** One way to generate: the store, the language and the architecture. */
    static final class Mode {
        final String store;
        final String language;
        final String architecture;

        Mode(String store, String language, String architecture) {
            this.store = store;
            this.language = language;
            this.architecture = architecture;
        }

        @Override
        public String toString() {
            return store + "/" + language + "/" + architecture;
        }
    }

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.rules.kt",
        "elasticore.rules.ts",
        "elasticore.merge",
        "elasticore.ddl.databases",
        RulesConfig.PROP_RULES_ADD,
        RulesConfig.PROP_SPRING_BOOT
    };

    private static final Pattern TAG = Pattern.compile("([xyXY])(\\d{4})(?!\\d)");

    /** The files that repeat the words of the model as they are written: no evidence that anything reads them. */
    private static final Pattern REPEATS = Pattern.compile("(?:^|/)blueprint/(?!semantic_model).*|.*\\.log");

    /** The files that describe the model and are no code. */
    private static final Pattern DESCRIBES = Pattern.compile("^semantic_model\\.yml|^\\w+-schema\\.json");

    /** The settings of a domain of lines: /schema/info from the model, and an annotation of its own. */
    private static final String SETTINGS =
            "schemaInfo=model; annotations.shout=\"@dto:Email\"; annotations.keep=\"@entity:com.acme.Keep\"";

    private WordProbes() {}

    /** Generates the lines in one mode and says of each what came of it. */
    static Result run(Mode mode, Collection<Probe> probes) throws Exception {
        Result result = new Result();
        List<Probe> left = new ArrayList<Probe>();
        for (Probe p : probes) {
            result.found.put(p, null);
            if (p.place == WordForms.SIGN_IN) application(mode, p, result);
            else left.add(p);
        }
        while (true) {
            File project = Files.createTempDirectory("elcore-words").toFile();
            try {
                write(project, mode, left);
                // First without a file written: the code, and what is said. What it leaves out - the DDL, the semantic
                // model, the messages - is asked of the lines nothing was found of yet, in a run that writes.
                boolean whole = result.runs > 0;
                Map<String, String> texts = new TreeMap<String, String>();
                List<String> failures = new ArrayList<String>();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int code = generate(project, mode, whole ? null : texts, out, failures);
                if (whole) texts = files(project);
                String log = new String(out.toByteArray(), StandardCharsets.UTF_8);
                result.runs++;
                result.log += log;
                List<Probe> refused = new ArrayList<Probe>();
                Map<String, List<String>> stopped = byTag(failures);
                for (Probe p : left) {
                    String said = saidOf(p, stopped, false);
                    // The line without the word is refused as well: this mode has no such place.
                    if (said == null && stopped.containsKey("x" + number(p.number))) said = "without it too";
                    if (said == null) continue;
                    refused.add(p);
                    result.found.put(p, Found.SAID);
                    result.why.put(p, "REFUSED " + said);
                }
                left.removeAll(refused);
                compare(Collections.singletonList(texts), left, byTag(Arrays.asList(log.split("\n"))), result);
                if (code == 0 && whole) return result;
                // A refused run writes no DDL.
                if (code != 0 && refused.isEmpty()) {
                    throw new IllegalStateException(
                            mode + " was refused and no line is named: " + failures + "\n" + tail(log));
                }
                for (Probe p : new ArrayList<Probe>(left)) if (result.found.get(p) != Found.SILENT) left.remove(p);
                if (left.isEmpty()) return result;
            } finally {
                delete(project);
            }
        }
    }

    /** A line of an entity an application has one of: the application with it, and the one without it. */
    private static void application(Mode mode, Probe p, Result result) throws Exception {
        p.number = 1;
        p.plain = 2;
        List<Map<String, String>> texts = new ArrayList<Map<String, String>>();
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        for (boolean with : new boolean[] {true, false}) {
            File project = Files.createTempDirectory("elcore-words").toFile();
            try {
                File dir = new File(project, "src/main/resources/blueprint/doma");
                env(dir, "doma", mode, SETTINGS);
                line(dir, p.place, with ? "x0001" : "y0002", with ? p.with() : p.without(), null);
                Map<String, String> of = new TreeMap<String, String>();
                generate(project, mode, of, log, new ArrayList<String>());
                texts.add(of);
            } finally {
                delete(project);
            }
        }
        String said = new String(log.toByteArray(), StandardCharsets.UTF_8);
        result.log += said;
        compare(texts, Collections.singletonList(p), byTag(Arrays.asList(said.split("\n"))), result);
    }

    private static String tail(String log) {
        return log.length() > 6000 ? log.substring(log.length() - 6000) : log;
    }

    /** What was said, by the numbers it names. */
    private static Map<String, List<String>> byTag(List<String> lines) {
        Map<String, List<String>> out = new HashMap<String, List<String>>();
        for (String line : lines) {
            for (String tag : tags(line)) {
                List<String> of = out.get(tag);
                if (of == null) out.put(tag, of = new ArrayList<String>());
                of.add(line.trim());
            }
        }
        return out;
    }

    /** What is said of the line without the word as well is not about the word. */
    private static String plain(String said) {
        return TAG.matcher(said).replaceAll("#").replaceAll("^.*?\\.ya?ml:\\d+: |\\u001B\\[\\d*m", "");
    }

    /** The sentence about a line, null when there is none - one that names the word when it has to. */
    private static String saidOf(Probe p, Map<String, List<String>> lines, boolean wordToo) {
        List<String> about = lines.get("x" + number(p.number));
        if (about == null) return null;
        String word = (p.form.contains("@") ? "@" : "") + p.word.toLowerCase(Locale.ROOT);
        Set<String> without = new LinkedHashSet<String>();
        for (String line : lines.getOrDefault("y" + number(p.plain), Collections.<String>emptyList())) {
            without.add(plain(line));
        }
        for (String line : about) {
            if (without.contains(plain(line))) continue;
            if (!wordToo || line.toLowerCase(Locale.ROOT).contains(word)) return line;
        }
        return null;
    }

    /** What a run wrote, by the path in the project. */
    private static Map<String, String> files(File project) throws IOException {
        Map<String, String> out = new TreeMap<String, String>();
        try (Stream<Path> all = Files.walk(project.toPath())) {
            for (Path p : (Iterable<Path>) all.filter(Files::isRegularFile)::iterator) {
                String path = project.toPath().relativize(p).toString().replace('\\', '/');
                if (!REPEATS.matcher(path).find())
                    out.put(path, new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    private static void compare(
            List<Map<String, String>> texts, List<Probe> probes, Map<String, List<String>> log, Result result) {
        Map<String, Map<String, List<String>>> of = new HashMap<String, Map<String, List<String>>>();
        for (Map<String, String> run : texts) {
            for (Map.Entry<String, String> e : run.entrySet()) read(e.getKey(), e.getValue(), of);
        }
        for (Probe p : probes) {
            Map<String, List<String>> with = of.get("x" + number(p.number));
            Map<String, List<String>> without = of.get("y" + number(p.plain));
            Set<String> differ = new LinkedHashSet<String>();
            Set<String> files = new LinkedHashSet<String>();
            if (with != null) files.addAll(with.keySet());
            if (without != null) files.addAll(without.keySet());
            for (String f : files) {
                List<String> a = with == null ? null : with.get(f);
                List<String> b = without == null ? null : without.get(f);
                // In a file about many lines, the place of each is that of its number.
                if (a != null && b != null && !f.contains("#")) {
                    Collections.sort(a = new ArrayList<String>(a));
                    Collections.sort(b = new ArrayList<String>(b));
                }
                if (a == null || !a.equals(b)) {
                    differ.add(f.substring(f.lastIndexOf('/') + 1) + (differ.size() < 2 ? first(a, b) : ""));
                }
            }
            String said = saidOf(p, log, true);
            boolean described = true;
            for (String f : differ) described &= DESCRIBES.matcher(f).find();
            Found found = !described
                    ? Found.WRITTEN
                    : said != null ? Found.SAID : differ.isEmpty() ? Found.SILENT : Found.DESCRIBED;
            result.found.put(p, found);
            result.why.put(p, (differ.isEmpty() ? "" : differ.toString()) + (said == null ? "" : " SAID " + said));
        }
    }

    /** The first line that differs, for the one who reads what was found. */
    private static String first(List<String> a, List<String> b) {
        if (a == null || b == null) return a == null ? " (not written)" : " (new)";
        for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
            String with = i < a.size() ? a.get(i) : "";
            String without = i < b.size() ? b.get(i) : "";
            if (!with.equals(without)) return " <" + with + "> not <" + without + ">";
        }
        return "";
    }

    /** Sorts the text of a file under the numbers it is about. */
    private static void read(String path, String text, Map<String, Map<String, List<String>>> of) {
        Matcher named = TAG.matcher(path);
        String whole = named.find() ? named.group(1).toLowerCase(Locale.ROOT) + named.group(2) : null;
        String file = TAG.matcher(path).replaceAll("#");
        boolean nested = path.endsWith(".yml") || path.endsWith(".json");
        List<Integer> indents = new ArrayList<Integer>();
        List<Set<String>> parents = new ArrayList<Set<String>>();
        List<String> above = new ArrayList<String>();
        List<String> imports = new ArrayList<String>();
        for (String line : text.replace("\r\n", "\n").split("\n")) {
            String l = line.trim();
            if (l.contains("//ecd:") || l.isEmpty()) {
                above.clear();
                continue;
            }
            if (whole != null) {
                if (l.startsWith("import ")) imports.add(l);
                else add(of, whole, file, l);
                continue;
            }
            int at = line.indexOf(l.charAt(0));
            if (nested) {
                // What is written under a name, deeper, is about it.
                while (!indents.isEmpty() && indents.get(indents.size() - 1) >= at) {
                    indents.remove(indents.size() - 1);
                    parents.remove(parents.size() - 1);
                }
                if (tags(l).isEmpty()) {
                    if (!parents.isEmpty()) for (String tag : parents.get(parents.size() - 1)) add(of, tag, file, l);
                    continue;
                }
                indents.add(at);
                parents.add(tags(l));
            }
            boolean mark = l.startsWith("@") || l.startsWith("*") || l.startsWith("/*") || l.startsWith("//");
            Set<String> tags = tags(l);
            if (tags.isEmpty()) {
                if (mark) above.add(l);
                else above.clear();
                continue;
            }
            // A line about several numbers - a list of columns, of parameters - is read name by name.
            for (String part : tags.size() > 1 ? l.split(",") : new String[] {l}) {
                for (String tag : tags(part)) {
                    for (String a : above) add(of, tag, file, a);
                    add(of, tag, file, part);
                }
            }
            if (!mark) above.clear();
        }
        // Their order is that of the names, which are not the same on both sides.
        List<String> sorted = new ArrayList<String>();
        for (String each : imports) sorted.add(TAG.matcher(each).replaceAll("#"));
        Collections.sort(sorted);
        for (String each : sorted) add(of, whole, file, each);
    }

    private static Set<String> tags(String text) {
        Set<String> out = new LinkedHashSet<String>();
        Matcher m = TAG.matcher(text);
        while (m.find()) out.add(m.group(1).toLowerCase(Locale.ROOT) + m.group(2));
        return out;
    }

    private static void add(Map<String, Map<String, List<String>>> of, String tag, String file, String line) {
        Map<String, List<String>> files = of.get(tag);
        if (files == null) of.put(tag, files = new TreeMap<String, List<String>>());
        List<String> lines = files.get(file);
        if (lines == null) files.put(file, lines = new ArrayList<String>());
        // Without what only joins it to the next one: a comma, the end of a list or of a constructor's parameters.
        lines.add(TAG.matcher(line).replaceAll("#").replaceAll("^[\\s,|&]+|[\\s,;){|&\\]}]+$", ""));
    }

    // ---- the model ------------------------------------------------------------------------

    static String number(int n) {
        return String.format("%04d", n);
    }

    /** Writes the lines, each at its place. */
    private static void write(File project, Mode mode, List<Probe> probes) throws IOException {
        // One domain for each place, so that a file of a domain is about lines of one kind.
        Map<Place, List<Probe>> places = new LinkedHashMap<Place, List<Probe>>();
        for (Probe p : probes) {
            List<Probe> there = places.get(p.place);
            if (there == null) places.put(p.place, there = new ArrayList<Probe>());
            there.add(p);
        }
        int next = 1;
        int d = 0;
        for (Map.Entry<Place, List<Probe>> e : places.entrySet()) {
            String domain = "dom" + (char) ('a' + d / 26) + (char) ('a' + d % 26);
            d++;
            File dir = new File(project, "src/main/resources/blueprint/" + domain);
            if (WordForms.SETTINGS.contains(e.getKey())) {
                next = settings(project, mode, e.getValue(), next);
                continue;
            }
            env(dir, domain, mode, SETTINGS);
            String own = domain.substring(3).toUpperCase(Locale.ROOT);
            write(new File(dir, "model/common.yml"), WordForms.COMMON.replace("Common", "Common" + own));
            Map<String, Integer> plain = new LinkedHashMap<String, Integer>();
            StringBuilder withFields = new StringBuilder();
            Place place = e.getKey();
            boolean many = place.model.contains("%%");
            for (Probe p : e.getValue()) {
                StringBuilder shared = many && !p.alone ? withFields : null;
                p.number = next++;
                String of = (shared == null ? "!" : "") + p.without();
                Integer without = plain.get(of);
                if (without == null) {
                    plain.put(of, without = next++);
                    line(dir, place, "y" + number(without), p.without(), shared);
                }
                p.plain = without;
                line(dir, place, "x" + number(p.number), p.with(), shared);
            }
            if (withFields.length() > 0) {
                write(
                        new File(dir, "model/host.yml"),
                        place.model
                                .replace("#", own)
                                .replace("%%", withFields.toString().trim())
                                .replace("Common", "Common" + own));
            }
        }
    }

    /** A setting is the domain's: each in a domain of its own, beside one without it. */
    private static int settings(File project, Mode mode, List<Probe> probes, int first) throws IOException {
        int next = first;
        Map<String, Integer> plain = new HashMap<String, Integer>();
        for (Probe p : probes) {
            p.number = next++;
            setting(project, mode, p.place, "x" + number(p.number), p.with());
            Integer without = plain.get(p.without());
            if (without == null) {
                plain.put(p.without(), without = next++);
                setting(project, mode, p.place, "y" + number(without), p.without());
            }
            p.plain = without;
        }
        return next;
    }

    private static void setting(File project, Mode mode, Place place, String tag, String line) throws IOException {
        File dir = new File(project, "src/main/resources/blueprint/dom" + tag);
        env(dir, "dom" + tag, mode, line);
        write(new File(dir, "model/model.yml"), place.model.replace("#", tag));
    }

    /** An env.yml with more settings, each by its path: table.prefix=ab_ - from namespace. on not under config:. */
    private static void env(File dir, String domain, Mode mode, String settings) throws IOException {
        Files.createDirectories(new File(dir, "model").toPath());
        Map<String, String> config = new LinkedHashMap<String, String>();
        config.put("domainName", domain);
        config.put("framework", "springboot");
        config.put("mode", mode.store);
        config.put("j2ee", "jakarta");
        Map<String, String> namespace = new LinkedHashMap<String, String>();
        namespace.put("base", "io.acme." + domain);
        namespace.put("proto", "io.acme." + domain + ".proto");
        for (String setting : settings.split(";\\s*")) {
            int at = setting.indexOf('=');
            if (at < 0) continue;
            String key = setting.substring(0, at).trim();
            String value = setting.substring(at + 1).trim().replace("#", domain.substring("dom".length()));
            if (key.startsWith("namespace.")) namespace.put(key.substring("namespace.".length()), value);
            else config.put(key, value);
        }
        write(
                new File(dir, "env.yml"),
                "elasticore:\n  enable: true\n  config:\n" + yaml(config) + "  namespace:\n" + yaml(namespace));
    }

    private static String yaml(Map<String, String> settings) {
        StringBuilder out = new StringBuilder();
        // graphql.enable and graphql.path stand under one graphql:.
        Set<String> written = new LinkedHashSet<String>();
        List<String> paths = new ArrayList<String>(settings.keySet());
        Collections.sort(paths);
        for (String path : paths) {
            String[] keys = path.split("\\.");
            String above = "";
            String indent = "    ";
            for (int i = 0; i < keys.length - 1; i++) {
                above += keys[i] + ".";
                if (written.add(above)) out.append(indent).append(keys[i]).append(":\n");
                indent += "  ";
            }
            out.append(indent)
                    .append(keys[keys.length - 1])
                    .append(": ")
                    .append(settings.get(path))
                    .append('\n');
        }
        return out.toString();
    }

    private static void line(File dir, Place place, String tag, String line, StringBuilder shared) throws IOException {
        if (shared != null) {
            shared.append("      m")
                    .append(tag)
                    .append(": ")
                    .append(line.replace("#", tag))
                    .append('\n');
            return;
        }
        String own = dir.getName().substring(3).toUpperCase(Locale.ROOT);
        write(
                new File(dir, "model/" + tag + ".yml"),
                place.model
                        .replace("%%", "m#: %")
                        .replace("%", line)
                        .replace("#", tag)
                        .replace("Common", "Common" + own));
    }

    private static void write(File file, String text) throws IOException {
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    // ---- the run --------------------------------------------------------------------------

    private static int generate(
            File project, Mode mode, Map<String, String> captured, ByteArrayOutputStream log, List<String> failures)
            throws Exception {
        Field capture = RulesGenRunner.class.getDeclaredField("captured");
        capture.setAccessible(true);
        String[] saved = new String[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
        PrintStream out = System.out;
        Object[] models = models();
        try {
            for (String k : KEYS) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", mode.architecture);
            boolean typescript = "typescript".equals(mode.language);
            System.setProperty("elasticore.language", typescript ? "java" : mode.language);
            if (typescript) System.setProperty("elasticore.rules.ts", "true");
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty("elasticore.rules.v3", "true");
            System.setProperty("elasticore.merge", "false");
            System.setProperty("elasticore.ddl.databases", "postgresql");
            System.setProperty(RulesConfig.PROP_RULES_ADD, "ossie-export");
            System.setProperty(RulesConfig.PROP_SPRING_BOOT, "3");
            SourceCode.resetWarnings();
            PrintStream said = new PrintStream(log, true, "UTF-8");
            System.setOut(said);
            capture.set(null, captured);
            // Not CheckedRun: the files are taken in memory, and a run that writes none is an error there.
            int code = RulesGenRunner.run(new String[0]);
            // A run that writes nothing prints none of what it stored.
            for (String key : new String[] {"DSL_WARN", DeprecatedDsl.NOTICE, RemovedDsl.NOTICE}) {
                for (String warning : ConsoleLog.storedLogs(key)) said.println(warning);
            }
            failures.addAll(ModelCheck.failures());
            List<String> broken = CheckedRun.broken(log.toString("UTF-8"));
            if (!broken.isEmpty()) throw new AssertionError(String.join("\n", broken));
            return code;
        } finally {
            capture.set(null, null);
            ConsoleLog.clear();
            System.setOut(out);
            for (int i = 0; i < KEYS.length; i++) {
                if (saved[i] == null) System.clearProperty(KEYS[i]);
                else System.setProperty(KEYS[i], saved[i]);
            }
            ModelCheck.reset();
            restore(models);
        }
    }

    private static final String[] LOADED = {"context", "tmpCtx", "STATIC_DOMAIN_MAP"};

    /** The models the JVM holds, put back after the run: a rule another test tries on a spec alone looks into them. */
    private static Object[] models() throws ReflectiveOperationException {
        Object[] held = new Object[LOADED.length];
        for (int i = 0; i < held.length; i++) {
            Object value = loaded(LOADED[i]).get(null);
            held[i] = value instanceof Map ? new HashMap<Object, Object>((Map<?, ?>) value) : value;
        }
        return held;
    }

    private static void restore(Object[] held) throws ReflectiveOperationException {
        for (int i = 0; i < held.length; i++) loaded(LOADED[i]).set(null, held[i]);
    }

    private static Field loaded(String name) throws ReflectiveOperationException {
        Field f = BaseECoreModelContext.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void delete(File root) throws IOException {
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> all = Files.walk(root.toPath())) {
            all.forEach(paths::add);
        }
        for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
    }
}
