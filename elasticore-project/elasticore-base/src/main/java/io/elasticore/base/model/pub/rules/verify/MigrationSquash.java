package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.SchemaDiff;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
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
 * write as it is now - edited since, or the developer's own - which stops the
 * squash and is named. What is replaced is copied into the build directory.
 */
final class MigrationSquash {

    /** The migrations ElastiCORE wrote, each with the hash of what it wrote: how an edited one is told. */
    private static final String RECORD = "build/elasticore/ddl/migrations.txt";

    /** Where the migrations a squash replaced are kept, under the version of the one that took their place. */
    private static final String REPLACED = "build/elasticore/ddl/squashed/";

    private static final String STATE = "schema-state.json";

    private final File projectRoot;
    private final String version;
    private final List<String> problems = new ArrayList<String>();
    private final List<String> messages = new ArrayList<String>();

    MigrationSquash(File projectRoot, String version) {
        this.projectRoot = projectRoot.getAbsoluteFile();
        this.version = version;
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
     * One history: the migrations under {@code dir} ({db}/V..., beside the state).
     *
     * @param name whose tables they are, as a migration's first line says it
     */
    void run(File dir, String name) throws IOException {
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
        Schema now;
        Schema base = new Schema();
        boolean committed = git.committed(dir).contains(STATE);
        try {
            now = Schema.fromJson(read(stateFile));
            if (committed) base = Schema.fromJson(git.show(STATE));
        } catch (RuntimeException e) {
            refuse(String.format("%s cannot be read (%s)", relative(stateFile), e.getMessage()));
            return;
        }
        if (!committed && (DdlRun.hasOwnHistory(dir) || !now.takenOver().isEmpty())) {
            refuseBaseline(stateFile);
            return;
        }

        List<SchemaDiff.Change> changes = SchemaDiff.between(base, now);
        Map<File, String> planned = new LinkedHashMap<File, String>();
        List<File> replaced = new ArrayList<File>();
        Set<Database> changed = new LinkedHashSet<Database>();
        for (Database db : Database.values()) {
            if (!now.databases().contains(db.id)) continue;
            File vendorDir = new File(dir, db.id);
            Set<String> inHead = vendorDir.isDirectory() ? git.committed(vendorDir) : new TreeSet<String>();
            List<File> open = new ArrayList<File>();
            for (File f : migrations(vendorDir)) if (!inHead.contains(f.getName())) open.add(f);
            for (File f : open) if (!asWritten(f)) return;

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
                List<SchemaDiff.Change> mine = SchemaDiff.on(changes, db);
                target = new File(vendorDir, DdlRun.changeName(version, mine));
                text = mine.isEmpty() ? null : DdlRun.changeText(name, mine, now, db);
            }
            // One that says it all already stays as it is.
            if (text != null && open.size() == 1 && plain(text).equals(plain(read(open.get(0))))) continue;
            if (text != null) {
                planned.put(target, text);
                changed.add(db);
            }
            replaced.addAll(open);
        }
        if (planned.isEmpty() && replaced.isEmpty()) {
            say(relative(dir) + ": nothing to squash");
            return;
        }
        for (File target : planned.keySet()) {
            for (File f : migrations(target.getParentFile())) {
                if (replaced.contains(f) || !f.getName().startsWith("V" + version + "__")) continue;
                refuse(relative(f) + " has this run's version already - run it again");
                return;
            }
        }
        replace(planned, replaced);
        messages.addAll(DdlRun.reviews(changes, changed, relative(dir), version));
        say(String.format(
                "%s: %d not committed -> %d. A database that already ran the replaced ones has to be made"
                        + " again (Flyway: applied migration not resolved locally); they are kept in %s",
                relative(dir), replaced.size(), planned.size(), REPLACED + version));
    }

    /** The new ones written, then the old ones taken out - each copied first, so nothing is lost on the way. */
    private void replace(Map<File, String> planned, List<File> replaced) throws IOException {
        for (File f : replaced) {
            File kept = new File(projectRoot, REPLACED + version + "/" + relative(f));
            Files.createDirectories(kept.getParentFile().toPath());
            Files.copy(f.toPath(), kept.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        List<File> written = new ArrayList<File>();
        try {
            for (Map.Entry<File, String> en : planned.entrySet()) {
                if (!replaced.contains(en.getKey())) written.add(en.getKey());
                Files.write(en.getKey().toPath(), en.getValue().getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            for (File f : written) Files.deleteIfExists(f.toPath());
            throw e;
        }
        for (File f : replaced) {
            if (planned.containsKey(f)) continue;
            Files.delete(f.toPath());
            System.out.println("    migration    " + relative(f) + "  REPLACED");
        }
        for (Map.Entry<File, String> en : planned.entrySet()) {
            record(projectRoot, en.getKey(), en.getValue());
            System.out.println("    migration    " + relative(en.getKey()) + "  WROTE");
        }
    }

    /** Whether a migration is what ElastiCORE wrote, by the record of it; one that is not stops the squash. */
    private boolean asWritten(File f) throws IOException {
        String was = null;
        File record = new File(projectRoot, RECORD);
        if (record.isFile()) {
            for (String line : Files.readAllLines(record.toPath(), StandardCharsets.UTF_8)) {
                int space = line.indexOf(' ');
                // The last one said: a file written again by a later run.
                if (space > 0 && line.substring(space + 1).equals(relative(f))) was = line.substring(0, space);
            }
        }
        if (was != null && was.equals(hash(read(f)))) return true;
        refuse(
                was != null
                        ? relative(f)
                                + " was edited after ElastiCORE wrote it. Keep your part, delete the file and run it"
                                + " again - the new migration has the file's change of the model - then put your part in"
                        : relative(f) + " is not known to be ElastiCORE's (" + RECORD
                                + " has no record of it: it is your own,"
                                + " or the build directory was cleaned since). Commit it if it is your own; delete it if"
                                + " ElastiCORE wrote it - the new migration has its change of the model - and run it again");
        return false;
    }

    /** Remembers a migration as ElastiCORE wrote it: what a later squash may replace. */
    static void record(File projectRoot, File migration, String text) throws IOException {
        File record = new File(projectRoot, RECORD);
        Files.createDirectories(record.getParentFile().toPath());
        String line = hash(text) + " " + relative(projectRoot, migration) + "\n";
        Files.write(
                record.toPath(),
                line.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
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
            for (String n : names.split("\0")) if (!n.isEmpty()) out.add(n);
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
            try (InputStream in2 = p.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int n = in2.read(buffer); n >= 0; n = in2.read(buffer)) bytes.write(buffer, 0, n);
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
