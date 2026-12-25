package io.elasticore.base.model.pub.rules.verify;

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
         * declared is gone. Names are compared without case, as Windows and macOS keep files.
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
        return run(EnumSet.allOf(Rule.class));
    }

    /**
     * A run that breaks a rule for a reason.
     *
     * @param reason why this model may, said where the test is read; a rule broken without one is a defect
     */
    static int runWithout(Rule rule, String reason) {
        if (reason == null || reason.trim().isEmpty())
            throw new IllegalArgumentException("a reason for a run without " + rule);
        return run(EnumSet.complementOf(EnumSet.of(rule)));
    }

    private static int run(Set<Rule> rules) {
        PrintStream out = System.out;
        PrintStream err = System.err;
        StringBuffer log = new StringBuffer();
        int code;
        String given = System.getProperty(NOW);
        try {
            if (given == null || given.trim().isEmpty()) System.setProperty(NOW, nextSecond());
            System.setOut(new Copy(out, log));
            System.setErr(new Copy(err, log));
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
            System.setErr(err);
            if (given == null) System.clearProperty(NOW);
            else System.setProperty(NOW, given);
        }
        List<String> broken = broken(log.toString(), rules);
        if (code == 0 && rules.contains(Rule.SECOND_BUILD_CHANGES_NOTHING) && SecondBuild.fits()) {
            try {
                PrintStream none = new Copy(new PrintStream(new ByteArrayOutputStream()), new StringBuffer());
                System.setOut(none);
                System.setErr(none);
                broken.addAll(SecondBuild.wrong(() -> RulesGenRunner.run(new String[0]), log.toString()));
            } finally {
                System.setOut(out);
                System.setErr(err);
            }
        }
        if (!broken.isEmpty()) throw new AssertionError(String.join("\n", broken) + "\n" + model());
        return code;
    }

    /** The time a run writes into a migration's version, for a test. */
    private static final String NOW = "elasticore.ddl.now";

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
    private static final Pattern ARTIFACT = Pattern.compile("(?m)^\\s{2,}(\\S+) +(\\S+\\.(?:java|kt|ts)) {2}(\\S.*)$");

    private static List<String> writtenTwice(String log) {
        Map<String, List<Matcher>> files = new LinkedHashMap<String, List<Matcher>>();
        Matcher m = ARTIFACT.matcher(log);
        while (m.find()) {
            // Not written: the developer's, or not made in this project.
            if (m.group(3).startsWith("SKIP")) continue;
            Matcher one = ARTIFACT.matcher(m.group());
            one.find();
            files.computeIfAbsent(m.group(2).toLowerCase(Locale.ROOT), k -> new ArrayList<Matcher>())
                    .add(one);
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
        if (!log.contains("[elcore3] mode      : 2.x-compatible")) return false;
        String path = writes.get(0).group(2);
        return path.endsWith("KeyDTO.java") && writes.stream().allMatch(w -> path.equals(w.group(2)));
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
        String base = System.getProperty("elasticore.base.path");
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
