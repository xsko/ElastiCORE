package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.plugin.BuildSettings;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A run of the generator for a test, held to what is true of every run, whatever the model: a test calls it in place of
 * RulesGenRunner, and every model of every test is a case of these rules too.
 */
public final class CheckedRun {

    /** What holds for every run. */
    enum Rule {
        /**
         * No source file is written twice with two texts: the second takes the place of the first, and what that one
         * declared is gone. Names are compared without case, as Windows and macOS keep files. In a build of several
         * modules each module has a file of its own by the same name.
         */
        NO_FILE_TWICE,
        /** Nothing ends in a stack trace: what is wrong in a model is said with its file and what to write. */
        NO_STACK_TRACE,
        /** Built again without a change, a project stays as it is (SecondBuild): asked in the nightly run alone. */
        SECOND_BUILD_CHANGES_NOTHING
    }

    private CheckedRun() {}

    /**
     * A run of a model that has to pass, for a test in any package and as the main class of a JVM of its own. A refusal is
     * an error here: RulesGenRunner.main ends the JVM, and with it every test that is still to run.
     */
    public static void main(String[] args) {
        if (run() != 0) throw new AssertionError("the generator refused the model, and said why above\n" + model());
    }

    static int run() {
        return run(EnumSet.allOf(Rule.class), null);
    }

    /**
     * A run that breaks a rule for a reason. It has to break it: where a fix has come, the reason goes.
     *
     * @param reason why this model may, said where the test is read; a rule broken without one is a defect
     */
    static int runWithout(Rule rule, String reason) {
        if (reason == null || reason.trim().isEmpty())
            throw new IllegalArgumentException("a reason for a run without " + rule);
        Set<Rule> rules = EnumSet.complementOf(EnumSet.of(rule));
        // A file with two texts is written again by every build: each takes the place of the other.
        if (rule == Rule.NO_FILE_TWICE) rules.remove(Rule.SECOND_BUILD_CHANGES_NOTHING);
        return run(rules, rule);
    }

    private static int run(Set<Rule> rules, Rule without) {
        PrintStream out = System.out;
        PrintStream err = System.err;
        StringBuffer log = new StringBuffer();
        int code;
        String given = System.getProperty(NOW);
        try {
            if (given == null || given.trim().isEmpty()) System.setProperty(NOW, nextSecond());
            System.setOut(new Copy(out, log));
            System.setErr(new Copy(err, log));
            code = generate();
        } finally {
            System.setOut(out);
            System.setErr(err);
            if (given == null) System.clearProperty(NOW);
            else System.setProperty(NOW, given);
        }
        List<String> broken = broken(log.toString(), rules);
        if (without != null && isKept(without, log.toString()))
            broken.add("this run keeps " + without + ": take the line that runs it without the rule away");
        if (code == 0 && !looksOnly() && !A_FILE.matcher(log).find())
            broken.add("the run passed and named no file: it wrote nowhere, and none of the rules was asked of it");
        if (code == 0 && rules.contains(Rule.SECOND_BUILD_CHANGES_NOTHING) && SecondBuild.fits()) {
            try {
                StringBuffer second = new StringBuffer();
                PrintStream none = new Copy(new PrintStream(new ByteArrayOutputStream()), second);
                System.setOut(none);
                System.setErr(none);
                broken.addAll(SecondBuild.wrong(CheckedRun::generate, log.toString(), second));
            } finally {
                System.setOut(out);
                System.setErr(err);
            }
        }
        if (!broken.isEmpty()) throw new AssertionError(String.join("\n", broken) + "\n" + model());
        return code;
    }

    /**
     * What the run did with a file, of any kind: written, as it was, or left to the developer. One that is not made here
     * is named as well, before anything is written, and says nothing of it.
     */
    private static final Pattern A_FILE = Pattern.compile(
            "(?m)^ {2,}\\S+ +\\S+\\.\\w+ {2}" + "(?!SKIP\\((?:dontMake|.* is not among |.* has no (?!ElastiCORE)))\\S");

    /** Runs that write no source, or say nothing of one. */
    private static boolean looksOnly() {
        for (String only : new String[] {
            RulesGenRunner.PROP_VALIDATE,
            RulesGenRunner.PROP_MIGRATION_CHECK,
            DdlConfig.ERD,
            BuildSettings.QUIET,
            "elasticore.rules.list",
            "elasticore.ddl.only"
        }) if (Boolean.getBoolean(only)) return true;
        return false;
    }

