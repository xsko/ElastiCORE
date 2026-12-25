package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.loader.FileBasedModelLoader;
import io.elasticore.base.model.loader.ModelLoaderContext;
import io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
 * Whether the project generated such a module is read off what is there, by the same question in the first build and in
 * the tenth, with a merge base and without: the base holds a file of it, its generated code is on disk, or a file of the
 * whole project names it. That is what a run leaves alone, so no run can take it away from the next. That a base does
 * not hold a module says nothing: it is of the builds that wrote it, and one of them may have been told of the others
 * alone.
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

        /** The keys of its files, among them its types of every kind, and the table each entity says; null: none. */
        private Set<String> names;

        private Set<String> types;
        private Map<String, String> tables;
        private Pattern named;
        private String className;

        Domain(File folder, ModelLoaderContext env) {
            this.folder = folder;
            this.env = env;
        }

        String config(String key) {
            return env == null ? null : env.getConfig(key);
        }

        /**
         * Whether a type of this name - an entity, an enumeration - is declared here. One that starts in lower case
         * could be a field: it has to be where the types are.
         */
        boolean declares(String type) {
            read();
            return (Character.isUpperCase(type.charAt(0)) ? names : types).contains(type);
        }

        boolean declaresEntity(String name) {
            read();
            return tables.containsKey(name);
        }

        /** Whether an entity of its is kept in the table: the one it says, or the one its name makes. */
        boolean hasTable(String table) {
            read();
            String prefix = config("table.prefix") == null ? "" : config("table.prefix");
            for (Map.Entry<String, String> en : tables.entrySet()) {
                String own = en.getValue() == null ? en.getKey() : en.getValue();
                if (plain(table).equals(plain(own)) || plain(table).equals(plain(prefix + own))) return true;
            }
            return false;
        }

        private static String plain(String name) {
            return name.replaceAll("[_\"`]", "").toLowerCase(Locale.ROOT);
        }

        /**
         * How much of a class's package is one of the domain's, by its length; 0: none of it. For a table of a MyBatis
         * domain, whose entity is said with the domain and no package, the domain's name counts so.
         */
        int holds(String pkg) {
            read();
            int most = pkg.equals(className) ? pkg.length() : 0;
            if (env == null || env.getNsMap() == null) return most;
            for (String ns : env.getNsMap().values()) {
                if (ns != null && (pkg + ".").startsWith(ns + ".")) most = Math.max(most, ns.length());
            }
            return most;
        }

        private void read() {
            if (names != null) return;
            names = new HashSet<String>();
            types = new TreeSet<String>();
            tables = new HashMap<String, String>();
            collect(folder, names, types, tables);
            className = SpecFactory.domainClassNameOf(config("domainName"), folder.getName());
            Set<String> all = new TreeSet<String>(types);
            all.add(className);
            named = RulesGenRunner.namedAfter(all);
        }

        /**
         * Whether a module's sources have a file named after one of its types, in its packages.
         *
         * @param within the package its namespace puts there (web://com.acme.shop.control); null in its own module
         */
        boolean hasCodeIn(File module, String within) {
            for (String lang : new String[] {"src/main/java", "src/main/kotlin"}) {
                File sources = new File(module, lang);
                if (!sources.isDirectory()) continue;
                // An env.yml that cannot be read says no package.
                if (env == null || env.getNsMap() == null) {
                    if (hasNamedFile(sources)) return true;
                    continue;
                }
                for (String ns : new LinkedHashSet<String>(env.getNsMap().values())) {
                    if (ns == null || (within != null && !ns.startsWith(within))) continue;
                    if (hasNamedFile(new File(sources, ns.replace('.', '/')))) return true;
                }
            }
            return within == null && hasNamedFile(new File(module, CLIENT));
        }

        private boolean hasNamedFile(File dir) {
            File[] files = FileOrder.list(dir);
            if (files == null) return false;
            for (File f : files) {
                // A link may lead out of the project.
                if (Files.isSymbolicLink(f.toPath())) continue;
                if (f.isDirectory() ? hasNamedFile(f) : names(f.getName())) return true;
            }
            return false;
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

        /** Whether a Q the run writes names its entities too: its namespace names the module and the package of it. */
        boolean writesQuery(String path) {
            if (env == null || env.getNsMap() == null || !wroteElsewhere(path, "")) return false;
            if (RulesConfig.persistenceOfMode(config("mode")) != RulesConfig.Persistence.JPA) return false;
            String persistence = env.getNsMap().get("persistence");
            String pkg = !"xml".equalsIgnoreCase(config("mapping"))
                    ? env.getNsMap().get("entity")
                    : persistence != null ? persistence : env.getNsMap().get("repository");
            return packageOf(path.substring(("/" + path).indexOf("/src/")), "").equals(pkg);
        }

        private boolean inItsPackages(String pkg) {
            for (String ns : env.getNsMap().values()) {
                if (ns != null && (pkg.equals(ns) || pkg.startsWith(ns + "."))) return true;
            }
            return false;
        }

        /** What its domainName, or its folder, is called where a file names the project's domains. */
        boolean isCalled(String name) {
            return folder.getName().equals(name) || (env != null && name.equals(env.getDomainId()));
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
     * @param base the files the merge base holds, relative to the project; null when the project keeps none, or has none
     *     yet
     */
    public LeftOutModules(File project, Collection<String> told, Collection<String> base) {
        this.project = canonical(project);
        for (String root : told) this.told.add(canonical(new File(root.trim())));
        this.base = base == null ? Collections.<String>emptySet() : base;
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

    /** Whether the Q the run would write has the entities of one of their domains in it. */
    boolean writesQuery(String path) {
        for (Module m : modules()) {
            for (Domain d : m.domains) if (d.writesQuery(path)) return left(m);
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

    /**
     * Whether an entity or an enumeration is one of theirs.
     *
     * @param pkg the package of its class; "" where it is not said
     */
    boolean declares(String type, String pkg) {
        for (Module m : modules()) if (isOf(m.domains, ours(), type, pkg)) return left(m);
        return false;
    }

    /** The same of a class by its full name. */
    boolean declares(String cls) {
        return declares(cls.substring(cls.lastIndexOf('.') + 1), packageOf(cls));
    }

    /**
     * Whether a table is one of theirs, by what made it - com.acme.shop.Member.phones, or Shop.Member with the domain
     * first.
     */
    boolean madeTable(String source) {
        for (Module m : modules()) if (madeTable(m.domains, ours(), source)) return left(m);
        return false;
    }

    /**
     * Whether a type is of these domains and not of the others: they declare it, and where both do, or did, its class is
     * in a package of theirs. A package that says nothing - both have it, or neither - leaves it to those that declare it.
     */
    private static boolean isOf(List<Domain> some, List<Domain> others, String type, String pkg) {
        int here = -1;
        for (Domain d : some) if (d.declares(type)) here = Math.max(here, d.holds(pkg));
        if (here < 0) return false;
        int there = 0;
        for (Domain d : others) there = Math.max(there, d.holds(pkg));
        if (here != there) return here > there;
        for (Domain d : others) if (d.declares(type)) return false;
        return true;
    }

    private static boolean madeTable(List<Domain> some, List<Domain> others, String source) {
        String[] words = source.split("[. ]+", -1);
        StringBuilder pkg = new StringBuilder();
        boolean capital = false;
        for (int i = 0; i < words.length; i++) {
            if (!words[i].isEmpty() && Character.isUpperCase(words[i].charAt(0)) && (i > 0 || words.length == 1)) {
                capital = true;
                if (isOf(some, others, words[i], pkg.toString())) return true;
            }
            pkg.append(pkg.length() == 0 ? "" : ".").append(words[i]);
        }
        // No word starts with a capital: the entity's name does not. It is the last one, or the one before its field.
        for (int i = words.length - 1; i > 0 && i >= words.length - 2 && !capital; i--) {
            pkg.setLength(0);
            for (int j = 0; j < i; j++) pkg.append(j == 0 ? "" : ".").append(words[j]);
            if (words[i].isEmpty()) continue;
            if (isOf(some, others, words[i], pkg.toString())) return true;
            if (isOf(others, some, words[i], pkg.toString())) return false;
        }
        return false;
    }

    /**
     * Whether an entity the run does not have any more is in the blueprint of a module it was not told about, generated
     * yet or not: it moved there, and its table stays.
     */
    private boolean hasEntity(String name) {
        for (Domain d : ours()) if (d.declaresEntity(name)) return false;
        for (Module m : whereItMayBe()) for (Domain d : m.domains) if (d.declaresEntity(name)) return left(m);
        return false;
    }

    /** The same of the entity a table was made of, as madeTable is asked, where its new domain has its tables here too. */
    boolean hasEntityOf(String source, DdlConfig project) {
        String[] words = source.split("[. ]+", -1);
        List<String> names = new ArrayList<String>();
        for (int i = words.length == 1 ? 0 : 1; i < words.length; i++) {
            if (!words[i].isEmpty() && Character.isUpperCase(words[i].charAt(0))) names.add(words[i]);
        }
        // An entity whose name starts in lower case: the last word, or the one before its field.
        for (int i = words.length - 1; names.isEmpty() && i > 0 && i >= words.length - 2; i--) {
            for (Module m : whereItMayBe())
                for (Domain d : m.domains) if (d.declaresEntity(words[i])) names.add(words[i]);
        }
        for (String name : names) for (Domain d : ours()) if (d.declaresEntity(name)) return false;
        for (Module m : whereItMayBe()) {
            for (Domain d : m.domains) {
                for (String name : names) if (d.declaresEntity(name) && d.writesDdl(project)) return left(m);
            }
        }
        return false;
    }

    /** The same where only the table is known. */
    boolean hasEntityIn(String table, DdlConfig project) {
        if (hasTable(ours(), table)) return false;
        for (Module m : whereItMayBe()) {
            for (Domain d : m.domains) if (d.hasTable(table) && d.writesDdl(project)) return left(m);
        }
        return false;
    }

    /** Those an entity can have moved into: a folder with a build of its own is another project. */
    private List<Module> whereItMayBe() {
        List<Module> some = new ArrayList<Module>(modules());
        for (Module m : never) if (!isABuildOfItsOwn(m.dir)) some.add(m);
        return some;
    }

    private List<Module> all() {
        List<Module> all = new ArrayList<Module>(modules());
        all.addAll(never);
        return all;
    }

    /** Whether one of them has its tables in the project's DDL. */
    boolean writesDdl(DdlConfig project) {
        for (Module m : modules()) {
            for (Domain d : m.domains) if (d.writesDdl(project) && isInTheSchema(d)) return left(m);
        }
        return false;
    }

    /**
     * Whether the project's schema holds something of a domain. Generated code on disk may be of a project of its own
     * inside this one, whose tables are none of these. Without a schema.yml nothing says so.
     */
    private boolean isInTheSchema(Domain d) {
        List<Domain> one = Collections.singletonList(d);
        for (SchemaType type : schemaTypes()) {
            if (!type.pkg.isEmpty() && isOf(one, ours(), type.name, type.pkg)) return true;
        }
        return schemaTypes().isEmpty() || hasTables(one, schemaTypes());
    }

    private List<SchemaType> schemaTypes;

    /** The types schema.yml names, as it was before this run writes it. */
    private List<SchemaType> schemaTypes() {
        if (schemaTypes == null) {
            schemaTypes = new ArrayList<SchemaType>();
            for (File root : told) {
                schemaTypes.addAll(typesOf(read(new File(root, ConstantParam.PROPERTY_ELCORE_HOME + "/schema.yml"))));
            }
        }
        return schemaTypes;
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
        schemaTypes();
        List<SchemaType> now = typesOf(text);
        String was = read(file);
        if (was != null) {
            for (SchemaType type : typesOf(was)) {
                if (!type.isIn(now) && (declares(type.name, type.pkg) || hasEntity(type.name))) return true;
            }
            return false;
        }
        for (Module m : modules()) {
            File theirs = new File(m.dir, ConstantParam.PROPERTY_ELCORE_HOME + "/" + file.getName());
            for (SchemaType type : typesOf(read(theirs))) {
                if (isOf(ours(), m.domains, type.name, type.pkg)) return left(m);
            }
        }
        return false;
    }

    /** The same for semantic_model.yml and context-map.md, which name the project's domains. */
    public boolean keepsDomainsOf(File file) {
        String was = read(file);
        if (was == null) return false;
        for (Module m : modules()) if (namesDomainOf(was, m.domains, ours())) return left(m);
        return false;
    }

    /** Whether a module the run was not told about has a domain of this name, generated yet or not. */
    boolean hasDomain(String name) {
        for (Module m : all()) if (isCalled(m.domains, name)) return true;
        return false;
    }

    /** Whether such a file names a domain of these that is none of the others. */
    private static boolean namesDomainOf(String text, List<Domain> some, List<Domain> others) {
        Matcher m = DOMAINS.matcher(text);
        while (m.find()) {
            for (String name : (m.group(1) != null ? m.group(1) : m.group(2)).split(", ", -1)) {
                if (isCalled(some, name) && !isCalled(others, name)) return true;
            }
        }
        return false;
    }

    private static boolean isCalled(List<Domain> domains, String name) {
        for (Domain d : domains) if (d.isCalled(name)) return true;
        return false;
    }

    /** The first line of a semantic model's description, and a row of a context map's table. */
    private static final Pattern DOMAINS = Pattern.compile(
            "(?m)^description: \"Domain model of (.*), as its ElastiCORE|^\\| ([^| ]+)(?: \\(not declared\\))? \\| ");

    /**
     * The sources of the modules the run was not told about: their code may use a class that is about to be removed, also
     * where nothing of theirs was generated yet.
     */
    List<File> sources() {
        List<File> out = new ArrayList<File>();
        for (Module m : modules()) out.add(new File(m.dir, "src"));
        for (Module m : never) out.add(new File(m.dir, "src"));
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
            if (holdsAny(m)) modules.add(m);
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
            if (isGenerated(m, own)) modules.add(m);
            else never.add(m);
        }
        return modules;
    }

    /** The folders the base holds files of. */
    private Set<File> folders() {
        Set<String> prefixes = new LinkedHashSet<String>();
        for (String path : base) {
            int src = ("/" + path).indexOf("/src/");
            if (src >= 0) prefixes.add(path.substring(0, Math.max(0, src - 1)));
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

    /** Whether the folder, or one between it and the project, has a Gradle settings file: what is generated there is its. */
    private boolean isABuildOfItsOwn(File dir) {
        boolean inside = dir.toPath().startsWith(project.toPath());
        for (File d = dir; d != null && !d.equals(project); d = inside ? d.getParentFile() : null) {
            if (new File(d, "settings.gradle").isFile() || new File(d, "settings.gradle.kts").isFile()) return true;
        }
        return false;
    }

    private boolean holdsAny(Module m) {
        for (String path : base) if (m.holds(path)) return true;
        return false;
    }

    /** Whether this project generated these domains of a module whose folder the base holds nothing of. */
    private boolean isGenerated(Module m, List<Domain> domains) {
        for (Domain d : domains) if (hasCode(m, d)) return true;
        for (String path : base) {
            for (Domain d : domains) if (d.wroteElsewhere(path, "")) return true;
            // One whose first domain was put there from another module.
            if (tookTheDomainOf(domains, path, "", true)) return true;
        }
        return isNamed(m, domains);
    }

    /** Whether generated code of the domain is on disk, in its own module or in one its namespaces name. */
    private boolean hasCode(Module m, Domain d) {
        if (!isABuildOfItsOwn(m.dir) && d.hasCodeIn(m.dir, null)) return true;
        if (d.env == null || d.env.getModuleRedirectMap() == null) return false;
        for (Map.Entry<String, String> to : d.env.getModuleRedirectMap().entrySet()) {
            Set<File> dirs = new LinkedHashSet<File>();
            for (File t : told) if (t.getName().equals(to.getValue())) dirs.add(t);
            dirs.add(new File(m.dir.equals(project) ? project : m.dir.getParentFile(), to.getValue()));
            for (File dir : dirs) if (d.hasCodeIn(dir, to.getKey())) return true;
        }
        return false;
    }

    /**
     * Whether a file of the whole project names these domains: schema.yml by the classes of their entities, the state of
     * the migrations by those of their tables, the others by the domains. A schema.yml in their own module is the
     * project's where it names the run's entities. An enumeration has no class there, and one of its name may have been
     * the run's own. The project may not keep the generated code in its repository, and has these files.
     */
    private boolean isNamed(Module m, List<Domain> domains) {
        for (File root : told) {
            if (namesDomain(new File(root, ConstantParam.PROPERTY_ELCORE_HOME), domains, ours())) return true;
        }
        for (SchemaType type : schemaTypes()) {
            if (!type.pkg.isEmpty() && isOf(domains, ours(), type.name, type.pkg)) return true;
        }
        File theirs = new File(m.dir, ConstantParam.PROPERTY_ELCORE_HOME);
        for (SchemaType type : typesOf(read(new File(theirs, "schema.yml")))) {
            if (!type.pkg.isEmpty() && isOf(ours(), domains, type.name, type.pkg)) return true;
        }
        return namesDomain(theirs, ours(), domains) || hasTables(domains, schemaTypes());
    }

    private static boolean namesDomain(File blueprint, List<Domain> some, List<Domain> others) {
        for (String name : new String[] {OssieSemanticModelExporter.FILE_NAME, RulesGenRunner.CONTEXT_MAP}) {
            String text = read(new File(blueprint, name));
            if (text != null && namesDomainOf(text, some, others)) return true;
        }
        return false;
    }

    /** Whether the project's DDL has tables of these domains; types: what schema.yml says, of which class a table is. */
    private boolean hasTables(List<Domain> domains, List<SchemaType> types) {
        File db = new File(project, "src/main/resources/db");
        String state = read(new File(db, "migration/schema-state.json"));
        if (state != null) {
            Matcher m = SOURCE.matcher(state);
            while (m.find()) if (madeTable(domains, ours(), m.group(1))) return true;
            return false;
        }
        Set<String> said = new HashSet<String>();
        for (SchemaType type : types) said.add(Domain.plain(type.table));
        File[] files = FileOrder.list(db);
        if (files == null) return false;
        for (File file : files) {
            if (!file.getName().matches("schema-\\w+\\.sql")) continue;
            Matcher m = DdlRun.CREATE_TABLE.matcher(String.valueOf(read(file)));
            while (m.find()) {
                String table = m.group(1);
                if (!said.contains(Domain.plain(table)) && hasTable(domains, table) && !hasTable(ours(), table))
                    return true;
            }
        }
        return false;
    }

    private static boolean hasTable(List<Domain> domains, String table) {
        for (Domain d : domains) if (d.hasTable(table)) return true;
        return false;
    }

    private List<Domain> ours;

    /** The domains of the modules the run was told about. */
    private List<Domain> ours() {
        if (ours == null) {
            ours = new ArrayList<Domain>();
            for (File root : told) ours.addAll(read(root, null).domains);
        }
        return ours;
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

    /** A type of schema.yml, in quotes where YAML reads its name as something else (YamlText), and what it says of itself. */
    private static final Pattern TYPE =
            Pattern.compile("^  \"?([\\p{L}\\p{M}\\p{N}_$]+)\"?:\\s*$|^    (table|java): \"?([^\"\\s]+)");

    /** What made a table, in the state of the migrations. */
    private static final Pattern SOURCE = Pattern.compile("\"source\"\\s*:\\s*\"([^\"]*)\"");

    /** The table an entity says. */
    private static final Pattern TABLE = Pattern.compile("@(?:table|mapping|immutable)\\(\\s*[\"']?([^\"',)\\s]+)");

    private static final Pattern JAVA_PACKAGE = Pattern.compile("java_package\\s*=\\s*\"([^\"]+)\"");

    /** Of the sections of a domain's files, those that declare types. */
    private static final Set<String> TYPES = new HashSet<String>(Arrays.asList(
            ConstantParam.KEYNAME_ENTITY,
            ConstantParam.KEYNAME_ENUMERATION,
            ConstantParam.KEYNAME_DTO,
            ConstantParam.KEYNAME_PORT));

    /** The keys of every YAML file under a domain's folder, the types of every kind among them, and its entities' tables. */
    private static void collect(File file, Set<String> names, Set<String> types, Map<String, String> tables) {
        File[] files = FileOrder.list(file);
        if (files != null) {
            for (File f : files) collect(f, names, types, tables);
            return;
        }
        if (!file.getName().endsWith(".yml") && !file.getName().endsWith(".yaml")) return;
        String text = read(file);
        if (text == null) return;
        String section = "";
        String entity = null;
        int depth = 0;
        for (String line : text.split("\n", -1)) {
            Matcher m = KEY.matcher(line);
            if (!m.matches()) continue;
            int indent = m.group(1).length();
            if (indent == 0) {
                section = m.group(2);
                entity = null;
                depth = 0;
                continue;
            }
            names.add(m.group(2));
            if (depth == 0) depth = indent;
            if (indent == depth && TYPES.contains(section)) types.add(m.group(2));
            if (indent == depth && section.equals(ConstantParam.KEYNAME_ENTITY)) {
                entity = m.group(2);
                tables.put(entity, null);
            }
            Matcher table = TABLE.matcher(line);
            if (entity != null && tables.get(entity) == null && table.find()) tables.put(entity, table.group(1));
        }
    }

    /** An entity or an enumeration of a schema.yml: its name, and of an entity the table and the class's package. */
    private static final class SchemaType {
        final String name;
        String table = "";
        String pkg = "";

        SchemaType(String name) {
            this.name = name;
        }

        boolean isIn(List<SchemaType> types) {
            for (SchemaType t : types) if (t.name.equals(name) && t.pkg.equals(pkg)) return true;
            return false;
        }
    }

    /** The entities and enumerations a schema.yml names; none of none. */
    private static List<SchemaType> typesOf(String schema) {
        List<SchemaType> out = new ArrayList<SchemaType>();
        for (String line : schema == null ? new String[0] : schema.split("\n", -1)) {
            Matcher m = TYPE.matcher(line);
            if (!m.find()) continue;
            if (m.group(1) != null) out.add(new SchemaType(m.group(1)));
            else if (!out.isEmpty() && m.group(2).equals("table")) out.get(out.size() - 1).table = m.group(3);
            else if (!out.isEmpty()) out.get(out.size() - 1).pkg = packageOf(m.group(3));
        }
        return out;
    }

    /** com.acme.shop of com.acme.shop.Order; "" of a name alone. */
    private static String packageOf(String cls) {
        return cls.substring(0, Math.max(0, cls.lastIndexOf('.')));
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
