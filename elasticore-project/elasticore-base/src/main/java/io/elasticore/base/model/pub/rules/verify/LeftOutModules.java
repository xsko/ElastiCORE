package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.loader.FileBasedModelLoader;
import io.elasticore.base.model.loader.ModelLoaderContext;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.graphql.GraphQlRules;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.util.FileOrder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The modules of the project this run was not told about although their blueprint is on disk: a Gradle subproject not
 * included, a shorter elasticore { modules }. What an earlier run wrote for them is not stale - this one only did not
 * read the DSL that produces it. So it is left as it is, and so is a file that holds the whole project and a part of
 * theirs with it: a run of one domain (-Pdomain) leaves the others' alone the same way. A module or a domain whose
 * blueprint is gone is none of these: what it left is cleaned up. Nor is a copy of the project inside it - a git
 * worktree, a backup - or an example with a build of its own.
 *
 * Looked for once something an earlier run wrote is not this run's; a run that is told of every module does not walk
 * the project's folders for it.
 */
public final class LeftOutModules {

    /** Folders that hold no module: what is built, and what is not the project's. */
    private static final Set<String> NO_MODULES =
            new HashSet<String>(Arrays.asList("src", "build", "target", "out", "node_modules"));

    private static final int DEPTH = 8;

    /** One module: where it is, and what its domains' env.yml say. */
    private static final class Module {
        final File dir;
        /** Relative to the project, with '/' at the end; "" for the project itself, null outside it. */
        final String prefix;

        /** The folder it had when the base was written, where that is another one. */
        String was;

        final List<Domain> domains = new ArrayList<Domain>();

        Module(File dir, String prefix) {
            this.dir = dir;
            this.prefix = prefix;
        }

        /** Whether a run told about this module would have written the file. */
        boolean wrote(String path, String text) {
            if (holds(path)) return true;
            for (Domain d : domains) if (d.wroteElsewhere(path, text)) return true;
            return false;
        }

        /** Whether the file is under the module's own folder. */
        boolean holds(String path) {
            // The project's DDL is under the project itself, whichever modules it is of.
            if (prefix != null && path.startsWith(prefix + "src/")) {
                return !prefix.isEmpty() || !path.startsWith("src/main/resources/db/");
            }
            return was != null && path.startsWith(was + "src/");
        }

        String describe() {
            StringBuilder names = new StringBuilder();
            for (Domain d : domains)
                names.append(names.length() == 0 ? "" : ", ").append(d.folder.getName());
            return (prefix == null ? dir.getName() : prefix.isEmpty() ? "." : prefix.substring(0, prefix.length() - 1))
                    + (domains.isEmpty() ? "" : " (" + names + ")");
        }
    }

    /** One domain of such a module. */
    private static final class Domain {
        final File folder;
        /** Its env.yml with blueprint/env.yml under it; null when it cannot be read. */
        final ModelLoaderContext env;

        private Set<String> names;
        private Set<String> entities;
        private Pattern named;
        private String className;

        Domain(File folder, ModelLoaderContext env) {
            this.folder = folder;
            this.env = env;
        }

        String config(String key) {
            return env == null ? null : env.getConfig(key);
        }

        /** Whether a type of this name - an entity, an enumeration - is declared here. */
        boolean declares(String type) {
            read();
            return names.contains(type);
        }

        boolean declaresEntity(String name) {
            read();
            return entities.contains(name);
        }

        private void read() {
            if (names != null) return;
            names = new HashSet<String>();
            entities = new HashSet<String>();
            Set<String> types = new TreeSet<String>();
            collect(folder, names, entities, types);
            className = SpecFactory.domainClassNameOf(config("domainName"), folder.getName());
            types.add(className);
            named = RulesGenRunner.namedAfter(types);
        }

        /** Whether a generated file's name has a type of the domain in it, or the domain: MemberDTO, ShopMapper. */
        private boolean names(String file) {
            read();
            return isResource(file) || named.matcher(file).find();
        }

        /** Whether it is a resource named after the domain: shop-messages.properties. */
        private boolean isResource(String file) {
            String domain = config("domainName") == null ? folder.getName() : config("domainName");
            return file.matches("(?:" + Pattern.quote(folder.getName()) + "|" + Pattern.quote(domain)
                    + ")-(messages|labels|schema)[^/]*");
        }

