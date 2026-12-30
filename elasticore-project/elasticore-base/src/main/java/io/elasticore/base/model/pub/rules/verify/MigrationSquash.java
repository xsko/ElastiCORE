package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.EnumKeyCodes;
import io.elasticore.base.model.pub.rules.schema.SchemaDiff;
import io.elasticore.base.util.BuildDir;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The migrations not committed yet, made into one for each database
 * (elcoreDdl --squash).
 *
 * A build writes a migration for every change of a table, so a session of
 * trying things out - a continuous build above all - leaves a file for each
 * step, and a column that was added and renamed on the way. The new migration
 * goes from the schema of the last commit to the schema the migrations build
 * now: two schema-state.json, the one in git's HEAD and the one on disk. No
 * table is read off the model or the code, so it is the same for every mode,
 * language and generation, and the state on disk stays as it is.
 *
 * A committed migration is never touched: another database may have run it, and
 * Flyway refuses a history whose files changed. Nor is one ElastiCORE did not
 * write as it is now - edited since, or the developer's own. And the state of
 * the last commit has to be the one the migrations of the last commit build:
 * committed apart from them, the difference is not what the open ones do. Each
 * of these stops the squash with nothing changed. The histories - the
 * project's, and each domain's with a database of its own - are planned first
 * and changed together, or not at all.
 */
final class MigrationSquash {

    /**
     * What each run did to a history, a line each: the hash of the file it wrote (- for the state alone), the
     * hashes of the state before and after, and the path. How an edited migration is told, and which state each
     * goes from.
     */
    private static final String RECORD = BuildDir.file("ddl/migrations.txt");

    /** Where the migrations a squash replaced are kept, under the version of the one that took their place. */
    private static final String REPLACED = BuildDir.file("ddl/squashed/");

    private static final String STATE = "schema-state.json";

    /** The state before a history's first migration. */
    private static final String NONE = "-";

    private final File projectRoot;
    private final String version;
    private final List<Written> record;
    /** Whether the migrations write their names in upper case; the states never do. */
    private final boolean upperCase;

    private final List<String> problems = new ArrayList<String>();
    private final List<String> messages = new ArrayList<String>();

    private final Map<File, String> planned = new LinkedHashMap<File, String>();
    private final Set<File> replaced = new LinkedHashSet<File>();
    /** Said, and recorded, once the files are changed. */
    private final List<Runnable> said = new ArrayList<Runnable>();

    private final List<Written> toRecord = new ArrayList<Written>();

    MigrationSquash(File projectRoot, String version, boolean upperCase) throws IOException {
        this.upperCase = upperCase;
        this.projectRoot = projectRoot.getAbsoluteFile();
        this.version = version;
        this.record = readRecord(this.projectRoot);
    }

    /** Why nothing was changed; empty when it was, or when there was nothing to do. */
    List<String> problems() {
        return problems;
    }

    /** What the new migrations leave to review. */
    List<String> messages() {
        return messages;
    }

