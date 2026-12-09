package io.elasticore.base.model.pub.rules.verify;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the first 3.0 build of a project 2.x generated would do, found by
 * running it with nothing written (elcoreMigrationCheck): each file's status
 * as the build would print it, the imports a merge would take out of a file
 * the developer edited, the files it would remove, and the files 2.x wrote
 * that the 3.0 code does not - with the code of the developer's that uses
 * them. The run is the real one; only the writes, the deletes and the cache
 * are held back, so what it reports is what the build will do.
 */
final class MigrationPreview {

    /** A status line as the run prints it: two spaces, then the status. */
    private static final Pattern STATUS = Pattern.compile(
            "^\\s+\\S+\\s+(\\S.*?)\\s{2}((?:WROTE|UNCHANGED|MERGED|CONFLICT|KEPT|SKIP|REMOVED|REGENERATED|ERROR)\\S*.*)$");

    private final Map<String, String> statuses = new TreeMap<String, String>();
    private final Map<String, List<String>> droppedImports = new TreeMap<String, List<String>>();
    private final List<String> removed = new ArrayList<String>();
    private final List<File> removedFiles = new ArrayList<File>();
    private final Map<String, List<String>> removedUsers = new TreeMap<String, List<String>>();
    private final Map<String, List<String>> leftBehind = new TreeMap<String, List<String>>();
    private final List<String> notes = new ArrayList<String>();
    private final Map<File, String> written = new LinkedHashMap<File, String>();
    private java.io.PrintStream shown;

