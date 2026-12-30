package io.elasticore.base.model.pub.rules.verify;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The generated files that change their module: the blueprint of their domain was put into another one, or its
 * namespace names another (control: web://...). Written anew in the module they are in now, the class would be there
 * twice, and what the developer wrote in it would stay in the old one. So the file goes along at the moment the run
 * writes it in its new place, with its merge base, and is then written as if it had always been there.
 *
 * A file goes when the run writes the same path below another module's folder, does not know one there yet, and the
 * module it was in has no use for it any more. What the developer wrote as files of their own stays where they put it.
 */
final class MovedFiles {

    private final File project;
    private final GeneratedCache cache;
    /** The folders of the modules a file can come from, as the base names them: "app/", "" for the project itself. */
    private final Set<String> modules = new LinkedHashSet<String>();
    /** A run that writes nothing: what would go is read where it is. */
    private final boolean dry;

    /** New file -> the one it is read from, in a run that writes nothing. */
    private final Map<File, File> going = new LinkedHashMap<File, File>();

    /** What went from one module to another. */
    private static final class Move {
        final String from;
        final String to;
        final Set<String> domains = new TreeSet<String>();
        /** The paths below the module's folder. */
        final Set<String> paths = new TreeSet<String>();

        final List<String> histories = new ArrayList<String>();

        Move(String from, String to) {
            this.from = from;
            this.to = to;
        }
    }

    private final Map<String, Move> moves = new LinkedHashMap<String, Move>();

    /**
     * @param told the modules of the run, as the base names them
     * @param beside folders next to them: a module whose last domain went is no longer told, and what was stamped
     *     there - merge = false, or the code 2.x generated - no base names
     */
    MovedFiles(File project, GeneratedCache cache, Collection<String> told, Collection<File> beside, boolean dry) {
        this.project = project.getAbsoluteFile();
        this.cache = cache;
        this.dry = dry;
        modules.addAll(told);
        if (cache != null) {
            for (String path : cache.paths()) {
                int src = ("/" + path).indexOf("/src/");
                if (src >= 0) modules.add(path.substring(0, src));
            }
        }
        for (File dir : beside) {
            if (new File(dir, "src").isDirectory() && prefix(dir).endsWith("/")) modules.add(prefix(dir));
        }
    }

    /** The folders a file can come from, as the base names them. */
    Set<String> modules() {
        return modules;
    }

    /**
     * Brings the file along, where another module has it.
     *
     * @param key the file as the base names it, which does not know it
     * @param domain the domain it is of, for the message; null when it is of several
     * @param stays whether a file of another module, as the base names it, goes on being written there
     * @param always whether a file at this path is the generator's, with no stamp to say so
     */
    void bring(String key, File file, String domain, Predicate<String> stays, boolean always) throws IOException {
        if (inAnotherCase(key, file, always)) return;
        int src = ("/" + key).indexOf("/src/");
        if (src < 0) return;
        String rest = key.substring(src);
        for (String module : modules) {
            String was = module + rest;
            if (was.equals(key)) continue;
            File old = new File(project, was);
            boolean known = cache != null && cache.get(was) != null;
            // Put there by hand already, only its base was left; otherwise it is here to be moved.
            if (file.isFile() ? !known || old.isFile() : !old.isFile() || !(known || always || generated(old)))
                continue;
            if (stays.test(was)) continue;
            if (old.isFile()) {
                if (dry) going.put(canonical(file), old);
                else move(old, file);
            }
            if (known) cache.rename(was, key);
            Move m = between(module, key.substring(0, src));
            if (domain != null) m.domains.add(domain);
            m.paths.add(rest);
            return;
        }
    }

    /**
     * Where a disk keeps one file for two cases (Windows, macOS), an entity renamed from Bomitem to BomItem finds the
     * file of its old name in its place: the same file, which takes the new name and keeps its base. Left alone, it
     * was somebody else's to the one that writes, and no longer used to the one that removes.
     */
    private boolean inAnotherCase(String key, File file, boolean always) throws IOException {
        if (!file.isFile()) return false;
        String name = file.toPath().toRealPath().getFileName().toString();
        if (name.equals(file.getName()) || !name.equalsIgnoreCase(file.getName())) return false;
        String was = key.substring(0, key.length() - file.getName().length()) + name;
        boolean known = cache != null && cache.get(was) != null;
        if (!known && !always && !generated(file)) return false;
        if (!dry) {
            // In two steps: to one file system or another, the two names are the same one.
            File aside = new File(file.getParentFile(), name + ".renamed");
            move(file, aside);
            move(aside, file);
        }
        if (known) cache.rename(was, key);
        return true;
    }

    /**
     * Brings along the history of a domain with a database of its own (ddl.separate): its migrations and the state
     * they build, which are beside its blueprint. Started again in the new module, the first migration would create
     * the tables the database has.
     *
     * @param now the module the domain is in, its folder's canonical path
     * @return the module whose history the run reads: the new one, or, in a run that writes nothing, the old one
     */
    String bringHistory(String domain, String now) throws IOException {
        String dir = "src/main/resources/db/" + domain + "/migration";
        if (new File(now, dir).isDirectory()) return now;
        Set<File> roots = new LinkedHashSet<File>();
        for (String module : modules) roots.add(canonical(new File(project, module)));
        for (File root : roots) {
            File history = new File(root, dir);
            if (!new File(history, "schema-state.json").isFile() || root.equals(canonical(new File(now)))) continue;
            if (new File(root, "src/main/resources/blueprint/" + domain + "/env.yml").isFile()) continue;
            Move m = between(prefix(root), prefix(new File(now)));
            m.domains.add(domain);
            m.histories.add("db/" + domain + "/migration");
            if (dry) return root.getPath();
            // The folder in one go: a history is there whole, or not at all.
            move(history, new File(now, dir));
            return now;
        }
        return now;
    }

    /** Where a file's text is read: where it is, or, in a run that writes nothing, where it comes from. */
    File onDisk(File file) {
        File old = going.isEmpty() ? null : going.get(canonical(file));
        return old == null ? file : old;
    }

    /** The files a build would move: new -> old. Empty but in a run that writes nothing. */
    Map<File, File> going() {
        return going;
    }

    /**
     * What went where, a line for each two modules, with the developer's own files in the old one that are in the
     * packages of what went, or use it, or are named after the domain (a translation of its messages): they may have
     * to go too, and that is the developer's to say.
     */
    List<String> lines() {
        List<String> out = new ArrayList<String>();
        for (Move m : moves.values()) {
            StringBuilder line = new StringBuilder("[elcore3] moved: ");
            if (!m.paths.isEmpty()) line.append(m.paths.size()).append(" generated file(s)");
            for (String h : m.histories)
                line.append(line.charAt(line.length() - 1) == ' ' ? "" : " and ")
                        .append(h);
            if (!m.domains.isEmpty()) line.append(" of ").append(String.join(", ", m.domains));
            line.append(" from ").append(place(m.from)).append(" to ").append(place(m.to));
            line.append(", with what you wrote in them");
            List<String> yours = handWritten(m);
            if (!yours.isEmpty()) {
                int shown = Math.min(yours.size(), 20);
                line.append("; written by hand and left in ")
                        .append(place(m.from))
                        .append(": ");
                line.append(String.join(", ", yours.subList(0, shown)));
                if (shown < yours.size())
                    line.append(" and ").append(yours.size() - shown).append(" more");
            }
            out.add(line.toString());
        }
        return out;
    }

    private List<String> handWritten(Move m) {
        // Class -> its package, of the sources that went; the folders of the other files.
        Map<String, String> classes = new LinkedHashMap<String, String>();
        Set<String> folders = new LinkedHashSet<String>();
        for (String path : m.paths) {
            if (!isSource(path)) {
                folders.add(path.substring(0, path.lastIndexOf('/')));
                continue;
            }
            String name = path.substring(path.lastIndexOf('/') + 1, path.lastIndexOf('.'));
            classes.put(name, LeftOutModules.packageOf(path, ""));
        }
        List<String> out = new ArrayList<String>();
        File src = new File(project, m.from + "src");
        if (!src.isDirectory()) return out;
        List<Path> files;
        try (Stream<Path> all = Files.walk(src.toPath())) {
            files = all.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
        } catch (IOException | java.io.UncheckedIOException e) {
            return out;
        }
        for (Path p : files) {
            String path = "src/" + src.toPath().relativize(p).toString().replace('\\', '/');
            if (m.paths.contains(path) || (cache != null && cache.get(m.from + path) != null)) continue;
            if (isSource(path)) {
                String text = text(p.toFile());
                if (!generated(text) && belongs(text, classes)) out.add(path);
            } else if (folders.contains(path.substring(0, path.lastIndexOf('/')))) {
                for (String domain : m.domains) {
                    if (path.substring(path.lastIndexOf('/') + 1).startsWith(domain + "-") && !generated(p.toFile())) {
                        out.add(path);
                    }
                }
            }
        }
        return out;
    }

    private static boolean isSource(String path) {
        return path.endsWith(".java") || path.endsWith(".kt");
    }

    /** Whether a source is in the package of a class that went, or names one it can see. */
    private static boolean belongs(String text, Map<String, String> classes) {
        java.util.regex.Matcher m =
                Pattern.compile("(?m)^\\s*package\\s+([\\w.`]+)").matcher(text);
        String own = m.find() ? m.group(1).replace("`", "") : "";
        for (Map.Entry<String, String> en : classes.entrySet()) {
            String pkg = en.getValue();
            if (own.equals(pkg)) return true;
            if (!text.contains(pkg + "." + en.getKey()) && !text.contains("import " + pkg + ".*")) continue;
            if (Pattern.compile("\\b" + Pattern.quote(en.getKey()) + "\\b")
                    .matcher(text)
                    .find()) return true;
        }
        return false;
    }

    /** Whether the generator wrote the file, stamped or handed over, though no base of it is known. */
    private static boolean generated(File file) {
        return generated(text(file));
    }

    private static boolean generated(String text) {
        String head = text.substring(0, Math.min(300, text.length()));
        return head.contains("//ecd:")
                || head.contains(RulesGenRunner.OWNED_MARKER)
                || text.contains(RulesGenRunner.ORM_XML);
    }

    private Move between(String from, String to) {
        Move m = moves.get(from + ">" + to);
        if (m == null) {
            m = new Move(from, to);
            moves.put(from + ">" + to, m);
        }
        return m;
    }

    private String prefix(File root) {
        Path base = canonical(project).toPath();
        Path at = canonical(root).toPath();
        if (at.equals(base)) return "";
        return at.startsWith(base) ? base.relativize(at).toString().replace('\\', '/') + "/" : at.toString();
    }

    private static String place(String module) {
        return module.isEmpty() ? "the project's own src/" : module;
    }

    private static void move(File from, File to) throws IOException {
        Files.createDirectories(to.getParentFile().toPath());
        Files.move(from.toPath(), to.toPath());
    }

    private static String text(File file) {
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static File canonical(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException e) {
            return f.getAbsoluteFile();
        }
    }
}