    /**
     * Plans one history: the migrations under {@code dir} ({db}/V..., beside the state). Changes nothing.
     *
     * @param name whose tables they are, as a migration's first line says it
     * @param comments whether the DDL says what the columns hold (ddl comments)
     */
    void plan(File dir, String name, boolean comments) throws IOException {
        File stateFile = new File(dir, STATE);
        if (!stateFile.isFile()) {
            say(String.format(
                    "%s has no %s - no migration was written yet, so there is nothing to squash",
                    relative(dir), STATE));
            return;
        }
        Git git = new Git(dir);
        if (!git.insideWorkTree()) {
            refuse(String.format(
                    "%s is not in a git repository (or git is not on the PATH) - which migrations are"
                            + " committed cannot be told",
                    relative(dir)));
            return;
        }
        if (git.ignores(STATE)) {
            refuse(relative(stateFile) + " is ignored by git - a migration git does not keep cannot be told from one"
                    + " that is not committed yet");
            return;
        }
        Set<String> besideState = git.committed(dir);
        String was = besideState.contains(STATE) ? git.show(STATE) : null;
        Schema base = new Schema();
        Schema now;
        try {
            now = Schema.fromJson(read(stateFile));
            if (was != null) base = Schema.fromJson(was);
            // A table whose last label went in this session has no comment left to tell it by.
            for (io.elasticore.base.model.pub.rules.schema.Table t : base.tables()) {
                io.elasticore.base.model.pub.rules.schema.Table same = now.table(t.name);
                if (comments && t.comments() && same != null) same.comments(true);
            }
            if (upperCase) {
                now = now.upperCase();
                base = base.upperCase();
            }
        } catch (RuntimeException e) {
            refuse(String.format("%s cannot be read (%s)", relative(stateFile), e.getMessage()));
            return;
        }
        if (was == null && (DdlRun.hasOwnHistory(dir) || !now.takenOver().isEmpty())) {
            refuseBaseline(stateFile);
            return;
        }
        if (was != null && now.enumColumns() && !base.enumColumns()) {
            refuse("the migrations of this session give the columns of enumerations the names of the DSL ("
                    + relative(stateFile)
                    + ", \"enumColumns\"), which is made once - commit them as they are, and squash"
                    + " what comes after");
            return;
        }
        String from = was == null ? NONE : hash(was);
        String to = stateHash(stateFile);

        List<SchemaDiff.Change> changes = SchemaDiff.between(base, now);
        Map<File, String> mine = new LinkedHashMap<File, String>();
        List<File> old = new ArrayList<File>();
        Set<Database> changed = new LinkedHashSet<Database>();
        for (Database db : Database.values()) {
            if (!now.databases().contains(db.id)) continue;
            File vendorDir = new File(dir, db.id);
            Set<String> inHead = vendorDir.isDirectory() ? git.committed(vendorDir) : new TreeSet<String>();
            List<File> open = new ArrayList<File>();
            for (File f : migrations(vendorDir)) if (!inHead.contains(f.getName())) open.add(f);
            for (File f : open) if (!asWritten(f, stateFile)) return;
            for (File f : open) {
                if (!read(f).contains(EnumKeyCodes.SAID)) continue;
                refuse(relative(f) + " has statements for the rows of before 3.1 that are said once - commit it as it"
                        + " is, and squash what comes after");
                return;
            }
            if (!follows(from, to, vendorDir, stateFile, inHead, open)) return;
            if (!lastOfItsHistory(open, inHead, besideState, dir)) return;

            File target;
            String text;
            if (!base.databases().contains(db.id)) {
                for (String n : inHead) {
                    if (!isMigration(n)) continue;
                    refuseBaseline(stateFile);
                    return;
                }
                target = new File(vendorDir, DdlRun.initName(version));
                text = DdlRun.initText(name, now, db);
            } else {
                List<SchemaDiff.Change> its = SchemaDiff.on(changes, db);
                target = new File(vendorDir, DdlRun.changeName(version, its));
                text = its.isEmpty() ? null : DdlRun.changeText(name, its, now, db);
            }
            // One that says it all already stays as it is.
            if (text != null && open.size() == 1 && plain(text).equals(plain(read(open.get(0))))) continue;
            if (text != null) {
                for (File f : migrations(vendorDir)) {
                    if (open.contains(f) || !f.getName().startsWith("V" + version + "__")) continue;
                    refuse(relative(f) + " has this run's version already - run it again");
                    return;
                }
                mine.put(target, text);
                changed.add(db);
            }
            old.addAll(open);
        }
        if (mine.isEmpty() && old.isEmpty()) {
            say(relative(dir) + ": nothing to squash");
            return;
        }
        planned.putAll(mine);
        replaced.addAll(old);
        for (Map.Entry<File, String> en : mine.entrySet()) {
            toRecord.add(new Written(hash(en.getValue()), from, to, relative(en.getKey())));
        }
        said.add(() -> {
            messages.addAll(DdlRun.reviews(changes, changed, relative(dir), version));
            say(String.format(
                    "%s: %d not committed -> %d. A database that already ran the replaced ones has to be made"
                            + " again (Flyway: applied migration not resolved locally); they are kept in %s",
                    relative(dir), old.size(), mine.size(), REPLACED + version));
        });
    }