    /** One run. That of several modules leaves the last one as the project, as its JVM ends with it: a test's goes on. */
    private static int generate() {
        String base = System.getProperty(BASE);
        try {
            return RulesGenRunner.run(new String[0]);
        } finally {
            if (base != null) System.setProperty(BASE, base);
        }
    }

    /** The time a run writes into a migration's version, for a test. */
    private static final String NOW = "elasticore.ddl.now";

    static final String BASE = "elasticore.base.path";

    private static LocalDateTime last = LocalDateTime.MIN;

    /**
     * Another second for each run: two within one have one version, and the second migration takes the place of the first
     * on a machine that is quick enough. A test that says the time itself has the one it says.
     */
    static synchronized String nextSecond() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        last = now.isAfter(last) ? now : last.plusSeconds(1);
        return last.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
    }

    /**
     * What the log of a build says of the rules, for a test that runs a build of Maven or Gradle and not the generator:
     * of each run of the generator that is in it.
     */
    public static List<String> broken(String log) {
        return broken(log, EnumSet.allOf(Rule.class));
    }

    /** Whether a run that says it breaks a rule did not. What a second build does is not asked of every run. */
    static boolean isKept(Rule rule, String log) {
        return rule != Rule.SECOND_BUILD_CHANGES_NOTHING
                && broken(log, EnumSet.of(rule)).isEmpty();
    }

    /** What the log of a run says of the rules: one entry for each place that breaks one. */
    static List<String> broken(String log, Set<Rule> rules) {
        List<String> out = new ArrayList<String>();
        if (rules.contains(Rule.NO_FILE_TWICE)) out.addAll(writtenTwice(log));
        if (rules.contains(Rule.NO_STACK_TRACE)) {
            String trace = stackTrace(log);
            if (trace != null) out.add("the run printed a stack trace:\n" + trace);
        }
        return out;
    }

    /** "    entity       src/main/java/com/acme/Order.java  WROTE": the artifact, the file, what the run did with it. */
    private static final Pattern ARTIFACT = Pattern.compile("\\s{2,}(\\S+) +(\\S+\\.(?:java|kt|ts)) {2}(\\S.*)");

    /**
     * What the generator says of a file before it writes it, on a line of its own: two lines, one write. Each other word is
     * the last it says of a file it was asked for once.
     */
    private static final List<String> ANNOUNCED = Collections.singletonList("REGENERATED");

    /** Where a run begins, and the modules it has when they are several. */
    private static final Pattern RUN = Pattern.compile("\\[elcore3] (project|modules) +: (.*)");

    /** "[shop]": what the run writes from here on is of this domain. */
    private static final Pattern DOMAIN = Pattern.compile("\\[([^\\]\\s]+)]");

    private static List<String> writtenTwice(String log) {
        Map<String, List<Matcher>> files = new LinkedHashMap<String, List<Matcher>>();
        Map<String, Integer> domains = new HashMap<String, Integer>();
        List<File> modules = new ArrayList<File>();
        int runs = 0;
        File module = null;
        for (String line : log.split("\r?\n", -1)) {
            Matcher run = RUN.matcher(line);
            if (run.matches() && run.group(1).equals("project")) {
                runs++;
                domains.clear();
                modules.clear();
                module = null;
            } else if (run.matches()) {
                for (String path : run.group(2).split(","))
                    if (!path.trim().isEmpty()) modules.add(new File(path.trim()));
            }
            Matcher domain = DOMAIN.matcher(line);
            if (domain.matches())
                module = moduleOf(domain.group(1), domains.merge(domain.group(1), 1, Integer::sum), modules);
            Matcher m = ARTIFACT.matcher(line);
            if (!m.matches()) continue;
            String word = m.group(3).replaceFirst("\\W.*", "");
            // SKIP is not written: the developer's, or not made in this project.
            if (word.equals("SKIP") || ANNOUNCED.contains(word)) continue;
            String file = runs + "!" + place(m.group(2), module, modules) + "!"
                    + m.group(2).toLowerCase(Locale.ROOT);
            files.computeIfAbsent(file, k -> new ArrayList<Matcher>()).add(m);
        }
        List<String> out = new ArrayList<String>();
        for (List<Matcher> writes : files.values()) {
            // Written again with the text it has: two that ask for the same class get the same one.
            boolean another = false;
            for (Matcher w : writes.subList(1, writes.size())) {
                another |= !w.group(3).startsWith("UNCHANGED")
                        || !w.group(2).equals(writes.get(0).group(2));
            }
            if (!another || saidOf(log, writes) || asIn2x(log, writes)) continue;
            out.add("one run wrote a source file twice, the second over the first:"
                    + writes.stream().map(w -> "\n" + w.group()).collect(Collectors.joining()));
        }
        return out;
    }

    /** The module of a domain; of two modules with a domain of one name the second is the one that comes second. */
    private static File moduleOf(String domain, int time, List<File> modules) {
        File module = null;
        int n = 0;
        for (File m : modules) {
            if (!new File(m, "src/main/resources/blueprint/" + domain + "/env.yml").isFile()) continue;
            if (n++ < time) module = m;
        }
        return module;
    }

    /** Where a file is that the log names from its module on: a namespace of the domain can name another module. */
    private static String place(String path, File module, List<File> modules) {
        if (module == null || new File(module, path).isFile()) return String.valueOf(module);
        for (File m : modules) if (new File(m, path).isFile()) return m.toString();
        return module.toString();
    }

    /** Whether a warning says that the two are one file. */
    private static boolean saidOf(String log, List<Matcher> writes) {
        String path = writes.get(0).group(2);
        String name = path.substring(path.lastIndexOf('/') + 1, path.lastIndexOf('.'));
        for (String line : log.split("\r?\n", -1)) {
            if (line.contains("written as one file")
                    && line.toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** The key class of an entity in the 2.x-compatible output: 2.x wrote it for each DTO of the entity, the last stays. */
    private static boolean asIn2x(String log, List<Matcher> writes) {
        String path = writes.get(0).group(2);
        return isKeyClassOf2x(log, path) && writes.stream().allMatch(w -> path.equals(w.group(2)));
    }

    static boolean isKeyClassOf2x(String log, String path) {
        return log.contains("[elcore3] mode      : 2.x-compatible") && path.endsWith("KeyDTO.java");
    }

    private static final Pattern FRAME = Pattern.compile("^\\s+at [\\w.$<>/]+\\([^)]*\\)\\s*$");

    /** The exception and its first frames, or null. */
    private static String stackTrace(String log) {
        String[] lines = log.split("\r?\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!FRAME.matcher(lines[i]).matches()) continue;
            int from = Math.max(0, i - 2);
            return Stream.of(lines).skip(from).limit(i - from + 6L).collect(Collectors.joining("\n"));
        }
        return null;
    }

    /** The blueprint of the run, for the message: what to try it again with. */
    private static String model() {
        String base = System.getProperty(BASE);
        if (base == null) return "";
        List<Path> files = new ArrayList<Path>();
        try (Stream<Path> all = Files.walk(new File(base).toPath())) {
            all.filter(f -> f.toString().replace('\\', '/').contains("/resources/blueprint/")
                            && f.toString().endsWith(".yml")
                            && !f.endsWith("schema.yml")
                            && !f.endsWith("semantic_model.yml"))
                    .forEach(files::add);
        } catch (IOException | java.io.UncheckedIOException e) {
            return "";
        }
        Collections.sort(files);
        StringBuilder out = new StringBuilder("the blueprint:");
        for (Path f : files) {
            if (out.length() > 6000) return out.append("\n...").toString();
            try {
                out.append("\n--- ")
                        .append(new File(base).toPath().relativize(f))
                        .append('\n');
                out.append(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
            } catch (IOException e) {
                out.append(e);
            }
        }
        return out.toString();
    }

    /** Passes on what is printed, and keeps it: by the text, as a test's own stream has a charset of its own. */
    private static final class Copy extends PrintStream {

        private final PrintStream to;
        private final StringBuffer log;

        Copy(PrintStream to, StringBuffer log) {
            super(to, true);
            this.to = to;
            this.log = log;
        }

        @Override
        public void println(String text) {
            to.println(text);
            log.append(text).append('\n');
        }

        @Override
        public void println(Object value) {
            println(String.valueOf(value));
        }

        @Override
        public void println() {
            println("");
        }

        @Override
        public void print(String text) {
            to.print(text);
            log.append(text);
        }

        @Override
        public void print(Object value) {
            print(String.valueOf(value));
        }

        @Override
        public PrintStream printf(String format, Object... args) {
            return format(format, args);
        }

        @Override
        public PrintStream format(String format, Object... args) {
            print(String.format(format, args));
            return this;
        }
    }
}