        /**
         * Whether the file is what this domain wrote into the module it is in, before its blueprint was put into this
         * one: in its packages, and named after a type of it - or after none, where it is of no domain of the run.
         *
         * @param sure whether a type's name is not enough: two projects may each have a Room in a package they share
         */
        boolean leftBehind(String path, String text, BiPredicate<String, String> ofTheRun, boolean sure) {
            int src = ("/" + path).indexOf("/src/");
            if (src < 0) return false;
            String rest = path.substring(src);
            String name = path.substring(path.lastIndexOf('/') + 1);
            if (rest.startsWith("src/main/resources/db/")) {
                return rest.startsWith("src/main/resources/db/" + folder.getName() + "/");
            }
            // An env.yml that cannot be read says no package.
            if (env == null || env.getNsMap() == null || isResource(name))
                return isResource(name) || (!sure && names(name));
            if (name.endsWith("orm.xml")) {
                for (String cls : OrmMapping.classesOf(text)) if (inItsPackages(OrmMapping.packageOf(cls))) return true;
                return false;
            }
            String pkg = packageOf(rest, text);
            read();
            boolean itsName = sure ? name.startsWith(className) : names(name);
            // A client's are in one folder, whichever domain they are of.
            if (rest.startsWith(CLIENT)) return !sure && itsName;
            if (inItsPackages(pkg)) return itsName || !ofTheRun.test(path, pkg);
            // Its tests are in the package its own are below.
            boolean above = false;
            for (String ns : env.getNsMap().values()) above |= ns != null && ns.startsWith(pkg + ".");
            return above && itsName;
        }

        private boolean inItsPackages(String pkg) {
            for (String ns : env.getNsMap().values()) {
                if (ns != null && (pkg.equals(ns) || pkg.startsWith(ns + "."))) return true;
            }
            return false;
        }

        private static final String CLIENT = "src/main/ts/";

        /**
         * Whether the file is what this domain writes into another module: env.yml's namespace names one
         * (control: web://com.acme.shop.control). A file whose place is no package is told by the domain it is named
         * after, or by what it says.
         */
        boolean wroteElsewhere(String path, String text) {
            if (env == null || env.getModuleRedirectMap() == null) return false;
            int src = ("/" + path).indexOf("/src/");
            if (src < 1) return false;
            String module = path.substring(path.lastIndexOf('/', src - 2) + 1, src - 1);
            String name = path.substring(path.lastIndexOf('/') + 1);
            String pkg = packageOf(path.substring(src), text);
            for (Map.Entry<String, String> to : env.getModuleRedirectMap().entrySet()) {
                if (!to.getValue().equals(module)) continue;
                if (pkg.startsWith(to.getKey())) return true;
                if (isResource(name)) return true;
                if (name.endsWith("orm.xml")) {
                    for (String cls : OrmMapping.classesOf(text)) if (cls.startsWith(to.getKey() + ".")) return true;
                }
            }
            return false;
        }

        /** Whether its tables are in the project's DDL: those of ddl.separate are under its own module. */
        boolean writesDdl(DdlConfig project) {
            if (env == null) return true;
            if (RulesConfig.mongo(env.getConfig("mode"))) return false;
            DdlConfig ddl;
            try {
                ddl = DdlConfig.forDomain(project, env::getConfig);
            } catch (IllegalArgumentException e) {
                return true;
            }
            return ddl.enabled() && !ddl.separate;
        }
    }

    private final File project;
    private final Set<File> told = new LinkedHashSet<File>();
    private final Collection<String> base;
    private List<Module> modules;

    /** Those with a blueprint that this project has generated nothing of so far. */
    private final List<Module> never = new ArrayList<Module>();

    /** What a namespace names -> the module it is, or null. */
    private final Map<String, Module> byName = new HashMap<String, Module>();

    /** The modules something was left alone of, as they are named to the developer. */
    private final Set<String> named = new TreeSet<String>();

    /** Whether one of those has no blueprint: a namespace names it. */
    private boolean bare;

    /**
     * @param told the roots of the modules the run was told about; the project's own for a run of one module
     * @param base the files the merge base holds, relative to the project - what tells a module this project generated
     *     from one that has a blueprint and a build of its own; null when the project keeps no base
     */
    public LeftOutModules(File project, Collection<String> told, Collection<String> base) {
        this.project = canonical(project);
        for (String root : told) this.told.add(canonical(new File(root.trim())));
        this.base = base;
    }