    /**
     * Where the run prints while it is checked: the console as before, and
     * each line read here for the file's status. The charset by name: this
     * module compiles for Java 8, which has no PrintStream(..., Charset).
     */
    @SuppressWarnings("JdkObsolete")
    java.io.PrintStream tee(final java.io.PrintStream to) {
        this.shown = to;
        java.io.OutputStream lines = new java.io.OutputStream() {
            private final java.io.ByteArrayOutputStream current = new java.io.ByteArrayOutputStream();

            @Override
            public void write(int b) {
                to.write(b);
                if (b == '\n') {
                    line(new String(current.toByteArray(), java.nio.charset.Charset.defaultCharset())
                            .replace("\r", ""));
                    current.reset();
                } else {
                    current.write(b);
                }
            }

            @Override
            public void flush() {
                to.flush();
            }
        };
        try {
            // The console's own charset, as System.out encodes a normal run's output.
            return new java.io.PrintStream(
                    lines, true, java.nio.charset.Charset.defaultCharset().name());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The console the run printed to before the check. */
    java.io.PrintStream shown() {
        return shown;
    }

    /** A file the run would write, and its text. */
    void wrote(File file, String text) {
        written.put(file, text);
    }

    Map<File, String> written() {
        return written;
    }

    /** One line the run printed: a file's status, when it is one. */
    void line(String text) {
        Matcher m = STATUS.matcher(text);
        if (m.find()) statuses.put(m.group(1).trim(), m.group(2).trim());
    }

    /**
     * A source the run would merge: the imports of the developer's file the
     * merge does not keep and the developer's code may need - one they added,
     * or one the generated code had whose class a line they wrote names. An
     * import only the generated code used goes with it and is no loss.
     */
    void merged(String key, String base, String yours, String merged) {
        List<String> dropped = dropped(base, yours, merged);
        if (!dropped.isEmpty()) droppedImports.put(key, dropped);
    }

    /** The imports of yours the written text does not keep and your lines may need (see merged). */
    static List<String> dropped(String base, String yours, String written) {
        Set<String> kept = imports(written);
        Set<String> theirs = imports(base);
        String added = addedLines(base, yours);
        List<String> dropped = new ArrayList<String>();
        for (String imp : imports(yours)) {
            if (kept.contains(imp)) continue;
            if (!theirs.contains(imp) || namedIn(imp, added) || wildcardNeeded(imp, added, kept)) dropped.add(imp);
        }
        return dropped;
    }

    /** Classes everyone uses without an import. */
    private static final Set<String> JAVA_LANG = new java.util.HashSet<String>(java.util.Arrays.asList(
            "String",
            "Object",
            "Integer",
            "Long",
            "Boolean",
            "Double",
            "Float",
            "Short",
            "Byte",
            "Character",
            "Override",
            "Deprecated",
            "SuppressWarnings",
            "Exception",
            "RuntimeException",
            "Math",
            "System",
            "StringBuilder",
            "Iterable",
            "Void",
            "Class",
            "Thread",
            "Number",
            "Enum",
            "Throwable",
            "Error"));

    /**
     * Whether a dropped wildcard the generated code had may be what a line the
     * developer wrote relies on: a class their lines name that no import the
     * merge keeps names, and that is not java.lang's.
     */
    static boolean wildcardNeeded(String imp, String added, Set<String> kept) {
        if (!imp.endsWith(".*")) return false;
        Set<String> named = new java.util.HashSet<String>();
        for (String k : kept) named.add(k.substring(k.lastIndexOf('.') + 1));
        Matcher m = Pattern.compile("\\b([A-Z][A-Za-z0-9_]*)\\b").matcher(added);
        while (m.find()) {
            String c = m.group(1);
            if (!named.contains(c) && !JAVA_LANG.contains(c) && !c.equals(c.toUpperCase(java.util.Locale.ROOT)))
                return true;
        }
        return false;
    }

    /** The code lines of yours the base does not have: imports and comments left out. */
    static String addedLines(String base, String yours) {
        Set<String> had = new java.util.HashSet<String>();
        for (String l : base.replace("\r\n", "\n").split("\n", -1)) had.add(l.trim());
        StringBuilder b = new StringBuilder();
        for (String l : yours.replace("\r\n", "\n").split("\n", -1)) {
            String t = l.trim();
            if (had.contains(t)
                    || t.startsWith("import ")
                    || t.startsWith("//")
                    || t.startsWith("/*")
                    || t.startsWith("*")) continue;
            b.append(t).append('\n');
        }
        return b.toString();
    }

    /** Whether the class a single-type import names appears in the text; never for a wildcard. */
    static boolean namedIn(String imp, String text) {
        String name = imp.substring(imp.lastIndexOf('.') + 1);
        if (name.equals("*")) return false;
        return Pattern.compile("\\b" + Pattern.quote(name) + "\\b")
                .matcher(text)
                .find();
    }

    /** A public method's head: the line's annotations, modifiers, return type and name, up to its "(". */
    private static final Pattern PUBLIC_METHOD =
            Pattern.compile("(?m)^[ \\t]*(?:@[\\w.]+(?:\\([^)]*\\))?\\s+)*public\\s+"
                    + "(?:(?:static|final|synchronized|abstract|default)\\s+)*([\\w.$<>\\[\\]?, ]+?)\\s+(\\w+)\\s*\\(");

    /**
     * The public methods a Java source declares, by name: the return type, the name and the parameter types as
     * written, without the parameter names, annotations, comments and spacing. Overloads share their name's entry.
     */
    static Map<String, String> publicMethods(String source) {
        String text = RulesGenRunner.withoutComments(source.replace("\r\n", "\n"));
        Map<String, String> out = new LinkedHashMap<String, String>();
        Matcher m = PUBLIC_METHOD.matcher(text);
        while (m.find()) {
            int depth = 1;
            int at = m.end();
            while (at < text.length() && depth > 0) {
                char c = text.charAt(at++);
                if (c == '(') depth++;
                else if (c == ')') depth--;
            }
            if (depth > 0) break;
            List<String> types = new ArrayList<String>();
            for (String p : topLevel(text.substring(m.end(), at - 1))) {
                String t = p.replaceAll("@[\\w.]+(?:\\([^)]*\\))?", " ")
                        .replaceAll("\\bfinal\\b", " ")
                        .trim()
                        .replaceAll("\\s+", " ");
                if (t.isEmpty()) continue;
                int space = t.lastIndexOf(' ');
                types.add((space > 0 ? t.substring(0, space) : t).replace(" ", ""));
            }
            String name = m.group(2);
            String signature = m.group(1).replaceAll("\\s+", "") + " " + name + "(" + String.join(", ", types) + ")";
            String had = out.get(name);
            out.put(name, had == null ? signature : had + " / " + signature);
        }
        return out;
    }

    /** A parameter list split at its commas, not those inside a type's angle brackets. */
    private static List<String> topLevel(String params) {
        List<String> out = new ArrayList<String>();
        int depth = 0;
        int from = 0;
        for (int i = 0; i < params.length(); i++) {
            char c = params.charAt(i);
            if (c == '<' || c == '(') depth++;
            else if (c == '>' || c == ')') depth--;
            else if (c == ',' && depth == 0) {
                out.add(params.substring(from, i));
                from = i + 1;
            }
        }
        out.add(params.substring(from));
        return out;
    }

    /**
     * The public methods of before that after declares otherwise or not at all (issue 485), each as
     * "`before` -> `after`" ("-> none" for one that is gone), in before's order. A method only after has is no
     * change for code written against before. Java sources: types are compared as written, so a type named by its
     * full name in one and by its simple name in the other differs - as the dto: class of 2.x's gRPC client and
     * the protobuf message of the 3.0 one do.
     */
    static List<String> changedSignatures(String before, String after) {
        Map<String, String> was = publicMethods(before);
        Map<String, String> now = publicMethods(after);
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> en : was.entrySet()) {
            String is = now.get(en.getKey());
            if (en.getValue().equals(is)) continue;
            out.add("`" + en.getValue() + "` -> " + (is == null ? "none" : "`" + is + "`"));
        }
        return out;
    }

    /** A generated file the run would delete: the DSL no longer produces it. */
    void removed(File file, String label) {
        removed.add(label);
        removedFiles.add(file);
    }

    List<File> removedFiles() {
        return removedFiles;
    }

    /** Generated files the DDL step or orm.xml writes, which the check does not run (issue 448). */
    private final List<String> notChecked = new ArrayList<String>();

    /** A file the DDL step or orm.xml writes: the check runs neither, so it is not removed for that. */
    void notChecked(String label) {
        notChecked.add(label);
    }

    List<String> notChecked() {
        return notChecked;
    }

    /** The developer's sources that use a file the run would delete. */
    void removedUsers(String label, List<String> users) {
        if (!users.isEmpty()) removedUsers.put(label, users);
    }

    Map<String, List<String>> removedUsers() {
        return removedUsers;
    }

    /**
     * A file 2.x generated that the 3.0 code does not write: it stays, and
     * names a class nothing generates any more - with the developer's
     * sources that use it.
     */
    void leftBehind(String path, List<String> users) {
        leftBehind.put(path, users);
    }

    void note(String text) {
        notes.add(text);
    }

    /** The model check's failures, when the run stopped on them; empty otherwise (issue 481). */
    private final List<String> stoppedFailures = new ArrayList<String>();

    /** The artifacts that could not be generated, when the run stopped on them (issue 481). */
    private int stoppedFailed;

    /** The run's notes, when it stopped because the generation failed (issue 481). */
    private final List<String> stoppedNotes = new ArrayList<String>();

    private boolean stopped;

    /**
     * The run stopped before the checks that follow the generation: the model
     * check refused the model, or artifacts could not be generated. The report
     * then says so at its top, in the console's words, and each section the run
     * did not reach says it was not checked - rather than "None.".
     */
    void stopped(List<String> modelCheckFailures, int failedArtifacts, List<String> runNotes) {
        this.stopped = true;
        stoppedFailures.addAll(modelCheckFailures);
        stoppedFailed = failedArtifacts;
        if (failedArtifacts > 0) stoppedNotes.addAll(runNotes);
    }

    boolean isStopped() {
        return stopped;
    }

    /** Why the run stopped, in one line - the first failure - or null when it did not. */
    String firstReason() {
        if (!stopped) return null;
        if (!stoppedFailures.isEmpty()) {
            return stoppedFailures.get(0).replace("\n", " ")
                    + (stoppedFailures.size() > 1 ? " (and " + (stoppedFailures.size() - 1) + " more)" : "");
        }
        return stoppedFailed + " artifact(s) could not be generated";
    }

    /** What a section the run did not reach says. */
    private static final String NOT_CHECKED = "Not checked - the run stopped.\n";

    /** The top of a report of a run that stopped: why, then what the rest is. */
    private void stoppedSection(StringBuilder b) {
        b.append("## The check did not finish\n\n");
        if (!stoppedFailures.isEmpty()) {
            b.append("The model check failed (")
                    .append(stoppedFailures.size())
                    .append(") - the 3.0 build stops on this model too. Fix these and run the check again:\n\n");
            for (String f : stoppedFailures)
                b.append("- ").append(f.replace("\n", " ")).append('\n');
            b.append('\n');
        }
        if (stoppedFailed > 0) {
            b.append(stoppedFailed)
                    .append(" artifact(s) could not be generated - the 3.0 build fails on them too.")
                    .append(stoppedNotes.isEmpty() ? "\n\n" : " The notes of the run:\n\n");
            for (String n : stoppedNotes)
                b.append("- ").append(n.replace("\n", " ")).append('\n');
            if (!stoppedNotes.isEmpty()) b.append('\n');
        }
        b.append("What follows is what was generated before the run stopped. The sections that say \"Not checked\"\n")
                .append("were not looked at: what the build would remove or no longer write, and the code of yours\n")
                .append("that uses it.\n\n");
    }

    /** gRPC clients whose methods the build changes (issue 485): noted under "Also", and counted. */
    private int grpcClientsChanged;

    /** A gRPC client whose methods change: its note, which the summary counts as well. */
    void grpcClientChanged(String text) {
        notes.add(text);
        grpcClientsChanged++;
    }

    int grpcClientsChanged() {
        return grpcClientsChanged;
    }

    private static Set<String> imports(String source) {
        Set<String> out = new LinkedHashSet<String>();
        for (String l : source.replace("\r\n", "\n").split("\n", -1)) {
            String t = l.trim();
            if (t.startsWith("import "))
                out.add(t.endsWith(";") ? t.substring(0, t.length() - 1).trim() : t);
        }
        return out;
    }

    /** Status counts, by the word that starts each status. */
    Map<String, Integer> counts() {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (String s : statuses.values()) {
            String word = s.replaceAll("[^A-Z].*$", "");
            Integer n = out.get(word);
            out.put(word, n == null ? 1 : n + 1);
        }
        return out;
    }

    List<String> withStatus(String word) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> en : statuses.entrySet()) {
            if (en.getValue().startsWith(word)) out.add(en.getKey());
        }
        return out;
    }

    Map<String, List<String>> droppedImports() {
        return droppedImports;
    }

    Map<String, List<String>> leftBehind() {
        return leftBehind;
    }

    List<String> removed() {
        return removed;
    }

    /** The report, as markdown: what to look at first, then the lists. */
    String report(String basePath) {
        StringBuilder b = new StringBuilder();
        b.append("# ElastiCORE migration check: the first 3.0 build of this project\n\n");
        b.append("Project: `")
                .append(basePath)
                .append("`. Nothing was written; this is what `elcore3` with\n")
                .append("`elasticore { output = 'v3' }` would do now (elasticore-migration-guide.md).\n\n");
        if (stopped) stoppedSection(b);
        b.append("## Summary\n\n");
        for (Map.Entry<String, Integer> en : counts().entrySet()) {
            b.append("- ")
                    .append(en.getKey())
                    .append(": ")
                    .append(en.getValue())
                    .append('\n');
        }
        b.append("- removed (the 3.0 code does not produce it): ")
                .append(stopped ? "not checked - the run stopped" : String.valueOf(removed.size()))
                .append('\n');
        b.append("- removed or no longer written, and used by your code: ")
                .append(stopped ? "not checked - the run stopped" : String.valueOf(usedLeftBehind()))
                .append('\n');
        b.append("- files that would lose an import your code may need: ")
                .append(droppedImports.size())
                .append('\n');
        b.append("- gRPC clients whose methods change (under \"Also\"): ")
                .append(stopped ? "not checked - the run stopped" : String.valueOf(grpcClientsChanged))
                .append('\n');

        b.append("\n## Generated files the 3.0 build removes or no longer writes, that your code uses\n\n");
        if (usedLeftBehind() == 0) {
            b.append(stopped ? NOT_CHECKED : "None.\n");
        } else {
            b.append("Code of yours that names one of these - or calls the domain helper's getter of a repository\n")
                    .append(
                            "(`helper.getCode()`), which goes with it - does not compile after the build. A repository the\n")
                    .append(
                            "3.0 code writes only for `@expose` / `@service`: for an entity your code reads and writes,\n")
                    .append(
                            "write `@repository` on its entity line (no service, no API), or `@service` / `@expose`.\n\n");
            for (Map.Entry<String, List<String>> en : removedUsers.entrySet()) {
                b.append("- `")
                        .append(en.getKey())
                        .append("` (removed) - used by ")
                        .append(String.join(", ", backquoted(en.getValue())))
                        .append('\n');
            }
            for (Map.Entry<String, List<String>> en : leftBehind.entrySet()) {
                if (en.getValue().isEmpty()) continue;
                b.append("- `")
                        .append(en.getKey())
                        .append("` (left as it is, no longer written) - used by ")
                        .append(String.join(", ", backquoted(en.getValue())))
                        .append('\n');
            }
        }

        section(
                b,
                "Conflicts - your edits and the 3.0 code change the same lines",
                "The build stops on these until the marks are resolved.",
                withStatus("CONFLICT"));
        section(
                b,
                "Kept as yours - the 3.0 code's changes to them do not merge",
                "Take the changes over by hand; the build's [elcore3] lines name them.",
                withStatus("KEPT"));
        section(
                b,
                "Left as the 2.x code - edited, and their base cannot be confirmed",
                "The build neither merges nor rewrites these: they keep the 2.x code, and what calls them may"
                        + " no longer fit the 3.0 code around them. Move what you wrote into a file of your own (or the"
                        + " DSL), delete the file, and build again to get the 3.0 one.",
                withStatus("SKIP(user-modified"));

        b.append("\n## Imports the build would take out of your files\n\n");
        if (droppedImports.isEmpty()) {
            b.append("None.\n");
        } else {
            b.append(
                            "An import the generated code no longer needs goes - from a merged file, and from one whose code\n")
                    .append(
                            "of yours is in preserved blocks, which keep their lines and not the imports above them. Code\n")
                    .append("of yours that used it does not compile: write the import in the preserved block under\n")
                    .append("`package` (elasticore-dev-guide.md, preserved blocks).\n\n");
            for (Map.Entry<String, List<String>> en : droppedImports.entrySet()) {
                b.append("- `").append(en.getKey()).append("`: ");
                b.append(String.join(", ", backquoted(en.getValue()))).append('\n');
            }
        }

        b.append("\n## Files an older generator stamped that the 3.0 code does not write\n\n");
        if (leftBehind.isEmpty()) {
            b.append(stopped ? NOT_CHECKED : "None.\n");
        } else {
            b.append("They stay on disk as they are; delete one nothing uses.\n\n");
            for (Map.Entry<String, List<String>> en : leftBehind.entrySet()) {
                b.append("- `")
                        .append(en.getKey())
                        .append('`')
                        .append(en.getValue().isEmpty() ? " - nothing of yours uses it" : " - used (above)")
                        .append('\n');
            }
        }

        if (stopped && removed.isEmpty()) {
            b.append("\n## Removed - the 3.0 code does not produce them\n\n").append(NOT_CHECKED);
        } else {
            section(b, "Removed - the 3.0 code does not produce them", "Unedited generated files.", removed);
        }
        if (!notChecked.isEmpty()) {
            section(
                    b,
                    "Not checked - written by the DDL step or as orm.xml",
                    "The check runs neither step; the build writes these before it removes what is stale.",
                    notChecked);
        }
        if (!notes.isEmpty()) {
            b.append("\n## Also\n\n");
            for (String n : notes) b.append("- ").append(n).append('\n');
        }
        return b.toString();
    }

    int usedLeftBehind() {
        int n = removedUsers.size();
        for (List<String> users : leftBehind.values()) if (!users.isEmpty()) n++;
        return n;
    }

    private static void section(StringBuilder b, String title, String what, List<String> files) {
        b.append("\n## ").append(title).append("\n\n");
        if (files.isEmpty()) {
            b.append("None.\n");
            return;
        }
        b.append(what).append("\n\n");
        for (String f : files) b.append("- `").append(f).append("`\n");
    }

    private static List<String> backquoted(List<String> items) {
        List<String> out = new ArrayList<String>();
        for (String i : items) out.add("`" + i + "`");
        return out;
    }

    /** Writes the report under build/elasticore; false when it cannot. */
    static boolean write(File file, String text) {
        try {
            File dir = file.getParentFile();
            if (dir != null && !dir.exists() && !dir.mkdirs()) return false;
            java.nio.file.Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (java.io.IOException e) {
            return false;
        }
    }
}