    /** Makes the change of every history planned - all of it, or none: when one was refused, or a file cannot be. */
    void apply() throws IOException {
        if (!problems.isEmpty() || (planned.isEmpty() && replaced.isEmpty())) return;
        Map<File, File> kept = new LinkedHashMap<File, File>();
        for (File f : replaced) {
            // A module outside the project keeps its whole path, without the drive's colon.
            File copy =
                    new File(projectRoot, REPLACED + version + "/" + relative(f).replace(":", ""));
            Files.createDirectories(copy.getParentFile().toPath());
            Files.copy(f.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            kept.put(f, copy);
        }
        try {
            for (Map.Entry<File, String> en : planned.entrySet()) {
                Files.write(en.getKey().toPath(), en.getValue().getBytes(StandardCharsets.UTF_8));
            }
            for (File f : replaced) if (!planned.containsKey(f)) Files.delete(f.toPath());
        } catch (IOException e) {
            for (File f : planned.keySet()) if (!replaced.contains(f)) Files.deleteIfExists(f.toPath());
            for (Map.Entry<File, File> en : kept.entrySet()) {
                // One that could not be deleted is there as it was.
                if (en.getKey().isFile() && !planned.containsKey(en.getKey())) continue;
                Files.copy(en.getValue().toPath(), en.getKey().toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            throw new IOException("the migrations could not be replaced and are as they were - " + e, e);
        }
        write(projectRoot, toRecord);
        for (File f : replaced) {
            if (!planned.containsKey(f)) System.out.println("    migration    " + relative(f) + "  REPLACED");
        }
        for (File f : planned.keySet()) System.out.println("    migration    " + relative(f) + "  WROTE");
        for (Runnable r : said) r.run();
    }

    // ---- what a squash may replace -------------------------------------------------

    /** Whether a migration is what ElastiCORE wrote, by the record of it. */
    private boolean asWritten(File f, File stateFile) throws IOException {
        Written w = writtenOf(f);
        if (w != null && w.file.equals(hash(read(f)))) return true;
        refuse(
                w != null
                        ? relative(f) + " was edited after ElastiCORE wrote it. Keep your part, delete the file and run"
                                + " it again - the new migration has the file's change of the model - then put your part in"
                        : relative(f) + " is not known to be ElastiCORE's (" + RECORD
                                + " has no record of it). If it is"
                                + " your own, take it out, run it again, and put it back under a version after the new"
                                + " one's. If ElastiCORE wrote it and the build directory was cleaned since: delete the"
                                + " migrations not committed, restore " + relative(stateFile)
                                + " from git, and build - that writes the one");
        return false;
    }

    /**
     * Whether the open migrations go on from the last commit's state: each from a state the record leads to from
     * there, and to the one on disk. Not where the state was committed without its migration (git commit -a
     * leaves a new file out) or a migration without its state - what the two states differ by is not what the
     * open migrations do then, and one would be lost or made twice.
     */
    private boolean follows(
            String from, String to, File vendorDir, File stateFile, Set<String> inHead, List<File> open) {
        List<Written> steps = new ArrayList<Written>();
        for (Written w : record) {
            // A step whose migration for this database is committed is behind the commit's state, not after it.
            if (!w.path.equals(relative(stateFile)) || committed(w, vendorDir, inHead)) continue;
            steps.add(w);
        }
        Set<String> reached = new LinkedHashSet<String>();
        reached.add(from);
        for (boolean more = true; more; ) {
            more = false;
            for (Written w : steps) if (reached.contains(w.before)) more |= reached.add(w.after);
        }
        boolean all = reached.contains(to) && !behind(from, stateFile, vendorDir, inHead);
        for (File f : open) {
            Written w = writtenOf(f);
            all &= w != null && reached.contains(w.before);
        }
        if (all) return true;
        refuse("the last commit has " + relative(stateFile) + " and the migrations in " + relative(vendorDir)
                + " of different builds - one was committed without the other. Commit them together (git add "
                + relative(stateFile.getParentFile()) + ") first");
        return false;
    }

    /** Whether the last committed migration built a state the committed one is not, nor comes after. */
    private boolean behind(String from, File stateFile, File vendorDir, Set<String> inHead) {
        String last = null;
        for (String n : inHead) {
            if (isMigration(n) && (last == null || compareVersions(n, last) > 0)) last = n;
        }
        Written w = last == null ? null : writtenOf(new File(vendorDir, last));
        if (w == null) return false;
        Set<String> reached = new LinkedHashSet<String>();
        reached.add(w.after);
        for (boolean more = true; more; ) {
            more = false;
            for (Written step : record) {
                if (step.path.equals(relative(stateFile)) && reached.contains(step.before)) {
                    more |= reached.add(step.after);
                }
            }
        }
        return !reached.contains(from);
    }

    private boolean committed(Written step, File vendorDir, Set<String> inHead) {
        for (Written w : record) {
            if (!w.before.equals(step.before) || !w.after.equals(step.after)) continue;
            for (String n : inHead) if (w.path.equals(relative(new File(vendorDir, n)))) return true;
        }
        return false;
    }

    /**
     * Whether no committed migration comes after an open one: the new migration takes a later version, so what
     * was between them would run before the change it may need.
     */
    private boolean lastOfItsHistory(List<File> open, Set<String> inHead, Set<String> besideState, File dir) {
        for (File f : open) {
            for (Set<String> names : Arrays.asList(inHead, besideState)) {
                for (String n : names) {
                    if (!isMigration(n) || compareVersions(n, f.getName()) <= 0) continue;
                    refuse(n + " is committed and comes after " + relative(f) + ", which is not - in one with a later"
                            + " version, the change would run after it. Commit the migrations in " + relative(dir)
                            + " as they are");
                    return false;
                }
            }
        }
        return true;
    }

    /** As Flyway orders them: V1.2__x before V1.10__x before V20260101000000__x. */
    static int compareVersions(String a, String b) {
        String[] x = versionOf(a);
        String[] y = versionOf(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            BigInteger p = i < x.length ? new BigInteger(x[i]) : BigInteger.ZERO;
            BigInteger q = i < y.length ? new BigInteger(y[i]) : BigInteger.ZERO;
            int c = p.compareTo(q);
            if (c != 0) return c;
        }
        return 0;
    }

    private static String[] versionOf(String name) {
        int end = name.indexOf("__");
        String v = name.substring(1, end < 0 ? name.length() : end);
        return v.matches("\\d+([._]\\d+)*") ? v.split("[._]", -1) : new String[] {"0"};
    }

    // ---- the record ----------------------------------------------------------------

    /** One line of the record. */
    private static final class Written {
        final String file;
        final String before;
        final String after;
        final String path;

        Written(String file, String before, String after, String path) {
            this.file = file;
            this.before = before;
            this.after = after;
            this.path = path;
        }
    }

    /** The last one said of a file: one written again by a later run. */
    private Written writtenOf(File f) {
        Written last = null;
        for (Written w : record) if (w.path.equals(relative(f))) last = w;
        return last;
    }

    /**
     * Remembers what a build did to a history: the step of its state, and each migration of that step as it was
     * written.
     *
     * @param before the state's {@link #stateHash} as the build found it
     */
    static void record(File projectRoot, File stateFile, String before, Map<File, String> migrations)
            throws IOException {
        File root = projectRoot.getAbsoluteFile();
        String after = stateHash(stateFile);
        List<Written> lines = new ArrayList<Written>();
        lines.add(new Written(NONE, before, after, relative(root, stateFile)));
        for (Map.Entry<File, String> en : migrations.entrySet()) {
            lines.add(new Written(hash(en.getValue()), before, after, relative(root, en.getKey())));
        }
        write(root, lines);
    }

    /** The state on disk, by its text; that of a history not begun when there is none. */
    static String stateHash(File stateFile) throws IOException {
        return stateFile.isFile() ? hash(read(stateFile)) : NONE;
    }

    private static void write(File root, List<Written> lines) throws IOException {
        File file = new File(root, RECORD);
        Files.createDirectories(file.getParentFile().toPath());
        StringBuilder sb = new StringBuilder();
        for (Written w : lines) {
            sb.append(String.join(" ", w.file, w.before, w.after, w.path)).append('\n');
        }
        Files.write(
                file.toPath(),
                sb.toString().getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }

    private static List<Written> readRecord(File root) throws IOException {
        List<Written> out = new ArrayList<Written>();
        File file = new File(root, RECORD);
        if (!file.isFile()) return out;
        for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            String[] p = line.split(" ", 4);
            if (p.length == 4) out.add(new Written(p[0], p[1], p[2], p[3]));
        }
        return out;
    }

    private static String hash(String text) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256").digest(plain(text).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- files and words -----------------------------------------------------------

    /** Line endings aside: an editor's or git's are not an edit. */
    private static String plain(String text) {
        return text.replace("\r\n", "\n");
    }

    private static boolean isMigration(String name) {
        return name.startsWith("V") && name.endsWith(".sql");
    }

    private static List<File> migrations(File vendorDir) {
        List<File> out = new ArrayList<File>();
        File[] all = vendorDir.listFiles();
        if (all == null) return out;
        Arrays.sort(all);
        for (File f : all) if (f.isFile() && isMigration(f.getName())) out.add(f);
        return out;
    }

    private void refuseBaseline(File stateFile) {
        refuse(relative(stateFile) + " follows a history older than it (-PddlBaseline) and is not committed yet -"
                + " commit it as it was then, so the change since can be told");
    }

    private void refuse(String why) {
        problems.add("[elcore3] ddl: " + why + "; no migration was changed");
    }

    private static void say(String what) {
        System.out.println("[elcore3] ddl: " + what);
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private String relative(File f) {
        return relative(projectRoot, f);
    }

    private static String relative(File root, File f) {
        String p = f.getAbsolutePath().replace('\\', '/');
        String r = root.getAbsolutePath().replace('\\', '/');
        return p.startsWith(r + "/") ? p.substring(r.length() + 1) : p;
    }

    /** What the squash asks git, from a directory of the project; it changes nothing there. */
    private static final class Git {
        private final File dir;

        Git(File dir) {
            this.dir = dir;
        }

        boolean insideWorkTree() throws IOException {
            try {
                return run(dir, "rev-parse", "--is-inside-work-tree") != null;
            } catch (GitNotFound e) {
                return false;
            }
        }

        boolean ignores(String name) throws IOException {
            return run(dir, "check-ignore", "-q", name) != null;
        }

        /** The names HEAD has in a directory; none before the first commit. */
        Set<String> committed(File in) throws IOException {
            Set<String> out = new TreeSet<String>();
            if (run(in, "rev-parse", "--verify", "-q", "HEAD") == null) return out;
            String names = run(in, "ls-tree", "--name-only", "-z", "HEAD");
            if (names == null) throw new IOException("git ls-tree failed in " + in);
            for (String n : names.split("\0", -1)) if (!n.isEmpty()) out.add(n);
            return out;
        }

        /** A file of HEAD, beside the ones this looks at. */
        String show(String name) throws IOException {
            String text = run(dir, "show", "HEAD:./" + name);
            if (text == null) throw new IOException("git show failed for " + name + " in " + dir);
            return text;
        }

        /** What the command printed, or null when it answered with another code than 0. */
        private static String run(File in, String... args) throws IOException {
            List<String> command = new ArrayList<String>(Arrays.asList("git", "-C", in.getAbsolutePath()));
            command.addAll(Arrays.asList(args));
            Process p;
            try {
                // git says what is wrong itself: to the build's log.
                p = new ProcessBuilder(command)
                        .redirectError(ProcessBuilder.Redirect.INHERIT)
                        .start();
            } catch (IOException e) {
                throw new GitNotFound(e);
            }
            p.getOutputStream().close();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream printed = p.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int n = printed.read(buffer); n >= 0; n = printed.read(buffer)) bytes.write(buffer, 0, n);
            }
            try {
                return p.waitFor() == 0 ? new String(bytes.toByteArray(), StandardCharsets.UTF_8) : null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted waiting for git", e);
            }
        }
    }

    private static final class GitNotFound extends IOException {
        private static final long serialVersionUID = 1L;

        GitNotFound(IOException cause) {
            super(cause);
        }
    }
}