    /** Whether the merge base says which modules this project generated. */
    boolean known() {
        return base != null;
    }

    /** Whether a file an earlier run wrote, and this one did not, is one of theirs; text: what was generated into it. */
    boolean wrote(String path, String text) {
        for (Module m : modules()) {
            if (m.wrote(path, text)) return left(m);
        }
        return false;
    }

    /** Whether a domain of theirs writes into the package a file is in, in the module it is in. */
    boolean writesInto(String path) {
        int src = ("/" + path).indexOf("/src/");
        String pkg = src < 0 ? "" : packageOf(path.substring(src), "");
        for (Module m : modules()) {
            for (Domain d : m.domains) {
                boolean unknown = d.env == null || d.env.getNsMap() == null;
                if (m.holds(path) ? unknown || d.inItsPackages(pkg) : d.wroteElsewhere(path, "")) return true;
            }
        }
        return false;
    }

    /**
     * Whether a file is of a domain that one of them has now, and that was in the module the file is in: a run told of
     * both takes the file along (MovedFiles).
     */
    boolean tookTheDomainOf(String path, String text) {
        for (Module m : modules()) if (tookTheDomainOf(m.domains, path, text, false)) return left(m);
        return false;
    }

    private boolean tookTheDomainOf(List<Domain> domains, String path, String text, boolean sure) {
        int src = ("/" + path).indexOf("/src/");
        if (src < 0) return false;
        for (Domain d : domains) {
            File there = new File(
                    project,
                    path.substring(0, src) + ConstantParam.PROPERTY_ELCORE_HOME + "/" + d.folder.getName()
                            + "/env.yml");
            if (!there.isFile() && d.leftBehind(path, text, ofTheRun, sure)) return true;
        }
        return false;
    }

    /** Whether a file - by its path and its package - may be one of the run's own domains. */
    private BiPredicate<String, String> ofTheRun = (path, pkg) -> true;

    LeftOutModules ofTheRun(BiPredicate<String, String> own) {
        ofTheRun = own;
        return this;
    }

    /** Whether one of them declares an entity or an enumeration of this name. */
    boolean declares(String type) {
        for (Module m : modules()) {
            for (Domain d : m.domains) if (d.declares(type)) return left(m);
        }
        return false;
    }

    /**
     * The same of an entity whose name says no more than a package's part does (io.acme.shop.shelf): only what is
     * declared under entity: counts.
     */
    boolean declaresEntity(String name) {
        for (Module m : modules()) {
            for (Domain d : m.domains) if (d.declaresEntity(name)) return left(m);
        }
        return false;
    }

    /** Whether one of them has its tables in the project's DDL. */
    boolean writesDdl(DdlConfig project) {
        for (Module m : modules()) {
            for (Domain d : m.domains) if (d.writesDdl(project)) return left(m);
        }
        return false;
    }

    /**
     * The folder of the module a namespace names (web://com.acme.shop.control) that the run was not told about: one
     * with a blueprint, or one this project generated into before. Null when there is none of the name.
     */
    File named(String name) {
        if (!byName.containsKey(name)) byName.put(name, find(name));
        Module m = byName.get(name);
        return m == null ? null : m.dir;
    }

    private Module find(String name) {
        for (Module m : modules()) if (m.dir.getName().equals(name)) return m;
        Module found = null;
        for (File dir : folders()) {
            boolean ours = dir.getName().equals(name) && dir.isDirectory() && !told.contains(dir);
            if (found == null && ours) found = new Module(dir, relative(dir));
        }
        for (Module m : never) if (found == null && m.dir.getName().equals(name)) found = m;
        if (found != null) modules.add(found);
        return found;
    }

    /** Says that something was not written into the module a namespace names. */
    void leave(String name) {
        if (named(name) != null) left(byName.get(name));
    }

    /** Whether every module something was left alone of has a blueprint. */
    boolean haveBlueprints() {
        return !bare;
    }

    /** Whether one of them names the path GraphQL is served at. */
    boolean namesGraphQlPath() {
        for (Module m : modules()) {
            for (Domain d : m.domains) {
                String path = d.config("graphql.path");
                if (path != null && !path.trim().isEmpty() && GraphQlRules.enabled(d.config("graphql.enable")))
                    return left(m);
            }
        }
        return false;
    }

    /**
     * Whether a schema.yml written now would lose the types of these modules, or be a second one beside theirs: the
     * file is in the first module's blueprint, which may be the one left out.
     */
    public boolean keepsSchema(File file, String text) {
        Set<String> now = typesOf(text);
        String was = read(file);
        if (was != null) {
            for (String type : typesOf(was)) if (!now.contains(type) && declares(type)) return true;
            return false;
        }
        for (Module m : modules()) {
            String theirs = read(new File(m.dir, ConstantParam.PROPERTY_ELCORE_HOME + "/" + file.getName()));
            if (theirs == null) continue;
            for (String type : typesOf(theirs)) if (now.contains(type)) return left(m);
        }
        return false;
    }

    /** The same for semantic_model.yml and context-map.md, which name the project's domains. */
    public boolean keepsDomainsOf(File file) {
        String was = read(file);
        if (was == null) return false;
        Set<String> domains = new HashSet<String>();
        Matcher m = DOMAINS.matcher(was);
        while (m.find()) domains.addAll(Arrays.asList((m.group(1) != null ? m.group(1) : m.group(2)).split(", ")));
        domains.remove("Context"); // the table's head
        for (File root : told) {
            File[] folders = FileOrder.list(new File(root, ConstantParam.PROPERTY_ELCORE_HOME));
            if (folders != null) for (File folder : folders) domains.remove(folder.getName());
        }
        if (domains.isEmpty()) return false;
        for (Module module : modules()) {
            for (Domain d : module.domains) {
                String name = d.env == null ? null : d.env.getDomainId();
                if (domains.contains(d.folder.getName()) || domains.contains(name)) return left(module);
            }
        }
        return false;
    }

    /** The first line of a semantic model's description, and a row of a context map's table. */
    private static final Pattern DOMAINS = Pattern.compile(
            "(?m)^description: \"Domain model of (.*), as its ElastiCORE|^\\| ([^| ]+)(?: \\(not declared\\))? \\| ");

    /** The sources of the modules this project generated: their code may use a class that is about to be removed. */
    List<File> sources() {
        List<File> out = new ArrayList<File>();
        for (Module m : modules()) out.add(new File(m.dir, "src"));
        return out;
    }

    /**
     * The modules this project generated and the run was not told about that have no domain any more: what an earlier
     * run wrote there for the whole project is another module's now.
     */
    List<File> emptied() {
        List<File> out = new ArrayList<File>();
        for (File dir : folders()) {
            if (!told.contains(dir) && domainsIn(dir).isEmpty()) out.add(dir);
        }
        return out;
    }

    /** "app (shop), batch (job)": the modules something was left alone of; empty when nothing was. */
    public String describe() {
        return String.join(", ", named);
    }

    private boolean left(Module m) {
        named.add(m.describe());
        bare |= m.domains.isEmpty();
        return true;
    }

    /**
     * The folder a module of the run had when the base was written, or null: one with neither a blueprint nor any of
     * its generated files any more, while the module's folder, which the base does not know, has them at the same
     * paths. Both as the base names them, with '/' at the end.
     */
    String renamedFrom(String module) {
        if (base == null) return null;
        Map<String, List<String>> files = new java.util.TreeMap<String, List<String>>();
        for (String path : base) {
            if (path.startsWith(module)) return null;
            int src = path.indexOf("/src/");
            if (src < 0) continue;
            String folder = path.substring(0, src + 1);
            if (!files.containsKey(folder)) files.put(folder, new ArrayList<String>());
            files.get(folder).add(path.substring(src + 1));
        }
        for (Map.Entry<String, List<String>> en : files.entrySet()) {
            if (new File(project, en.getKey() + ConstantParam.PROPERTY_ELCORE_HOME).isDirectory()) continue;
            int here = 0;
            int there = 0;
            for (String path : en.getValue()) {
                if (new File(project, en.getKey() + path).isFile()) there++;
                if (new File(project, module + path).isFile()) here++;
            }
            if (there == 0 && here * 2 > en.getValue().size()) return en.getKey();
        }
        return null;
    }

    // ---- finding them --------------------------------------------------------

    private List<Module> modules() {
        if (modules != null) return modules;
        modules = new ArrayList<Module>();
        Set<File> dirs = folders();
        walk(project, dirs);
        // Modules beside the project's folder (../core): the ones next to them.
        for (File t : told) {
            if (relative(t) != null) continue;
            File[] beside = FileOrder.list(t.getParentFile() == null ? t : t.getParentFile());
            if (beside != null) for (File f : beside) dirs.add(canonical(f));
        }
        List<Module> others = new ArrayList<Module>();
        for (File dir : dirs) {
            if (told.contains(dir)) continue;
            Module m = read(dir, relative(dir));
            if (m.domains.isEmpty()) continue;
            if (m.prefix != null && !m.prefix.isEmpty()) m.was = renamedFrom(m.prefix);
            if (base != null && holdsAny(m)) modules.add(m);
            else if (!hasBuildOfItsOwn(dir)) others.add(m);
        }
        // A copy of the project inside it - a git worktree, a backup - has the domains the project has, and so do the
        // files they write into another module. Of two copies the one nearest to the project is the project's.
        others.sort(Comparator.comparingInt((Module m) -> m.dir.toPath().getNameCount()));
        Set<String> known = new HashSet<String>();
        for (File root : told) known.addAll(domainsIn(root));
        for (Module m : modules) known.addAll(domainsIn(m.dir));
        for (Module m : others) {
            List<Domain> own = new ArrayList<Domain>();
            for (Domain d : m.domains) if (!known.contains(d.folder.getName())) own.add(d);
            if (own.isEmpty()) continue;
            known.addAll(domainsIn(m.dir));
            if (generated(m, own)) modules.add(m);
            else never.add(m);
        }
        return modules;
    }

    /** The folders the base holds files of. */
    private Set<File> folders() {
        Set<String> prefixes = new LinkedHashSet<String>();
        if (base != null) {
            for (String path : base) {
                int src = ("/" + path).indexOf("/src/");
                if (src >= 0) prefixes.add(path.substring(0, Math.max(0, src - 1)));
            }
        }
        Set<File> dirs = new LinkedHashSet<File>();
        for (String prefix : prefixes) dirs.add(canonical(new File(project, prefix)));
        return dirs;
    }

    /** Whether a merge base is in the folder, or in one between it and the project: another build generates it. */
    private boolean hasBuildOfItsOwn(File dir) {
        boolean inside = dir.toPath().startsWith(project.toPath());
        for (File d = dir; d != null && !d.equals(project); d = inside ? d.getParentFile() : null) {
            if (new File(d, GeneratedCache.pathIn(d)).isFile()) return true;
        }
        return false;
    }

    private boolean holdsAny(Module m) {
        for (String path : base) if (m.holds(path)) return true;
        return false;
    }

    /** Whether this project generated these domains of a module, into others. Unknown, it may have. */
    private boolean generated(Module m, List<Domain> domains) {
        if (base == null || m.prefix == null) return true;
        for (String path : base) {
            for (Domain d : domains) if (d.wroteElsewhere(path, "")) return true;
            // One whose first domain was put there from another module.
            if (tookTheDomainOf(domains, path, "", true)) return true;
        }
        return false;
    }

    private static Set<String> domainsIn(File module) {
        Set<String> out = new HashSet<String>();
        File[] folders = FileOrder.list(new File(module, ConstantParam.PROPERTY_ELCORE_HOME));
        if (folders != null) {
            for (File folder : folders) if (new File(folder, "env.yml").isFile()) out.add(folder.getName());
        }
        return out;
    }

    private static void walk(final File project, final Set<File> dirs) {
        try {
            Files.walkFileTree(
                    project.toPath(), EnumSet.noneOf(FileVisitOption.class), DEPTH, new SimpleFileVisitor<Path>() {
                        @Override
                        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                            String name = String.valueOf(dir.getFileName());
                            if (!dir.equals(project.toPath()) && (name.startsWith(".") || NO_MODULES.contains(name))) {
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                            if (Files.isDirectory(dir.resolve(ConstantParam.PROPERTY_ELCORE_HOME))) {
                                dirs.add(canonical(dir.toFile()));
                            }
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException e) {
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException e) {
            // What could be read is what is known: the modules of the merge base are found without the walk.
        }
    }

    /** The module's domains as the generator would load them: a folder with an env.yml that does not say enable: false. */
    private static Module read(File dir, String prefix) {
        Module m = new Module(dir, prefix);
        File[] folders = FileOrder.list(new File(dir, ConstantParam.PROPERTY_ELCORE_HOME));
        if (folders == null) return m;
        for (File folder : folders) {
            if (!folder.isDirectory() || !new File(folder, "env.yml").isFile()) continue;
            try {
                FileBasedModelLoader loader = FileBasedModelLoader.newInstance();
                loader.setTemplateFileDirPath(folder.getPath());
                ModelLoaderContext env = loader.getModelLoaderContext(folder.getName());
                if (env != null) m.domains.add(new Domain(folder, env));
            } catch (RuntimeException e) {
                // An env.yml that cannot be read: the blueprint is there all the same.
                m.domains.add(new Domain(folder, null));
            }
        }
        return m;
    }

    /** Relative to the project with '/' at the end, "" for the project itself; null outside it. */
    private String relative(File dir) {
        if (dir.equals(project)) return "";
        if (!dir.toPath().startsWith(project.toPath())) return null;
        return project.toPath().relativize(dir.toPath()).toString().replace('\\', '/') + "/";
    }

    private static File canonical(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException e) {
            return f.getAbsoluteFile();
        }
    }

    // ---- reading ---------------------------------------------------------------

    /** A key of a YAML file: how deep it is, and its name, in any script. */
    private static final Pattern KEY = Pattern.compile("^(\\s*)[\"']?([\\p{L}_$][\\p{L}\\p{M}\\p{N}_$]*)[\"']?\\s*:.*");

    /** A type of schema.yml, in quotes where YAML reads its name as something else (YamlText). */
    private static final Pattern TYPE = Pattern.compile("(?m)^  \"?([\\p{L}\\p{M}\\p{N}_$]+)\"?:\\s*$");

    private static final Pattern JAVA_PACKAGE = Pattern.compile("java_package\\s*=\\s*\"([^\"]+)\"");

    /** Of the sections of a domain's files, those that declare types. */
    private static final Set<String> TYPES = new HashSet<String>(Arrays.asList(
            ConstantParam.KEYNAME_ENTITY,
            ConstantParam.KEYNAME_ENUMERATION,
            ConstantParam.KEYNAME_DTO,
            ConstantParam.KEYNAME_PORT));

    /** The keys of every YAML file under a domain's folder, the entities among them, and the types of every kind. */
    private static void collect(File file, Set<String> names, Set<String> entities, Set<String> types) {
        File[] files = FileOrder.list(file);
        if (files != null) {
            for (File f : files) collect(f, names, entities, types);
            return;
        }
        if (!file.getName().endsWith(".yml") && !file.getName().endsWith(".yaml")) return;
        String text = read(file);
        if (text == null) return;
        String section = "";
        int depth = 0;
        for (String line : text.split("\n", -1)) {
            Matcher m = KEY.matcher(line);
            if (!m.matches()) continue;
            int indent = m.group(1).length();
            if (indent == 0) {
                section = m.group(2);
                depth = 0;
                continue;
            }
            names.add(m.group(2));
            if (depth == 0) depth = indent;
            if (indent == depth && section.equals(ConstantParam.KEYNAME_ENTITY)) entities.add(m.group(2));
            if (indent == depth && TYPES.contains(section)) types.add(m.group(2));
        }
    }

    /** The entities and enumerations a schema.yml names. */
    private static Set<String> typesOf(String schema) {
        Set<String> out = new LinkedHashSet<String>();
        Matcher m = TYPE.matcher(schema);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** The package a generated file is of: its folder's, a .proto's as it says it. */
    static String packageOf(String path, String text) {
        if (path.endsWith(".proto")) {
            Matcher m = JAVA_PACKAGE.matcher(text);
            return m.find() ? m.group(1) : "";
        }
        // src/main/java/com/acme/shop/Order.java
        String[] parts = path.split("/", 4);
        if (parts.length < 4 || parts[3].indexOf('/') < 0) return "";
        return parts[3].substring(0, parts[3].lastIndexOf('/')).replace('/', '.');
    }

    private static String read(File file) {
        if (!file.isFile()) return null;
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            return null;
        }
    }
}
