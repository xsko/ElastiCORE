package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.ModelDomain;
import io.elasticore.base.extract.FileBasedSourceFileAccessFactory;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.LineText;
import io.elasticore.base.model.pub.rules.ArtifactTarget;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.RuleCatalog;
import io.elasticore.base.model.pub.rules.RuleEngine;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.base.ControllerBaseRules;
import io.elasticore.base.model.pub.rules.base.EncryptRules;
import io.elasticore.base.model.pub.rules.base.JsonViews;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinOpen;
import io.elasticore.base.model.pub.rules.lang.kotlin.KotlinOwnCode;
import io.elasticore.base.plugin.BuildSettings;
import io.elasticore.base.util.BuildDir;
import io.elasticore.base.util.FileOrder;
import io.elasticore.base.util.HashUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Source generation through the 3.0 rule pipeline. Driven by the elcore3
 * gradle task, which elcore runs too where the project is set to the 3.0 code.
 *
 *   ./gradlew elcore3 [-Pdomain=content] [-Pv3|-Pv2] [-Pforce]
 *
 * Modes (layered Java; DDD, hexagonal and Kotlin are always v3):
 *   default : v3 since 3.0.261028-rc3 - the v3 templates (used-imports only,
 *             rule-emitted class annotations, per-entity method selection);
 *             a project that chose nothing and holds code 2.x generated is
 *             stopped instead (twoXGenerated)
 *   -Pv3    : v3, chosen - also output = 'v3' in the elasticore block
 *   -Pv2    : the 2.x templates, output verified byte-identical by
 *             elcoreRulesCheck - also output = 'v2', or jpa-springboot named
 *             in a domain's env.yml
 *
 * File safety mirrors 2.x writeSrcCode: a file carrying the generate-once
 * marker is never touched, and a file whose //ecd: hash shows developer
 * edits is skipped unless -Pforce is given. Diff-based merging of developer
 * edits is improvement 2 and not wired yet, so skipping is the safe default.
 */
public final class RulesGenRunner {

    private final String projectRoot;
    private final boolean v3;
    private final boolean force;

    /**
     * Kotlin output: the kt bundle, the kt skeletons, and .kt files under
     * src/main/kotlin. Only the artifacts the kt bundle covers are emitted -
     * an artifact whose rules still write Java signatures is skipped rather
     * than written in the wrong language.
     */
    private final boolean kotlin;

    /**
     * TypeScript output: the model a browser sees, as .ts under src/main/ts.
     * Only the data artifacts - a DTO and an enum are the whole surface, since
     * nothing else the DSL declares runs on that side.
     */
    private final boolean typescript;

    /** The house style the build asked for, or none. */
    private final io.elasticore.base.model.pub.rules.CodeStyle style =
            io.elasticore.base.model.pub.rules.CodeStyle.fromSystemProperties();

    /** Module alias -> root path, for a namespace that redirects across modules. */
    private Map<String, String> moduleRoots = java.util.Collections.emptyMap();

    /** Where the domain being generated writes, when the project has modules. */
    private String domainRoot;

    /** The folder of the domain being generated, for -PlistRules to show its settings. */
    private File domainDir;

    /** Package prefix -> module alias, as the domain's env.yml declares it. */
    private Map<String, String> packageModuleMap;

    private int wrote = 0;
    private int unchanged = 0;
    private int skipped = 0;

    /**
     * Artifacts that could not be written.
     *
     * Counted apart from a skip because the two mean opposite things: a skip
     * is a decision some rule made about a file, and this is the absence of
     * one. Both used to land in the same number, so a rule set that threw on
     * every entity of a domain ended the run the same way a clean one did -
     * zero exit, a line in the log, and a project missing files nobody was
     * told about.
     */
    private int failed = 0;
    private final List<String> notes = new ArrayList<String>();

    /** The notices of removed DSL this run has said (RemovedDsl): one per declaration. */
    private final java.util.Set<String> deprecationsSaid = new java.util.HashSet<String>();

    private RulesGenRunner(String projectRoot, boolean v3, boolean force,
                           boolean kotlin, boolean typescript) {
        this.projectRoot = projectRoot;
        this.v3 = v3;
        this.force = force;
        this.kotlin = kotlin;
        this.typescript = typescript;
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.embeddedDtos(SpecFactory.EmbeddedDtos.TOWARD_DTO, false);
        SpecFactory.valueListsInDto(false);
        SpecFactory.sortsShownOnly(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.lifecyclesInService(false);
        SpecFactory.commandOnlyRoots(false);
        SpecFactory.referenceRequiredByKey(false);
        SpecFactory.compatibleServer(false);
    }

    /**
     * The first domain whose own rule selection exists only in v3, as a line
     * for the log - or null when every domain is content with the 2.x mode.
     */
    static String domainAskingForV3(List<ECoreModel> models) {
        if (models == null) return null;
        for (ECoreModel model : models) {
            java.util.List<String> rules = RulesConfig.domainList(model, "publisher.rules");
            if (rules == null) continue;
            for (String rule : rules) {
                if (needsV3(rule)) {
                    return "domain '" + model.getInternalDomainName() + "' names " + rule;
                }
            }
        }
        return null;
    }

    /**
     * The first domain whose env.yml names the 2.x bundle, jpa-springboot -
     * the initialization wizard wrote it for a layered Java domain before
     * 3.0.261028-rc3 - as a line for the log, or null.
     */
    static String domainKeepingTwoX(List<ECoreModel> models) {
        if (models == null) return null;
        for (ECoreModel model : models) {
            java.util.List<String> rules = RulesConfig.domainList(model, "publisher.rules");
            if (rules == null) continue;
            for (String rule : rules) {
                if (RulesConfig.DEFAULT_BUNDLE.equals(rule.trim())) {
                    return "domain '" + model.getInternalDomainName() + "' names " + RulesConfig.DEFAULT_BUNDLE;
                }
            }
        }
        return null;
    }

    /**
     * A source file a 2.x generator wrote, under any of the roots, or null.
     *
     * Every generated file starts with its hash line, which ends in the
     * version of the generator that last changed it: "//ecd:...H..._V2.1".
     * One from 1.x or 2.x is a project that has run before 3.0. The 2.x code
     * of a 3.x release is stamped "_V3.1" like any other and is not seen
     * here: see twoXGenerated(roots, project).
     */
    static String twoXGenerated(java.util.Collection<String> roots) {
        for (String root : roots) {
            File sources = new File(root, "src/main/java");
            if (!sources.isDirectory()) continue;
            final String[] found = new String[1];
            try {
                java.nio.file.Files.walkFileTree(sources.toPath(), new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                    @Override
                    public java.nio.file.FileVisitResult visitFile(java.nio.file.Path file,
                            java.nio.file.attribute.BasicFileAttributes attrs) {
                        if (!file.toString().endsWith(".java")) return java.nio.file.FileVisitResult.CONTINUE;
                        String first = firstLine(file.toFile());
                        if (first != null && first.startsWith(String.valueOf((char) 0xFEFF))) first = first.substring(1);
                        if (first != null && first.startsWith("//ecd:")
                                && (first.contains("_V1.") || first.contains("_V2."))) {
                            found[0] = sources.toPath().relativize(file).toString().replace('\\', '/');
                            return java.nio.file.FileVisitResult.TERMINATE;
                        }
                        return java.nio.file.FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException unreadable) {
                // A tree that cannot be walked holds nothing this can name.
            }
            if (found[0] != null) return found[0];
        }
        return null;
    }

    /**
     * As above, and a class of the code 2.x generates that a 3.x release wrote (output = 'v2'): its stamp says that
     * release, as the 3.0 code of the pre-releases was stamped too, and the comment above the class says which code it
     * is. Not in a project with a merge base: it has moved, whatever file of the 2.x code is left in it.
     */
    static String twoXGenerated(java.util.Collection<String> roots, File project) {
        return GeneratedCache.existsIn(project) ? twoXGenerated(roots) : twoXWritten(roots);
    }

    /** The same, of roots whose sources no run has merged. */
    private static String twoXWritten(java.util.Collection<String> roots) {
        String found = twoXGenerated(roots);
        if (found != null) return found;
        for (String root : roots) {
            java.nio.file.Path sources = new File(root, "src/main/java").toPath();
            if (!java.nio.file.Files.isDirectory(sources)) continue;
            try (java.util.stream.Stream<java.nio.file.Path> all = java.nio.file.Files.walk(sources)) {
                java.nio.file.Path one = all.filter(p -> p.toString().endsWith(".java") && twoXClass(p.toFile()))
                        .sorted()
                        .findFirst()
                        .orElse(null);
                if (one != null) return sources.relativize(one).toString().replace('\\', '/');
            } catch (IOException | java.io.UncheckedIOException unreadable) {
                // As above.
            }
        }
        return null;
    }

    /**
     * Whether a stamped class says it is of the code 2.x generates: the comment of the 3.0 code's words it otherwise.
     * A dbms port alone has 2.x's comment in both.
     */
    private static boolean twoXClass(File file) {
        String source = readText(file);
        return source != null
                && source.indexOf("//ecd:") >= 0
                && source.indexOf("//ecd:") <= 1
                && source.contains("* Modify this code only as specified in the ElastiCORE guidelines")
                && !source.contains("* The implementation of this interface is dynamically generated by ElastiCORE");
    }

    private static String firstLine(File file) {
        try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.io.FileInputStream(file), StandardCharsets.UTF_8))) {
            return in.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * A domain rule the DSL states and the selected rules do not carry - an
     * @access on a 2.x bundle, states: without the DDD rules - would be
     * ignored without a word, and a password stored as typed. Said instead.
     */
    private void warnUnenforced(ECoreModel model) {
        // The selection the engine runs (RulesConfig.resolveRules): the
        // domain's list, else the build's property, else the bundle - plus
        // the rule sets the build adds. Where it came from decides the
        // advice: a list replaces the architecture's bundle, so declaring an
        // architecture does nothing for it.
        java.util.List<String> declared = configuredRules();
        String property = System.getProperty(RulesConfig.PROP_RULES);
        String listKey = null;
        java.util.List<String> named = declared;
        if (declared != null) {
            listKey = kotlin && domainConfig("publisher.rules.kt") != null ? "publisher.rules.kt" : "publisher.rules";
        } else if (property != null && !property.trim().isEmpty()) {
            listKey = RulesConfig.PROP_RULES;
            named = RulesConfig.configuredList(property);
        }
        java.util.List<String> selection =
                withAddedRules(named != null ? named : java.util.Collections.singletonList(defaultBundle()));
        String bundle = named == null ? defaultBundle() : namesTwoXBundle(named) ? RulesConfig.DEFAULT_BUNDLE : null;
        boolean access = selectsNamed("ServiceAccessRules", selection);
        // A layered bundle writes states: and @stamp in the CoreService (jpa-service-state, issue 320), and
        // says itself what it leaves out.
        boolean dddStates = selectsNamed("DddStateRules", selection);
        // Not where a domain-model rule set is added to the bundle: that selection is not a plain layered one.
        boolean serviceStates = selectsNamed("ServiceStateRules", selection) && !composesDomainModel();
        boolean derive = selectsNamed("DddDeriveRules", selection);
        boolean commands = selectsNamed("DddCommandRules", selection);
        boolean keeps = selectsNamed("JpaEntityAnnotationRules", selection)
                || selectsNamed("MyBatisMapperRules", selection)
                || selectsNamed("MongoServiceFileRules", selection);
        RulesConfig.Persistence persistence = persistence();
        String keepingSet = keepingRuleSet(persistence);
        // The bundles that carry the lifecycle and the derived values: none over MongoDB.
        String domainModelBundles;
        RulesConfig.Language language = kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA;
        try {
            domainModelBundles = RulesConfig.bundleFor(RulesConfig.Architecture.HEXAGONAL, language, persistence)
                    + " or " + RulesConfig.bundleFor(RulesConfig.Architecture.DOMAIN_MODEL, language, persistence);
        } catch (IllegalArgumentException noDomainModel) {
            domainModelBundles = null;
        }
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            Entity entity = all.get(i);
            String name = entity.getIdentity().getName();
            java.util.Map<String, io.elasticore.base.model.core.Annotation> meta = entity.getMetaInfo().getMetaAnnotationMap();
            boolean wantsAccess = meta != null && (meta.containsKey("access") || meta.containsKey("owner"));
            boolean wantsDerive = false;
            boolean wantsStamp = false;
            boolean wantsKept = false;
            ModelComponentItems<io.elasticore.base.model.entity.Field> fields = entity.getItems();
            for (int j = 0; fields != null && j < fields.size(); j++) {
                io.elasticore.base.model.entity.Field f = fields.get(j);
                if (f.hasAnnotation("password") || f.hasAnnotation("access")) wantsAccess = true;
                if (f.hasAnnotation("snapshot") || f.hasAnnotation("compute")) wantsDerive = true;
                if (f.hasAnnotation("stamp")) wantsStamp = true;
                if (f.hasAnnotation(io.elasticore.base.model.pub.rules.base.SoftDelete.DELETED)) wantsKept = true;
            }
            // The CoreService writes the lifecycle of an entity that is not split for its behaviour (@behavior).
            boolean states =
                    dddStates || (serviceStates && !entity.getMetaInfo().hasMetaAnnotation("behavior"));
            String missing = null;
            String ruleSet = null;
            if (wantsAccess && !access) {
                missing = "@access, @owner and @password (jpa-service-access)";
                ruleSet = "jpa-service-access";
            } else if (!entity.getStates().isEmpty() && !states) {
                missing = wantsStamp ? "states: and @stamp (ddd-state)" : "states: (ddd-state)";
                ruleSet = "ddd-state";
            } else if (wantsStamp && !states) {
                missing = "@stamp (ddd-state)";
                ruleSet = "ddd-state";
            } else if (!commands && declaresCommands(entity, states)) {
                // Without the rule set the commands are not served, and nothing said so.
                missing = "commands: (ddd-command)";
                ruleSet = "ddd-command";
            } else if (wantsKept && !keeps) {
                // The 2.x-compatible bundle writes no delete that keeps the row: a delete would remove it.
                missing = "@deleted (" + keepingSet + ")";
                ruleSet = keepingSet;
            } else if (wantsDerive && !derive) {
                missing = "@snapshot and @compute (ddd-derive)";
                ruleSet = "ddd-derive";
            }
            if (missing != null) {
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        unenforcedWarning(
                                model.getInternalDomainName(),
                                name,
                                missing,
                                ruleSet,
                                listKey,
                                bundle,
                                domainModelBundles));
            }
        }
    }

    /**
     * Whether the entity declares a command the selection leaves to ddd-command: any, or - where the lifecycle
     * is written (states) - one that is no move of states:, which the lifecycle's rules write or say.
     */
    static boolean declaresCommands(Entity entity, boolean states) {
        if (entity.getCommands() == null || entity.getCommands().isEmpty()) return false;
        if (!states) return true;
        for (String command : entity.getCommands().keySet()) {
            boolean move = false;
            for (java.util.Map<String, String> machine : entity.getStates().values()) {
                if (machine.containsKey(command)) move = true;
            }
            if (!move) return true;
        }
        return false;
    }

    /** Whether a rule list names the 2.x bundle, which the wizard wrote for a layered Java domain before 3.0.261028-rc3. */
    static boolean namesTwoXBundle(java.util.List<String> rules) {
        for (String rule : rules) {
            if (RulesConfig.DEFAULT_BUNDLE.equals(rule.trim())) return true;
        }
        return false;
    }

    /** The rule set that writes a delete keeping the row (@deleted) for a domain of this persistence. */
    static String keepingRuleSet(RulesConfig.Persistence persistence) {
        if (persistence == RulesConfig.Persistence.MYBATIS) return "mybatis-mapper";
        if (persistence == RulesConfig.Persistence.MONGO) return "mongo-service-file";
        return "jpa-entity-annotations";
    }

    /**
     * The warning for a rule the DSL states and the selection does not carry,
     * with the advice that fits where the selection came from.
     *
     * listKey: where the list that is the selection was named - the env.yml
     * key (publisher.rules, publisher.rules.kt) or the build's property
     * (RulesConfig.PROP_RULES) - or null when the selection is a bundle.
     * bundle: the bundle that is the selection, or jpa-springboot when a
     * list names it, else null. domainModelBundles: the bundles that carry
     * the lifecycle and the derived values for this domain, or null where
     * there are none (MongoDB).
     *
     * A list replaces the architecture's bundle, so the advice is the list or
     * the adding form; the 2.x bundle takes neither an architecture nor an
     * added rule set, so the advice is the 3.0 code; any other bundle is a
     * layered one, which the domain-model bundles extend.
     */
    static String unenforcedWarning(
            String domain,
            String entity,
            String missing,
            String ruleSet,
            String listKey,
            String bundle,
            String domainModelBundles) {
        String head = String.format(
                "[%s] %s declares %s, which the selected rules do not enforce - nothing is checked, derived or hashed. ",
                domain, entity, missing);
        boolean domainModel =
                "ddd-state".equals(ruleSet) || "ddd-derive".equals(ruleSet) || "ddd-command".equals(ruleSet);
        boolean fromProperty = RulesConfig.PROP_RULES.equals(listKey);
        String list = fromProperty ? "-D" + RulesConfig.PROP_RULES : listKey;
        String where = fromProperty ? "The build's " + list : listKey + " in env.yml";
        if (domainModel && domainModelBundles == null) {
            return head
                    + String.format(
                            "This domain's mode has no domain-model bundle: %s and the domain-model rule sets it works on"
                                    + " are generated for JPA and MyBatis (architecture = 'ddd' or 'hexagonal').",
                            ruleSet);
        }
        if (RulesConfig.DEFAULT_BUNDLE.equals(bundle)) {
            String move = listKey != null
                    ? String.format(
                            "%s names %s, the code 2.x generates, which has no %s; the 3.0 code carries it: take %s"
                                    + " out of the list (leave the list out for the architecture's bundle), and output ="
                                    + " 'v2' out of the elasticore { } block if it is there",
                            where, bundle, ruleSet, bundle)
                    : String.format(
                            "The code 2.x generates (output = 'v2', bundle %s) has no %s; the 3.0 code carries it:"
                                    + " elasticore { output = 'v3' }",
                            bundle, ruleSet);
            String architecture = !domainModel
                    ? ""
                    : listKey != null
                            ? ", and declare architecture = 'ddd' or 'hexagonal'"
                            : " with architecture = 'ddd' or 'hexagonal'";
            return head + move + architecture + " - see elasticore-migration-guide.md.";
        }
        if (listKey != null) {
            return head
                    + String.format(
                            "%s replaces the architecture's bundle rather than adding to it, and its list does not name"
                                    + " %s. To add rule sets to the bundle, leave %s out and name them in rules = [...]"
                                    + " in the elasticore { } block (-Delasticore.publisher.rules.add=...); to keep the"
                                    + " list, name %s in it.",
                            where,
                            ruleSet,
                            list,
                            domainModel
                                    ? "a bundle that carries " + ruleSet
                                            + " with the domain-model rule sets it works on (" + domainModelBundles
                                            + ")"
                                    : ruleSet);
        }
        if ("ddd-state".equals(ruleSet)) {
            // Added to a layered bundle, ddd-state writes the initial state alone: the rest lives in a behaviour class.
            return head
                    + String.format(
                            "The %s bundle does not carry %s, and adding it to this bundle sets the initial state only:"
                                    + " the commands, the moves they check, @stamp and the delete: guard are written for"
                                    + " a root with a behaviour class - a root that is not @editable, with architecture ="
                                    + " 'ddd' or 'hexagonal'.",
                            bundle, ruleSet);
        }
        if ("ddd-command".equals(ruleSet)) {
            // Added to a layered bundle, ddd-command writes nothing: a command lives in a behaviour class.
            return head
                    + String.format(
                            "The %s bundle does not carry %s, which writes a command in the root's behaviour class"
                                    + " and serves it as POST /{id}/<command> - a root that is not @editable, with"
                                    + " architecture = 'ddd' or 'hexagonal'. The commands are not served, and the"
                                    + " TypeScript client offers none.",
                            bundle, ruleSet);
        }
        return head
                + String.format(
                        "The %s bundle does not carry %s. Declare architecture = 'ddd' or 'hexagonal', or add the rule set.",
                        bundle, ruleSet);
    }

    /**
     * A command given a move in states: after its behaviour class was written
     * still has the stub that throws - and the stub overrides the move, so
     * every call is a 500. The class is the developer's; it is said rather
     * than rewritten.
     */
    private void warnStubsOverMoves(List<EntitySpec> specs) {
        for (EntitySpec e : specs) {
            if (e.stateMachines().isEmpty()) continue;
            ArtifactTarget behavior = target(e.pkg("entity"), e.getName());
            File file = new File(rootFor(behavior) + "/" + behavior.relativePath());
            if (!file.isFile()) continue;
            String text;
            try {
                text = new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            } catch (java.io.IOException ex) {
                continue;
            }
            java.util.Set<String> warned = new java.util.HashSet<String>();
            for (EntitySpec.StateMachine m : e.stateMachines()) {
                for (EntitySpec.Move move : m.moves()) {
                    // A lifecycle left out keeps its commands abstract: the stub is then needed.
                    if (!e.lifecycleAccepts(move.command()) || !warned.add(move.command())) continue;
                    if (text.contains(e.getName() + "." + move.command() + ": write the rule")) {
                        io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", String.format(
                                "[%s] %s.%s is a move of states:, but %s still has the stub that throws and"
                                        + " overrides it - delete the stub from %s.",
                                e.domainClassName(), e.getName(), move.command(), e.getName(), behavior.relativePath()));
                    }
                }
            }
        }
    }

    /** Whether the selection includes a rule set of this class name (named, so the runner imports no rule set). */
    private boolean selectsNamed(String simpleName) {
        return selectsNamed(simpleName, contributingRules());
    }

    /** Whether these rule names include a rule set of this class name. */
    private static boolean selectsNamed(String simpleName, java.util.List<String> names) {
        for (String name : names) {
            try {
                for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                    if (rs.getClass().getSimpleName().equals(simpleName)) return true;
                }
            } catch (IllegalArgumentException notOnThisClasspath) {
                // a project's own rule set: not one of these
            }
        }
        return false;
    }

    /**
     * The rule sets the build adds that write code: all of them but
     * ossie-export, the opt-in for the semantic model, which the 2.x generator
     * exports too (ModelExtractor) - a build keeping 2.x's code may name it.
     */
    static java.util.List<String> addedCodeRules() {
        java.util.List<String> added = new ArrayList<String>(RulesConfig.addedRules());
        added.removeAll(java.util.Collections.singleton(
                io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.RULE_SET));
        return added;
    }

    /** Whether a rule name exists only as a v3 reading (the DDD, hexagonal and clean bundles). */
    static boolean needsV3(String rule) {
        if (rule == null) return false;
        String r = rule.trim();
        return r.startsWith("ddd-")
                || r.startsWith("hexagonal-")
                || r.startsWith("hex-")
                || r.endsWith("-v3")
                || r.equals("jpa-write-guard")
                || r.equals("spring-api-errors")
                || r.equals("jpa-value-object-boundary")
                || r.equals("jpa-service-access")
                || r.equals("spring-signin-refresh");
    }

    /** Where an artifact of the language being generated goes. */
    private ArtifactTarget target(String packageName, String className) {
        if (typescript) {
            // One flat directory: a module path is a path, and the package
            // a Java type sits in says nothing about where a browser would
            // look for it.
            return ArtifactTarget.of("ts", "src/main/ts", "ts", "", className, false);
        }
        return kotlin
                ? ArtifactTarget.kotlin(packageName, className)
                : ArtifactTarget.java(packageName, className);
    }

    public static void main(String[] args) {
        io.elasticore.base.util.ConsoleLog.quietWhenTheBuildIs();
        int status = run(args);
        if (status != 0) System.exit(status);
    }

    /**
     * One generation, and the answer a build acts on: 0, or 1 when the build
     * has to stop. main exits with it. A test calls this instead, so that a
     * model the generator refuses fails the test with the generator's own
     * explanation, rather than ending the JVM every other test runs in.
     */
    static int run(String[] args) {
        String base = System.getProperty("elasticore.base.path");
        try (RunLock lock = RunLock.of(new File(base != null ? base : System.getProperty("user.dir")))) {
            if (lock != null) return runAlone(args);
        }
        io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] another build has been generating this project for ten"
                + " minutes - stop it, and build again. Nothing was written.");
        return 1;
    }

    /** Whether -Pdomain=shop,crm names the domain: by its whole name, as the 2.x generator reads it. */
    private static boolean asked(String filter, String domain) {
        return java.util.Arrays.asList(filter.trim().split("\\s*,\\s*")).contains(domain);
    }

    private static int runAlone(String[] args) {
        // The value types this engine writes and the 2.x generator does not
        // (Instant, UUID, short ...): on for this run, off after it, so a 2.x
        // generation in the same JVM resolves them as it always did.
        io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes(true);
        // The @expose search DTOs' fields, collected once for this run and forgotten at its end (issue 376).
        SpecFactory.exposedSearchPerRun(true);
        try {
            return generateAll(args);
        } finally {
            io.elasticore.base.model.loader.DslLocations.stop();
            LineText.description(false);
            SpecFactory.exposedSearchPerRun(false);
            // A run that ended on an exception has still written what it
            // wrote: the cache follows the files (a no-op when it already has).
            if (merging != null) {
                merging.saveCache();
                merging = null;
            }
            io.elasticore.base.model.entity.BaseFieldType.ruleEngineTypes(false);
            // A migration check that ended on an exception: its output goes back, nothing was written.
            if (preview != null) {
                System.setOut(preview.shown());
                preview = null;
            }
            // What this run said of its applications is not the next caller's.
            SpecFactory.applicationSignIns(-1, null);
            // Nor what it said of the server a client talks to.
            SpecFactory.compatibleServer(false);
            // Nor where it wrote the lifecycles (issue 320).
            SpecFactory.lifecyclesInService(false);
            // Nor what it found 3.1 changes (issue 406).
            io.elasticore.base.model.pub.rules.UpgradeNotes.reset();
        }
    }

    private static int generateAll(String[] args) {
        String basePath = System.getProperty("elasticore.base.path");
        if (basePath == null) basePath = System.getProperty("user.dir");

        // What an earlier run in this JVM found is not this run's to report.
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        io.elasticore.base.model.pub.rules.UpgradeNotes.reset();
        io.elasticore.base.model.pub.rules.SourceCode.resetWarnings();
        // A notice a rule stored outside a run (SourceCode.dslNoticeOnce) is not this run's either. clearKey adds
        // what it clears to the key's accumulated count, which nothing reads for the notices: -Pstrict and the
        // summary count DSL_WARN only.
        io.elasticore.base.util.ConsoleLog.clearKey(DeprecatedDsl.NOTICE);
        SpecFactory.applicationSignIns(-1, null);
        io.elasticore.base.model.pub.rules.mybatis.MyBatisTables.forgetOutboxes();
        io.elasticore.base.model.pub.rules.base.ServiceAccessRules.forgetLogins();
        io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.aggregateBoundaries(null);
        io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.upperCase(false);

        // The generation the build chose: -Pv3 / output = 'v3', or -Pv2 /
        // output = 'v2' for the code 2.x generates. Neither is the default -
        // the 3.0 code since 3.0.261028-rc3 - decided once the model is read.
        // elcoreMigrationCheck: the 3.0 build as it would run, whatever the build keeps now.
        boolean checking = Boolean.getBoolean(PROP_MIGRATION_CHECK);
        // elcoreValidate: the build as it is configured, nothing written, and whether the project is up to date.
        boolean validating = Boolean.getBoolean(PROP_VALIDATE);
        if (checking && validating) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] run the migration check and the validation apart");
            return 1;
        }
        // A report of an earlier validation must not stand for a run that stops before it writes its own.
        if (validating) {
            new File(basePath, BuildDir.file("validate.md")).delete();
            new File(basePath, BuildDir.file("validate.json")).delete();
        }
        // Nor the reason an earlier check failed for (issue 481).
        String failureFile = System.getProperty(PROP_FAILURE_FILE);
        if ((checking || validating)
                && failureFile != null
                && !failureFile.trim().isEmpty()) {
            new File(failureFile.trim()).delete();
        }
        boolean v3Asked = checking || Boolean.getBoolean("elasticore.rules.v3");
        boolean v2Asked = !checking && Boolean.getBoolean("elasticore.rules.v2");
        if (v3Asked && v2Asked) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] both generations asked for (-Pv2 and -Pv3, or"
                    + " output and the other switch) - choose one");
            return 1;
        }
        // elasticore { runtimePackages }: checked before the model is read, so a mistyped mapping says so at once.
        RuntimePackages runtimePackages;
        try {
            runtimePackages = RuntimePackages.fromSystemProperties();
        } catch (IllegalArgumentException e) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + e.getMessage() + ". No source was written.");
            return 1;
        }
        // elasticore { naming }: the dictionary is read before the model too.
        io.elasticore.base.model.pub.rules.naming.PhysicalNames physicalNames;
        try {
            physicalNames = io.elasticore.base.model.pub.rules.naming.PhysicalNames.configured();
        } catch (IllegalArgumentException e) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + e.getMessage() + ". No source was written.");
            return 1;
        }
        boolean v3 = v3Asked;
        boolean force = Boolean.getBoolean("elasticore.rules.force");
        boolean kotlin = Boolean.getBoolean("elasticore.rules.kt");
        boolean typescript = Boolean.getBoolean("elasticore.rules.ts");

        // A build that declared a language gets the switch derived from it
        // rather than set beside it. The two used to be spelled separately -
        // a bundle naming Kotlin and a property naming the tree - and the
        // pairing that disagrees is what the rule guide warns about and what
        // SourceCode.requireSyntax throws on much later. One word decides it.
        RulesConfig.Language declaredLanguage = RulesConfig.declaredLanguage();
        if (declaredLanguage != null) {
            kotlin = kotlin || declaredLanguage == RulesConfig.Language.KOTLIN;
            typescript = typescript || declaredLanguage == RulesConfig.Language.TYPESCRIPT;
        }
        // The architecture decides the mode the same way the language decides
        // its switch. A domain model and a hexagon exist only as v3 bundles -
        // their skeletons live under v3/ - so declaring either and getting the
        // 2.x mode sent every DDD artifact looking for a template that does
        // not exist. The samples never showed it because their builds set
        // elasticore.rules.v3 by hand; a real project declares two words.
        RulesConfig.Architecture declaredArchitecture = RulesConfig.declaredArchitecture();
        if (declaredArchitecture == RulesConfig.Architecture.DOMAIN_MODEL
                || declaredArchitecture == RulesConfig.Architecture.HEXAGONAL) {
            v3 = true;
        }
        // Kotlin is 3.0 code in every architecture, and a layered build does not say so: the plugin passes its language
        // alone.
        if (kotlin) v3 = true;
        // 2.x's code is layered Java: there is no 2.x domain model, hexagon
        // or Kotlin to keep.
        if (v2Asked && (v3 || kotlin)) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] -Pv2 / output = 'v2' asks for the code 2.x generates,"
                    + " which is layered Java - not " + (kotlin ? "Kotlin" : "architecture " + declaredArchitecture));
            return 1;
        }
        String domainFilter = System.getProperty("elasticore.domain");
        if (domainFilter != null && domainFilter.trim().isEmpty()) domainFilter = null;

        // A multi-module project keeps its blueprints per module, and names
        // those modules the same way the 2.x extractor is told about them.
        String modulePaths = System.getProperty("elasticore.modules");

        if (checking && (typescript || kotlin)) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] the migration check reads a Java project - not "
                    + (kotlin
                            ? "Kotlin: run elcoreValidate, which lists the files the build would change"
                            : "the TypeScript client"));
            return 1;
        }
        if (typescript || kotlin) {
            System.out.println("[elcore3] mode      : " + (typescript ? "typescript" : "kotlin"));
        }
        System.out.println("[elcore3] project   : " + basePath);

        // The guides go beside the model here as well as in ModelExtractor.
        // A project on a bundle is the one meeting these documents for the
        // first time, and until now it was the only one that never received
        // them - both rule-engine sample modules had an empty blueprint root.
        if (!Boolean.getBoolean("elasticore.rules.list") && captured == null && !checking && !validating) {
            String guides = guidesRoot(basePath, modulePaths);
            if (guides != null) io.elasticore.base.util.GuideDeployer.deployTo(guides, basePath);
        }
        if (modulePaths != null && !modulePaths.trim().isEmpty()) {
            System.out.println("[elcore3] modules   : " + modulePaths);
        } else {
            System.out.println("[elcore3] blueprint : "
                    + basePath + "/src/main/resources/blueprint");
        }

        io.elasticore.base.model.pub.rules.CodeStyle declared =
                io.elasticore.base.model.pub.rules.CodeStyle.fromSystemProperties();
        System.out.println("[elcore3] style     : "
                + (declared.isAsWritten() ? "as written" : declared.describe()));

        io.elasticore.base.model.loader.DslLocations.start(basePath);
        // The text after "--" is a description in the 3.0 code; the code 2.x generates reads it as 2.x does.
        LineText.description(!v2Asked);
        io.elasticore.base.model.loader.module.WordPlaces.forget();
        BlueprintLoader loader;
        try {
            loader = (modulePaths != null && !modulePaths.trim().isEmpty())
                    ? BlueprintLoader.loadModules(modulePaths)
                    : BlueprintLoader.load(basePath + "/src/main/resources/blueprint");
        } catch (io.elasticore.base.model.loader.NotReadException e) {
            return nothingWritten(e);
        }
        if (loader.isEmpty()) {
            io.elasticore.base.util.ConsoleLog.printNote(
                    "[elcore3] no blueprint domain found - run ./gradlew elcore to create one,"
                            + " or write src/main/resources/blueprint/<domain>/env.yml and model/ by hand");
            return 1;
        }

        // The checks the other entry point has always run, and this one
        // silently did not. A bundle was a downgrade nobody had announced: a
        // duplicate entity across domains, or a reference to a type that
        // exists nowhere, sailed through here and surfaced as a compile error
        // in generated code - or worse, compiled. Same inputs, same warnings,
        // whichever door the project came in through.
        try {
            List<io.elasticore.base.ECoreModelContext> all =
                    new ArrayList<>(loader.contexts().values());
            io.elasticore.base.extract.ModelExtractor.validateGlobalTypeReferences(all);
        } catch (io.elasticore.base.model.loader.NotReadException e) {
            return nothingWritten(e);
        }
        RulesConfig.settleSpringBoot(loader.contexts().values());

        // The generation, where the build chose none. A domain that names a
        // v3 bundle in its env.yml gets v3, one that names the 2.x bundle
        // (jpa-springboot) keeps 2.x's code - the rule names say what they
        // need. Otherwise the 3.0 code, the default since 3.0.261028-rc3; but not
        // over a project that holds what 2.x generated: an upgrade that
        // rewrote its sources, and changed how its search and its refusals
        // behave, without the project asking, is stopped and the choice put
        // to it instead.
        // A domain's mode (env.yml config.mode, "jpa" when unsaid) names what the
        // 2.x generator writes for it: jpa code, mongo code, uml and dsl
        // documents. The rule engine writes JPA code only, and read no mode at
        // all: a MongoDB domain got JPA entities and repositories without a
        // word - since 3.0.261028-rc3 the default for a build that says nothing.
        // A domain whose modes leave out jpa is refused; documents beside it
        // are said to be the 2.x generator's.
        // The persistence is one word of that mode (RulesConfig.persistenceOfMode):
        // jpa, or mybatis, which the rule engine writes in Java, in every architecture.
        String mybatisDomain = null;
        String mongoDomain = null;
        for (ECoreModel model : loader.allModels()) {
            String mode = String.valueOf(model.getConfig("mode", "jpa"));
            java.util.List<String> modes = new ArrayList<String>();
            for (String m : mode.split(",")) {
                if (!m.trim().isEmpty()) modes.add(m.trim().toLowerCase(java.util.Locale.ROOT));
            }
            RulesConfig.Persistence persistence = RulesConfig.persistenceOfMode(mode);
            if (persistence == null || !persistence.generated()) {
                io.elasticore.base.util.ConsoleLog.printWarn(
                        "[elcore3] domain '" + model.getInternalDomainName()
                                + "' is mode: " + String.join(",", modes)
                                + ". The rule engine writes JPA, MyBatis and MongoDB"
                                + " code; this mode comes from the 2.x generator -"
                                + " elasticore { output = 'v2' }, whose build runs it, or ./gradlew elcore -Pv2. No source was written.");
                return 1;
            }
            if (persistence == RulesConfig.Persistence.MONGO) {
                String refusal = v2Asked
                        ? "the code 2.x generates (-Pv2 / output = 'v2') for mode: mongo is the 2.x generator's"
                                + " (./gradlew elcore -Pv2)"
                        : RulesConfig.mongoRefusal(
                                declaredArchitecture,
                                typescript
                                        ? RulesConfig.Language.TYPESCRIPT
                                        : kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA);
                if (refusal == null) {
                    // The server's language: a client run of a Kotlin project (elcore3ts) reads the
                    // server's bundle names as the Kotlin server run does.
                    RulesConfig.Language language = kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA;
                    String own = language == RulesConfig.Language.KOTLIN
                            ? RulesConfig.MONGO_BUNDLE_KT
                            : RulesConfig.MONGO_BUNDLE;
                    java.util.List<String> named = RulesConfig.domainList(model, "publisher.rules");
                    if (language == RulesConfig.Language.KOTLIN) {
                        java.util.List<String> kt = RulesConfig.domainList(model, "publisher.rules.kt");
                        if (kt != null) named = kt;
                    }
                    // The sets the names stand for, a MongoDB bundle's included: the domain rules
                    // over MongoDB need what stands in for JPA's callbacks (mongo-ddd).
                    java.util.Set<String> sets = new java.util.HashSet<String>();
                    RuleCatalog catalog = RuleCatalog.standard();
                    for (String rule : named == null ? java.util.Collections.<String>emptyList() : named) {
                        String mongo = RulesConfig.mongoBundleOf(rule, language);
                        sets.addAll(catalog.setNamesOf(mongo != null ? mongo : rule.trim()));
                    }
                    for (String rule : named == null ? java.util.Collections.<String>emptyList() : named) {
                        if (RulesConfig.mongoBundleOf(rule, language) != null) continue;
                        if ((rule.startsWith("ddd-") || rule.startsWith("hex-"))
                                && !rule.contains("springboot")
                                && sets.contains("mongo-ddd")) {
                            continue;
                        }
                        if ((rule.startsWith("ddd-") || rule.startsWith("hex-")) && !rule.contains("springboot")) {
                            refusal = "its publisher.rules names " + rule + " without mongo-ddd, which turns the"
                                    + " JPA callbacks into the Lifecycle the MongoDB adapter calls"
                                    + " - add mongo-ddd, or name the architecture's bundle";
                            break;
                        }
                        if (rule.endsWith("-kt")
                                || rule.startsWith("jpa-springboot")
                                || rule.startsWith("mongo-springboot")
                                || rule.contains("mybatis")
                                || rule.startsWith("ddd-")
                                || rule.startsWith("hex")) {
                            refusal = "its publisher.rules names " + rule + ", which is not written for MongoDB"
                                    + (language == RulesConfig.Language.KOTLIN ? " in Kotlin" : "")
                                    + " - name " + own + ", or leave publisher.rules out";
                            break;
                        }
                    }
                }
                if (refusal != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] domain '" + model.getInternalDomainName()
                            + "' is mode: mongo, but " + refusal + ". No source was written.");
                    return 1;
                }
                if (mongoDomain == null) mongoDomain = model.getInternalDomainName();
            }
            if (persistence == RulesConfig.Persistence.MYBATIS) {
                String refusal = v2Asked
                        ? "the code 2.x generates (-Pv2 / output = 'v2') is JPA code"
                        : RulesConfig.mybatisRefusal(declaredArchitecture,
                                typescript ? RulesConfig.Language.TYPESCRIPT
                                        : kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA);
                // What the domain's own env.yml names counts as much as the build's word.
                if (refusal == null) {
                    // The server's language: a Kotlin build reads publisher.rules.kt where the domain has it.
                    RulesConfig.Language language = kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA;
                    java.util.List<String> named = RulesConfig.domainList(model, "publisher.rules");
                    if (language == RulesConfig.Language.KOTLIN) {
                        java.util.List<String> kt = RulesConfig.domainList(model, "publisher.rules.kt");
                        if (kt != null) named = kt;
                    }
                    if (named != null) {
                        // The sets the names stand for, a MyBatis bundle's included.
                        java.util.Set<String> sets = new java.util.HashSet<String>();
                        RuleCatalog catalog = RuleCatalog.standard();
                        for (String rule : named) {
                            String mybatis = RulesConfig.mybatisBundleOf(rule, language);
                            sets.addAll(catalog.setNamesOf(mybatis != null ? mybatis : rule.trim()));
                        }
                        for (String rule : named) {
                            // The architecture bundles are read as their MyBatis ones
                            // (RulesConfig.mybatisBundleOf); the rest are JPA's own.
                            if (RulesConfig.mybatisBundleOf(rule, language) != null) continue;
                            if (rule.contains("mybatis") && rule.trim().endsWith("-kt")) {
                                String java =
                                        rule.trim().substring(0, rule.trim().length() - "-kt".length());
                                refusal = "its publisher.rules names " + rule + ", which is Kotlin code - name " + java
                                        + ", or leave publisher.rules out";
                                break;
                            }
                            // A Kotlin build naming a Java architecture bundle: its Kotlin name is the one read.
                            String javaBundle = RulesConfig.mybatisBundleOf(rule);
                            if (language == RulesConfig.Language.KOTLIN
                                    && (javaBundle != null || rule.contains("mybatis-springboot"))) {
                                String kt = RulesConfig.kotlinCounterpartOf(javaBundle != null ? javaBundle : rule);
                                refusal = "its publisher.rules names " + rule + ", which is Java code - name "
                                        + (kt != null ? kt : RulesConfig.MYBATIS_BUNDLE_KT)
                                        + ", or leave publisher.rules out";
                                break;
                            }
                            if (rule.endsWith("-kt") || rule.startsWith("jpa-springboot")) {
                                refusal = "its publisher.rules names " + rule + ", which is JPA code"
                                        + (language == RulesConfig.Language.KOTLIN
                                                ? " - name " + RulesConfig.MYBATIS_BUNDLE_KT
                                                        + ", or leave publisher.rules out"
                                                : "");
                                break;
                            }
                            // The domain rules over MyBatis need what stands in for JPA's callbacks.
                            if ((rule.startsWith("ddd-") || rule.startsWith("hex-")) && !sets.contains("mybatis-ddd")) {
                                refusal = "its publisher.rules names " + rule + " without mybatis-ddd, which turns the"
                                        + " JPA callbacks into the Lifecycle the MyBatis adapter calls"
                                        + " - add mybatis-ddd, or name the architecture's bundle";
                                break;
                            }
                        }
                    }
                }
                if (refusal != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] domain '" + model.getInternalDomainName()
                            + "' is mode: mybatis, but " + refusal + ". No source was written.");
                    return 1;
                }
                if (mybatisDomain == null) mybatisDomain = model.getInternalDomainName();
            }
            // A Kotlin build reads the Kotlin key, or the server's one; a Java
            // set named there writes Java into the .kt files - Lombok and all -
            // which only the Kotlin compiler would find. The other way round a
            // Kotlin shell says so itself (SourceCode.requireSyntax).
            if (kotlin && !typescript) {
                String refusal = javaRulesInKotlin(model);
                if (refusal != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + refusal + " No source was written.");
                    return 1;
                }
            }
            String unread = RulesConfig.unreadRulesKeys(model);
            if (unread != null) io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", unread);
            for (String m : modes) {
                if (RulesConfig.persistenceNamed(m) == persistence) continue;
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        "[" + model.getInternalDomainName()
                                + "] mode " + m + " is not written by elcore3 - only the "
                                + (persistence == RulesConfig.Persistence.MYBATIS
                                        ? "MyBatis"
                                        : persistence == RulesConfig.Persistence.MONGO ? "MongoDB" : "JPA")
                                + " code is. "
                                + (RulesConfig.persistenceNamed(m) != null
                                                && RulesConfig.persistenceNamed(m)
                                                        .generated()
                                        ? "A domain is generated for one persistence."
                                        : "Only a build that keeps the code 2.x generates (output = 'v2') writes the "
                                                + m + " output."));
            }
        }

        // A JPA entity cannot hold a MyBatis one: Hibernate maps a relation only
        // to an @Entity, and the JPA mapper attaches the target as a reference.
        // The other way round - MyBatis holding a JPA entity - reads its key.
        String crossing = jpaReachingMyBatis(loader.allModels());
        String mongoCrossing = crossingMongo(loader.allModels());
        if (mongoCrossing != null) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + mongoCrossing + ". A relation reaches"
                    + " only entities kept in the same store - hold the key as a value (customerId: long), or keep"
                    + " both domains on one persistence. No source was written.");
            return 1;
        }
        if (crossing != null) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + crossing + ". A JPA entity can point only at"
                    + " JPA entities - hold the key as a value (customerId: long), or keep both domains on one"
                    + " persistence. No source was written.");
            return 1;
        }

        String why = v2Asked ? "-Pv2 / output = 'v2'" : v3Asked ? "-Pv3 / output = 'v3'"
                : v3 ? "architecture " + declaredArchitecture : null;
        // 2.x's code is the 2.x bundle on the 2.x templates. A rule that
        // exists only in v3 - named by a domain, or the project's own rule
        // sets - would be rendered on templates it was not written for, or,
        // through the 2.x generator the build then runs, not at all.
        if (v2Asked) {
            String asking = domainAskingForV3(loader.allModels());
            java.util.List<String> added = addedCodeRules();
            if (asking != null || !added.isEmpty()) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] -Pv2 / output = 'v2' asks for the code 2.x"
                        + " generates, but "
                        + (asking != null ? asking : "the build adds rule sets of its own " + added)
                        + ", which only the 3.0 code carries - remove one or the other");
                return 1;
            }
        }
        if (!v3 && !v2Asked && !kotlin) {
            String asking = domainAskingForV3(loader.allModels());
            String keeping = asking == null ? domainKeepingTwoX(loader.allModels()) : null;
            java.util.List<String> sourceRoots = new ArrayList<String>(loader.moduleRoots().values());
            if (sourceRoots.isEmpty()) sourceRoots.add(basePath);
            String twoX = asking == null && keeping == null ? twoXGenerated(sourceRoots, new File(basePath)) : null;
            // A 3.0 pre-release that generated the 2.x-compatible code stamps
            // its files _V3.0 like any other; what its run left in
            // build/elasticore/server.mode is what says so.
            String lastRun = null;
            for (String root : sourceRoots) {
                if ("compatible".equals(readText(serverMode(root)))) lastRun = root;
            }
            boolean listing = Boolean.getBoolean("elasticore.rules.list");
            if (asking != null) {
                v3 = true;
                why = asking;
            } else if (keeping != null) {
                why = keeping;
            } else if ((twoX != null || lastRun != null) && !typescript && !listing) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] This project holds the code 2.x generates ("
                        + (twoX != null ? twoX : "the last run of elcore3 wrote it: " + BuildDir.file("server.mode"))
                        + "). Since 3.0.261028-rc3 the generator writes the 3.0 code unless told otherwise,"
                        + " which would rewrite these sources and change how search, refusals and access behave."
                        + " Choose in build.gradle: elasticore { output = 'v2' } keeps the 2.x code;"
                        + " elasticore { output = 'v3' } moves to the 3.0 code - see elasticore-migration-guide.md."
                        + " No source was written.");
                return 1;
            } else if ((twoX != null || lastRun != null) && typescript) {
                // A client of that server: the server is 2.x's until the project moves.
                why = twoX != null ? "the server holds code 2.x generated" : "the server's last run";
            } else {
                v3 = true;
                why = "the default";
            }
        }
        // The model says itself that it keeps the 2.x code: a text 2.x reads otherwise is read as 2.x reads it.
        if (!v3 && !v2Asked && !kotlin) {
            boolean again = LineText.readOtherwise();
            LineText.description(false);
            if (again) {
                io.elasticore.base.model.loader.DslLocations.start(basePath);
                loader = (modulePaths != null && !modulePaths.trim().isEmpty())
                        ? BlueprintLoader.loadModules(modulePaths)
                        : BlueprintLoader.load(basePath + "/src/main/resources/blueprint");
                RulesConfig.settleSpringBoot(loader.contexts().values());
            }
        }
        // MyBatis code is 3.0 code, and a run writes one generation: a domain
        // that keeps 2.x's code (jpa-springboot) beside one that is MyBatis
        // would be rewritten if this run took the 3.0 side for it.
        if (mybatisDomain != null && !v3 && !kotlin && !typescript) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] domain '" + mybatisDomain + "' is mode: mybatis,"
                    + " which is 3.0 code, but " + (why != null ? why : "the project keeps the code 2.x generates")
                    + " - set elasticore { output = 'v3' } to move the project, or keep the MyBatis domain in a"
                    + " project of its own. No source was written.");
            return 1;
        }
        if (mongoDomain != null && !v3 && !kotlin && !typescript) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] domain '" + mongoDomain + "' is mode: mongo,"
                    + " which elcore3 writes as 3.0 code, but "
                    + (why != null ? why : "the project keeps the code 2.x" + " generates")
                    + " - set elasticore { output = 'v3' } to move the project, or run the 2.x"
                    + " generator (./gradlew elcore -Pv2) for it. No source was written.");
            return 1;
        }
        if (!kotlin) {
            System.out.println("[elcore3] mode      : " + (typescript ? "typescript, for a server in " : "")
                    + (v3 ? "v3" : "2.x-compatible") + (why != null ? " - " + why : ""));
        }

        // The project's own rule sets, checked once before anything is
        // generated: a misspelt class otherwise failed every file in turn.
        for (String name : RulesConfig.addedRules()) {
            try {
                RuleCatalog.standard().rulesOf(name);
            } catch (IllegalArgumentException e) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + e.getMessage());
                return 1;
            } catch (LinkageError e) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] Rule set '" + name + "' cannot be loaded: " + e
                        + (e instanceof UnsupportedClassVersionError
                                ? " - it is compiled for a newer Java than the generator runs on."
                                : " - a class it uses is not on the generator's classpath; add it to the rules module's dependencies."));
                return 1;
            }
        }

        RulesGenRunner runner = new RulesGenRunner(basePath, v3, force, kotlin, typescript);
        runner.moduleRoots = loader.moduleRoots();
        runner.told = loader.roots();
        // The runtime's packages, rewritten in the 3.0 code only: the code 2.x
        // generates stays byte for byte what 2.x wrote. The TypeScript client
        // names no Java package.
        if (runtimePackages != null && !typescript) {
            if (v3 || kotlin) {
                String refused = refusedByNamespaces(runtimePackages, loader.allModels());
                if (refused != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn(refused + " No source was written.");
                    return 1;
                }
                runner.runtimePackages = runtimePackages;
                System.out.println("[elcore3] runtime   : " + runtimePackages.describe());
            } else {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] runtimePackages is ignored: it rewrites the"
                        + " 3.0 code, and this build writes the code 2.x generates, which keeps io.elasticore");
            }
        }
        if (domainFilter != null) {
            java.util.Set<String> there = new java.util.TreeSet<String>();
            boolean any = false;
            for (String key : loader.contexts().keySet()) {
                there.add(loader.domainDirNameOf(key));
                any |= asked(domainFilter, loader.domainDirNameOf(key));
            }
            if (!any) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] -Pdomain=" + domainFilter
                        + " is no domain of this project, and nothing was written - its domains: "
                        + String.join(", ", there));
                return 1;
            }
            // A package a generated domain uses too is not only theirs: its
            // classes this run did not map are stale, not someone else's.
            // Those the other domain declares are its own there too.
            java.util.Set<String> others = new java.util.HashSet<String>();
            java.util.Set<String> generated = new java.util.HashSet<String>();
            java.util.Set<String> types = new java.util.HashSet<String>();
            for (String key : loader.contexts().keySet()) {
                boolean left = !asked(domainFilter, loader.domainDirNameOf(key));
                for (ECoreModel m : loader.modelsOf(key)) {
                    for (String ns : new String[]{"entity", "enumeration"}) {
                        String pkg = m.getNamespace(ns);
                        if (pkg != null && !pkg.isEmpty()) (left ? others : generated).add(pkg);
                    }
                    if (!left) continue;
                    ModelComponentItems<Entity> all = m.getEntityModels().getItems();
                    for (int i = 0; i < all.size(); i++) {
                        types.add(m.getNamespace("entity") + "."
                                + all.get(i).getIdentity().getName());
                    }
                }
            }
            others.removeAll(generated);
            runner.otherDomainPackages = others;
            runner.otherDomainTypes = types;
        }
        // What was generated last, to merge the developer's edits against. One
        // that cannot be read stops the run - without it an edited file can
        // only be overwritten or left behind.
        if (merges(v3, kotlin)) {
            try {
                runner.cache = GeneratedCache.load(new File(basePath));
                runner.baseHeld = runner.cache.paths();
                runner.followRenamedModules();
                // A run that writes nothing saves nothing - also one refused before its preview began.
                runner.readOnly = checking || validating || Boolean.getBoolean("elasticore.rules.list");
                merging = runner;
                // Both names there - a branch merged the old one back: the new one is read, the old one is the
                // developer's to delete (a committed file), not this run's.
                if (runner.cache.oldLeftBeside() != null) {
                    io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + GeneratedCache.OLD_PATH
                            + " is no longer read - " + GeneratedCache.PATH + " is the base of the merge;"
                            + " delete " + GeneratedCache.OLD_PATH + " and commit the delete");
                }
                // The mapping the cached texts were renamed with, against this run's.
                if (!typescript && (v3 || kotlin)) runner.readCachedMappings(loader.allModels());
                // A 2.x project's first merging run: the code 2.x generated is
                // the base of every file the developer edited since.
                java.util.List<String> sourceRoots = new ArrayList<String>(loader.moduleRoots().values());
                if (sourceRoots.isEmpty()) sourceRoots.add(basePath);
                // The same for a module the runs since were not told about.
                if (runner.cache.existed()) sourceRoots = runner.neverMerged(loader);
                if (!kotlin && !typescript && twoXWritten(sourceRoots) != null) {
                    // Only this run reads them: the cache it leaves says the
                    // project has moved, and the next run would find the other
                    // domains' edited files with no base to merge against.
                    if (domainFilter != null) {
                        io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] The first 3.0 build of a project 2.x"
                                + " generated reads the 2.x code of every domain as the bases of the files edited"
                                + " since - run it without -Pdomain once. No source was written.");
                        merging = null;
                        return 1;
                    }
                    runner.upgradeBases = twoXBases(basePath);
                    System.out.println("[elcore3] upgrade   : the code 2.x generates, " + runner.upgradeBases.size()
                            + " file(s), read as the bases of the files edited since");
                    // That run loaded the model into the shared context of its
                    // own, never shaped for 3.0: this one generates from a load
                    // of its own again, as a run without the upgrade would.
                    io.elasticore.base.model.loader.DslLocations.start(basePath);
                    LineText.description(true);
                    io.elasticore.base.model.loader.module.WordPlaces.forget();
                    loader = (modulePaths != null && !modulePaths.trim().isEmpty())
                            ? BlueprintLoader.loadModules(modulePaths)
                            : BlueprintLoader.load(basePath + "/src/main/resources/blueprint");
                    RulesConfig.settleSpringBoot(loader.contexts().values());
                    runner.moduleRoots = loader.moduleRoots();
                }
            } catch (IOException e) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + GeneratedCache.pathIn(new File(basePath))
                        + " cannot be read (" + e.getMessage() + ") - take it from git again;"
                        + " deleting it keeps every generated file that differs from what is generated now");
                return 1;
            }
        }
        List<ECoreModel> allModels = loader.allModels();
        for (String warning : LineText.warnings()) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(warning);
        }
        for (String key : loader.contexts().keySet()) {
            String root = loader.moduleRootOf(key) == null ? basePath : loader.moduleRootOf(key);
            File dir = loader.domainDirOf(key);
            for (ECoreModel m : loader.modelsOf(key))
                runner.placeOf.put(m, new String[] {key, root, dir == null ? "" : dir.getPath()});
        }
        runner.countSignIns(loader);

        // The bounded contexts the domains declare (config.context), checked
        // before anything is written: a type taken across a boundary nobody
        // opened is the model's problem, said once for the whole project.
        ContextMap contextMap = ContextMap.of(loader, name -> runner.leftOut().hasDomain(name));
        runner.crossing = contextMap.references();
        for (String w : contextMap.warnings()) io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", w);
        for (String w : io.elasticore.base.model.loader.DslLocations.oneNameInTwoModules()) {
            io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", w);
        }
        for (String p : contextMap.problems()) io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] context: " + p);
        // The domains that turn GraphQL on share one schema and one endpoint.
        for (String p : io.elasticore.base.model.pub.rules.graphql.GraphQlSettings.problems(allModels)) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(p);
        }
        // What @column names on an enumeration, which the code 2.x generates does not read.
        if (v3 || kotlin) {
            EncryptedMethods.check(allModels);
            File last = new File(schemaRootOf(basePath, modulePaths), "schema.yml");
            runner.namedColumns = NamedColumns.read(allModels, last.isFile() ? readText(last) : null);
            boolean lists = ListTables.any(allModels);
            if (lists || !runner.namedColumns.renames().isEmpty()) runner.findHistories(loader);
            // Before a class is written over: the names the last build gave the tables of lists.
            if (lists) runner.listsBefore = ListTables.of(runner.rootsWithSources(basePath));
            runner.enumCodes = EnumKeys.codes(allModels);
            io.elasticore.base.model.core.BaseECoreModelContext.workOn(null);
        }
        // After the context map, which reads the model as the DSL wrote it. The naming dictionary first: the
        // identity of a reference and a blind index are kept in columns named after others. A client names no
        // column, but its run writes schema.yml and the semantic model as the server's does.
        if (physicalNames != null && (v3 || kotlin)) {
            runner.physicalNames = physicalNames;
            System.out.println("[elcore3] naming    : " + physicalNames.describe());
            physicalNames.apply(allModels);
        } else if (physicalNames != null && !typescript) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] naming is ignored: it names the tables of the"
                    + " 3.0 code, and this build writes the code 2.x generates");
        }
        // Of the 3.0 code: a build that keeps the code 2.x generates reads the words of 2.x. The client's run says none
        // of it again.
        if ((v3 || kotlin) && !typescript) {
            io.elasticore.base.model.loader.module.WordPlaces.check(kotlin, runner.domainsById(allModels));
        }
        runner.shapeReferences(allModels);
        if ((v3 || kotlin) && !typescript) {
            for (String unresolved : io.elasticore.base.extract.UnresolvedNames.of(new ArrayList<
                    io.elasticore.base.ECoreModelContext>(loader.contexts().values()))) {
                io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", unresolved);
            }
        }
        if (runner.physicalNames != null) physicalNames.settle(allModels);
        if (!typescript) runner.requireByKeys(allModels);
        io.elasticore.base.extract.ModelExtractor.validateListedNames(
                new ArrayList<io.elasticore.base.ECoreModelContext>(
                        loader.contexts().values()),
                runner::dtoCarriesValueObjects);

        // The DDL alone (elcoreDdl): for a project whose code another task
        // wrote - the 2.x generator - the tables are read off that code. The
        // diagrams (--erd) take the same path, and write no DDL; --squash reads
        // no table, only which domains write migrations and where.
        boolean erd = Boolean.getBoolean(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD);
        boolean squash = Boolean.getBoolean(io.elasticore.base.model.pub.rules.schema.DdlConfig.SQUASH);
        if (erd && squash) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] elcoreDdl takes --erd or --squash, one at a time");
            return 1;
        }
        if (Boolean.getBoolean("elasticore.ddl.only") || erd) {
            for (Map.Entry<String, ECoreModelContext> en : loader.contexts().entrySet()) {
                String domainDirName = loader.domainDirNameOf(en.getKey());
                // The DDL and its history are the project's, whichever domain was asked for: written of one domain,
                // the tables of another with a database of its own (ddl.separate) came into the project's.
                if (domainFilter != null && (erd || squash) && !asked(domainFilter, domainDirName)) continue;
                runner.domainRoot = loader.moduleRootOf(en.getKey());
                for (ECoreModel m : loader.modelsOf(en.getKey())) {
                    runner.workOn(m);
                    runner.packageModuleMap = m.getNamespaceModuleRedirectMap();
                    // A MyBatis domain's tables come from its model: the diagram builds it as elcore3 does.
                    if (erd && RulesConfig.mybatis(m.getConfig("mode"))) {
                        List<EntitySpec> specs = runner.tableSpecs(domainDirName, m, allModels);
                        // The outbox has no entity: the rules that write its message name its table, and write none
                        // here.
                        if (runner.composesDomainModel())
                            io.elasticore.base.model.pub.rules.mybatis.MyBatisSchemaRules.sayOutbox(
                                    domainDirName, SpecFactory.fromDomain(domainDirName, m, specs));
                        runner.recordDdl(domainDirName, m, specs);
                        continue;
                    }
                    // A MyBatis domain's tables come from its generated model, which elcore3 builds and writes itself.
                    if (!squash
                            && RulesConfig.mybatis(m.getConfig("mode"))
                            && runner.ddlOf(m).enabled()) {
                        io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] ddl: domain " + domainDirName
                                + " is mode: mybatis - its DDL is written by elcore3, not elcoreDdl");
                        continue;
                    }
                    runner.recordDdl(domainDirName, m, new ArrayList<EntitySpec>());
                }
            }
            // Nothing was generated: whatever the sources hold is what the project has.
            if (io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty())
                runner.writeDdl(java.util.Collections.<File>emptySet());
            runner.saveCache();
            runner.sayOfTheModules();
            runner.oneFile.say();
            io.elasticore.base.util.ConsoleLog.printStoredWarnLog("DSL_WARN", "  ");
            for (String f : io.elasticore.base.model.pub.rules.ModelCheck.failures()) {
                io.elasticore.base.util.ConsoleLog.printWarn(f);
            }
            // A schema left with conflict marks, or one that could not be written, is the build's answer too.
            for (String n : runner.notes) io.elasticore.base.util.ConsoleLog.printNote("  " + n);
            return io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty() && runner.succeeded() ? 0 : 1;
        }

        java.io.PrintStream shown = System.out;
        if (checking || validating) {
            String what = checking ? "the migration check" : "the validation";
            if (domainFilter != null) {
                io.elasticore.base.util.ConsoleLog.printWarn(
                        "[elcore3] " + what + " reads the whole project" + " - run it without -Pdomain");
                return 1;
            }
            if (Boolean.getBoolean("elasticore.rules.list")) {
                io.elasticore.base.util.ConsoleLog.printWarn(
                        "[elcore3] " + what + " runs the build itself - run it without -PlistRules");
                return 1;
            }
            preview = new MigrationPreview();
            System.setOut(preview.tee(shown));
        }
        // Before a class is written: the ones there say how the keys of the rows are kept.
        if (!typescript && captured == null) {
            runner.keptByNumber = EnumKeys.keptByNumber(allModels, runner.enumCodes, runner::projectSources);
        }
        for (String key : loader.contexts().keySet()) {
            if (domainFilter == null || asked(domainFilter, loader.domainDirNameOf(key)))
                runner.toGenerate.addAll(loader.modelsOf(key));
        }
        runner.runModels = allModels;
        for (ECoreModel m : allModels) {
            if (m.getDataTransferModels() == null) continue;
            ModelComponentItems<io.elasticore.base.model.dto.DataTransfer> dtos =
                    m.getDataTransferModels().getItems();
            // What 2.x writes of a search DTO declared so has never compiled: left as it is.
            boolean search = runner.v3 || runner.kotlin || runner.typescript;
            for (int i = 0; i < dtos.size(); i++) dtos.get(i).standInForTheReplaced(search);
        }
        runner.sayNamesOfOneClass();
        runner.findDomainsOfOneName();
        for (Map.Entry<String, ECoreModelContext> en : loader.contexts().entrySet()) {
            String domainDirName = loader.domainDirNameOf(en.getKey());
            if (domainFilter != null && !asked(domainFilter, domainDirName)) continue;
            runner.domainRoot = loader.moduleRootOf(en.getKey());
            runner.domainDir = loader.domainDirOf(en.getKey());
            // A domain that still sets the removed supportAI is told so by the
            // run that writes its Java or Kotlin services, not by the
            // TypeScript one or a listing beside it.
            if (!typescript && captured == null && !Boolean.getBoolean("elasticore.rules.list")) {
                for (ECoreModel m : loader.modelsOf(en.getKey())) {
                    if (io.elasticore.base.model.pub.jpa.ServiceSrcPublisher.warnIfSupportAI(
                            m.getInternalDomainName(), m.getConfig("supportAI", "false"))) break;
                }
            }
            runner.generate(domainDirName, loader.modelsOf(en.getKey()), allModels);
        }
        runner.sayDomainsOfOneName();
        io.elasticore.base.model.core.BaseECoreModelContext.workOn(null);
        if (captured == null) {
            runner.oneGetter.say();
            runner.oneFile.say();
        }
        // The DDL reads its names as the tables have them, and writes them in the case the build asks for.
        io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.upperCase(false);
        // twoXBases wanted the files' texts only: nothing after this writes for it.
        if (captured != null) return runner.succeeded() ? 0 : 1;
        if (checking) return finishMigrationCheck(runner, basePath, shown);
        if (validating) {
            previewSemanticModel(runner, loader, allModels, basePath, modulePaths);
            return finishValidate(runner, basePath, shown);
        }
        // A listing wrote nothing, so it must not tidy up either: removeStale
        // would read every generated file as no longer produced.
        // A listing also ends non-zero when the model check refused the model: the same model fails the build.
        if (Boolean.getBoolean("elasticore.rules.list")) return refusedByModelCheck() ? 1 : 0;
        runner.writeOrmXml();
        if (domainFilter != null) runner.leaveOrmXml();
        // Nor when the model check failed: a model file that was not read leaves
        // everything it declares unproduced, and those files are not stale - the
        // run stops so the YAML is fixed, and the next one writes them again.
        boolean modelChecked = io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        // The DDL reads every domain's tables, and a migration is written once:
        // only from a whole run that succeeded.
        if (domainFilter == null && runner.succeeded() && modelChecked) {
            runner.writeDdl(runner.goingSources());
            modelChecked = io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        }
        if (domainFilter == null && runner.succeeded() && modelChecked) {
            runner.removeStale();
            runner.removeStaleMerged();
            runner.removeUnused();
        }
        if (domainFilter == null) {
            runner.checkAdviceOrder();
            runner.checkStringLobs();
        }
        // Whatever else happened: the files this run wrote are on disk, and
        // the next run merges against what it wrote into them.
        runner.saveCache();
        // The setting removed: the list of the classes it had the project provide goes with it, once a run
        // of every domain has renamed the files back. Each cached text records its own mapping (GeneratedCache).
        if (domainFilter == null
                && runner.leftFiles.isEmpty()
                && runner.runtimePackages == null
                && !runner.previousMappings.isEmpty()) {
            File list = new File(basePath, RuntimePackages.REPORT);
            if (list.isFile() && !list.delete()) runner.notes.add(RuntimePackages.REPORT + ": cannot be removed");
        }
        if (domainFilter == null && runner.succeeded() && !modelChecked) {
            System.out.println("[elcore3] generated files the DSL no longer produces are kept until the model check passes");
        }
        runner.printSummary();
        runner.reportRuntimePackages(basePath, domainFilter == null && runner.leftFiles.isEmpty());
        java.util.List<String> roots = new ArrayList<String>();
        if (modulePaths != null && !modulePaths.trim().isEmpty()) {
            for (String m : modulePaths.split(",")) if (!m.trim().isEmpty()) roots.add(m.trim());
        } else {
            roots.add(basePath);
        }
        // The client of every domain, made from the model as it is: the
        // server run that follows has nothing to say about it.
        if (typescript && domainFilter == null && runner.succeeded() && modelChecked) {
            for (String root : roots) writeStamp(root);
        }
        // And the server's mode, for a client generated by a run that was not
        // told it: -Pv3 given to elcore3 alone.
        if (!typescript && runner.succeeded()) {
            for (String root : roots) writeText(serverMode(root), v3 || kotlin ? "clean" : "compatible");
            // GraphQL: the endpoint path the domains named (the schema is the build's
            // elcoreGraphQl step, after compiling).
            for (String root : roots) {
                try {
                    File graphQl =
                            new File(root, io.elasticore.base.model.pub.rules.graphql.GraphQlSettings.PROPERTIES);
                    // The path may be named by a module this run was not told about.
                    if (graphQl.isFile()
                            && !io.elasticore.base.model.pub.rules.graphql.GraphQlSettings.namesPath(allModels)
                            && runner.leftOut().namesGraphQlPath()) {
                        runner.leftWhole.add(runner.relative(graphQl));
                        continue;
                    }
                    io.elasticore.base.model.pub.rules.graphql.GraphQlSettings.writeProperties(
                            new File(root), allModels);
                } catch (IOException e) {
                    io.elasticore.base.util.ConsoleLog.printWarn(
                            "[elcore3] graphql settings not written in " + root + ": " + e.getMessage());
                    return 1;
                }
            }
        }
        if (!typescript && !Boolean.getBoolean("elasticore.rules.list")
                && !Boolean.getBoolean("elasticore.rules.tsWithBuild")) {
            String stale = staleClient(roots, runner.cachedFiles());
            if (stale != null) io.elasticore.base.util.ConsoleLog.printWarn(stale);
        }

        java.util.Set<ECoreModel> written =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ECoreModel, Boolean>());
        for (String key : loader.contexts().keySet()) {
            // A client's run writes no column, unless the project has the client alone.
            if (domainFilter == null || asked(domainFilter, loader.domainDirNameOf(key)))
                if (!typescript || !runner.holdsServerCode()) written.addAll(loader.modelsOf(key));
        }
        // Of a model that is refused already, the rules said it.
        if ((v3 || kotlin)
                && !typescript
                && runner.succeeded()
                && io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty())
            ListTables.check(runner.rootsWithSources(basePath), allModels, written);

        // What the DSL validation found, said where the person who can fix it
        // is looking. The extractor prints these; a rule-engine project used
        // to get them stored and never shown.
        io.elasticore.base.util.ConsoleLog.printRemainingAsOrphans("DSL_WARN",
                "[elcore3] DSL validation warnings:", "  ", true);
        RemovedDsl.print();
        DeprecatedDsl.print();

        // A model file that was not read is in none of the files below, which are of the whole model: they stay.
        if (!io.elasticore.base.model.pub.rules.ModelCheck.isWhole()) {
            refusedByModelCheck();
            return 1;
        }

        // The schema every domain contributes to, written beside the model it
        // describes. Every domain is loaded regardless of the filter, so the
        // file reflects the whole project and is safe to regenerate - the same
        // guarantee the extractor gives it.
        runner.sayRenamedColumns(new File(schemaRootOf(basePath, modulePaths), "schema.yml"), written);
        if (runner.succeeded()) runner.sayEnumKeys();
        if (runner.listsBefore != null) runner.sayRenamedLists(ListTables.of(runner.rootsWithSources(basePath)));
        final BlueprintLoader all = loader;
        final String base = basePath;
        final String modules = modulePaths;
        // Every domain of the modules it was told about: where the file holds another module's too, it stays as it is.
        final boolean[] wrote = new boolean[1];
        if (runner.namedColumns == null) wrote[0] = runner.writeSchema(loader, basePath, modulePaths, true);
        else runner.namedColumns.asTheCodeIs(() -> wrote[0] = runner.writeSchema(all, base, modules, true));
        boolean whole = wrote[0];

        // The context map beside it, where a domain declared itself a context.
        if (contextMap.declared() && runner.writes(whole, basePath, modulePaths, CONTEXT_MAP)) {
            writeContextMap(contextMap, schemaRootOf(basePath, modulePaths));
        }

        // The Ossie semantic model, where a project asked for it. Beside the
        // schema because it is the same kind of thing: a side-car describing
        // the whole model, regenerated with it, never edited.
        if (io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.requested(allModels, kotlin)
                && runner.writes(
                        whole,
                        basePath,
                        modulePaths,
                        io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.FILE_NAME)) {
            io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.export(
                    new ArrayList<io.elasticore.base.ECoreModelContext>(
                            loader.contexts().values()),
                    schemaRootOf(basePath, modulePaths),
                    v3 || kotlin);
        }
        if (whole && modelChecked && runner.succeeded()) runner.removeOtherWholeFiles();
        runner.sayOfTheModules();

        // A generation error used to be a line in the log the build walked
        // past. It is the build's answer now: the sources a compile is about
        // to run on are not the ones the model describes.
        if (!runner.succeeded()) {
            return 1;
        }
        // A project's model check that refused the model: every file was
        // still generated, so all of its findings were said in this one run.
        return refusedByModelCheck() ? 1 : 0;
    }

    /** The end of a run whose model nothing can be made of. */
    private static int nothingWritten(io.elasticore.base.model.loader.NotReadException why) {
        io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + why.getMessage() + ". No source was written.");
        return 1;
    }

    /**
     * The Ossie semantic model for elcoreValidate, where the project asked for it: what the export says of the model
     * is a DSL warning like the others - a note where it only does what the model asks - and the file a generated file that is up to date or not. Not from a model
     * the run refused, whose document is of the part that could be read; nor where the file holds the domains of a
     * module this run was not told about, as the build leaves it alone.
     */
    private static void previewSemanticModel(
            RulesGenRunner runner,
            BlueprintLoader loader,
            List<ECoreModel> allModels,
            String basePath,
            String modulePaths) {
        if (!io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.requested(allModels, runner.kotlin)) return;
        List<String> said = new ArrayList<String>();
        String text = io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.preview(
                new ArrayList<io.elasticore.base.ECoreModelContext>(
                        loader.contexts().values()),
                runner.v3 || runner.kotlin,
                said,
                runner.notes);
        for (String warning : said) io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", warning);
        if (text != null
                && runner.succeeded()
                && io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty()
                && runner.writes(
                        runner.writeSchema(loader, basePath, modulePaths, false),
                        basePath,
                        modulePaths,
                        io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.FILE_NAME)) {
            preview.wrote(
                    new File(
                            schemaRootOf(basePath, modulePaths),
                            io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.FILE_NAME),
                    text);
        }
    }

    /** Says the model check's failures, if any, and whether there were. */
    private static boolean refusedByModelCheck() {
        return refusedByModelCheck("build again");
    }

    /** The same, ending with what to run once they are fixed. */
    private static boolean refusedByModelCheck(String then) {
        java.util.List<String> refused = io.elasticore.base.model.pub.rules.ModelCheck.failures();
        if (refused.isEmpty()) return false;
        io.elasticore.base.util.ConsoleLog.printWarn(
                "[elcore3] the model check failed (" + refused.size() + ") - fix these and " + then + ":");
        for (String r : refused) io.elasticore.base.util.ConsoleLog.printWarn("  " + r);
        return true;
    }

    /**
     * What to say when a project holds a generated TypeScript client made
     * from an older model: src/main/ts is written only by elcore3ts, which a
     * build never ran, so after a model change the client silently lacked
     * the new fields and entities. A client elcore3ts made from the model as
     * it is now (clientStamp) is not stale, whichever task the build runs
     * it from. Null when there is none. Said once.
     */
    static String staleClient(java.util.List<String> roots) {
        return staleClient(roots, java.util.Collections.<String>emptySet());
    }

    /** cached: the files .elasticore/generated-base.zip holds, by absolute path - a merged client has no stamp. */
    static String staleClient(java.util.List<String> roots, java.util.Set<String> cached) {
        for (String root : roots) {
            if (!holdsGeneratedClient(root, cached)) continue;
            if (modelDigest(root).equals(readStamp(root))) continue;
            return "[elcore3] " + new File(root, "src/main/ts").getPath() + " holds a generated TypeScript client"
                    + " made from an older model - run the elcore3ts task after a model change, or set"
                    + " typescriptClient = true in the elasticore { } block so the build runs it.";
        }
        return null;
    }

    private static boolean holdsGeneratedClient(String root, java.util.Set<String> cached) {
        File[] files = new File(root, "src/main/ts").listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (!f.isFile() || !f.getName().endsWith(".ts")) continue;
            if (cached.contains(absolute(f))) return true;
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                    new java.io.FileInputStream(f), StandardCharsets.UTF_8))) {
                String first = r.readLine();
                if (first != null && first.startsWith("//ecd:")) return true;
            } catch (IOException e) {
                // unreadable: not the generator's
            }
        }
        return false;
    }

    /**
     * Where elcore3ts records the model it made the client from: in the
     * build directory, so nothing the project commits changes, and a clean
     * build forgets it - the next server run then asks for the client once.
     */
    static File clientStamp(String root) {
        return new File(root, BuildDir.file("ts-client.model"));
    }

    /** Records that the client under root was made from the model as it is now. */
    static void writeStamp(String root) {
        writeText(clientStamp(root), modelDigest(root));
    }

    private static String readStamp(String root) {
        return readText(clientStamp(root));
    }

    /**
     * Whether a project's sources are the 3.0 code: the base of the merge holds one, which only a run that merges
     * leaves - 2.x's code has its stamps instead. The TypeScript client alone does not say so, since a project
     * keeping 2.x's server may have one. A base that is there and cannot be read says so too: ModelExtractor asks
     * before it writes the code 2.x generates over what is there.
     */
    public static boolean holdsV3Code(String projectRoot) {
        try {
            for (String path : GeneratedCache.load(new File(projectRoot)).paths()) {
                if (path.endsWith(".java") || path.endsWith(".kt")) return true;
            }
            return false;
        } catch (IOException unreadable) {
            return true;
        }
    }

    /** Where a server run records whether it rendered the clean or the 2.x-compatible skeletons. */
    static File serverMode(String root) {
        return new File(root, BuildDir.file("server.mode"));
    }

    private static void writeText(File file, String text) {
        try {
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            java.nio.file.Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // A record for the next run only; without it that run decides as it did before.
        }
    }

    private static String readText(File file) {
        if (file == null || !file.isFile()) return null;
        try {
            return new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * A digest of the model the client is made from: every .yml of every
     * domain folder under the blueprint, and blueprint/env.yml, by path and
     * content (line endings aside). The other files at the blueprint root -
     * schema.yml and the guides - are written by the generator and are left out.
     */
    static String modelDigest(String root) {
        File blueprint = new File(root, "src/main/resources/blueprint");
        java.util.List<String> paths = new ArrayList<String>();
        File[] domains = blueprint.listFiles();
        if (domains != null) {
            for (File d : domains) if (d.isDirectory()) collectYaml(d, d.getName(), paths);
        }
        // blueprint/env.yml is the domains' settings too (issue 248): that one
        // file of the root, not the others the generator writes there.
        if (io.elasticore.base.model.loader.RootEnv.fileIn(blueprint) != null) {
            paths.add(io.elasticore.base.model.loader.RootEnv.FILE_NAME);
        }
        java.util.Collections.sort(paths);
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            // What the build declares beside the model, and the generator itself:
            // a changed architecture, language, added rule set or ElastiCORE
            // version changes the client as a model change does.
            for (String key : new String[]{"elasticore.architecture", "elasticore.language",
                    "elasticore.publisher.rules.add"}) {
                md.update((key + "=" + System.getProperty(key, "")).getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            md.update(io.elasticore.base.Version.getVersion().getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            for (String p : paths) {
                md.update(p.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
                String text = new String(java.nio.file.Files.readAllBytes(new File(blueprint, p).toPath()),
                        StandardCharsets.UTF_8).replace("\r\n", "\n");
                md.update(text.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format("%02x", b & 0xff));
            return hex.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static void collectYaml(File dir, String relative, java.util.List<String> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String path = relative + "/" + f.getName();
            if (f.isDirectory()) collectYaml(f, path, out);
            else if (f.getName().endsWith(".yml") || f.getName().endsWith(".yaml")) out.add(path);
        }
    }

    static final String CONTEXT_MAP = "context-map.md";

    /** context-map.md: the bounded contexts and what crosses between them, drawn in Mermaid. */
    private static void writeContextMap(ContextMap map, String blueprintRoot) {
        File file = new File(blueprintRoot, CONTEXT_MAP);
        try {
            String text = map.markdown();
            if (file.isFile()) {
                String existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                if (equalsIgnoringLineEndings(existing, text)) return;
            }
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            java.nio.file.Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
            System.out.println("[elcore3] context map: " + file.getPath());
        } catch (IOException e) {
            // A side-car: a stale map is a worse document, not a broken build.
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] context-map.md not written: " + e.getMessage());
        }
    }

    /**
     * Read before anything is written: a history that starts with this run creates the tables, or takes them as the
     * model has them, and renames nothing.
     */
    private void findHistories(BlueprintLoader loader) {
        for (String key : loader.contexts().keySet()) {
            for (ECoreModel m : loader.modelsOf(key)) {
                io.elasticore.base.model.pub.rules.schema.DdlConfig ddl = ddlOf(m);
                if (!ddl.enabled()) continue;
                // A domain in the project's schema is in the project's history, whatever it says itself
                // (DdlRun.groups).
                boolean own = ddl.separate || !projectDdl().enabled();
                File state = ddl.separate
                        ? DdlRun.stateFile(loader.moduleRootOf(key), "db/" + loader.domainDirNameOf(key))
                        : DdlRun.stateFile(projectRoot, "db");
                if ((own ? ddl : projectDdl()).migration && state.isFile()) histories.add(m);
            }
        }
    }

    /**
     * Said by the build that calls the columns otherwise, and by no later one: the schema.yml it is about to write
     * over has the old names. A project moving from the code 2.x generates has one too, a new project none.
     */
    private void sayRenamedColumns(File schema, java.util.Set<ECoreModel> written) {
        if (namedColumns == null || !schema.isFile()) return;
        String before = readText(schema);
        if (before == null) return;
        List<String> columns = UpgradeSection.renamedColumns(
                namedColumns.changedSince(before, histories::contains, written::contains));
        if (columns.isEmpty()) return;
        io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] This build calls these columns otherwise - "
                + String.join("; ", columns) + ". Rename them in the database before the new code runs, and in SQL you"
                + " wrote yourself (elasticore-migration-guide.md, \"" + UpgradeSection.COLUMN + "\").");
    }

    /** What the enumerations keep for their constants, by the names of their classes. */
    private Map<String, List<String>> enumCodes = java.util.Collections.emptyMap();

    /** The references whose class leaves NOT NULL to the field of the key: the tables are read off the classes. */
    private final java.util.Set<String> requiredByKeys = new java.util.HashSet<String>();

    private void requireByKeys(List<ECoreModel> models) {
        for (ECoreModel model : models)
            requiredByKeys.addAll(
                    SpecFactory.requiredByTheirKeys(model, SpecFactory.optionalEmbeddables(models, model)));
    }

    /** The keys that hold the number of a constant in the rows there are: the class on disk was generated before 3.1. */
    private java.util.Set<String> keptByNumber = java.util.Collections.emptySet();

    /** Said by the build that gives the keys their codes, and by no later one: the classes it wrote say so. */
    private void sayEnumKeys() {
        io.elasticore.base.model.pub.rules.schema.EnumKeyCodes keys =
                enumKeysToCode(java.util.Collections.<File>emptySet());
        if (keys == null) return;
        io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] A key that is an enumeration is kept by its code from"
                + " this build on, and the rows made before have the constant's number - " + keys + ". No such row is"
                + " found until it has the code: run what fits your tables before the new code runs"
                + " (elasticore-migration-guide.md, \"" + UpgradeSection.ENUM_KEY + "\").\n" + enumKeySql(keys));
    }

    private String enumKeySql(io.elasticore.base.model.pub.rules.schema.EnumKeyCodes keys) {
        return EnumKeys.statements(keys, EnumKeys.databases(ddlParts), projectDdl().oracleVersion);
    }

    /** The columns that hold such a key in the code of this run; null for none. {@code going}: the sources it takes away. */
    private io.elasticore.base.model.pub.rules.schema.EnumKeyCodes enumKeysToCode(java.util.Set<File> going) {
        if (keptByNumber.isEmpty()) return null;
        java.nio.file.Path overlay = null;
        try {
            List<String> read = ddlSources();
            if (preview != null) {
                overlay = java.nio.file.Files.createTempDirectory("elcore-keys");
                read = overlaySources(read, overlay.toFile(), going);
            }
            DdlRun run = new DdlRun(ddlParts, projectRoot, read, null);
            run.enumCodes(enumCodes);
            run.without(going);
            run.leftOut(leftOut());
            io.elasticore.base.model.pub.rules.schema.EnumKeyCodes keys = run.enumKeys(keptByNumber);
            return keys.isEmpty() ? null : keys;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } finally {
            deleteTree(overlay);
        }
    }

    /** The tables of the lists as the classes of the last build have them; null where no list can have moved. */
    private Map<String, io.elasticore.base.model.pub.rules.schema.Table> listsBefore;

    private java.util.Set<String> rootsWithSources(String basePath) {
        java.util.Set<String> roots = new java.util.LinkedHashSet<String>();
        roots.add(basePath);
        roots.addAll(moduleRoots.values());
        return roots;
    }

    /** Said by the build that calls the tables otherwise, and by no later one: its classes have the new names. */
    private void sayRenamedLists(Map<String, io.elasticore.base.model.pub.rules.schema.Table> now) {
        if (listsBefore.isEmpty()) return;
        java.util.Set<String> migrated = new java.util.HashSet<String>();
        for (ECoreModel m : histories) {
            ModelComponentItems<Entity> all = m.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++)
                migrated.add(all.get(i).getIdentity().getName());
        }
        List<String> lists = ListTables.changed(listsBefore, now, migrated::contains);
        if (lists.isEmpty()) return;
        io.elasticore.base.util.ConsoleLog.printWarn(
                "[elcore3] This build keeps these lists in tables called otherwise - "
                        + String.join("; ", lists)
                        + ". Rename each with its columns in the database before the new code runs, or its"
                        + " rows are not read (elasticore-migration-guide.md, 3.0 -> 3.1).");
    }

    /** Whether the server's code is generated into this project, and not a client of it alone. */
    private boolean holdsServerCode() {
        for (String f : cachedFiles()) if (f.endsWith(".java") || f.endsWith(".kt")) return true;
        return false;
    }

    /** Where the project-level side-cars go: the same answer for both of them. */
    private static String schemaRootOf(String basePath, String modulePaths) {
        return (modulePaths != null && !modulePaths.trim().isEmpty())
                ? modulePaths.split(",")[0].trim() + "/src/main/resources/blueprint"
                : basePath + "/src/main/resources/blueprint";
    }

    /**
     * The blueprint folder the guides go to: the project's own, or - in a project of several modules without one -
     * that of the first module that has one, where schema.yml is. Null when there is none.
     */
    private static String guidesRoot(String basePath, String modulePaths) {
        List<String> roots = new ArrayList<String>();
        roots.add(basePath);
        if (modulePaths != null) {
            for (String module : modulePaths.split(",", -1)) if (!module.trim().isEmpty()) roots.add(module.trim());
        }
        for (String root : roots) {
            String blueprint = root + "/src/main/resources/blueprint";
            if (new File(blueprint).isDirectory()) return blueprint;
        }
        return null;
    }

    /**
     * schema.yml, from whichever shape the project has.
     *
     * A failure here degrades the schema, not the build: the sources are
     * already on disk and correct, and a stale schema.yml with a warning
     * beats losing the generation over its side-car.
     *
     * @param write false to ask only
     * @return false when it holds the types of a module the run was not told about, and is left as it is
     */
    private boolean writeSchema(BlueprintLoader loader, String basePath, String modulePaths, boolean write) {
        io.elasticore.base.model.pub.schema.SchemaCodePublisher schema =
                new io.elasticore.base.model.pub.schema.SchemaCodePublisher().ofTheThreeZeroCode(v3 || kotlin);

        for (io.elasticore.base.ECoreModelContext ctx : loader.contexts().values()) {
            String[] domainNames = ctx.getInternalDomainNames();
            if (domainNames == null) continue;
            for (String domainName : domainNames) {
                io.elasticore.base.ModelDomain domain = ctx.getDomain(domainName);
                if (domain == null) continue;
                try {
                    schema.publish(ctx, domain);
                } catch (Exception e) {
                    io.elasticore.base.util.ConsoleLog.printWarn(
                            "Failed to collect schema: " + domainName + " - " + e.getMessage());
                }
            }
        }

        final boolean[] left = new boolean[1];
        schema.leaveWhen((file, text) -> {
            left[0] = leftOut().keepsSchema(file, text);
            return left[0] || !write;
        });
        try {
            if (modulePaths != null && !modulePaths.trim().isEmpty()) {
                schema.generateSchemaFile(modulePaths.split(",")[0].trim());
            } else {
                schema.generateSchemaFileInBlueprintDir(basePath + "/src/main/resources/blueprint");
            }
        } catch (Exception e) {
            io.elasticore.base.util.ConsoleLog.printWarn(
                    "Failed to generate schema.yml: " + e.getMessage());
        }
        if (left[0] && write) leftWhole.add("schema.yml");
        return !left[0];
    }

    /**
     * What this run wrote for the whole project is in the blueprint of its first module. An earlier run had another
     * first one: what it wrote there goes, in the modules of this run and in one that has no domain any more.
     */
    private void removeOtherWholeFiles() {
        java.util.Set<File> others = new java.util.LinkedHashSet<File>();
        for (String root : told) others.add(canonical(new File(root)));
        others.addAll(leftOut().emptied());
        if (!told.isEmpty()) others.remove(canonical(new File(told.get(0))));
        for (File module : others) {
            for (String name : new String[] {
                "schema.yml", io.elasticore.base.model.pub.ossie.OssieSemanticModelExporter.FILE_NAME, CONTEXT_MAP
            }) {
                File old = new File(module, "src/main/resources/blueprint/" + name);
                String text = old.isFile() ? readLf(old) : null;
                if (text == null
                        || !text.substring(0, Math.min(300, text.length())).contains("Generated by ElastiCORE"))
                    continue;
                if (old.delete()) System.out.println("  " + relative(old) + "  REMOVED(written into another module)");
            }
        }
    }

    /** Whether a file beside schema.yml, of the whole project as it is, is this run's to write. */
    private boolean writes(boolean whole, String basePath, String modulePaths, String name) {
        if (whole && !leftOut().keepsDomainsOf(new File(schemaRootOf(basePath, modulePaths), name))) return true;
        leftWhole.add(name);
        return false;
    }

    /** The roots of the modules this run is of; empty for a run of one module. */
    private List<String> told = java.util.Collections.emptyList();

    /** The files the merge base held when the run began. */
    private java.util.Set<String> baseHeld = java.util.Collections.emptySet();

    private LeftOutModules leftOut;

    /** The files of the modules the run was not told about that it left as they are. */
    private final java.util.Set<String> leftFiles = new java.util.HashSet<String>();

    /** Those of them this run's domains go into. */
    private final java.util.Set<File> leftThere = new java.util.HashSet<File>();

    /** Files of this run's domains that go into such a module and are not there yet. */
    private final java.util.Set<String> notWritten = new java.util.HashSet<String>();

    /** The files of the whole project it left so, as they hold a part of such a module's. */
    private final java.util.Set<String> leftWhole = new java.util.LinkedHashSet<String>();

    /** The modules with a blueprint that this run was not told about. */
    private LeftOutModules leftOut() {
        if (leftOut == null) {
            leftOut = new LeftOutModules(
                            new File(projectRoot),
                            told.isEmpty() ? java.util.Collections.singletonList(projectRoot) : told,
                            baseHeld)
                    .ofTheRun(this::isOfTheRun);
        }
        return leftOut;
    }

    /** The roots of the run's domains of whose sources the merge base holds none: no run has merged them yet. */
    private java.util.List<String> neverMerged(BlueprintLoader loader) {
        java.util.Set<String> roots = new java.util.LinkedHashSet<String>();
        for (String domain : loader.contexts().keySet()) {
            String root = loader.moduleRootOf(domain);
            roots.add(root == null ? projectRoot : root);
        }
        java.util.List<String> out = new ArrayList<String>();
        for (String root : roots) {
            String src = cacheKey(new File(root, "src"));
            boolean merged = src == null;
            for (String path : baseHeld) merged |= path.startsWith(src + "/") && path.endsWith(".java");
            if (!merged) out.add(root);
        }
        return out;
    }

    /** A module's folder that was renamed takes the base of its files along: what was edited in them goes on merging. */
    private void followRenamedModules() {
        for (String root : told) {
            String now = cacheKey(new File(root, "src"));
            if (now == null || now.equals("src")) continue;
            now = now.substring(0, now.length() - "src".length());
            String was = leftOut().renamedFrom(now);
            if (was == null) continue;
            int moved = cache.move(was, now);
            baseHeld = cache.paths();
            leftOut = null;
            System.out.println("[elcore3] renamed   : " + was + " is " + now + " now - the base of its " + moved
                    + " generated file(s) goes with it");
        }
    }

    /** Whether a file an earlier run wrote is of such a module - then it stays, and the base goes on holding it. */
    private boolean leftAlone(String path, String text) {
        // The project's schema, in a run whose own domains write none.
        if (path.matches("src/main/resources/db/schema-\\w+\\.sql") && leftOut().writesDdl(projectDdl())) {
            leftWhole.add(DDL_LEFT);
            return true;
        }
        if (!isLeftOut(path, text == null ? "" : text)) return false;
        leftFiles.add(path);
        return true;
    }

    /** Whether a file is of a module this run was not told about: under its folder, or of a domain it has. */
    private boolean isLeftOut(String path, String text) {
        return waiting.contains(path)
                || leftOut().wrote(path, text)
                || leftOut().tookTheDomainOf(path, text);
    }

    /** Whether a file is in a package a domain of the run writes into there, or named after a type of one. */
    private boolean isOfTheRun(String path, String pkg) {
        int src = ("/" + path).indexOf("/src/");
        if (src >= 0 && isWrittenInto(path.substring(0, src), pkg, null)) return true;
        String name = path.substring(path.lastIndexOf('/') + 1);
        for (Map.Entry<ECoreModel, String[]> en : placeOf.entrySet()) {
            String key = en.getValue()[0];
            if (isOf(en.getKey(), key.substring(key.lastIndexOf('/') + 1), name)) return true;
        }
        return false;
    }

    /** Whether a domain of the run - but this one - writes into a package of a module, both as the base names them. */
    private boolean isWrittenInto(String module, String pkg, String[] but) {
        for (Map.Entry<ECoreModel, String[]> en : placeOf.entrySet()) {
            if (but != null && en.getValue()[0].equals(but[0])) continue;
            if (writesInto(en.getKey(), en.getValue()[1], module, pkg)) return true;
        }
        return false;
    }

    /** The root of the module a namespace names, where the run was not told about it; null for any other. */
    private String leftOutRoot(String module) {
        // Of a run of one module, and in the code 2.x generates, what names another is generated here.
        if (told.isEmpty() || moduleRoots.containsKey(module) || !(v3 || kotlin || typescript)) return null;
        File dir = leftOut().named(module);
        return dir == null ? null : dir.getPath();
    }

    /**
     * The root a file is not written to, as its namespace names a module this run was not told about; null for any
     * other. Written into the domain's own module instead, the class would be there twice from the next build of all
     * modules on. One that is in the domain's own module only, from a build that never had the other, goes on being
     * written there: a build with both takes it along (MovedFiles).
     */
    private String notWrittenTo(ArtifactTarget out) {
        String module = moduleNamed(out);
        String root = module == null ? null : leftOutRoot(module);
        if (root == null) return null;
        File here = new File(ownRoot(), out.relativePath());
        return here.isFile() && !new File(root, out.relativePath()).isFile() ? null : root;
    }

    /** Whether the file is of such a module: then it is left as it is there, and the run says so. */
    private boolean leftToItsModule(String label, ArtifactTarget out) {
        String root = notWrittenTo(out);
        if (root == null) return false;
        String module = moduleNamed(out);
        leaveIn(module, new File(root, out.relativePath()));
        skipped++;
        System.out.println(label + "  SKIP(" + module + " is not among this run's modules)");
        return true;
    }

    private void leaveIn(String module, File file) {
        if (file.isFile()) {
            leftFiles.add(relative(file));
            leftThere.add(file);
        } else {
            notWritten.add(relative(file));
            // The namespace named another module before: what is there goes along once the build has the new one.
            if (cache != null) {
                for (String was : along().modules()) waiting.add(was + belowItsModule(file));
            }
        }
        leftOut().leave(module);
    }

    /** Where a file that is not written is, if an earlier run wrote it into another module. */
    private final java.util.Set<String> waiting = new java.util.HashSet<String>();

    private static final String DDL_LEFT = "the DDL (db/)";

    /** Each model's domain - as the loader names it - and the root of the module that has its blueprint. */
    private final java.util.IdentityHashMap<ECoreModel, String[]> placeOf =
            new java.util.IdentityHashMap<ECoreModel, String[]>();

    private MovedFiles along;

    private MovedFiles along() {
        if (along == null) {
            java.util.Set<String> modules = new java.util.LinkedHashSet<String>();
            for (String root : told) if (moduleOf(root) != null) modules.add(moduleOf(root));
            modules.add("");
            java.util.Set<File> beside = new java.util.LinkedHashSet<File>();
            for (String root : told) {
                File in = new File(root).getParentFile();
                File[] dirs = in == null ? null : FileOrder.sorted(in.listFiles(File::isDirectory));
                if (dirs == null) continue;
                for (File dir : dirs) {
                    // One with a domain is generated by a build of its own, or was left out of this one.
                    if (!BuildSettings.hasDomain(dir, java.util.Collections.<String>emptyList())) beside.add(dir);
                }
            }
            // A module left out may be the one a domain was in: the base says so, and without one its files do.
            if (cache == null) for (File src : leftOut().sources()) beside.add(src.getParentFile());
            along = new MovedFiles(new File(projectRoot), cache, modules, beside, preview != null);
        }
        return along;
    }

    /** A module's folder as the merge base names it: "app/", "" for the project itself; null outside it. */
    private String moduleOf(String root) {
        String src = cacheKey(new File(root, "src"));
        return src == null ? null : src.substring(0, src.length() - "src".length());
    }

    /**
     * A file written where it was not before is brought along from the module it was in, with what was edited in it:
     * its domain's blueprint is in another module now, or its namespace names another. False when it cannot be moved -
     * written anew, the class would be there twice, and the edits lost to the merge.
     */
    private boolean comesAlong(File file) {
        return comesAlong(file, domainDir == null ? null : domainDir.getName(), this::staysThere, false);
    }

    private boolean comesAlong(File file, String domain, java.util.function.Predicate<String> stays, boolean always) {
        String key = cacheKey(file);
        if (key == null || captured != null || !(v3 || kotlin || typescript)) return true;
        if (cache != null && cache.get(key) != null) return true;
        try {
            along().bring(key, file, domain, stays, always);
            return true;
        } catch (IOException e) {
            failed++;
            notes.add("[elcore3] " + key + ": the file the module it was in before has cannot be moved here - " + e);
            System.out.println("  " + key + "  ERROR cannot be moved here");
            return false;
        }
    }

    /** Whether a file of another module goes on being written there, by a domain that is still in it. */
    private boolean staysThere(String was) {
        if (mergedKeys.contains(was)
                || produced.contains(canonical(new File(projectRoot, was)).getPath())) return true;
        int src = ("/" + was).indexOf("/src/");
        String module = was.substring(0, src);
        String name = was.substring(was.lastIndexOf('/') + 1);
        // The domain's folder is there as it was: a module the run was not told about, or two domains of one name.
        if (domainDir != null
                && !module.equals(moduleOf(domainRoot == null ? projectRoot : domainRoot))
                && new File(projectRoot, module + "src/main/resources/blueprint/" + domainDir.getName() + "/env.yml")
                        .isFile()) return true;
        if (isOfCurrentModel(name)) return false;
        // A name no type of the domain is in - PageableObject, Q: written for every domain into its own packages.
        String pkg = LeftOutModules.packageOf(was.substring(src), "");
        return isWrittenInto(module, pkg, placeOf.get(currentModel))
                || leftOut().writesInto(was);
    }

    private boolean writesInto(ECoreModel model, String root, String module, String pkg) {
        String own = moduleOf(root);
        if (pkg.isEmpty()) return module.equals(own);
        for (String ns : model.getNamespaceMap().values()) {
            if (ns == null || !(pkg.equals(ns) || pkg.startsWith(ns + "."))) continue;
            String to = own;
            Map<String, String> redirect = model.getNamespaceModuleRedirectMap();
            if (redirect != null) {
                for (Map.Entry<String, String> en : redirect.entrySet()) {
                    String named = ns.startsWith(en.getKey()) ? rootOf(en.getValue()) : null;
                    if (named != null) to = moduleOf(named);
                }
            }
            if (module.equals(to)) return true;
        }
        return false;
    }

    /** Whether a generated file's name has a type of the domain in it, or the domain: MemberController, ShopMapper. */
    private boolean isOfCurrentModel(String fileName) {
        return currentModel != null && isOf(currentModel, domainDir == null ? null : domainDir.getName(), fileName);
    }

    private boolean isOf(ECoreModel model, String folder, String fileName) {
        if (folder != null && fileName.startsWith(folder + "-")) return true;
        java.util.regex.Pattern named = namesOf.get(model);
        if (named == null) {
            java.util.List<String> names = new ArrayList<String>();
            if (model.getEntityModels() != null)
                addNames(names, model.getEntityModels().getItems());
            if (model.getEnumModels() != null)
                addNames(names, model.getEnumModels().getItems());
            if (model.getDataTransferModels() != null)
                addNames(names, model.getDataTransferModels().getItems());
            if (model.getPortModels() != null)
                addNames(names, model.getPortModels().getItems());
            if (folder != null) names.add(SpecFactory.domainClassNameOf(model, folder));
            named = namedAfter(names);
            namesOf.put(model, named);
        }
        return named.matcher(fileName).find();
    }

    private final java.util.IdentityHashMap<ECoreModel, java.util.regex.Pattern> namesOf =
            new java.util.IdentityHashMap<ECoreModel, java.util.regex.Pattern>();

    /** One of the names in a file's: Page is in PageController and SavePageCommand, not in PageableObject. */
    static java.util.regex.Pattern namedAfter(java.util.Collection<String> names) {
        StringBuilder any = new StringBuilder();
        for (String name : names) any.append(any.length() == 0 ? "" : "|").append(java.util.regex.Pattern.quote(name));
        // Of no name, none.
        return java.util.regex.Pattern.compile(any.length() == 0 ? "(?!)" : "(?:" + any + ")(?![a-z])");
    }

    private static void addNames(java.util.List<String> names, ModelComponentItems<?> items) {
        for (int i = 0; items != null && i < items.size(); i++) {
            names.add(((io.elasticore.base.model.ModelComponent) items.get(i))
                    .getIdentity()
                    .getName());
        }
    }

    /**
     * The other file at the same path below another module's folder that is the class now, or null: this run wrote it,
     * or left it to a module it was not told about.
     */
    private File writtenElsewhere(File file) {
        // Asked before the DDL step, which writes more, and after it.
        if (writtenAt == null || writtenOf != produced.size()) {
            writtenOf = produced.size();
            writtenAt = new java.util.HashMap<String, File>();
            for (File f : leftThere) writtenAt.put(belowItsModule(f), f);
            for (String p : produced) writtenAt.put(belowItsModule(new File(p)), new File(p));
        }
        File other = writtenAt.get(belowItsModule(file));
        return other == null || relative(other).equals(relative(file)) ? null : other;
    }

    /** src/main/java/com/acme/Order.java of app/src/main/java/com/acme/Order.java; the whole path without a src/. */
    private String belowItsModule(File file) {
        String path = relative(file);
        int src = ("/" + path).indexOf("/src/");
        return src < 0 ? path : path.substring(src);
    }

    private Map<String, File> writtenAt;
    private int writtenOf;

    /** One line for all that was left alone, once nothing more is written; null when nothing was. */
    private String leftAloneLine() {
        java.util.List<String> what = new ArrayList<String>();
        if (!leftFiles.isEmpty()) what.add(leftFiles.size() + " generated file(s)");
        what.addAll(leftWhole);
        if (what.isEmpty() && notWritten.isEmpty()) return null;
        boolean blueprint = leftOut().haveBlueprints();
        return "[elcore3] left alone: " + String.join(", ", what) + (what.isEmpty() ? "" : " - ")
                + leftOut().describe()
                + (blueprint ? " has a blueprint and" : "")
                + " is not among this run's modules; "
                + (notWritten.isEmpty() ? "" : notWritten.size() + " file(s) that go there are not written; ")
                + "build with it to bring them up to date"
                + (blueprint ? ", or delete its blueprint to have them cleaned up" : "")
                + " (elasticore-env-guide.md 12.6)";
    }

    /** What the run says of the modules: what came from one to another, and what it left alone. */
    private java.util.List<String> moduleLines() {
        java.util.List<String> lines = new ArrayList<String>();
        if (along != null) lines.addAll(along.lines());
        if (leftAloneLine() != null) lines.add(leftAloneLine());
        return lines;
    }

    private void sayOfTheModules() {
        for (String line : moduleLines()) io.elasticore.base.util.ConsoleLog.printNote(line);
    }

    // ------------------------------------------------------------------

    /** Each model's application: the root its controllers are written to. */
    private final Map<ECoreModel, String> applicationOf = new java.util.IdentityHashMap<ECoreModel, String>();

    /** Application root -> the entities of it that say @signin. */
    private final Map<String, List<String>> signInsByApplication = new java.util.LinkedHashMap<String, List<String>>();

    /** Application root -> its entities with @login and @password that do not say @signin. */
    private final Map<String, List<String>> otherLoginsByApplication = new java.util.LinkedHashMap<String, List<String>>();

    /** Application root -> its models, and the role enum of its @signin entity (name, then constants) or null. */
    private final Map<String, List<ECoreModel>> modelsByApplication =
            new java.util.LinkedHashMap<String, List<ECoreModel>>();

    private final Map<String, List<String>> rolesByApplication = new java.util.LinkedHashMap<String, List<String>>();

    /**
     * Counts @signin per application, once per run. The session belongs to
     * the running application, so one entity of it may sign in through it.
     * A single-module run is one application - every domain together. A
     * multi-module run (elasticore.modules) can generate several, and an
     * application is the module the controllers are written to: the one a
     * redirected control namespace names, else the one holding the
     * blueprint. Two modules that run as one application look like two here;
     * the guides say to give only one of them @signin.
     */
    private void countSignIns(BlueprintLoader loader) {
        for (Map.Entry<String, ECoreModelContext> en : loader.contexts().entrySet()) {
            String moduleRoot = loader.moduleRootOf(en.getKey());
            for (ECoreModel model : loader.modelsOf(en.getKey())) {
                if (applicationOf.containsKey(model)) continue;
                String application = applicationRoot(model, moduleRoot);
                applicationOf.put(model, application);
                listOf(signInsByApplication, application).addAll(SpecFactory.signInEntities(model));
                listOf(otherLoginsByApplication, application).addAll(SpecFactory.otherLoginEntities(model));
                List<ECoreModel> models = modelsByApplication.get(application);
                if (models == null) {
                    models = new ArrayList<ECoreModel>();
                    modelsByApplication.put(application, models);
                }
                models.add(model);
            }
        }
        // The role names @access may use are the application's: its @signin entity may be in another domain.
        for (Map.Entry<String, List<ECoreModel>> en : modelsByApplication.entrySet()) {
            rolesByApplication.put(en.getKey(), SpecFactory.roleEnumOf(en.getValue()));
        }
        // Each module's sign-in is counted on its own, so two modules that are
        // in fact deployed as one application both sign in - one session with
        // a bare key, Staff 7 read as Customer 7. The generator cannot see the
        // deployment, so it says what it assumed.
        List<String> signingIn = new ArrayList<String>();
        for (List<String> names : signInsByApplication.values()) {
            if (!names.isEmpty()) signingIn.add(String.join(", ", names));
        }
        if (signingIn.size() > 1) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce("[elcore3] @signin is counted per module: "
                    + String.join(" and ", signingIn) + " each sign in through their own module - if these modules"
                    + " run as one application, only one of them may say @signin.");
        }
    }

    private String applicationRoot(ECoreModel model, String moduleRoot) {
        String control = model.getNamespace("control");
        Map<String, String> redirect = model.getNamespaceModuleRedirectMap();
        if (control != null && redirect != null) {
            for (Map.Entry<String, String> en : redirect.entrySet()) {
                if (!control.startsWith(en.getKey())) continue;
                String root = rootOf(en.getValue());
                if (root != null) return root;
            }
        }
        return moduleRoot != null ? moduleRoot : projectRoot;
    }

    private static List<String> listOf(Map<String, List<String>> map, String key) {
        List<String> list = map.get(key);
        if (list == null) {
            list = new ArrayList<String>();
            map.put(key, list);
        }
        return list;
    }

    /**
     * Tells the specs of this model what its application holds: how many
     * entities say @signin, and which others have a @login and a @password -
     * the generated session's bare key would be read as theirs too.
     */
    private void sayApplication(ECoreModel model) {
        String application = applicationOf.get(model);
        if (application == null) {
            SpecFactory.applicationSignIns(-1, null);
            return;
        }
        List<String> signIns = signInsByApplication.get(application);
        List<String> others = otherLoginsByApplication.get(application);
        SpecFactory.applicationSignIns(signIns == null ? 0 : signIns.size(),
                others == null ? java.util.Collections.<String>emptyList() : others);
        SpecFactory.applicationRoles(rolesByApplication.get(application));
    }

    /**
     * Another aggregate by its identity, where the rule set that decides
     * references is selected - each model by its own domain's selection, and
     * every model of the run before any domain is generated. A domain reads
     * other domains' models too: an @extend child inherits its parent's
     * fields, and whether the parent checks its references decides whether
     * the child's check overrides it. Rewritten as each domain came up, that
     * answer depended on which domain was generated first, and a -Pdomain run
     * of the child never rewrote the parent: the Kotlin child did not compile
     * and the Java child dropped the parent's check.
     *
     * A TypeScript run takes these from the server's selection: the client
     * describes what the server sends (see serverRules). It is not gated on
     * v3: a TypeScript run never reads the domain's own publisher.rules for
     * that switch, and the server's rules say it. A second rewrite of a model
     * finds nothing left to do.
     */
    /**
     * referenceColumn names the column of a reference held by its id, which only the ddd and hexagonal
     * rules make: the layered code keeps the relation an object, on JPA's own join column
     * (customer_customer_id) - the column its DDL and the Ossie export name too. Said, not silently ignored.
     */
    private static void warnReferenceColumnUnused(ECoreModel model) {
        String setting = String.valueOf(model.getConfig("referenceColumn")).trim();
        if (!"short".equalsIgnoreCase(setting) && !"field".equalsIgnoreCase(setting)) return;
        // A document has no column to name.
        if (RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa")) == RulesConfig.Persistence.MONGO) return;
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                "[%s] referenceColumn: %s is read by architecture = 'ddd' and 'hexagonal' only - the selected rules"
                        + " keep each @ManyToOne on the default join column, the field and the key's column"
                        + " (customer_customer_id for customer: Customer), in the entity, the DDL and the Ossie export alike.",
                model.getInternalDomainName(), setting));
    }

    /**
     * The settings of env.yml the 2.x generator reads and the 3.0 code does not - each with a value that would change
     * something there, so that one left at its default says nothing.
     */
    private java.util.List<String> unreadSettings(ECoreModel model) {
        java.util.List<String> out = new ArrayList<String>();
        String read = "[" + model.getInternalDomainName() + "] %s is read by the 2.x generator alone%s";
        String instead = ": write @expose or @service on what is to be served";
        if ("false"
                .equals(String.valueOf(model.getConfig("defaultGeneration.api")).trim())) {
            out.add(String.format(read, "defaultGeneration.api: false", instead));
        }
        if ("false"
                .equals(String.valueOf(model.getConfig("defaultGeneration.service"))
                        .trim())) {
            out.add(String.format(read, "defaultGeneration.service: false", instead));
        }
        Object templates =
                model.getConfigMap() == null ? null : model.getConfigMap().get("template");
        if (templates instanceof java.util.Map && !((java.util.Map<?, ?>) templates).isEmpty()) {
            out.add(String.format(
                    read,
                    "template: " + ((java.util.Map<?, ?>) templates).keySet(),
                    ": the 3.0 code takes rule sets (publisher.rules)"));
        }
        if (!kotlin
                && "true"
                        .equals(String.valueOf(model.getConfig("testCode", "false"))
                                .trim())) {
            out.add("[" + model.getInternalDomainName() + "] testCode: true writes no test for the 3.0 Java code; write"
                    + " contract for the tests of the API");
        }
        if ("true".equals(String.valueOf(model.getConfig("outbox", "false")).trim()) && !composesDomainModel()) {
            out.add("[" + model.getInternalDomainName()
                    + "] outbox: true is read by architecture = 'ddd' and 'hexagonal' only");
        }
        return out;
    }

    /** The domains whose rules - by the architecture, or by a selection of their own - hold another root by its id. */
    private java.util.Set<String> domainsById(List<ECoreModel> models) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        ECoreModel saved = currentModel;
        for (ECoreModel model : models) {
            workOn(model);
            if (model != null && shapes(io.elasticore.base.model.pub.rules.ReferencesById.class)) {
                out.add(model.getInternalDomainName());
            }
        }
        workOn(saved);
        return out;
    }

    private void shapeReferences(List<ECoreModel> models) {
        // MongoDB has no table for the pairs: it asks for the mappedBy itself.
        for (ECoreModel model : models) {
            if (model != null && !RulesConfig.mongo(model.getConfig("mode")))
                BackReferences.apply(model, (v3 && !typescript) || kotlin);
        }
        if (!(v3 || kotlin || typescript)) {
            refusePasswordRefresh(models);
            return;
        }
        ECoreModel saved = currentModel;
        try {
            // In every domain first: a class of one may be extended in another.
            for (ECoreModel model : models) {
                if (model == null) continue;
                workOn(model);
                // The column of a 2.x server is what 2.x made it.
                if (!typescript || serverIsClean()) SpecFactory.prepareEnumCodes(model, saidByServer());
                if (model.getEntityModels() == null) continue;
                SpecFactory.prepareTransient(model);
                if (!typescript) SpecFactory.prepareValueLists(model);
                if (shapes(io.elasticore.base.model.pub.rules.ReferencesById.class)) IdReferences.apply(model, models);
                else {
                    IdReferences.withoutMissingJoins(model, models);
                    if (!typescript) warnReferenceColumnUnused(model);
                }
            }
            for (ECoreModel model : models) {
                if (model == null || model.getEntityModels() == null) continue;
                workOn(model);
                // A client of a 2.x server describes what 2.x answers.
                if (!typescript || serverIsClean()) InheritedRelations.apply(model, persistence());
                if (!typescript) IdReferences.sayNotWritten(model);
                if (!typescript) DefaultChecks.check(model);
                if (!typescript)
                    CascadeToOne.sayUnread(model, shapes(io.elasticore.base.model.pub.rules.ReferencesById.class));
                if (!typescript) LanguageWords.checked(model, kotlin);
                if (kotlin && !typescript) {
                    LanguageWords.typesOfKotlin(
                            model, persistence(), shapes(io.elasticore.base.model.pub.rules.ReferencesById.class));
                }
                if (!typescript) CollectionTypes.checked(model, models, kotlin);
                SpecFactory.prepareCounts(model);
                SpecFactory.prepareHtml(model);
                SpecFactory.prepareEncrypt(model);
                // A client of a 2.x server describes what 2.x answers.
                if (!typescript || serverIsClean()) GuardMarks.settle(model, dtoCarriesValueObjects(model));
            }
            // The keys of every domain are shaped by now.
            for (ECoreModel model : models) {
                if (typescript || model == null || model.getEntityModels() == null) continue;
                workOn(model);
                IdReferences.readLate(model);
            }
        } finally {
            workOn(saved);
        }
    }

    /** Whether this is the client's run of a build whose server's run has said what the model warns of. */
    private boolean saidByServer() {
        return typescript && Boolean.getBoolean("elasticore.rules.tsWithBuild");
    }

    /** The class of the domain's entities as the last run left it, or null. */
    private String entityOnDisk(ECoreModel model, String className) {
        ArtifactTarget file = target(model.getNamespace("entity"), className);
        return readText(new File(rootFor(file) + "/" + file.relativePath()));
    }

    /**
     * The 2.x-compatible output has no generated sign-in, so no session refresh: @signin(refresh=password)
     * there would leave sessions open after a password change while the model says they end. It stops the
     * build rather than being ignored.
     */
    private static void refusePasswordRefresh(List<ECoreModel> models) {
        for (ECoreModel model : models) {
            if (model == null || model.getEntityModels() == null) continue;
            io.elasticore.base.model.ModelComponentItems<io.elasticore.base.model.entity.Entity> all =
                    model.getEntityModels().getItems();
            for (int i = 0; i < all.size(); i++) {
                io.elasticore.base.model.entity.Entity entity = all.get(i);
                io.elasticore.base.model.core.Annotation signin =
                        entity.getMetaInfo().getMetaAnnotation("signin");
                java.util.Properties p = signin == null ? null : signin.getProperties();
                String refresh = p == null ? null : p.getProperty("refresh");
                if (refresh == null || !"password".equals(refresh.trim())) continue;
                io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                        "[%s] %s: @signin(refresh=password) is generated by the 3.0 code; the 2.x-compatible output"
                                + " has no generated sign-in, so sessions would stay open after a password change -"
                                + " generate the 3.0 code (output v3), or leave refresh=password out",
                        model.getInternalDomainName(), entity.getIdentity().getName()));
            }
        }
    }

    /**
     * A value object travels in the DTO only where a rule set makes it immutable
     * - and over MyBatis and MongoDB, whose layered DTO would otherwise leave an
     * embedded value out, so an address could not be sent or read at all. The
     * TypeScript client holds what its server does.
     */
    private boolean dtoCarriesValueObjects(ECoreModel model) {
        ECoreModel saved = currentModel;
        try {
            workOn(model);
            return (v3 || kotlin || typescript)
                    && (shapes(io.elasticore.base.model.pub.rules.ImmutableValueObjects.class)
                            || persistence() == RulesConfig.Persistence.MYBATIS
                            || persistence() == RulesConfig.Persistence.MONGO);
        } finally {
            workOn(saved);
        }
    }

    /** How the domain's DTOs hold an embedded value when they hold no value objects (SpecFactory.embeddedAsDto). */
    private SpecFactory.EmbeddedDtos embeddedDtos() {
        if (persistence() != RulesConfig.Persistence.JPA) return SpecFactory.EmbeddedDtos.LEFT_OUT;
        return v3 || kotlin || (typescript && serverIsClean())
                ? SpecFactory.EmbeddedDtos.BOTH_WAYS
                : SpecFactory.EmbeddedDtos.TOWARD_DTO;
    }

    /** The value types some entity of the run embeds without requiring them; worked out once, on first use. */
    private final java.util.IdentityHashMap<ECoreModel, java.util.Set<String>> optionalEmbeddables =
            new java.util.IdentityHashMap<ECoreModel, java.util.Set<String>>();

    /** The classes without a table that are in more than one place (SpecFactory.inSeveralPlaces). */
    private java.util.Set<String> inSeveralPlaces;

    /** The classes of value objects in the history of an entity (SpecFactory.inAHistory). */
    private java.util.Set<String> inAHistory;

    /** Models already emitted, by identity: the shared context re-offers them. */
    private final java.util.Set<ECoreModel> generatedModels =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ECoreModel, Boolean>());

    /** The model being generated, for the configuration a rule selection reads. */
    private ECoreModel currentModel;

    /** Goes to a domain: its configuration decides, and a type is looked up by its name there first. */
    private void workOn(ECoreModel model) {
        currentModel = model;
        io.elasticore.base.model.core.BaseECoreModelContext.workOn(model);
    }

    /** Whether an entity of any of the models lists export in @expose(methods="...") (issue 271). */
    static boolean anyListsExport(List<ECoreModel> models) {
        if (models == null) return false;
        for (ECoreModel m : models) {
            if (m == null || m.getEntityModels() == null) continue;
            ModelComponentItems<Entity> items = m.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                Entity entity = items.get(i);
                if (entity.getMetaInfo() == null || entity.getMetaInfo().getMetaAnnotationMap() == null) continue;
                for (java.util.Map.Entry<String, io.elasticore.base.model.core.Annotation> meta :
                        entity.getMetaInfo().getMetaAnnotationMap().entrySet()) {
                    io.elasticore.base.model.core.Annotation expose = meta.getValue();
                    if (!"expose".equalsIgnoreCase(meta.getKey()) || expose == null || expose.getProperties() == null)
                        continue;
                    for (String key : expose.getProperties().stringPropertyNames()) {
                        if ("methods".equalsIgnoreCase(key)
                                && io.elasticore.base.model.pub.rules.base.ControllerBaseRules.listsExport(
                                        expose.getProperties().getProperty(key))) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private void generate(String domainDirName, List<ECoreModel> models, List<ECoreModel> allModels) {
        if (allModels != null) runModels = allModels;
        System.out.println();
        System.out.println("[" + domainDirName + "]");
        // The refusal codes this domain's rules record as they generate - one
        // catalog for the domain, however many models its blueprint holds.
        io.elasticore.base.model.pub.rules.ErrorCatalog.begin();

        for (ECoreModel model : models) {
            toGenerate.remove(model);
            if (!generatedModels.add(model)) continue;
            packageModuleMap = model.getNamespaceModuleRedirectMap();
            workOn(model);
            io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.upperCase(physicalNames != null
                    && physicalNames.upperCase()
                    && io.elasticore.base.model.pub.rules.naming.PhysicalNames.appliesTo(model));
            // One session per application: @signin is counted over every
            // domain whose controllers land in the same one.
            sayApplication(model);
            if (Boolean.getBoolean("elasticore.rules.list")) {
                listRules(domainDirName);
                continue;
            }
            // Every model's references by identity were rewritten before the
            // first domain was generated (shapeReferences).
            boolean shaped = v3 || kotlin || typescript;
            // Per domain, because the selection is.
            SpecFactory.valueObjectsInDto(dtoCarriesValueObjects(currentModel));
            // Where it does not (layered JPA), an embedded value goes as its embeddable's DTO: both ways in the 3.0
            // code, which says where there is none; toward the DTO in the 2.x-compatible output, as 2.x. A client
            // describes its server's DTO (issue 484).
            SpecFactory.embeddedDtos(embeddedDtos(), (v3 || kotlin) && !typescript);
            // A reserved word is said for the databases this domain writes its DDL for (issue 168).
            io.elasticore.base.model.pub.rules.schema.ReservedWords.declared(declaredDatabases(currentModel));
            SpecFactory.valueListsInDto(v3 || kotlin || typescript);
            // A search sorts only by what its response shows (the 3.0 Java and Kotlin search DTOs).
            SpecFactory.sortsShownOnly(v3 || kotlin);
            // And a root starts with a class for its behaviour where the
            // rule set that makes one - the one that names entity classes -
            // is selected.
            boolean splitByDefault = shaped && shapes(io.elasticore.base.model.pub.rules.EntityClassNamer.class);
            SpecFactory.rootsSplitByDefault(splitByDefault);
            // A layered run writes a lifecycle in the CoreService (issue 320); a DDD one in the behaviour class.
            // Only a plain layered bundle: a selection that adds a domain-model rule set (ddd-*, hex-*) to
            // it generates what it did before (the owner's decision on issue 320).
            SpecFactory.lifecyclesInService(shaped
                    && !splitByDefault
                    && shapes(io.elasticore.base.model.pub.rules.base.ServiceStateRules.class)
                    && !composesDomainModel());
            SpecFactory.commandOnlyRoots(shaped
                    && shapes(io.elasticore.base.model.pub.rules.CommandOnlyRoots.class));
            // A client of a 2.x (compatible) server: its controller drops what
            // @restExclude names and nothing more, so the client offers the rest.
            SpecFactory.compatibleServer(typescript && !serverIsClean());
            // A required reference is required through its key in the DTO;
            // 2.x requires the nested object, which only the response fills.
            SpecFactory.referenceRequiredByKey(shaped);
            if ((v3 || kotlin) && !typescript && persistence() == RulesConfig.Persistence.JPA) {
                notes.addAll(Discriminators.said(model, name -> entityOnDisk(model, name)));
            }
            // Over MyBatis, a member of an aggregate the domain rules bound is
            // written by its root, whatever @service it declares - the rules
            // give it no service, so nothing else would write it.
            // A member is what the model makes one: @aggregate(X), a cascade
            // or a root's @OneToMany - as the domain rules read it.
            // Over MongoDB the same member is a nested document of its root (issue 412): no
            // collection of its own (MongoDocs.ownCollection), whatever @service it declares.
            java.util.Set<String> boundMembers = boundMembers(model);
            io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.aggregateBoundaries(boundMembers);

            List<EntitySpec> specs = new ArrayList<EntitySpec>();
            ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
            while (entities.hasNext()) {
                Entity entity = entities.next();
                EntitySpec spec = entitySpec(entity, domainDirName, model, allModels);
                SpecFactory.collectEntityImports(spec, entity, model);
                specs.add(spec);
                generateEntityArtifacts(entity, spec, model);
                if (!typescript) classOf.put(entityFile(model, spec), model);
            }
            warnWithoutControl(model);
            if ((v3 || kotlin) && !typescript && persistence() != RulesConfig.Persistence.MONGO) {
                // Specs of its own: what they know of the entities they point at is not the writers' to see.
                List<EntitySpec> related = new ArrayList<EntitySpec>();
                for (int i = 0; i < entities.size(); i++)
                    related.add(entitySpec(entities.get(i), domainDirName, model, allModels));
                for (EntitySpec spec : related) relateMyBatis(spec, related);
                TwoFieldsOneColumn.check(related, persistence() == RulesConfig.Persistence.MYBATIS);
            }

            generateDtos(domainDirName, model, specs);
            if (!typescript) warnUnenforced(model);
            if (!typescript && (v3 || kotlin)) {
                for (String unread : unreadSettings(model)) {
                    io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", unread);
                }
            }
            // A rule set of the domain model added to a layered bundle reads what it is for.
            if (!typescript && (v3 || kotlin) && !composesDomainModel()) {
                for (String unread : LayeredWords.unread(model, persistence() == RulesConfig.Persistence.JPA)) {
                    io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", unread);
                }
            }
            if (!typescript) warnFlagsWithoutSearch(model, specs);
            // env.yml config: maxPageSize bounds the 3.0 code's search DTOs, a domain of no entity's too: a value that
            // is no number is said once - here, as a domain of no entity never gets past generateSupportTypes' early
            // return (a Java run does not call it).
            if ((v3 || kotlin) && !typescript) {
                String problem = SpecFactory.domainMaxPageSizeProblem(domainDirName, model);
                if (problem != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(problem);
            }
            // Said by the server's run; a client's run says it too, unless the build runs it right
            // after the server's (tsWithBuild), which has said it already.
            if (!saidByServer()) {
                RemovedDsl.record(RemovedDsl.of(model.getInternalDomainName(), model, specs), deprecationsSaid);
                String unlabelled = v3 || kotlin || typescript ? describedWithoutLabel(domainDirName, specs) : null;
                if (unlabelled != null) notes.add(unlabelled);
            }
            if (preview != null && !typescript) {
                try {
                    noteInverseOneToOnes(model, specs);
                } catch (RuntimeException | StackOverflowError e) {
                    // The report is a help: what it cannot say never fails the check (issue 406).
                }
            }
            // The rule sets a selection names are the run's own: publisher.rules.ts is the client's.
            if (captured == null) {
                RemovedDsl.record(
                        RemovedDsl.ofRuleSets(model.getInternalDomainName(), contributingRules()), deprecationsSaid);
            }
            // env.yml config: enumInputByName - a value it does not take is said here, where every domain's run
            // passes, a domain of no enumeration too.
            if ((v3 || kotlin) && !typescript) warnEnumInputByName(model);
            if (!typescript) {
                warnStubsOverMoves(specs);
                recordDdl(domainDirName, model, specs);
            }

            if (typescript) {
                generateEnums(model);
                io.elasticore.base.model.pub.rules.DomainSpec tsDomain =
                        SpecFactory.fromDomain(domainDirName, model, specs);
                // apiSupport.ts is one file of the whole run: it carries the export's types
                // when an entity of any domain lists export (issue 271), not only this one's.
                io.elasticore.base.model.pub.rules.lang.typescript.TypeScriptApiRules.exportsInRun(
                        anyListsExport(allModels));
                try {
                    emitDomain(tsDomain, "apiSupport", target("", "apiSupport"), "ts-api");
                } finally {
                    io.elasticore.base.model.pub.rules.lang.typescript.TypeScriptApiRules.exportsInRun(null);
                }
                // A domain-level file a rule set listed for TypeScript declares
                // (DomainArtifactContributor), as its per-entity files are asked
                // for above (issue 266: the TypeScript run never asked).
                emitContributedDomain(tsDomain, model);
                continue;
            }

            lookForServices(model);

            // The rest still write Java from their own rules - EnumBaseRules
            // builds converter bodies, RepositoryBaseRules builds signatures -
            // so a Kotlin run emits only what the kt bundle covers rather than
            // putting Java into a Kotlin source tree. Each joins as its rules
            // learn the language.
            if (kotlin) {
                generateEnums(model);
                generatePorts(model);
                // A .proto is not Java or Kotlin, so it is emitted unchanged.
                generateProtoPorts(model);
                generateKotlinDomainArtifacts(domainDirName, model, specs);
                generateSupportTypes(domainDirName, model, specs);
                // After the repositories: a MongoDB search is what they resolve (schemaInfo: model).
                writeSchemaInfo(model);
                continue;
            }

            generateEnums(model);
            generatePorts(model);
            generateProtoPorts(model);
            generateDomainArtifacts(domainDirName, model, specs);
            // After the mappers and repositories: a MyBatis or MongoDB search is what they resolve.
            writeSchemaInfo(model);
        }
    }

    /**
     * Where a domain's services, controllers and repositories would be, looked at by removeStale and findLeftBehind
     * whether or not this run writes one: 2.x wrote them for an entity the 3.0 code writes none for, and in a domain
     * with no other such entity nobody said they were still there (issue 536). Only a merging run asks what still
     * uses a file before it removes it (removeUnused), so only that one looks.
     */
    private void lookForServices(ECoreModel model) {
        if (cache == null) return;
        for (String key : new String[] {"service", "control", "repository"}) {
            String pkg = model.getNamespace(key);
            if (pkg == null) continue;
            ArtifactTarget where = target(pkg, "x");
            generatedDirs.add(new File(rootFor(where) + "/" + where.relativePath()).getParentFile());
        }
    }

    /**
     * One file per declared DTO. A search DTO is a different artifact with its
     * own template, so which one to write is decided by what the DTO declares
     * itself to be.
     */
    /**
     * Mapper sections of the domain being generated. 2.x walks the entity
     * models first, emitting every forward mapping, then the DTO models,
     * emitting every reverse one, then the searchable pairs - so the halves
     * are kept apart and ordered at assembly.
     */
    private final List<String[]> mapperForwardSections = new ArrayList<String[]>();
    private final List<String> mapperReverseSections = new ArrayList<String>();
    private final List<String> mapperSpecSections = new ArrayList<String>();

    /** How an entry of a member list finds its member, by member DTO, and the DTOs some list holds (MembersByKey). */
    private final Map<String, String> mapperMemberSections = new java.util.LinkedHashMap<String, String>();

    private final java.util.Set<String> mapperMembersUsed = new java.util.HashSet<String>();

    /** A MyBatis domain's search conditions, by search DTO name (MyBatisSearchRules). */
    private final Map<String, String> mybatisSearch = new java.util.HashMap<String, String>();

    /** A MongoDB domain's search conditions, by search DTO name (MyBatisSearchRules). */
    private final Map<String, String> mongoSearch = new java.util.HashMap<String, String>();

    /** The entities of a MongoDB domain whose repository is written with the domain's artifacts. */
    private final List<EntitySpec> mongoStored = new ArrayList<EntitySpec>();

    /** The entities of a MyBatis domain whose mapper is written with the domain's artifacts. */
    private final List<EntitySpec> mybatisMapped = new ArrayList<EntitySpec>();

    /** Every model of the run, for an entity a relation reaches in another domain. */
    private List<ECoreModel> runModels = new ArrayList<ECoreModel>();

    /** The shadow namespaces of the types the mapper's sections referenced. */
    private final java.util.Set<String> mapperNamespaces = new java.util.HashSet<String>();

    /** How many DTOs of each entity the domain has produced sections for. */
    private final Map<String, Integer> mapperOrdinals = new java.util.HashMap<String, Integer>();

    /** The DTOs whose list methods have a number, toItem2List, by the place of their reverse section. */
    private final Map<Integer, EntitySpec> mapperNumbered = new java.util.TreeMap<Integer, EntitySpec>();

    private void generateDtos(String domainDirName, ECoreModel model, List<EntitySpec> entitySpecs) {
        if (model.getDataTransferModels() == null) return;

        ModelComponentItems<io.elasticore.base.model.dto.DataTransfer> dtos =
                model.getDataTransferModels().getItems();
        for (int i = 0; i < dtos.size(); i++) {
            io.elasticore.base.model.dto.DataTransfer dto = dtos.get(i);
            String name = dto.getIdentity().getName();
            EntitySpec spec = SpecFactory.fromDto(dto, model, domainDirName);

            boolean searchable = dto.getMetaInfo().hasMetaAnnotation("searchable");
            ArtifactTarget out = target(model.getNamespace("dto"), name);

            // toSpec takes the search DTO as its parameter, so the mapper's
            // section for it cannot stand where a rule declined to write it.
            boolean searchDtoWritten = false;
            if (searchable) {
                relateSearched(spec, entitySpecs);
                searchDtoWritten = emit(spec, "srchdto", out, "jpa-searchdto",
                        typescript ? "jpa-dto-file-ts"
                                : kotlin ? "jpa-searchdto-file-kt"
                                : v3 ? "jpa-searchdto-file-v3" : "jpa-searchdto-file");
            } else {
                emit(spec, "dto", out, "jpa-dto",
                        typescript ? "jpa-dto-file-ts"
                                : kotlin ? "jpa-dto-file-kt"
                                : v3 ? "jpa-dto-file-v3" : "jpa-dto-file");
            }

            collectMapperSection(spec, dto, model, searchable, searchDtoWritten);

            // A @searchResult(entity) DTO with no @template is still what the
            // entity's search answers with, so the mapper converts the entity
            // to it - one way, as 2.x does for a SEARCH_RESULT relationship.
            String resultOf = searchable ? null : SpecFactory.searchResultEntityOf(dto, model);
            if (resultOf != null) {
                collectSearchResultSection(SpecFactory.fromDto(dto, model, domainDirName, resultOf));
            }

            if (!searchable) generateKeyDto(dto, model, domainDirName);
        }
    }

    /**
     * The key DTO of a templated DTO: the same file with only the key fields.
     * A DTO built from several templates has no single entity to key on, so
     * 2.x skips it - and so does this.
     *
     * The key is the entity's, and so is the file: the 3.0 code writes it once, from the entity. Written for each DTO,
     * with what that one says of itself, it was the last one's, and elcoreValidate found it stale after every build.
     */
    private void generateKeyDto(io.elasticore.base.model.dto.DataTransfer dto, ECoreModel model, String domainDirName) {
        String template = io.elasticore.base.model.dto.TemplateList.namesOf(dto.getMetaInfo());
        if (template == null || template.isEmpty() || template.indexOf(',') >= 0) return;
        // 2.x writes none for a DTO that does not declare its @template.
        if (!(v3 || kotlin || typescript) && dto.standsIn()) return;
        // An entity of another domain has its key DTO there, beside its service; the 3.0 code writes no
        // copy of it here (issue 331). The 2.x-compatible output keeps the one 2.x writes.
        if ((v3 || kotlin || typescript)
                && SpecFactory.ofAnotherDomain(template, dto.getIdentity().getDomainId())) return;
        // Named simply: an entity of another domain may be written with its domain (common:Office).
        String simple = template.substring(template.lastIndexOf(':') + 1).trim();

        String keyName = String.format("%sKeyDTO", simple);
        EntitySpec keySpec = SpecFactory.fromDto(dto, model, domainDirName);
        if (v3 || kotlin || typescript) {
            // The service and the controller take it whatever the DTO says of the key: again without @id, by another
            // name, or not at all.
            boolean keyed = hasKey(model.getEntityModels().findByName(simple));
            for (io.elasticore.base.model.pub.rules.FieldSpec f : keySpec.ownFields())
                keyed |= f.hasDsl("id") || f.hasDsl("pk");
            ArtifactTarget out = target(model.getNamespace("dto"), keyName);
            if (!keyed || !keyDtos.add(rootFor(out) + "/" + out.relativePath())) return;
            keySpec = SpecFactory.fromDto(
                    SpecFactory.keyDtoOf(dto.getIdentity().getDomainId(), simple, keyName, model),
                    model,
                    domainDirName);
        }
        keySpec.keyDtoClassName(keyName);

        emit(keySpec, "dto",
                target(model.getNamespace("dto"), keyName),
                "jpa-dto", typescript ? "jpa-dto-file-ts"
                        : kotlin ? "jpa-dto-file-kt"
                        : v3 ? "jpa-dto-file-v3" : "jpa-dto-file");
    }

    /** The entities whose service reads the key of a create or an update from their DTO, by domain and file of that DTO. */
    private final Map<String, EntitySpec> keysRead = new java.util.HashMap<String, EntitySpec>();

    /**
     * A create and an update of the service read the key from the DTO of the entity: one that drops it (saleId: --), or
     * has it under another name alone, did not compile. The services are written before the DTOs.
     */
    private void refuseWithoutKey(EntitySpec spec, String target, ArtifactTarget out, SourceCode code) {
        if (code.compatible() || typescript || currentModel == null) return;
        // Two modules may each have a domain of the same name, and two domains one package.
        String domain = currentModel.getInternalDomainName() + ":";
        if ("service".equals(target)) {
            if (!code.isMethodExcluded("save")
                    || !code.isMethodExcluded("update")
                    || !code.isMethodExcluded("batchUpdate"))
                keysRead.put(domain + fileOf(target(currentModel.getNamespace("dto"), spec.dtoClassName())), spec);
            return;
        }
        // What a DTO takes from another one is declared there.
        if (!"dto".equals(target)
                || code.declaredFields().isEmpty()
                || spec.hasMeta("extend")
                || spec.parentName() != null) return;
        EntitySpec entity = keysRead.get(domain + fileOf(out));
        if (entity == null || madeFromAnotherModel()) return;
        for (io.elasticore.base.model.pub.rules.FieldSpec key : entity.servedKey()) {
            // The key of a relation is in the DTO under the name it flattens to. One the server makes is read as well:
            // an update finds its row by it.
            if (code.declaredFields().containsKey(key.name()) || key.isEntityRef()) continue;
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[%s] %s: the key of %s, %s, is not in it, and a create and an update read it there - declare it: %s: %s",
                    entity.domainClassName(),
                    out.fileName(),
                    entity.getName(),
                    key.name(),
                    key.name(),
                    key.raw().getTypeInfo().getInitTypeInfo().trim()));
        }
    }

    /**
     * Whether another domain of the run has the name of this one: its DTOs are made from that one's model, and what they
     * lack is no word of theirs. The build says so of the two env.yml.
     */
    private boolean madeFromAnotherModel() {
        io.elasticore.base.ModelDomain named = io.elasticore.base.model.core.BaseECoreModelContext.getContext()
                .getDomain(currentModel.getInternalDomainName());
        return named != null && !same(named.getModel(), currentModel);
    }

    /** Whether the entity has a key, its own or one of a class above. */
    private static boolean hasKey(Entity entity) {
        if (entity == null || entity.getAllFieldListMap() == null) return false;
        for (Object f : entity.getAllFieldListMap().values()) {
            if (((io.elasticore.base.model.entity.Field) f).hasAnnotation("id", "pk")) return true;
        }
        return false;
    }

    /** The key DTOs written, by their file. */
    private final java.util.Set<String> keyDtos = new java.util.HashSet<String>();

    private void addMapperNamespace(io.elasticore.base.model.pub.rules.FieldSpec f) {
        if (f.isBaseType()) return;
        String pkg = SpecFactory.packageOfType(f.coreItemType());
        if (pkg != null) mapperNamespaces.add(pkg + ".*");
        // The 3.0 code reads a value through the DTO its @dtype names, and so through that DTO's mapper - another
        // domain's (common's AddressDTO, CommonMapper) is in that domain's dto package (issue 484).
        String declared = v3 || kotlin ? f.dtoTypeName() : null;
        if (declared == null || declared.isEmpty() || currentModel == null) return;
        String dtoPkg =
                SpecFactory.packageOfType(io.elasticore.base.model.entity.TypeInfo.getParameterTypeName(declared));
        if (dtoPkg != null && !dtoPkg.equals(currentModel.getNamespace("dto"))) mapperNamespaces.add(dtoPkg + ".*");
    }

    /**
     * One mapper section per DTO-entity pair, built the way 2.x builds the
     * domain's mapper: the mapping methods for a templated DTO, the toSpec
     * methods for a searchable one. The sections are collected here and the
     * file is assembled with the domain artifacts.
     */
    /**
     * An engine for one mapper section, carrying the language being written.
     * A section is rendered on its own and then pasted into the domain file,
     * so it needs telling which language it is in - the file it lands in
     * cannot tell it afterwards.
     */
    private RuleEngine sectionEngine(String... ruleSets) {
        RuleEngine engine = new RuleEngine().templateSet(
                kotlin ? SourceCode.TemplateSet.KOTLIN
                        : v3 ? SourceCode.TemplateSet.V3 : SourceCode.TemplateSet.COMPATIBLE);

        // What the domain configured, so a mapper is written by the same
        // selection as everything else it is generated alongside. Without
        // this the mapper was the one artifact no configuration could reach,
        // and a ruleset could state a thing about the model in every file
        // except the one that reads and writes it - the aggregate boundary
        // was declared on the entity and then crossed by the mapper.
        for (io.elasticore.base.model.pub.rules.CodeRules r : configuredSectionRules()) {
            engine.register(r);
        }
        for (String rs : ruleSets) {
            for (io.elasticore.base.model.pub.rules.CodeRules r
                    : RuleCatalog.standard().rulesOf(rs)) {
                engine.register(r);
            }
        }
        // Suppressed here as everywhere else, so -PlistRules and the mapper agree.
        for (String id : RulesConfig.resolveSuppress(domainConfig("publisher.suppress"))) {
            engine.suppress(id);
        }
        return engine;
    }

    /**
     * The configured rule sets a mapper section may take, which is all of
     * them except the ones that decide what a section IS.
     *
     * A section's shell is the caller's to choose - a searchable DTO's
     * section is not the same file text as a templated one's, and the two
     * shells cannot both be registered without writing each other's output.
     * So the shells are filtered out here and named explicitly at the call,
     * exactly as before; everything else the configuration says is honoured.
     *
     * A domain that configures nothing adds nothing, which is what keeps the
     * default output byte-identical.
     */
    private java.util.List<io.elasticore.base.model.pub.rules.CodeRules> configuredSectionRules() {
        java.util.List<io.elasticore.base.model.pub.rules.CodeRules> out =
                new java.util.ArrayList<io.elasticore.base.model.pub.rules.CodeRules>();

        java.util.List<String> names = configuredRules();
        // A domain that names nothing still runs a bundle - the one its build
        // declared, or the v3 / Kotlin default. Reading only env.yml here
        // left the mapper sections without their boundary and write-guard
        // rules whenever the bundle came from the build rather than the
        // domain: members were dropped and refs wrote into other aggregates.
        // The compatible 2.x run stays exactly as it was.
        if (names == null && !typescript
                && (v3 || kotlin || RulesConfig.declaredArchitecture() != null)) {
            names = java.util.Collections.singletonList(defaultBundle());
        }
        // The project's own rule sets reach the mapper too. Only those on a
        // compatible run with nothing configured: adding the whole default
        // bundle there would change what 2.x wrote.
        if (names == null) {
            names = typescript ? null : RulesConfig.addedRules();
            if (names == null || names.isEmpty()) return out;
        } else {
            names = withAddedRules(names);
        }

        for (String name : names) {
            for (io.elasticore.base.model.pub.rules.CodeRules r
                    : RuleCatalog.standard().rulesOf(name)) {
                if (!decidesSectionShape(r)) out.add(r);
            }
        }
        return out;
    }

    /** Whether a rule set is one of the mapper shells the caller picks. */
    private boolean decidesSectionShape(io.elasticore.base.model.pub.rules.CodeRules r) {
        return r instanceof io.elasticore.base.model.pub.rules.base.MapperBaseRules
                || r instanceof io.elasticore.base.model.pub.rules.base.MapperAssembleRules
                || r instanceof io.elasticore.base.model.pub.rules.base.MapperSpecRules
                || r instanceof io.elasticore.base.model.pub.rules.base.MapperSpecShellRules
                || r instanceof io.elasticore.base.model.pub.rules.lang.java.MapperFileRules
                || r instanceof io.elasticore.base.model.pub.rules.lang.kotlin.KotlinMapperAssembleRules
                || r instanceof io.elasticore.base.model.pub.rules.lang.kotlin.KotlinMapperSpecShellRules;
    }

    /**
     * Under MyBatis and MongoDB, a search DTO with a @searchFlag is handed the entity it searches, related as the
     * mapper XML or the repository reads it (relateMyBatis, which those run again): a flag their query cannot ask is
     * then left out of the search DTO too, not only of the query (SearchFlags). Other search DTOs are not touched.
     */
    private void relateSearched(EntitySpec dto, List<EntitySpec> entitySpecs) {
        if (persistence() != RulesConfig.Persistence.MYBATIS && persistence() != RulesConfig.Persistence.MONGO) return;
        if (entitySpecs == null || !io.elasticore.base.model.pub.rules.base.SearchFlags.declared(dto)) return;
        for (EntitySpec entity : entitySpecs) {
            if (!entity.getName().equals(dto.getName())) continue;
            relateMyBatis(entity, entitySpecs);
            dto.searchedEntity(entity);
            return;
        }
    }

    private void collectMapperSection(EntitySpec spec,
                                      io.elasticore.base.model.dto.DataTransfer dto,
                                      ECoreModel model, boolean searchable,
                                      boolean searchDtoWritten) {
        String entityName = spec.getName();
        if (model.getEntityModels().findByName(entityName) == null) {
            if (searchable) warnSearchedElsewhere(dto, entityName);
            return;
        }

        // Only a DTO that gets reverse list methods takes a name: a search
        // DTO maps through toSpec, so one declared first must not push the
        // entity's own DTO to toBlogPost2List the way it did.
        if (!searchable) {
            Integer seenBefore = mapperOrdinals.get(entityName);
            int ordinal = (seenBefore == null ? 0 : seenBefore) + 1;
            mapperOrdinals.put(entityName, ordinal);
            spec.mapperOrdinal(ordinal);
        }

        // The shadow model of 2.x resolves every referenced type's package.
        for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.dtoFields()) {
            addMapperNamespace(f);
        }
        for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.allFields()) {
            addMapperNamespace(f);
        }

        try {
            if (searchable && persistence() == RulesConfig.Persistence.MYBATIS) {
                // Over MyBatis a search is the mapper XML's WHERE clause: its
                // conditions are kept for the entity's XML, and the mapper
                // class gets no toSpec.
                if (!searchDtoWritten) return;
                SourceCode conditions = sectionEngine("mybatis-search")
                        .run(spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.TARGET);
                mybatisSearch.put(dto.getIdentity().getName(), String.join("\n",
                        conditions.blockLines(io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.BLOCK)));
                return;
            }
            if (searchable && persistence() == RulesConfig.Persistence.MONGO) {
                // Over MongoDB a search is the repository's Criteria, read off
                // the same conditions MyBatis reads; the mapper gets no toSpec.
                if (!searchDtoWritten) return;
                // Read as MyBatis reads them; what the rules say names this mode.
                spec.config(io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.MODE, "mongo");
                SourceCode conditions = sectionEngine("mybatis-search")
                        .run(spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.TARGET);
                mongoSearch.put(
                        dto.getIdentity().getName(),
                        String.join(
                                "\n",
                                conditions.blockLines(
                                        io.elasticore.base.model.pub.rules.mybatis.MyBatisSearchRules.BLOCK)));
                return;
            }
            if (searchable) {
                // A search DTO a rule declined has no type to take, so the
                // section that would take it is not written either - and the
                // DTO is still not mapped, since a search DTO never was.
                if (!searchDtoWritten) return;
                SourceCode specCode = sectionEngine("jpa-mapper-spec",
                        kotlin ? "jpa-mapper-spec-shell-kt" : "jpa-mapper-spec-shell")
                        .run(spec, "mapper");
                // A rule may have declined the section - the aggregate reading
                // does, for a DTO of an entity nothing queries on its own.
                String text = specCode.isMake() ? specCode.renderBlock("spec") : "";
                if (!text.isEmpty()) mapperSpecSections.add(text);
            } else {
                // Whether a field holds an embeddable's DTO as a list, which keeps its list methods.
                if (spec.isEmbeddableType(entityName)) {
                    spec.knownListMappedDtos(io.elasticore.base.model.pub.jpa.ListMappedDtos.of(runModels));
                }
                if (v3 || kotlin) spec.ownMappings(this::ownMapping);
                SourceCode code = sectionEngine("jpa-mapper",
                        kotlin ? "jpa-mapper-assemble-kt" : "jpa-mapper-assemble")
                        .run(spec, "mapper");
                String fwd = code.renderBlock("forward");
                String rev = code.renderBlock("reverse");
                if (!fwd.isEmpty()) mapperForwardSections.add(new String[]{entityName, fwd});
                if (!rev.isEmpty()) {
                    if (spec.mapperOrdinal() > 1) mapperNumbered.put(mapperReverseSections.size(), spec);
                    mapperReverseSections.add(rev);
                }
                String member = code.renderBlock(io.elasticore.base.model.pub.rules.base.MembersByKey.METHODS);
                if (!member.isEmpty())
                    mapperMemberSections.put(dto.getIdentity().getName(), member);
                mapperMembersUsed.addAll(code.blockLines(io.elasticore.base.model.pub.rules.base.MembersByKey.USED));
                // A migration check's, on a first 3.0 build: never this section's failure.
                if (preview != null && upgradeBases != null && Boolean.getBoolean(PROP_MIGRATION_CHECK)) {
                    try {
                        noteServerSet(dto.getIdentity().getName(), spec, code);
                    } catch (RuntimeException e) {
                        notes.add("[elcore3] " + dto.getIdentity().getName() + ": its @readonly / @noinput fields"
                                + " could not be read for the migration check (" + e + ")");
                    }
                }
            }
        } catch (RuntimeException e) {
            // A section that threw is mapping code the mapper will not carry,
            // and nothing downstream is missing a file to notice it by.
            failed++;
            notes.add(entityName + " mapper section: " + e);
        }
    }

    /** The mappings ownMapping wrote, by the domain whose rules wrote them and the type's name. */
    private final Map<String, SourceCode> ownMappings = new java.util.HashMap<String, SourceCode>();

    /**
     * How a request writes a row, or a value object, through its own DTO - for the mapper of another one that reaches
     * it by {@code @ref} (WriteGuardRules): written by the same rules, and never to a file. A field the DTO has none of
     * is read as if it had it (EntitySpec.leftOutOfDto tells them apart), so a type without a DTO is read too; one whose
     * own API changes no row takes nothing. Null for no type of the run.
     */
    private SourceCode ownMapping(String type) {
        String key = currentModel.getInternalDomainName() + "/" + type;
        if (ownMappings.containsKey(key)) return ownMappings.get(key);
        SourceCode made = null;
        io.elasticore.base.ECoreModelContext ctx = io.elasticore.base.model.core.BaseECoreModelContext.getContext();
        Entity row = ctx == null ? null : ctx.findModelComponent(type, Entity.class);
        io.elasticore.base.ModelDomain domain =
                row == null ? null : ctx.getDomain(row.getIdentity().getDomainId());
        ECoreModel m = domain == null ? null : domain.getModel();
        if (row == null || m == null) {
            // Not among the domains the context holds: after the running domain, the models of the run.
            List<ECoreModel> models = new ArrayList<ECoreModel>();
            models.add(currentModel);
            models.addAll(runModels);
            for (ECoreModel each : models) {
                Entity found = each.getEntityModels() == null
                        ? null
                        : each.getEntityModels().findByName(type);
                if (found != null) {
                    row = found;
                    m = each;
                    break;
                }
            }
        }
        if (row != null && m != null) {
            // Not SpecFactory.fromDto, which writes the relations into a DTO whose own turn to be written has not come.
            EntitySpec spec = SpecFactory.fromEntity(row, m, m.getInternalDomainName());
            io.elasticore.base.model.dto.DataTransfer dto = m.getDataTransferModels() == null
                    ? null
                    : m.getDataTransferModels().findByName(spec.dtoClassName());
            ListMap<String, Field> stored = row.getAllFieldListMap();
            ListMap<String, Field> sent = dto == null ? null : dto.getAllFieldListMap();
            spec.viewed(dto == null ? JsonViews.mode(row, m) : JsonViews.mode(dto, m), true, stored);
            for (Field f : stored.getList()) {
                if (sent == null || !sent.containsKey(f.getName())) spec.addDtoField(f);
            }
            made = ControllerBaseRules.servesNoUpdate(spec)
                    ? new RuleEngine().run(spec, "mapper")
                    : sectionEngine("jpa-mapper", kotlin ? "jpa-mapper-assemble-kt" : "jpa-mapper-assemble")
                            .run(spec, "mapper");
        }
        ownMappings.put(key, made);
        return made;
    }

    /**
     * A @searchable DTO is searched in its entity's domain only: the mapper's toSpec is written
     * where the entity is. Declared in another domain, it gets no toSpec and searches by nothing.
     */
    private static void warnSearchedElsewhere(io.elasticore.base.model.dto.DataTransfer dto, String entityName) {
        String named = dto.getMetaInfo()
                .getMetaAnnotationValue(io.elasticore.base.model.dto.DataTransferAnnotation.META_SEARCHABLE_NAME);
        if (named == null || named.isEmpty()) return;
        String domain = dto.getIdentity().getDomainId();
        String home = SpecFactory.domainOfEntity(entityName);
        // Another model of the same domain: not this warning's case.
        if (home != null && home.equals(domain)) return;
        String dtoName = dto.getIdentity().getName();
        // Quoted as written: @searchable(entity=X), or @searchable(X) as entity @dto declares its search DTO.
        String written = dto.getMetaInfo().getMetaAnnotationValue("searchable.entity") == null
                ? entityName
                : "entity=" + entityName;
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(
                home == null
                        ? String.format(
                                "[%s] %s @searchable(%s): no domain declares an entity %s, so nothing is"
                                        + " searched by %s (no toSpec is written).",
                                domain, dtoName, written, entityName, dtoName)
                        : String.format(
                                "[%s] %s @searchable(%s): %s is declared in domain '%s', and a search DTO is"
                                        + " searched only in its entity's domain - no toSpec is written for it here."
                                        + " Declare %s in domain '%s'.",
                                domain, dtoName, written, entityName, home, dtoName, home));
    }

    /** The entity-to-DTO half of a mapper section, for a @searchResult DTO without a @template. */
    private void collectSearchResultSection(EntitySpec spec) {
        for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.dtoFields()) {
            addMapperNamespace(f);
        }
        try {
            SourceCode code = sectionEngine("jpa-mapper", kotlin ? "jpa-mapper-assemble-kt" : "jpa-mapper-assemble")
                    .run(spec, "mapper");
            String fwd = code.renderBlock("forward");
            if (!fwd.isEmpty()) mapperForwardSections.add(new String[] {spec.getName(), fwd});
        } catch (RuntimeException e) {
            failed++;
            notes.add(spec.getName() + " search result mapper section: " + e);
        }
    }

    /**
     * One interface per declared transaction port. A proto port is a
     * different artifact and its rule set declines to write this one.
     */
    private void generatePorts(ECoreModel model) {
        if (model.getPortModels() == null) return;
        if (model.getNamespace("port") == null) return;

        ModelComponentItems<io.elasticore.base.model.port.Port> ports =
                model.getPortModels().getItems();
        List<io.elasticore.base.model.pub.rules.PortSpec> springPorts =
                new ArrayList<io.elasticore.base.model.pub.rules.PortSpec>();
        for (int i = 0; i < ports.size(); i++) {
            io.elasticore.base.model.port.Port port = ports.get(i);
            String name = port.getIdentity().getName();
            io.elasticore.base.model.pub.rules.PortSpec spec = SpecFactory.fromPort(port, model);
            io.elasticore.base.model.pub.rules.base.PortStatements.check(spec);
            emitPort(spec, target(model.getNamespace("port"), name));
            if (spec.springHttp() && !spec.operations().isEmpty() && !typescript) springPorts.add(spec);
            // A database port of a MyBatis domain runs on MyBatis: a mapper, its XML and the adapter.
            if ((v3 || kotlin)
                    && !typescript
                    && io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.applies(spec)) {
                emitMyBatisPort(spec);
            }
        }
        if (!springPorts.isEmpty()) emitSpringHttpServices(model, springPorts);

        // Where a properties file of Spring ports would be, looked at by
        // removeStale whether or not this run wrote one: turning httpPort:
        // spring off again must take the file away with the ports.
        if (ports.size() > 0 && !typescript) {
            String domainName = ports.get(0).getIdentity().getDomainId();
            ArtifactTarget props = ArtifactTarget.of("resource", "src/main/resources", "properties",
                    model.getNamespace("port"),
                    io.elasticore.base.model.pub.rules.base.SpringHttpPorts.propertiesName(domainName), true);
            File dir = new File(rootFor(props) + "/" + props.relativePath()).getParentFile();
            if (dir != null) generatedDirs.add(dir);
        }
    }

    /**
     * What registers a domain's Spring HTTP ports (httpPort: spring): the
     * configuration class beside them and the properties file with each
     * group's base URL and timeouts.
     */
    private void emitSpringHttpServices(ECoreModel model, List<io.elasticore.base.model.pub.rules.PortSpec> ports) {
        io.elasticore.base.model.pub.rules.PortSpec first = ports.get(0);
        String className = io.elasticore.base.model.pub.rules.base.SpringHttpPorts.configClassName(first.domainClassName());
        String domainName = first.id().substring(0, first.id().indexOf('.'));
        String propertiesName = io.elasticore.base.model.pub.rules.base.SpringHttpPorts.propertiesName(domainName);

        for (io.elasticore.base.model.pub.rules.PortSpec p : ports) {
            for (String what : io.elasticore.base.model.pub.rules.base.SpringHttpPorts.unsupported(p)) {
                io.elasticore.base.util.ConsoleLog.printDslWarn(String.format(
                        "[elcore3] %s: %s has no Spring HTTP client setting and is not applied (httpPort: spring)",
                        p.id(), what));
            }
        }

        ArtifactTarget config = target(model.getNamespace("port"), className);
        try {
            write(String.format("    %-12s %s", "httpServices", config.relativePath()), config,
                    io.elasticore.base.model.pub.rules.base.SpringHttpPorts.configuration(
                            kotlin ? io.elasticore.base.model.pub.rules.Syntax.KOTLIN
                                    : io.elasticore.base.model.pub.rules.Syntax.JAVA,
                            model.getNamespace("port"), className, propertiesName, ports));
        } catch (RuntimeException e) {
            failed(String.format("    %-12s %s", "httpServices", config.relativePath()), config, e);
        }

        // Beside the configuration class's package, which is where its @PropertySource looks.
        ArtifactTarget props = ArtifactTarget.of("resource", "src/main/resources", "properties",
                model.getNamespace("port"), propertiesName, true);
        try {
            write(String.format("    %-12s %s", "httpServices", props.relativePath()), props,
                    io.elasticore.base.model.pub.rules.base.SpringHttpPorts.properties(domainName, ports));
        } catch (RuntimeException e) {
            failed(String.format("    %-12s %s", "httpServices", props.relativePath()), props, e);
        }
    }

    /** A database port of a MyBatis domain: its mapper, the mapper's XML, and the adapter that implements the port. */
    private void emitMyBatisPort(io.elasticore.base.model.pub.rules.PortSpec spec) {
        String pkg = io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.packageOf(spec);
        String name = spec.getName();
        emitPortArtifact(
                spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.MAPPER, target(pkg, name + "Mapper"));
        emitPortArtifact(spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.XML,
                ArtifactTarget.resource("src/main/resources", "xml", pkg, name + "Mapper"));
        emitPortArtifact(
                spec,
                io.elasticore.base.model.pub.rules.mybatis.MyBatisPortRules.ADAPTER,
                target(pkg, name + "Adapter"));
    }

    private void emitPortArtifact(io.elasticore.base.model.pub.rules.PortSpec spec, String targetName, ArtifactTarget out) {
        String label = String.format("    %-12s %s", targetName, out.relativePath());
        try {
            SourceCode code = engine("mybatis-port").run(spec, targetName);
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    private void emitPort(io.elasticore.base.model.pub.rules.PortSpec spec, ArtifactTarget out) {
        String label = String.format("    %-12s %s", "port", out.relativePath());
        try {
            SourceCode code = engine("port").run(spec, "port");
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    /**
     * One .proto file per declared gRPC port (meta type=proto). Every other
     * port kind is Java; this one is not, so it bypasses the "port" rule set
     * entirely rather than filling one of its slots.
     */
    private void generateProtoPorts(ECoreModel model) {
        if (model.getPortModels() == null) return;
        if (model.getNamespace("proto") == null) return;

        ModelComponentItems<io.elasticore.base.model.port.Port> ports =
                model.getPortModels().getItems();
        for (int i = 0; i < ports.size(); i++) {
            io.elasticore.base.model.port.Port port = ports.get(i);
            String type = port.getMetaInfo().getMetaAnnotationValue("type");
            if (!"proto".equals(type)) continue;

            io.elasticore.base.model.pub.rules.ProtoServiceSpec spec =
                    SpecFactory.fromProtoService(port, model);
            emitProto(spec, spec.target());
            // The stubs the .proto's service needs on this side of the wire.
            emitProtoStub(spec, "grpc_svc_provider", "Provider");
            emitProtoStub(spec, "grpc_svc_client", "Client");
        }
    }

    /**
     * One gRPC stub of a proto service. The .proto is language-neutral; these
     * are source in the language being generated, so they go to its tree.
     */
    private void emitProtoStub(io.elasticore.base.model.pub.rules.ProtoServiceSpec spec,
                               String artifact, String suffix) {
        ArtifactTarget out = target(spec.javaPackage(), spec.getName() + suffix);
        String label = String.format("    %-12s %s", "grpc", out.relativePath());
        try {
            SourceCode code = engine("grpc-stub").run(spec, artifact);
            if (!code.isMake()) {
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    private void emitProto(io.elasticore.base.model.pub.rules.ProtoServiceSpec spec, ArtifactTarget out) {
        String label = String.format("    %-12s %s", "proto", out.relativePath());
        try {
            SourceCode code = engine("proto").run(spec, "proto");
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    /** One file per declared enumeration. */
    private void generateEnums(ECoreModel model) {
        if (model.getEnumModels() == null) return;

        ModelComponentItems<io.elasticore.base.model.enums.EnumModel> enums =
                model.getEnumModels().getItems();
        boolean readsNames = (v3 || kotlin || typescript) && enumInputByName(model);
        for (int i = 0; i < enums.size(); i++) {
            io.elasticore.base.model.enums.EnumModel em = enums.get(i);
            String name = em.getIdentity().getName();

            io.elasticore.base.model.pub.rules.EnumSpec spec = SpecFactory.fromEnum(em, model);
            if (readsNames && spec.readsInputByName()) refuseNameCodeCollisions(model, spec);
            if (v3 || kotlin || typescript) {
                String domain = model.getInternalDomainName();
                for (String problem : io.elasticore.base.model.pub.rules.EnumValues.problems(domain, spec, kotlin))
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(problem);
                if (!saidByServer()) {
                    for (String warning : io.elasticore.base.model.pub.rules.EnumValues.warnings(domain, spec, kotlin))
                        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(warning);
                }
            }
            emitEnum(spec, name, target(model.getNamespace("enumeration"), name));
        }
    }

    /** env.yml {@code config: enumInputByName}, for the 3.0 code: whether it is true (anything else reads as false). */
    private static boolean enumInputByName(ECoreModel model) {
        return SpecFactory.enumInputByName(model);
    }

    /** env.yml {@code config: enumInputByName} that is neither true nor false: said once, and read as false. */
    private static void warnEnumInputByName(ECoreModel model) {
        String value = model.getConfig("enumInputByName");
        if (value == null) return;
        String setting = value.trim();
        if (!"true".equals(setting) && !"false".equals(setting)) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] enumInputByName: '%s' is not a value it takes - true (a JSON value names an"
                            + " enumeration by its code, then by its constant's name) or false;"
                            + " it is read as false.",
                    model.getInternalDomainName(), setting));
        }
    }

    /**
     * Under enumInputByName a value is read by the code first, then by the constant's name: a constant
     * named as another constant's code would make that value mean two constants. The build stops on it.
     */
    private static void refuseNameCodeCollisions(ECoreModel model, io.elasticore.base.model.pub.rules.EnumSpec spec) {
        for (String[] names : spec.nameCodeCollisions()) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[%s] %s: with enumInputByName the constant %s is also read by its name, which is the %s"
                            + " of %s - \"%s\" would mean both. Rename one constant or change the code, or leave"
                            + " enumInputByName off.",
                    model.getInternalDomainName(), spec.getName(), names[0], spec.jsonFieldName(), names[1], names[0]));
        }
    }

    /** The artifacts a domain has one of, rather than one per entity. */
    private void generateDomainArtifacts(String domainDirName, ECoreModel model,
                                         List<EntitySpec> specs) {
        if (specs.isEmpty()) return;

        io.elasticore.base.model.pub.rules.DomainSpec domain =
                SpecFactory.fromDomain(domainDirName, model, specs);

        System.out.println("  [" + domainDirName + " domain artifacts]");

        boolean mybatis = persistence() == RulesConfig.Persistence.MYBATIS;
        markMyBatisResourceDirs(model);
        // Q is the JPA Criteria's metadata; a MyBatis domain has none.
        if (persistence() == RulesConfig.Persistence.MONGO) emitMongoRepositories(specs);
        else if (!mybatis) emitQuery(domain, model, "jpa-q");
        else emitMyBatisMappers(domain, model, specs);

        // The domain's mapper, in 2.x emission order: the forward mappings
        // follow the entity models' order, the reverse ones the DTO models',
        // and the toSpec sections close the file.
        // Sections are separated by an indented blank line on either side:
        // one before the first, two between neighbors, none after the last.
        assembleMapper(domain, model);
        emitDomain(domain, "repositoryHelper",
                ArtifactTarget.java(model.getNamespace("repository"),
                        String.format("%sRepositoryHelper", domain.className())),
                "jpa-repository-helper");
        emitContributedDomain(domain, model);
        generateSupportTypes(domainDirName, model, specs);
        emitArchitectureTest(domain, model);
        emitContractTests(domain, model, specs);
    }

    /**
     * Where a MyBatis run writes its XML and schema, looked at whichever
     * persistence this run writes: a domain moved back to JPA must not
     * leave a mapper behind that MyBatis would still bind. Only stamped,
     * never edited files go (removeStale).
     */
    private void markMyBatisResourceDirs(ECoreModel model) {
        for (ArtifactTarget where : new ArtifactTarget[] {
            ArtifactTarget.resource("src/main/resources", "xml", model.getNamespace("repository"), "x"),
            ArtifactTarget.resource("src/main/resources", "sql", "db", "x")
        }) {
            File dir = new File(rootFor(where) + "/" + where.relativePath()).getParentFile();
            if (dir != null && dir.isDirectory()) generatedDirs.add(dir);
        }
    }

    /**
     * A MongoDB domain's repositories, written after the DTOs, whose search
     * DTO says which conditions the Criteria holds. Q, the JPA Criteria's
     * metadata, is not written.
     */
    private void emitMongoRepositories(List<EntitySpec> specs) {
        for (EntitySpec spec : specs) {
            relateMyBatis(spec, specs);
        }
        for (EntitySpec spec : mongoStored) {
            spec.config(
                    io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.SEARCH_CONFIG,
                    mongoSearch.get(spec.searchDtoClassName()));
            emit(
                    spec,
                    io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.TARGET,
                    target(currentModel.getNamespace("repository"), spec.getName() + "Repository"),
                    "mongo-repository");
        }
        mongoStored.clear();
        mongoSearch.clear();
    }

    /**
     * A MyBatis domain's mappers - the interface beside the service's other
     * dependencies, the XML under the same package in the resources - and the
     * domain's schema. Written after the DTOs, whose search DTO says which
     * conditions the XML's WHERE clause holds.
     */
    private void emitMyBatisMappers(io.elasticore.base.model.pub.rules.DomainSpec domain, ECoreModel model,
                                    List<EntitySpec> specs) {
        for (EntitySpec spec : specs) {
            relateMyBatis(spec, specs);
        }
        // The collections: the entity a collection holds gets the statements
        // that read them for a list of keys and delete them with their root,
        // and a mapper of its own when it has no service - an order's lines.
        Map<EntitySpec, List<String>> inbound = new java.util.LinkedHashMap<EntitySpec, List<String>>();
        for (EntitySpec spec : specs) {
            for (io.elasticore.base.model.pub.rules.FieldSpec f
                    : io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.collections(spec)) {
                io.elasticore.base.model.pub.rules.FieldSpec back =
                        io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.backField(spec, f);
                EntitySpec target = null;
                for (EntitySpec s : specs) {
                    if (s.getName().equals(f.coreItemType())) target = s;
                }
                // A collection of another domain's rows is that domain's mapper to read.
                if (target == null) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                            "[elcore3] %s.%s: mode: mybatis reads a collection of the domain's own entities;"
                                    + " %s is not one", spec.domainClassName(), spec.getName() + "." + f.name(),
                            f.coreItemType()));
                    continue;
                }
                List<String> backs = inbound.get(target);
                if (backs == null) inbound.put(target, backs = new ArrayList<String>());
                if (!backs.contains(back.name())) backs.add(back.name());
                if (!mybatisMapped.contains(target)) {
                    target.config(io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.SERVICED_CONFIG, "false");
                    mybatisMapped.add(target);
                }
            }
        }
        // A member a root holds by a to-one relation: its mapper too, for the
        // root's adapter to write it with the root (MyBatisSql.isMemberReference).
        for (EntitySpec spec : specs) {
            for (io.elasticore.base.model.pub.rules.FieldSpec f
                    : io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.fields(spec)) {
                if (!io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.isMemberReference(spec, f)) continue;
                for (EntitySpec s : specs) {
                    if (!s.getName().equals(f.coreItemType()) || mybatisMapped.contains(s)) continue;
                    s.config(io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.SERVICED_CONFIG, "false");
                    mybatisMapped.add(s);
                }
            }
        }
        for (Map.Entry<EntitySpec, List<String>> in : inbound.entrySet()) {
            in.getKey().config(io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.INBOUND_CONFIG,
                    String.join("\n", in.getValue()));
        }
        for (EntitySpec spec : mybatisMapped) {
            spec.config(io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.SEARCH_CONFIG,
                    mybatisSearch.get(spec.searchDtoClassName()));
            String name = spec.getName() + "Repository";
            emit(
                    spec,
                    io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.REPOSITORY,
                    target(model.getNamespace("repository"), name),
                    "mybatis-mapper");
            emit(spec, io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.XML,
                    ArtifactTarget.resource("src/main/resources", "xml",
                            model.getNamespace("repository"), name), "mybatis-mapper");
        }
        mybatisMapped.clear();
        mybatisSearch.clear();
        // The tables to start on, for H2 - unless the project's DDL writes
        // this domain's tables, for every database it names (writeDdl).
        if (!ddlOf(model).enabled()) {
            emitDomain(domain, io.elasticore.base.model.pub.rules.mybatis.MyBatisSchemaRules.TARGET,
                    ArtifactTarget.resource("src/main/resources", "sql", "db", domain.getName() + "-schema"),
                    "mybatis-schema");
        }
    }

    /**
     * Hands an entity the entities its relations point at, and theirs in
     * turn: the mapper reads the joined row's columns and the keys of the
     * rows that one points at, an embedded value's columns and the rows of a
     * collection. One of another domain is built from its model.
     */
    private void relateMyBatis(EntitySpec spec, List<EntitySpec> specs) {
        relateMyBatis(spec, specs, new java.util.HashSet<EntitySpec>());
    }

    private void relateMyBatis(EntitySpec spec, List<EntitySpec> specs, java.util.Set<EntitySpec> seen) {
        // Each spec once: relations may run in a cycle (a department's parent).
        if (!seen.add(spec)) return;
        // The class it extends first: an @abstract one's columns are the
        // row's, and its relations are read with the row like the entity's own.
        String parent = spec.parentName() == null ? null : spec.parentName().trim();
        if (parent != null && !parent.isEmpty() && !parent.equals(spec.getName())) {
            EntitySpec own = writtenOf(spec, parent, specs);
            EntitySpec known = spec.related(parent);
            if (known == null || (own != null && known != own)) {
                EntitySpec target = own != null ? own : relatedOf(spec, parent);
                if (target != null) {
                    spec.knownRelated(parent, target);
                    relateMyBatis(target, specs, seen);
                }
            } else {
                relateMyBatis(known, specs, seen);
            }
        }
        for (io.elasticore.base.model.pub.rules.FieldSpec f
                : io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.fields(spec)) {
            if (!f.isEntityRef() && !io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.isEmbedded(spec, f)) continue;
            String type = f.coreItemType();
            EntitySpec own = writtenOf(spec, type, specs);
            // One related while the entity was written (relateMyBatisEarly)
            // was built from the model alone; the domain's own spec, which
            // knows the run's enums, takes its place.
            EntitySpec known = spec.related(type);
            if (known != null && (own == null || known == own)) {
                // Its own relations still have to be known - one related early
                // (relateMyBatisEarly) was not walked further.
                if (known != spec) relateMyBatis(known, specs, seen);
                continue;
            }
            EntitySpec target = own != null ? own : relatedOf(spec, type);
            if (target == null) continue;
            spec.knownRelated(type, target);
            if (target != spec) relateMyBatis(target, specs, seen);
        }
    }

    /**
     * Hands an entity being written the types of its embedded values and
     * collections, so what MyBatis cannot write of them is refused before
     * its files are: the domain's later entities have no spec yet, so these
     * are built from the model, and relateMyBatis replaces them.
     */
    private void relateMyBatisEarly(EntitySpec spec) {
        // The class it extends, and the one that extends in turn: whether it
        // is @abstract decides whether its columns are this row's.
        String parent = spec.parentName() == null ? null : spec.parentName().trim();
        if (parent != null && !parent.isEmpty() && !parent.equals(spec.getName()) && spec.related(parent) == null) {
            EntitySpec target = relatedOf(spec, parent);
            if (target != null) {
                spec.knownRelated(parent, target);
                relateMyBatisEarly(target);
            }
        }
        for (io.elasticore.base.model.pub.rules.FieldSpec f
                : io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.fields(spec)) {
            boolean embedded = io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.isEmbedded(spec, f);
            // An embedded type's parts, a collection's rows, and a to-one's
            // target (whether it holds this row's key, mappedBy).
            if (!embedded && !f.isEntityRef()) continue;
            if (spec.related(f.coreItemType()) != null) continue;
            EntitySpec target = relatedOf(spec, f.coreItemType());
            if (target != null) {
                spec.knownRelated(f.coreItemType(), target);
                // A member written with this row has the columns of what it extends too.
                relateParentEarly(target);
                if (persistence() == RulesConfig.Persistence.MONGO) {
                    relateMembersEarly(target, new java.util.HashSet<String>());
                }
            }
        }
    }

    /**
     * MongoDB keeps a member's own members inside the same document, and the
     * service that writes the document cleans their html (HtmlRules): a
     * member - an entity without a collection of its own - is handed its
     * relations too, to any depth, each entity once.
     */
    private void relateMembersEarly(EntitySpec member, java.util.Set<String> seen) {
        if (io.elasticore.base.model.pub.rules.mongo.MongoDocs.ownCollection(member.getName())) return;
        if (!seen.add(member.getName())) return;
        for (io.elasticore.base.model.pub.rules.FieldSpec f :
                io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.fields(member)) {
            if (!f.isEntityRef()) continue;
            EntitySpec target = member.related(f.coreItemType());
            if (target == null) {
                target = relatedOf(member, f.coreItemType());
                if (target == null) continue;
                member.knownRelated(f.coreItemType(), target);
                relateParentEarly(target);
            }
            relateMembersEarly(target, seen);
        }
    }

    /** The classes a related entity extends, for the columns of its row. */
    private void relateParentEarly(EntitySpec spec) {
        String parent = spec.parentName() == null ? null : spec.parentName().trim();
        if (parent != null && !parent.isEmpty() && !parent.equals(spec.getName()) && spec.related(parent) == null) {
            EntitySpec target = relatedOf(spec, parent);
            if (target != null) {
                spec.knownRelated(parent, target);
                relateParentEarly(target);
            }
        }
    }

    // ---- the project's DDL ------------------------------------------------------------

    /** The names of the build's elasticore { naming }; null without one, and for the code 2.x generates. */
    private io.elasticore.base.model.pub.rules.naming.PhysicalNames physicalNames;

    /** The columns @column names on an enumeration, and what they were called before 3.1. */
    private NamedColumns namedColumns;

    /** The models whose migrations go on from a state this run found. */
    private final java.util.Set<ECoreModel> histories =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ECoreModel, Boolean>());

    /** The project's DDL setting (the build's elasticore { ddl }), read once. */
    private io.elasticore.base.model.pub.rules.schema.DdlConfig projectDdl;
    private final List<DdlRun.Part> ddlParts = new ArrayList<DdlRun.Part>();

    private io.elasticore.base.model.pub.rules.schema.DdlConfig projectDdl() {
        if (projectDdl == null) {
            try {
                // The diagrams of a project that names no database are PostgreSQL's.
                projectDdl = Boolean.getBoolean(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD)
                        ? io.elasticore.base.model.pub.rules.schema.DdlConfig.forErd()
                        : io.elasticore.base.model.pub.rules.schema.DdlConfig.global();
            } catch (IllegalArgumentException e) {
                io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] " + e.getMessage());
                projectDdl = io.elasticore.base.model.pub.rules.schema.DdlConfig.OFF;
            }
        }
        return projectDdl;
    }

    /** A domain's DDL: the project's, with what its env.yml says instead. */
    /** The databases a domain writes its DDL for; none when it writes none or says one wrongly (said elsewhere). */
    private java.util.List<io.elasticore.base.model.pub.rules.schema.Database> declaredDatabases(ECoreModel model) {
        try {
            return io.elasticore.base.model.pub.rules.schema.DdlConfig.forDomain(projectDdl(), model::getConfig)
                    .databases;
        } catch (IllegalArgumentException e) {
            return java.util.Collections.emptyList();
        }
    }

    private io.elasticore.base.model.pub.rules.schema.DdlConfig ddlOf(final ECoreModel model) {
        try {
            return io.elasticore.base.model.pub.rules.schema.DdlConfig.forDomain(projectDdl(), model::getConfig);
        } catch (IllegalArgumentException e) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] " + model.getInternalDomainName() + ": " + e.getMessage());
            return io.elasticore.base.model.pub.rules.schema.DdlConfig.OFF;
        }
    }

    /** The members of the domain's aggregates the domain rules bind, which their roots write; null where none are. */
    private java.util.Set<String> boundMembers(ECoreModel model) {
        if (!(((v3 || kotlin) && persistence() == RulesConfig.Persistence.MYBATIS)
                        || ((v3 || kotlin) && persistence() == RulesConfig.Persistence.MONGO))
                || typescript
                || !selectsNamed("DddAggregateRules")) return null;
        java.util.Set<String> members = new java.util.HashSet<String>();
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) {
            String name = all.get(i).getIdentity().getName();
            String root = SpecFactory.aggregateOfModel(name, model);
            if (root != null && !root.equals(name)) members.add(name);
        }
        return members;
    }

    /**
     * A MyBatis domain's entities as elcore3 builds them for its tables (MyBatisTables), with nothing
     * generated: what elcoreDdl --erd draws them from.
     */
    private List<EntitySpec> tableSpecs(String domainDirName, ECoreModel model, List<ECoreModel> allModels) {
        workOn(model);
        io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.aggregateBoundaries(boundMembers(model));
        List<EntitySpec> specs = new ArrayList<EntitySpec>();
        ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
        for (int i = 0; i < entities.size(); i++) {
            specs.add(entitySpec(entities.get(i), domainDirName, model, allModels));
        }
        // The entities its relations point at, as the mappers are written with.
        for (EntitySpec spec : specs) relateMyBatis(spec, specs);
        return specs;
    }

    /** An entity as the model has it, with what it takes from the other domains' models. */
    private EntitySpec entitySpec(Entity entity, String domainDirName, ECoreModel model, List<ECoreModel> allModels) {
        EntitySpec spec = SpecFactory.fromEntity(entity, model, domainDirName);
        SpecFactory.registerEnums(spec, allModels, model);
        SpecFactory.registerAllEmbeddables(spec, allModels, model);
        // A value type of another domain embedded here optionally, or one
        // of this domain embedded optionally there: the columns are on
        // the value type's class, whichever domain writes it.
        java.util.Set<String> optional = optionalEmbeddables.get(model);
        if (optional == null) {
            optional = SpecFactory.optionalEmbeddables(allModels, model);
            optionalEmbeddables.put(model, optional);
        }
        SpecFactory.knownOptionalEmbeddables(spec, optional);
        if (inSeveralPlaces == null) inSeveralPlaces = SpecFactory.inSeveralPlaces(allModels);
        SpecFactory.knownInSeveralPlaces(spec, inSeveralPlaces);
        if (inAHistory == null) inAHistory = SpecFactory.inAHistory(allModels);
        SpecFactory.knownInAHistory(spec, inAHistory);
        SpecFactory.registerParentReferencing(spec, model, allModels);
        SpecFactory.registerExtending(spec, entity, allModels);
        return spec;
    }

    /** Remembers the domain for the DDL written once every domain is generated. */
    private void recordDdl(String domainDirName, ECoreModel model, List<EntitySpec> specs) {
        // Every domain, the ones the DDL leaves out too: their entities are theirs, not "outside every domain".
        io.elasticore.base.model.pub.rules.schema.DdlConfig ddl = ddlOf(model);
        if (RulesConfig.mongo(model.getConfig("mode"))) {
            // A collection has no DDL; its indexes are the entity's annotations.
            if (ddl.enabled()) {
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        "[" + domainDirName
                                + "] is mode: mongo - no DDL is written for it; its indexes are declared on the entities");
            }
            ddl = io.elasticore.base.model.pub.rules.schema.DdlConfig.OFF;
        }
        boolean mybatis = RulesConfig.mybatis(model.getConfig("mode"));
        String root = domainRoot != null ? domainRoot : projectRoot;
        List<String> entities = new ArrayList<String>();
        ModelComponentItems<Entity> items = model.getEntityModels().getItems();
        for (int i = 0; i < items.size(); i++) {
            Entity entity = items.get(i);
            entities.add(entity.getIdentity().getName());
            if (ddl.enabled() && !mybatis) refuseWithoutFields(domainDirName, entity);
        }
        // A collection's index is on its fields, not on a table's columns: checked by the MongoDB rules.
        boolean indexed = false;
        if (!RulesConfig.mongo(model.getConfig("mode"))) {
            for (EntitySpec s : specs) indexed |= !s.indexes().isEmpty();
        }
        DdlRun.Part part = new DdlRun.Part(
                domainDirName,
                model,
                ddl,
                root,
                mybatis ? specs : null,
                model.getNamespace("entity"),
                entities,
                indexed);
        if (mybatis) part.members = boundMembers(model);
        for (String name : mybatis ? new ArrayList<String>() : entities) {
            ArtifactTarget entity = target(model.getNamespace("entity"), name);
            if (notWrittenTo(entity) == null) continue;
            part.notWritten = true;
            leftOut().leave(moduleNamed(entity));
        }
        ddlParts.add(part);
    }

    /** A table of no column cannot be written; a frame and a value object have no table. */
    private static void refuseWithoutFields(String domainDirName, Entity entity) {
        if (!entity.getAllFieldListMap().isEmpty()
                || entity.getMetaInfo().hasMetaAnnotation("abstract")
                || entity.getMetaInfo().hasMetaAnnotation("embeddable")) return;
        String name = entity.getIdentity().getName();
        io.elasticore.base.model.pub.rules.ModelCheck.fail("[" + domainDirName + "] " + name
                + " has no fields, so the DDL has no column for its table - write fields: under it, its key first, "
                + io.elasticore.base.util.StringUtils.uncapitalize(name) + "Id: long @id @sequence");
    }

    /** The project's DDL, and the check of the indexes' columns: run when every domain has been generated. */
    private void writeDdl(java.util.Set<File> going) {
        boolean any = false;
        boolean indexed = false;
        for (DdlRun.Part p : ddlParts) {
            any |= p.config.enabled();
            indexed |= p.indexed;
        }
        // The tables as diagrams instead (elcoreDdl --erd): drawn from the schema the DDL is written from.
        boolean erd = Boolean.getBoolean(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD);
        boolean squash = Boolean.getBoolean(io.elasticore.base.model.pub.rules.schema.DdlConfig.SQUASH);
        if (!any && !indexed && !squash) return;
        List<String> sources = ddlSources();
        final Map<String, String> savedModules = packageModuleMap;
        final String savedRoot = domainRoot;
        final File savedDir = domainDir;
        List<DdlRun.Part> parts = erd || squash ? ddlParts : withTheirHistories(ddlParts);
        // elcoreValidate wrote no source: the tables are read off the sources as the run would leave them.
        List<String> read = sources;
        java.nio.file.Path overlay = null;
        if (preview != null) {
            try {
                overlay = java.nio.file.Files.createTempDirectory("elcore-validate");
                read = overlaySources(read, overlay.toFile(), going);
            } catch (IOException e) {
                io.elasticore.base.model.pub.rules.ModelCheck.fail(
                        "[elcore3] ddl: the sources to read the tables off cannot be laid out - " + e.getMessage());
                deleteTree(overlay);
                return;
            }
        }
        DdlRun run = new DdlRun(parts, projectRoot, read, (root, dir, name, ext, content) -> {
            // Under the root the domain is written to, whatever module the last one was.
            packageModuleMap = null;
            domainRoot = root;
            // db/shop is domain shop's; db/ is the project's, wherever a domain is.
            domainDir = dir.startsWith("db/") ? new File(dir.substring("db/".length())) : null;
            ArtifactTarget out = ArtifactTarget.resource("src/main/resources", ext, dir.replace('/', '.'), name);
            if (content == null) {
                if (erd) {
                    String without = "[elcore3] erd: drawn without the tables of "
                            + leftOut().describe() + ", which is not among this run's modules";
                    if (!notes.contains(without)) notes.add(without);
                    return;
                }
                // It holds the tables of a module the run was not told about: neither written nor stale.
                File held = new File(root + "/" + out.relativePath());
                remember(held);
                if (cache != null && cacheKey(held) != null) mergedKeys.add(cacheKey(held));
                leftWhole.add(DDL_LEFT.replace("db", dir));
                return;
            }
            File d = new File(root + "/" + out.relativePath()).getParentFile();
            if (d != null) generatedDirs.add(d);
            write(String.format("    %-12s %s", "ddl", out.relativePath()), out, content);
        });
        run.names(physicalNames);
        if (namedColumns != null) run.renamed(namedColumns.renames());
        run.enumCodes(enumCodes);
        run.required(requiredByKeys);
        run.without(going);
        run.leftOut(leftOut());
        // In the build directory; elcoreValidate and the migration check write none.
        if (erd && preview == null) {
            String dir = System.getProperty(io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD_DIR);
            File to = dir != null ? new File(dir) : new File(projectRoot, BuildDir.file("erd"));
            run.erd(
                    to,
                    System.getProperty(
                            io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD_NAME,
                            new File(projectRoot).getAbsoluteFile().getName()));
        }
        if (preview != null) {
            // A migration is written once, and only by a build: one this run would write is the DSL changed
            // without one. The state is a file like any other.
            run.dry((file, text) -> {
                preview.wrote(canonical(file), text.replace("\r\n", "\n"));
                if (!file.getName().equals("schema-state.json")) wouldMigrate.add(relative(file));
            });
        }
        try {
            // The DDL first: it reads the sources for the databases it is written for, and the check reuses them.
            if (squash) run.squash(projectDdl());
            else if (any) run.run(projectDdl());
            if (indexed && !erd && !squash) run.checkIndexes();
        } catch (IOException e) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] ddl: " + e.getMessage());
        } finally {
            packageModuleMap = savedModules;
            domainRoot = savedRoot;
            domainDir = savedDir;
            deleteTree(overlay);
        }
        for (String m : run.messages()) io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", m);
        for (String p : run.problems()) io.elasticore.base.model.pub.rules.ModelCheck.fail(p);
    }

    /** The domains' parts, the history of one with a database of its own brought into the module it is in now. */
    private List<DdlRun.Part> withTheirHistories(List<DdlRun.Part> of) {
        List<DdlRun.Part> out = new ArrayList<DdlRun.Part>();
        for (DdlRun.Part p : of) {
            String root = p.root;
            if (p.config.enabled() && p.config.separate && p.config.migration) {
                try {
                    root = along().bringHistory(p.domain, p.root);
                } catch (IOException e) {
                    io.elasticore.base.model.pub.rules.ModelCheck.fail("[elcore3] ddl: the migrations of " + p.domain
                            + " cannot be moved to the module its blueprint is in now - " + e);
                }
            }
            out.add(root.equals(p.root) ? p : p.at(root));
        }
        return out;
    }

    /** The roots whose sources the tables are read off. */
    private List<String> ddlSources() {
        java.util.Set<String> sources = new java.util.LinkedHashSet<String>();
        sources.add(projectRoot);
        if (moduleRoots != null) sources.addAll(moduleRoots.values());
        for (DdlRun.Part p : ddlParts) sources.add(p.root);
        return new ArrayList<String>(sources);
    }

    /** The migrations elcoreValidate found the build would write. */
    private final List<String> wouldMigrate = new ArrayList<String>();

    /**
     * The files the DDL step and orm.xml write, by canonical file: the full schema of each database, each
     * module's orm.xml (or elasticore-orm.xml beside one of the developer's). elcoreMigrationCheck runs neither
     * step, so these are not among the files it produced - and not stale for that (issue 448).
     */
    private java.util.Set<File> ddlAndOrmFiles() {
        final java.util.Set<File> out = new java.util.HashSet<File>();
        new DdlRun(
                        ddlParts,
                        projectRoot,
                        java.util.Collections.<String>emptyList(),
                        (root, dir, name, ext, content) -> {
                            ArtifactTarget at =
                                    ArtifactTarget.resource("src/main/resources", ext, dir.replace('/', '.'), name);
                            out.add(canonical(new File(root + "/" + at.relativePath())));
                        })
                .schemaFiles(projectDdl());
        for (Map.Entry<String, OrmMapping> en : ormByRoot.entrySet()) {
            if (en.getValue().isEmpty()) continue;
            out.add(canonical(new File(en.getKey() + "/src/main/resources/META-INF/orm.xml")));
            out.add(canonical(new File(en.getKey() + "/src/main/resources/META-INF/elasticore-orm.xml")));
        }
        return out;
    }

    /**
     * Each source root's src/main as the run would leave it, under a directory
     * of its own in {@code into}: the files on disk, with what the run would
     * write in place and what it would remove taken out. The roots returned
     * are in the order given.
     */
    private List<String> overlaySources(List<String> roots, File into, java.util.Set<File> going) throws IOException {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < roots.size(); i++) {
            File from = canonical(new File(roots.get(i), "src/main"));
            File to = new File(into, "r" + i + "/src/main");
            copyTree(from, to);
            String prefix = from.getPath() + File.separator;
            for (Map.Entry<File, String> w : preview.written().entrySet()) {
                String path = w.getKey().getPath();
                if (!path.startsWith(prefix)) continue;
                File target = new File(to, path.substring(prefix.length()));
                File dir = target.getParentFile();
                if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
                java.nio.file.Files.write(target.toPath(), w.getValue().getBytes(StandardCharsets.UTF_8));
            }
            java.util.Set<File> without = new java.util.HashSet<File>(going);
            // What comes along from another module is in its new place among the written.
            without.addAll(along().going().values());
            for (File gone : without) {
                String path = canonical(gone).getPath();
                if (!path.startsWith(prefix)) continue;
                java.nio.file.Files.deleteIfExists(new File(to, path.substring(prefix.length())).toPath());
            }
            out.add(new File(into, "r" + i).getPath());
        }
        return out;
    }

    private static void copyTree(File from, final File to) throws IOException {
        if (!from.isDirectory()) return;
        final java.nio.file.Path source = from.toPath();
        java.nio.file.Files.walkFileTree(source, new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(
                    java.nio.file.Path dir, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                java.nio.file.Files.createDirectories(
                        to.toPath().resolve(source.relativize(dir).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(
                    java.nio.file.Path file, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                java.nio.file.Files.copy(
                        file, to.toPath().resolve(source.relativize(file).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }

    /** A directory made by createTempDirectory, and all in it; null is nothing. */
    private static void deleteTree(java.nio.file.Path dir) {
        if (dir == null || !java.nio.file.Files.isDirectory(dir)) return;
        try {
            java.nio.file.Files.walkFileTree(dir, new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(
                        java.nio.file.Path file, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                    java.nio.file.Files.delete(file);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult postVisitDirectory(java.nio.file.Path d, IOException e)
                        throws IOException {
                    java.nio.file.Files.delete(d);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // A temporary directory left behind is the system's to clear.
        }
    }

    /** Specs ownModelSpec built, per model and entity name. */
    private final Map<String, EntitySpec> ownModelSpecs = new java.util.HashMap<String, EntitySpec>();

    /**
     * An entity of the model being written, as a spec built from that model -
     * so a type of the same name in another domain of the run is not the one
     * read.
     */
    private EntitySpec ownModelSpec(String entityName) {
        if (currentModel == null || currentModel.getEntityModels() == null) return null;
        String key = currentModel.getInternalDomainName() + "/" + entityName;
        if (ownModelSpecs.containsKey(key)) return ownModelSpecs.get(key);
        Entity entity = currentModel.getEntityModels().findByName(entityName);
        EntitySpec spec = entity == null ? null
                : SpecFactory.fromEntity(entity, currentModel, currentModel.getInternalDomainName());
        ownModelSpecs.put(key, spec);
        return spec;
    }

    /** The other domain whose entity one means by a name; null where it is its own, or no entity. */
    private static ECoreModel homeOf(String type, ECoreModel own, List<ECoreModel> models) {
        for (ECoreModel m : models) {
            Entity entity =
                    m.getEntityModels() == null ? null : m.getEntityModels().findByName(type);
            if (entity != null
                    && !m.equals(own)
                    && io.elasticore.base.model.core.BaseECoreModelContext.means(own, entity)) return m;
        }
        return null;
    }

    /**
     * "domain crm: Order.customer is Customer of MyBatis domain shop" for the
     * first relation of a JPA domain's entity to an entity of a MyBatis one,
     * or null when there is none.
     */
    static String jpaReachingMyBatis(List<ECoreModel> models) {
        if (models == null) return null;
        for (ECoreModel m : models) {
            if (m.getEntityModels() == null || RulesConfig.mybatis(m.getConfig("mode"))) continue;
            ModelComponentItems<Entity> items = m.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                Entity entity = items.get(i);
                for (io.elasticore.base.model.entity.Field f : SpecFactory.fieldsOf(entity)) {
                    if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType()) continue;
                    String target = f.getTypeInfo().getCoreItemType();
                    ECoreModel other = homeOf(target, m, models);
                    if (other != null && RulesConfig.mybatis(other.getConfig("mode"))) {
                        return "domain " + m.getInternalDomainName() + ": "
                                + entity.getIdentity().getName() + "." + f.getName() + " is " + target
                                + " of the MyBatis domain " + other.getInternalDomainName();
                    }
                }
            }
        }
        return null;
    }

    /**
     * "domain crm: Lead.customer is Customer of the MongoDB domain shop" for
     * the first relation that crosses between a MongoDB domain and one that
     * is not, either way; null when none does. A document is not an @Entity
     * or a row, and a row is not a document a reference can point at.
     */
    static String crossingMongo(List<ECoreModel> models) {
        if (models == null) return null;
        boolean any = false;
        for (ECoreModel m : models) any |= RulesConfig.mongo(m.getConfig("mode"));
        if (!any) return null;
        for (ECoreModel m : models) {
            if (m.getEntityModels() == null) continue;
            boolean mongo = RulesConfig.mongo(m.getConfig("mode"));
            ModelComponentItems<Entity> items = m.getEntityModels().getItems();
            for (int i = 0; i < items.size(); i++) {
                Entity entity = items.get(i);
                for (io.elasticore.base.model.entity.Field f : SpecFactory.fieldsOf(entity)) {
                    if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType()) continue;
                    ECoreModel other = homeOf(f.getTypeInfo().getCoreItemType(), m, models);
                    if (other == null || RulesConfig.mongo(other.getConfig("mode")) == mongo) continue;
                    return "domain " + m.getInternalDomainName() + ": "
                            + entity.getIdentity().getName() + "."
                            + f.getName() + " is " + f.getTypeInfo().getCoreItemType() + " of the "
                            + (mongo ? "" : "MongoDB ") + "domain " + other.getInternalDomainName();
                }
            }
        }
        return null;
    }

    /** The specs foreignSpec built, once per entity for the run: a cycle among them ends. */
    private final java.util.IdentityHashMap<Entity, EntitySpec> foreignSpecs =
            new java.util.IdentityHashMap<Entity, EntitySpec>();

    /** The domain each of them is of: the types it names are looked up from there. */
    private final java.util.IdentityHashMap<EntitySpec, ECoreModel> foreignHomes =
            new java.util.IdentityHashMap<EntitySpec, ECoreModel>();

    /** An entity of another domain of the run, as a spec; null when none is called that. */
    private EntitySpec foreignSpec(String entityName) {
        return foreignSpec(SpecFactory.globalEntity(entityName));
    }

    private EntitySpec foreignSpec(Entity entity) {
        if (entity == null) return null;
        if (foreignSpecs.containsKey(entity)) return foreignSpecs.get(entity);
        EntitySpec found = null;
        for (ECoreModel m : runModels) {
            if (!isOf(m, entity)) continue;
            found = SpecFactory.fromEntity(entity, m, m.getInternalDomainName());
            foreignHomes.put(found, m);
        }
        foreignSpecs.put(entity, found);
        return found;
    }

    private static boolean isOf(ECoreModel model, Entity entity) {
        return model != null
                && model.getEntityModels() != null
                && entity.equals(
                        model.getEntityModels().findByName(entity.getIdentity().getName()));
    }

    /** The entity a spec means by a name: one of its own domain, whichever domain is written, or else of another. */
    private Entity meantBy(EntitySpec spec, String entityName) {
        ECoreModel home = foreignHomes.get(spec);
        return io.elasticore.base.model.core.BaseECoreModelContext.workingOn(
                home == null ? currentModel : home, () -> SpecFactory.globalEntity(entityName));
    }

    /** That entity as a spec, from the models; null when none is called that. */
    private EntitySpec relatedOf(EntitySpec spec, String entityName) {
        Entity meant = meantBy(spec, entityName);
        return meant != null && isOf(currentModel, meant) ? ownModelSpec(entityName) : foreignSpec(meant);
    }

    /** That entity among the specs of the domain being written; null when it is another domain's. */
    private EntitySpec writtenOf(EntitySpec spec, String entityName, List<EntitySpec> specs) {
        EntitySpec written = null;
        for (EntitySpec s : specs) if (s.getName().equals(entityName)) written = s;
        if (written == null || !foreignHomes.containsKey(spec)) return written;
        Entity meant = meantBy(spec, entityName);
        return meant != null && isOf(currentModel, meant) ? written : null;
    }

    /**
     * archTest: true - the hexagon's boundaries as an ArchUnit test, written
     * once; for a domain whose rules are the layered ones (no aggregate rules),
     * the layers' rules, which its code holds.
     */
    private void emitArchitectureTest(io.elasticore.base.model.pub.rules.DomainSpec domain, ECoreModel model) {
        if (typescript || !"true".equalsIgnoreCase(model.getConfig("archTest", "false"))) return;
        String pkg = ArchitectureTestSource.basePackage(model);
        if (pkg == null) return;
        String name = domain.className() + "ArchitectureTest";
        ArtifactTarget out = kotlin
                ? ArtifactTarget.of("kotlin", "src/test/kotlin", "kt", pkg, name, true)
                : ArtifactTarget.of("java", "src/test/java", "java", pkg, name, true);
        String label = String.format("    %-12s %s", "archTest", out.relativePath());
        // The project's own packages under the base go in by their first segment (issue 173); one that no
        // segment places is said, once, rather than guessed.
        ArchitectureTestSource.Layers layers = ArchitectureTestSource.layers(model, pkg, mainSourcePackages());
        for (String unplaced : layers.unplaced) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] %s: %s places a package of your own by its first segment after %s (domain, application,"
                            + " adapter, infrastructure), and this one has none of them - it is not checked. Move it"
                            + " under one of them, or add its rule to the test.",
                    model.getInternalDomainName(), unplaced, name, pkg));
        }
        boolean layered = !selects(io.elasticore.base.model.pub.rules.AggregateBoundaries.class);
        write(label, out, ArchitectureTestSource.render(model, name, pkg, kotlin, xmlMapping(), layers, layered));
    }

    /** The entities whose controller this run wrote: what the contract tests make rows through. */
    private final java.util.Set<String> contractServed = new java.util.HashSet<String>();

    /** The entities whose controller this run wrote with POST /export: what the contract tests of the export call. */
    private final java.util.Set<String> contractExported = new java.util.HashSet<String>();

    /** The entities whose controller this run wrote with PUT /batch, and with POST /delete: the batch's contract tests. */
    private final java.util.Set<String> contractBatchUpdated = new java.util.HashSet<String>();

    private final java.util.Set<String> contractBatchDeleted = new java.util.HashSet<String>();

    /** The contract tests of the run (testCode: contract), and the summary they leave; null until a domain asks. */
    private ContractTestSource contract;

    /**
     * testCode: contract - the tests of what the DSL declares, over the API:
     * a support class for the domain and a test class per entity, written
     * once and merged as the architecture test is (ContractTestSource).
     */
    private void emitContractTests(
            io.elasticore.base.model.pub.rules.DomainSpec domain, ECoreModel model, List<EntitySpec> specs) {
        if (typescript) return;
        String testCode = String.valueOf(model.getConfig("testCode", "false")).trim();
        // As "true" is read: exactly. A value it does not take is said, and writes nothing.
        if (!"true".equals(testCode) && !"false".equals(testCode) && !"contract".equals(testCode)) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] testCode: '%s' is not a value it takes - \"true\" (the service unit tests), \"contract\""
                            + " (the contract tests) or \"false\"; no test code is written for it.",
                    model.getInternalDomainName(), testCode));
            return;
        }
        if (!"contract".equals(testCode)) return;
        if (!v3 && !kotlin) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] testCode: contract is written for the 3.0 output and Kotlin - this domain generates the 2.x"
                            + " code (output = 'v2'), and gets no contract tests.",
                    model.getInternalDomainName()));
            return;
        }
        String pkg = ArchitectureTestSource.basePackage(model);
        if (pkg == null) return;
        if (contract == null)
            contract = new ContractTestSource(
                    runModels, contractServed, contractExported, contractBatchUpdated, contractBatchDeleted);
        for (EntitySpec spec : specs) SpecFactory.documentSharedEnums(spec, model);
        ContractTestSource.Settings s = new ContractTestSource.Settings();
        s.kotlin = kotlin;
        s.boot4 = RulesConfig.springBootMajor() >= 4;
        s.mongo = persistence() == RulesConfig.Persistence.MONGO;
        s.mybatis = persistence() == RulesConfig.Persistence.MYBATIS;
        s.readRuleSets(this::selects);
        s.application = applicationFor(pkg);
        // The project's support class, as it is on disk: where it makes the callers itself (newSignInRow),
        // they are signed in through the generated sign-in. The generated class never declares that member,
        // so the merge keeps it or the file as it is - what is read here is what the merge leaves.
        String supportName = ContractTestSource.supportClassName(domain.className(), specs);
        ArtifactTarget supportFile = kotlin
                ? ArtifactTarget.of("kotlin", "src/test/kotlin", "kt", pkg, supportName, true)
                : ArtifactTarget.of("java", "src/test/java", "java", pkg, supportName, true);
        // The same for the rows of an entity it makes its way, new<Entity>Row() (issue 358).
        // Beside the classes they test: where those are not this run's to write, the tests are not.
        if (leftToItsModule(String.format("    %-12s %s", "contract", supportFile.relativePath()), supportFile)) return;
        File supportAt = new File(rootFor(supportFile) + "/" + supportFile.relativePath());
        // Read before it is written: where the domain is in another module now, it is there first.
        if (!comesAlong(supportAt)) return;
        s.supportText = readText(along().onDisk(supportAt));
        s.signInRowWritten = ContractTestSource.writesSignInRow(s.supportText, kotlin);
        String support = null;
        ContractTestSource.Source supportSource = null;
        ArtifactTarget supportOut = null;
        boolean copied = false;
        for (ContractTestSource.Source src : contract.domain(model, domain.className(), specs, pkg, s)) {
            ArtifactTarget out = kotlin
                    ? ArtifactTarget.of("kotlin", "src/test/kotlin", "kt", pkg, src.className, true)
                    : ArtifactTarget.of("java", "src/test/java", "java", pkg, src.className, true);
            String label = String.format("    %-12s %s", "contract", out.relativePath());
            if (src.support) {
                write(label, out, src.text);
                // What the merge left: the developer's support class may be kept without what this run added.
                File file = new File(rootFor(out) + "/" + out.relativePath());
                support = readText(file);
                supportSource = src;
                supportOut = out;
                continue;
            }
            String text = src.text;
            String missing = support == null ? null : ContractTestSource.lacking(support, text, kotlin);
            if (missing != null) {
                // The build never breaks: tests that would call what the support class lacks are not written.
                File copy = new File(
                        rootFor(supportOut),
                        BuildDir.file("contract/" + supportOut.fileName() + "." + supportOut.extension()));
                if (!copied) copied = writeCopy(copy, supportSource.text);
                // The class with fewer tests: the first whose members the kept class has.
                ContractTestSource.Fallback chosen = null;
                for (ContractTestSource.Fallback f : src.fallbacks) {
                    if (f.text.isEmpty()) break;
                    if (ContractTestSource.lacking(support, f.text, kotlin) == null) {
                        chosen = f;
                        break;
                    }
                }
                String why = String.format(
                        "%s: %s has no %s - add the members from %s, the version this run generated; ",
                        domain.className(),
                        supportSource.className,
                        missing,
                        BuildDir.file("contract/" + supportOut.fileName() + "." + supportOut.extension()));
                if (chosen != null) {
                    contract.notWritten(src.tests - chosen.tests, why + chosen.omitted + " are not written");
                    text = chosen.text;
                } else {
                    contract.notWritten(src.tests, why + "its contract tests are not written");
                    System.out.println(label + "  SKIP(" + supportSource.className + " has no " + missing + ")");
                    continue;
                }
            }
            write(label, out, text);
        }
    }

    /** The generated version of a file kept as the developer's, beside the build: what they take members over from. */
    private static boolean writeCopy(File file, String text) {
        try {
            java.nio.file.Files.createDirectories(file.getParentFile().toPath());
            java.nio.file.Files.write(file.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return true;
        } catch (java.io.IOException unwritable) {
            return false;
        }
    }

    /**
     * The application class the contract tests start, when Spring's own search
     * - up the packages from the test's - would not find one: the project's
     * one @SpringBootApplication (src/main first). Null when the search finds
     * it, or when there is no single one to name - then the support class is
     * where the project names it.
     */
    private String applicationFor(String pkg) {
        java.util.List<String> main = new ArrayList<String>();
        java.util.List<String> test = new ArrayList<String>();
        java.util.regex.Pattern declared =
                java.util.regex.Pattern.compile("@SpringBootApplication\\b[\\s\\S]*?\\bclass\\s+(\\w+)");
        for (Map.Entry<File, String> src : projectSources().entrySet()) {
            if (!src.getValue().contains("@SpringBootApplication")) continue;
            String text = src.getValue().replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
            String owner = declaredPackage(text);
            java.util.regex.Matcher m = declared.matcher(text);
            while (m.find()) {
                // Spring finds one in the test's package or above it.
                if (owner.isEmpty() || pkg.equals(owner) || pkg.startsWith(owner + ".")) return null;
                String fqcn = owner + "." + m.group(1);
                if (src.getKey().getPath().replace('\\', '/').contains("/src/main/")) main.add(fqcn);
                else test.add(fqcn);
            }
        }
        if (main.size() == 1) return main.get(0);
        if (main.isEmpty() && test.size() == 1) return test.get(0);
        return null;
    }

    /** The packages the project's main sources (src/main) declare - what its own code adds among them. */
    private java.util.Set<String> mainSourcePackages() {
        java.util.Set<String> packages = new java.util.TreeSet<String>();
        for (Map.Entry<File, String> src : projectSources().entrySet()) {
            String path = src.getKey().getPath().replace('\\', '/');
            if (!path.contains("/src/main/")) continue;
            String pkg = declaredPackage(src.getValue());
            if (!pkg.isEmpty()) packages.add(pkg);
        }
        return packages;
    }

    /** A source's package as the JVM names it: a Kotlin keyword written `in` is in. */
    static String declaredPackage(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*package\\s+([\\w.`]+)")
                .matcher(text);
        return m.find() ? m.group(1).replace("`", "") : "";
    }

    private static final java.util.regex.Pattern LIST_METHOD =
            java.util.regex.Pattern.compile("(?m)^ +(?:public static List<\\w+>|fun) (to\\w+List)\\(");

    /**
     * toItem2List is the second DTO's of Item, and the first's of an entity called Item2: the same method twice. The number
     * passes over the names another entity's sections have, and those after it move on, as the 2.x generator counts them.
     * One that is free stays, so any other mapper is written as before.
     */
    private void numberPastTheTaken() {
        Map<String, Integer> passed = new java.util.HashMap<String, Integer>();
        for (Map.Entry<Integer, EntitySpec> numbered : mapperNumbered.entrySet()) {
            EntitySpec spec = numbered.getValue();
            java.util.Set<String> taken = new java.util.HashSet<String>();
            for (String[] section : mapperForwardSections) addListMethods(section[1], taken);
            for (int i = 0; i < mapperReverseSections.size(); i++) {
                EntitySpec other = i == numbered.getKey() ? spec : mapperNumbered.get(i);
                if (other == null || !other.getName().equals(spec.getName()))
                    addListMethods(mapperReverseSections.get(i), taken);
            }
            int before = passed.containsKey(spec.getName()) ? passed.get(spec.getName()) : 0;
            int number = spec.mapperOrdinal() + before;
            while (taken.contains("to" + spec.getName() + number + "List")) number++;
            passed.put(spec.getName(), number - spec.mapperOrdinal());
            if (number == spec.mapperOrdinal()) continue;
            spec.mapperOrdinal(number);
            SourceCode code = sectionEngine("jpa-mapper", kotlin ? "jpa-mapper-assemble-kt" : "jpa-mapper-assemble")
                    .run(spec, "mapper");
            mapperReverseSections.set(numbered.getKey(), code.renderBlock("reverse"));
        }
    }

    private static void addListMethods(String section, java.util.Set<String> names) {
        java.util.regex.Matcher m = LIST_METHOD.matcher(section);
        while (m.find()) names.add(m.group(1));
    }

    /**
     * The domain's mapper, in 2.x emission order: the forward mappings follow
     * the entity models' order, the reverse ones the DTO models', and the
     * toSpec sections close the file. Sections are separated by an indented
     * blank line on either side: one before the first, two between neighbors,
     * none after the last.
     *
     * Both languages call this: the per-field lines were written through the
     * seam, so the collected sections are the same either way.
     */
    private void assembleMapper(io.elasticore.base.model.pub.rules.DomainSpec domain,
                                ECoreModel model) {
        numberPastTheTaken();
        List<String> ordered = new ArrayList<String>();
        ModelComponentItems<Entity> order = model.getEntityModels().getItems();
        for (int i = 0; i < order.size(); i++) {
            String entityName = order.get(i).getIdentity().getName();
            for (String[] section : mapperForwardSections) {
                if (section[0].equals(entityName)) ordered.add(section[1]);
            }
        }
        ordered.addAll(mapperReverseSections);
        for (Map.Entry<String, String> member : mapperMemberSections.entrySet()) {
            if (mapperMembersUsed.contains(member.getKey())) ordered.add(member.getValue());
        }
        ordered.addAll(
                !v3
                        ? mapperSpecSections
                        : kotlin
                                ? io.elasticore.base.model.pub.rules.lang.kotlin.KotlinMapperSpecShellRules.assembled(
                                        mapperSpecSections)
                                : io.elasticore.base.model.pub.rules.base.MapperSpecShellRules.assembled(
                                        mapperSpecSections));
        for (int i = 0; i < ordered.size(); i++) {
            String lead = i == 0 ? "    \n" : "    \n    \n";
            String tail = i == ordered.size() - 1 ? "    " : "";
            domain.mapperSection(lead + ordered.get(i) + tail);
        }
        for (String ns : mapperNamespaces) {
            domain.mapperImport(ns);
        }
        mapperNamespaces.clear();
        mapperOrdinals.clear();
        mapperNumbered.clear();
        mapperForwardSections.clear();
        mapperReverseSections.clear();
        mapperMemberSections.clear();
        mapperMembersUsed.clear();
        mapperSpecSections.clear();
        emitDomain(domain, "mapper",
                target(model.getNamespace("dto"),
                        String.format("%sMapper", domain.className())),
                "jpa-mapper-file");
    }

    /** The domain-level artifacts the kt bundle covers so far. */
    private void generateKotlinDomainArtifacts(String domainDirName, ECoreModel model,
                                               List<EntitySpec> specs) {
        if (specs.isEmpty()) return;
        io.elasticore.base.model.pub.rules.DomainSpec domain =
                SpecFactory.fromDomain(domainDirName, model, specs);
        // Q is the JPA Criteria's metadata; a MongoDB domain has its repositories instead, a MyBatis one its
        // mappers (issue 411) - where it writes its XML and schema looked at as the Java run does.
        if (persistence() == RulesConfig.Persistence.MONGO) {
            emitMongoRepositories(specs);
        } else if (persistence() == RulesConfig.Persistence.MYBATIS) {
            markMyBatisResourceDirs(model);
            emitMyBatisMappers(domain, model, specs);
        } else {
            emitQuery(domain, model, "jpa-q-kt");
        }
        assembleMapper(domain, model);
        emitDomain(domain, "repositoryHelper",
                target(model.getNamespace("repository"),
                        String.format("%sRepositoryHelper", domain.className())),
                "jpa-repository-helper");
        emitContributedDomain(domain, model);
        emitArchitectureTest(domain, model);
        emitContractTests(domain, model, specs);
    }

    /**
     * The types a DTO names but no entity declares: the JsonView markers and
     * the sort/page interfaces a search DTO implements. Language-neutral -
     * the rules only gate and set the package, and the bodies come from the
     * template set - so both languages emit them the same way.
     */
    private void generateSupportTypes(String domainDirName, ECoreModel model,
                                      List<EntitySpec> specs) {
        if (specs.isEmpty()) return;
        io.elasticore.base.model.pub.rules.DomainSpec domain =
                SpecFactory.fromDomain(domainDirName, model, specs);
        emitDomain(domain, "views",
                target(model.getNamespace("dto"), "Views"), "jpa-views");
        emitDomain(domain, "pageableObject",
                target(model.getNamespace("dto"), "PageableObject"),
                "jpa-support-types");
        emitDomain(domain, "sortableObject",
                target(model.getNamespace("dto"), "SortableObject"),
                "jpa-support-types");
        emitEncryptPolicies(specs);
    }

    /**
     * The converter (JPA) or type handler (MyBatis) of each policy the domain's encrypted fields name
     * ({@code @encrypt(policy=name)}, EncryptRules): a class each, once a domain. None without a policy.
     */
    private void emitEncryptPolicies(List<EntitySpec> specs) {
        java.util.Set<String> written = new java.util.HashSet<String>();
        for (Named p : policies(specs)) {
            if (!written.add(p.type)) continue;
            ArtifactTarget out = p.target();
            write(
                    String.format("    %-12s %s", "cipher", out.relativePath()),
                    out,
                    EncryptRules.policySource(p.type, p.value, kotlin));
        }
    }

    /** A class that is named from a value of the model - an @encrypt policy, an @event - and what has the value. */
    private final class Named {
        /** The class, with its package. */
        private final String type;

        /** The value: the policy, or the entity and its event. */
        private final String value;

        /** What the class holds, where the value does not say it: the types an event carries. */
        private final String holds;

        /** "Ticket.phone: @encrypt(policy=pii)" */
        private final String said;

        private ECoreModel model;

        private Named(String type, String value, String holds, String said) {
            this.type = type;
            this.value = value;
            this.holds = holds;
            this.said = said;
        }

        private ArtifactTarget target() {
            int dot = type.lastIndexOf('.');
            return RulesGenRunner.this.target(type.substring(0, dot), type.substring(dot + 1));
        }

        private String at() {
            return "[" + domainOf(model) + "] " + said;
        }

        /** " in shop/model/model.yml:7", or nothing where the line is not known. */
        private String place() {
            String located = io.elasticore.base.model.loader.DslLocations.located(at());
            return located.equals(at()) ? "" : " in " + located.substring(0, located.length() - at().length() - 2);
        }
    }

    private List<Named> policies(List<EntitySpec> specs) {
        boolean mybatis = persistence() == RulesConfig.Persistence.MYBATIS;
        List<Named> out = new ArrayList<Named>();
        for (EntitySpec e : specs) {
            for (io.elasticore.base.model.pub.rules.FieldSpec f : mybatis ? mappedColumns(e) : e.ownFields()) {
                String policy = EncryptRules.policy(f.raw());
                if (policy == null) continue;
                out.add(new Named(
                        mybatis ? EncryptRules.handler(e, f) : EncryptRules.converter(e, f),
                        policy,
                        null,
                        e.getName() + "." + f.name() + ": @encrypt(policy=" + policy + ")"));
            }
        }
        return out;
    }

    /** The event classes of a domain: those the selected rules write. */
    private List<Named> events(List<EntitySpec> specs) {
        List<Named> out = new ArrayList<Named>();
        java.util.Set<Class<?>> asked = new java.util.HashSet<Class<?>>();
        for (String name : contributingRules()) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs :
                    RuleCatalog.standard().rulesOf(name)) {
                if (!(rs instanceof io.elasticore.base.model.pub.rules.EventClasses)) continue;
                if (!asked.add(rs.getClass())) continue;
                for (EntitySpec e : specs) {
                    for (String event : e.events()) {
                        out.add(new Named(
                                e.eventPackage() + "." + e.eventClassName(event),
                                e.getName() + " " + event,
                                ((io.elasticore.base.model.pub.rules.EventClasses) rs).carried(e, event),
                                e.getName() + ": @event(" + event + ")"));
                    }
                }
            }
        }
        return out;
    }

    /** Whether the models have two policies, or events of two entities: else no two of them are one class. */
    private boolean severalNamed() {
        java.util.Set<String> policies = new java.util.HashSet<String>();
        int raising = 0;
        for (ECoreModel m : runModels) {
            if (m == null || m.getEntityModels() == null) continue;
            ModelComponentItems<Entity> entities = m.getEntityModels().getItems();
            for (int i = 0; i < entities.size(); i++) {
                Entity e = entities.get(i);
                if (e.getMetaInfo() != null && e.getMetaInfo().hasMetaAnnotation("event")) raising++;
                for (int j = 0; e.getItems() != null && j < e.getItems().size(); j++) {
                    String policy = EncryptRules.policy(e.getItems().get(j));
                    if (policy != null) policies.add(policy);
                }
            }
        }
        return policies.size() > 1 || raising > 1;
    }

    /**
     * Two values that are one class name in one package: the policies kms-pii and kmsPii, the event LinePlaced of Order
     * and Placed of OrderLine. One text is left, and the other's columns or listeners take it for theirs. All loaded
     * domains are asked, whichever -Pdomain writes.
     */
    private void sayNamesOfOneClass() {
        if (typescript || !(v3 || kotlin) || !severalNamed()) return;
        Map<String, Named> written = new java.util.HashMap<String, Named>();
        for (ECoreModel m : runModels) {
            if (m == null || m.getEntityModels() == null) continue;
            at(m, () -> {
                List<EntitySpec> specs = new ArrayList<EntitySpec>();
                ModelComponentItems<Entity> entities = m.getEntityModels().getItems();
                for (int i = 0; i < entities.size(); i++) {
                    specs.add(entitySpec(entities.get(i), domainOf(m), m, runModels));
                }
                List<Named> named = events(specs);
                if (persistence() == RulesConfig.Persistence.JPA || persistence() == RulesConfig.Persistence.MYBATIS)
                    named.addAll(policies(specs));
                for (Named n : named) {
                    n.model = m;
                    // Without case, as Windows and macOS keep files.
                    Named other = written.putIfAbsent(fileOf(n.target()).toLowerCase(java.util.Locale.ROOT), n);
                    if (other != null && !other.value.equals(n.value)) sayOneClass(n, other);
                }
                return null;
            });
        }
    }

    /**
     * Two domain names that are one name in Java, shop-order and shopOrder: a class named after the domain is one file
     * where the two share its package, and one domain goes without its own. Found before the run, and said after it by
     * what it wrote: many a domain has no mapper. Two domains of the same name are DeclaredTwice's.
     */
    private void findDomainsOfOneName() {
        if (typescript || !(v3 || kotlin)) return;
        Map<String, List<ECoreModel>> byName = new java.util.LinkedHashMap<String, List<ECoreModel>>();
        for (ECoreModel m : runModels) {
            if (m == null) continue;
            String name = SpecFactory.domainClassNameOf(m, domainOf(m)).toLowerCase(java.util.Locale.ROOT);
            for (ECoreModel other : byName.computeIfAbsent(name, k -> new ArrayList<ECoreModel>())) {
                if (!nameOf(m).equals(nameOf(other))) findOneName(m, other);
            }
            byName.get(name).add(m);
        }
    }

    private String nameOf(ECoreModel m) {
        String name = m.getConfigDomainName();
        return name == null || name.isEmpty() ? domainOf(m) : name;
    }

    /** Two domains, and the classes named after both, by their files. */
    private static final class OneName {
        ECoreModel later;
        ECoreModel earlier;
        final Map<String, String> classes = new java.util.LinkedHashMap<String, String>();
        boolean alike;
    }

    private final List<OneName> oneNames = new ArrayList<OneName>();

    /** The texts of such a file, by the domain; of a domain this run does not generate, what the file held of it. */
    private final Map<String, java.util.IdentityHashMap<ECoreModel, String>> textsOfOneName =
            new java.util.HashMap<String, java.util.IdentityHashMap<ECoreModel, String>>();

    /** The domain that wrote such a file last. */
    private final Map<String, ECoreModel> lastOfOneName = new java.util.HashMap<String, ECoreModel>();

    /** The simple names of such classes. */
    private final java.util.Set<String> namesOfOneName = new java.util.LinkedHashSet<String>();

    /** The other files of a domain that name such a class. */
    private final java.util.IdentityHashMap<ECoreModel, List<String>> usersOfOneName =
            new java.util.IdentityHashMap<ECoreModel, List<String>>();

    private void findOneName(ECoreModel m, ECoreModel other) {
        OneName n = new OneName();
        n.later = m;
        n.earlier = other;
        Map<String, String> here = classesOfDomain(m);
        Map<String, String> there = classesOfDomain(other);
        for (Map.Entry<String, String> en : here.entrySet()) {
            if (!there.containsKey(en.getKey())) continue;
            n.classes.put(en.getKey(), en.getValue());
            n.alike |= !en.getValue().equals(there.get(en.getKey()));
            namesOfOneName.add(simpleName(en.getValue()));
            java.util.IdentityHashMap<ECoreModel, String> texts = textsOfOneName.computeIfAbsent(
                    en.getKey(), k -> new java.util.IdentityHashMap<ECoreModel, String>());
            for (ECoreModel each : new ECoreModel[] {other, m}) {
                if (toGenerate.contains(each)) continue;
                String text = readLf(new File(en.getKey()));
                boolean judged =
                        en.getValue().endsWith("Mapper") || en.getValue().endsWith("RepositoryHelper");
                if (!judged || (text != null && namesEntityOf(text, each))) texts.put(each, judged ? text : "");
            }
        }
        if (!n.classes.isEmpty()) oneNames.add(n);
    }

    private static String simpleName(String type) {
        return type.substring(type.lastIndexOf('.') + 1);
    }

    private static boolean namesEntityOf(String text, ECoreModel m) {
        ModelComponentItems<Entity> entities = m.getEntityModels().getItems();
        for (int i = 0; i < entities.size(); i++) {
            String name = entities.get(i).getIdentity().getName();
            if (java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(name) + "\\b")
                    .matcher(text)
                    .find()) return true;
        }
        return false;
    }

    /** A text of this run, as it goes to its file: kept where a class of two domains is it, or is named in it. */
    private void keepOfOneName(File file, String content) {
        if (oneNames.isEmpty()) return;
        String key = canonical(file).getPath().toLowerCase(java.util.Locale.ROOT);
        java.util.IdentityHashMap<ECoreModel, String> texts = textsOfOneName.get(key);
        if (texts != null) {
            texts.put(currentModel, content);
            lastOfOneName.put(key, currentModel);
            return;
        }
        for (String name : namesOfOneName) {
            if (!content.contains(name)) continue;
            usersOfOneName
                    .computeIfAbsent(currentModel, k -> new ArrayList<String>())
                    .add(content);
            return;
        }
    }

    private void sayDomainsOfOneName() {
        for (OneName n : oneNames) sayOneName(n);
    }

    /** Whether a domain calls what its text of the class has and the text that is left has not: it does not compile. */
    private boolean misses(ECoreModel m, String type, String lost, String left) {
        java.util.regex.Pattern call = java.util.regex.Pattern.compile(
                "\\b(?:mapper|helper|" + java.util.regex.Pattern.quote(simpleName(type)) + ")\\s*(?:\\.|::)\\s*(\\w+)");
        java.util.Set<String> called = new java.util.TreeSet<String>();
        for (String text : usersOfOneName.getOrDefault(m, java.util.Collections.<String>emptyList())) {
            if (!text.contains(simpleName(type))) continue;
            for (java.util.regex.Matcher c = call.matcher(text); c.find(); ) called.add(c.group(1));
        }
        for (String name : called) {
            boolean method = false;
            for (String line : lost.split("\n", -1)) {
                if (!line.matches("\\s*(?:public |fun |default ).*\\b" + name + "\\(.*")) continue;
                method = true;
                if (!left.contains(line.trim())) return true;
            }
            // A getter Lombok writes for the field.
            String field = name.matches("get[A-Z].*")
                    ? name.substring(3, 4).toLowerCase(java.util.Locale.ROOT) + name.substring(4)
                    : name;
            String declared = "(?s).*\\b" + field + "\\b\\s*[;:=,)].*";
            if (!method && lost.matches(declared) && !left.matches(declared)) return true;
        }
        return false;
    }

    private void sayOneName(OneName one) {
        ECoreModel m = one.later;
        ECoreModel other = one.earlier;
        boolean alike = one.alike;
        List<String> classes = new ArrayList<String>();
        boolean stops = false;
        for (Map.Entry<String, String> en : one.classes.entrySet()) {
            java.util.IdentityHashMap<ECoreModel, String> texts = textsOfOneName.get(en.getKey());
            String here = texts.get(m);
            String there = texts.get(other);
            // Not written by both, or with one text.
            if (here == null || there == null || (here.equals(there) && !here.isEmpty())) continue;
            classes.add(en.getValue());
            String left = texts.get(lastOfOneName.get(en.getKey()));
            if (left == null) continue;
            stops |= misses(m, en.getValue(), here, left) || misses(other, en.getValue(), there, left);
        }
        if (classes.isEmpty()) return;
        String[] names = {"elasticore", "config", "domainName"};
        File env = new File(placeOf.get(m)[2], "env.yml");
        File envOfOther = new File(placeOf.get(other)[2], "env.yml");
        List<String> also = new ArrayList<String>();
        for (String c : classes.subList(1, classes.size())) also.add(simpleName(c));
        String both = io.elasticore.base.model.loader.DslLocations.place(env, names) + ": domainName " + nameOf(m)
                + " here and " + nameOf(other) + " in "
                + io.elasticore.base.model.loader.DslLocations.place(envOfOther, names) + oneFile(alike)
                + classes.get(0) + ", and only one of them is left; "
                + (also.isEmpty() ? "" : "the same goes for " + String.join(", ", also) + "; ")
                + "rename one, or give each domain packages of its own";
        if (stops && !alike) io.elasticore.base.model.pub.rules.ModelCheck.fail(both);
        else SourceCode.dslWarnOnce(both);
    }

    /** The classes named after a domain, by their files: first the mapper and the repository helper. */
    private Map<String, String> classesOfDomain(ECoreModel m) {
        return at(m, () -> {
            Map<String, String> out = new java.util.LinkedHashMap<String, String>();
            String name = SpecFactory.domainClassNameOf(m, domainOf(m));
            for (int i = 0;
                    m.getPortModels() != null
                            && i < m.getPortModels().getItems().size();
                    i++) {
                io.elasticore.base.model.pub.rules.PortSpec port =
                        SpecFactory.fromPort(m.getPortModels().getItems().get(i), m);
                if (port.springHttp() && !port.operations().isEmpty()) {
                    name(
                            out,
                            m.getNamespace("port"),
                            io.elasticore.base.model.pub.rules.base.SpringHttpPorts.configClassName(name));
                }
            }
            if (m.getEntityModels() == null || m.getEntityModels().getItems().size() == 0) return out;
            Map<String, String> others = out;
            out = new java.util.LinkedHashMap<String, String>();
            name(out, m.getNamespace("dto"), name + "Mapper");
            name(out, m.getNamespace("repository"), name + "RepositoryHelper");
            out.putAll(others);
            if ("true".equalsIgnoreCase(m.getConfig("archTest", "false")))
                name(out, ArchitectureTestSource.basePackage(m), name + "ArchitectureTest");
            List<EntitySpec> specs = new ArrayList<EntitySpec>();
            for (int i = 0; i < m.getEntityModels().getItems().size(); i++) {
                specs.add(entitySpec(m.getEntityModels().getItems().get(i), domainOf(m), m, runModels));
            }
            io.elasticore.base.model.pub.rules.DomainSpec domain = SpecFactory.fromDomain(domainOf(m), m, specs);
            for (String rules : contributingRules()) {
                for (io.elasticore.base.model.pub.rules.CodeRules rs :
                        RuleCatalog.standard().rulesOf(rules)) {
                    if (!(rs instanceof io.elasticore.base.model.pub.rules.DomainArtifactContributor)) continue;
                    for (io.elasticore.base.model.pub.rules.ContributedArtifact a :
                            ((io.elasticore.base.model.pub.rules.DomainArtifactContributor) rs).artifactsFor(domain)) {
                        name(out, namespaceFor(a, m), a.className());
                    }
                }
            }
            return out;
        });
    }

    private void name(Map<String, String> classes, String pkg, String name) {
        if (pkg == null || pkg.isEmpty()) return;
        classes.put(fileOf(target(pkg, name)).toLowerCase(java.util.Locale.ROOT), pkg + "." + name);
    }

    /**
     * Two names that differ in case only are two files on Linux, where the project compiles: a warning. Said on any
     * system, as DeclaredTwice says it.
     */
    private static String oneFile(boolean alike) {
        return alike
                ? " differ in case only: on Windows and macOS they are written as one file, "
                : " are written as one file, ";
    }

    private static void sayOneClass(Named n, Named other) {
        // Within a domain SpecFactory.prepareEncrypt says a policy.
        if (n.holds == null && same(other.model, n.model)) return;
        boolean alike = !n.type.equals(other.type);
        String both = n.at() + " here and " + other.at() + other.place() + oneFile(alike) + n.type
                + ", and only one of them is left; ";
        if (alike) {
            SourceCode.dslWarnOnce(both + (n.holds == null ? "name one bean otherwise" : "rename one"));
        } else if (n.holds != null && n.holds.equals(other.holds)) {
            SourceCode.dslWarnOnce(both + "both raise that class, and a listener cannot tell them: rename one");
        } else {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(
                    both + (n.holds == null ? "name one bean otherwise" : "rename one"));
        }
    }

    /**
     * The fields whose columns an entity's MyBatis mapper binds: a row is mapped whole - what it extends, and the
     * values it embeds, of another domain too - where a JPA class maps its own fields. None for a value object itself.
     */
    private static List<io.elasticore.base.model.pub.rules.FieldSpec> mappedColumns(EntitySpec e) {
        List<io.elasticore.base.model.pub.rules.FieldSpec> out =
                new ArrayList<io.elasticore.base.model.pub.rules.FieldSpec>();
        if (e.hasMeta("embeddable")) return out;
        for (io.elasticore.base.model.pub.rules.FieldSpec f :
                io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.fields(e)) {
            out.add(f);
            if (!io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.isEmbedded(e, f)) continue;
            for (io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.Part part :
                    io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.parts(e, f)) {
                out.add(part.field);
            }
        }
        return out;
    }

    private void emitEnum(io.elasticore.base.model.pub.rules.EnumSpec spec,
                          String name, ArtifactTarget out) {
        String label = String.format("    %-12s %s", "enum", out.relativePath());
        try {
            SourceCode code = engine(typescript ? "jpa-enum-ts"
                    : kotlin ? "jpa-enum-kt" : "jpa-enum").run(spec, "enum");
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            String rendered = code.render();
            if (xmlMapping()) {
                // The enum's database converter is persistence, so it moves out.
                String[] split = OrmMapping.splitEnumConverter(rendered, name,
                        out.packageName() + "." + name, persistencePackage(), kotlin);
                if (split != null) {
                    rendered = split[0];
                    ArtifactTarget conv = target(persistencePackage(), name + "Converter");
                    write(String.format("    %-12s %s", "converter", conv.relativePath()), conv, split[1]);
                    orm(out).converterMoved(out.packageName() + "." + name,
                            persistencePackage() + "." + name + "Converter");
                }
            }
            if (kotlin && !typescript) LanguageWords.enumerationOfKotlin(currentModel, spec, rendered);
            else if (v3 && !typescript) LanguageWords.enumeration(currentModel, spec, rendered);
            write(label, out, rendered);
            Map<String, String> fields = new java.util.LinkedHashMap<String, String>();
            for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.fields()) fields.put(f.name(), f.name());
            wrote(out, name, rendered, fields);
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    /** The classes of this run, asked for fields that have one getter between them. */
    private final io.elasticore.base.model.loader.OneGetter oneGetter = new io.elasticore.base.model.loader.OneGetter();

    /** The files of this run, asked for those of a type that two domains declare in one package. */
    private final io.elasticore.base.model.loader.OneFile oneFile = new io.elasticore.base.model.loader.OneFile();

    /** A class with fields was written; a TypeScript type has no getter to lose. */
    private void wrote(ArtifactTarget out, String of, String text, Map<String, String> fields) {
        if (typescript || currentModel == null) return;
        String domain = currentModel.getInternalDomainName();
        oneGetter.wrote(domain, out.fileName(), of, text, fields, kotlin);
    }

    private void emitDomain(io.elasticore.base.model.pub.rules.DomainSpec spec, String target,
                            ArtifactTarget out, String... ruleSets) {
        String label = String.format("    %-12s %s", target, out.relativePath());
        try {
            SourceCode code = engine(ruleSets)
                    .artifactName(out.fileName())
                    .packageName(out.packageName())
                    .run(spec, target);
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return;
            }
            write(label, out, code.render());
        } catch (RuntimeException e) {
            failed(label, out, e);
        }
    }

    /**
     * An engine carrying the configured selection plus the rule sets this
     * artifact requires, so a project-level choice cannot silently disable
     * the artifact being generated.
     */
    private RuleEngine engine(String... ruleSets) {
        RuleEngine engine = RulesConfig.engineFor(RuleCatalog.standard(),
                        withAddedRules(configuredRules()), domainConfig("publisher.suppress"),
                        defaultBundle())
                .templateSet(typescript ? SourceCode.TemplateSet.TYPESCRIPT
                        : kotlin ? SourceCode.TemplateSet.KOTLIN
                        : v3 ? SourceCode.TemplateSet.V3 : SourceCode.TemplateSet.COMPATIBLE);
        for (String rs : ruleSets) {
            for (io.elasticore.base.model.pub.rules.CodeRules r
                    : RuleCatalog.standard().rulesOf(rs)) {
                engine.register(r);
            }
        }
        return engine;
    }

    /**
     * The rule selection this run should use, which is not always the one
     * env.yml states.
     *
     * publisher.rules names the rules the server is built from, and Java and
     * Kotlin are both the server - so a Kotlin run honours it, which is how
     * [jpa-springboot-kt, ddd-aggregate] works. TypeScript is a different
     * program with a different set of artifacts, and a server-side selection
     * says nothing about it: naming the Kotlin bundle there would generate
     * Kotlin rules into .ts files, which is what this stops.
     *
     * A project that wants to choose for TypeScript says so under its own
     * key, publisher.rules.ts.
     */
    /**
     * The bundle a run falls back to when a domain names no rules of its own.
     *
     * An architecture declared by the build wins over the language switches,
     * because it says more: the switches only distinguish Java from Kotlin,
     * while the declaration also says whether this project is a domain model.
     * Nothing declared leaves the old answer exactly where it was.
     */
    private String defaultBundle() {
        return defaultBundle(typescript);
    }

    private String defaultBundle(boolean typescript) {
        // Layered Java follows the mode the run settled on: the 2.x bundle
        // when the project keeps 2.x's code, the v3 one otherwise. A bundle
        // and a mode that disagree - the 2.x bundle on the v3 skeletons, or
        // the reverse - is the exact bug class bundleFor exists to eliminate.
        if (!v3 && !kotlin && !typescript) return RulesConfig.DEFAULT_BUNDLE;
        RulesConfig.Architecture architecture = RulesConfig.declaredArchitecture();
        if (architecture == null) architecture = RulesConfig.Architecture.LAYERED;
        RulesConfig.Language language = typescript ? RulesConfig.Language.TYPESCRIPT
                : kotlin ? RulesConfig.Language.KOTLIN
                : RulesConfig.Language.JAVA;
        try {
            return RulesConfig.bundleFor(architecture, language, persistence());
        } catch (IllegalArgumentException noSuchServer) {
            // Asked by a TypeScript run for a server the server's own run
            // refuses (a hexagon over MyBatis): that run says so; the client
            // is shaped as the JPA server would be.
            return RulesConfig.bundleFor(architecture, language);
        }
    }

    /**
     * Where the domain being generated keeps its data, from its mode. Every
     * domain reaching generation writes JPA (generateAll refuses the rest),
     * so this names the axis the bundle is chosen on rather than changing
     * the choice.
     */
    private RulesConfig.Persistence persistence() {
        return currentModel == null ? RulesConfig.Persistence.JPA
                : RulesConfig.persistenceOfMode(currentModel.getConfig("mode", "jpa"));
    }

    /**
     * What the server of this project selects: the choice a Java or Kotlin
     * run of the same build makes.
     *
     * A TypeScript run asks this rather than its own selection when it
     * decides the model's shape. The client describes the JSON the server
     * sends, and the server sends what its own rules made of the model - a
     * reference by its id, a value object inline. Asked of ts-model instead,
     * the answer was always no, and the client described a 2.x server: an
     * order with no customerId, no delivery address and no card.
     */
    private java.util.List<String> serverRules() {
        java.util.List<String> declared = kotlin ? domainConfig("publisher.rules.kt") : null;
        if (declared == null) declared = domainConfig("publisher.rules");
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (declared != null) {
            out.addAll(declared);
        } else {
            String prop = System.getProperty(RulesConfig.PROP_RULES);
            if (prop != null && !prop.trim().isEmpty()) {
                out.addAll(RulesConfig.configuredList(prop));
            } else {
                out.add(defaultBundle(false));
            }
        }
        for (String name : RulesConfig.addedRules()) {
            if (!out.contains(name)) out.add(name);
        }
        return out;
    }

    /**
     * Whether the server of this project renders the clean (v3 or Kotlin)
     * skeletons rather than the 2.x-compatible ones: the mode its own run
     * would take - a v3 switch or architecture, Kotlin, or a rule it names
     * that exists only there.
     */
    private boolean serverIsClean() {
        if (v3 || kotlin) return true;
        // What the server's own last run took: a -Pv3 given to elcore3 alone.
        if ("clean".equals(readText(serverMode(domainRoot != null ? domainRoot : projectRoot)))) return true;
        for (String name : serverRules()) {
            if (needsV3(name) || name.trim().endsWith("-kt")) return true;
        }
        return false;
    }

    /**
     * Whether the rules that shape the model - the server's, for a client - name a domain-model rule set
     * (ddd-*, hex-*), by itself or through a bundle: such a selection is not a plain layered one.
     */
    boolean composesDomainModel() {
        RuleCatalog catalog = RuleCatalog.standard();
        for (String name : typescript ? serverRules() : contributingRules()) {
            for (String set : catalog.setNamesOf(name.trim())) {
                if (set.startsWith("ddd-") || set.startsWith("hex-")) return true;
            }
        }
        return false;
    }

    /** Whether the rules that shape the model - the server's, for a client - include one of this kind. */
    private boolean shapes(Class<?> kind) {
        if (!typescript) return selects(kind);
        for (String name : serverRules()) {
            try {
                for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                    if (kind.isInstance(rs)) return true;
                }
            } catch (IllegalArgumentException notOnThisClasspath) {
                // A project's own rule set is the server's business; it does not shape the client.
            }
        }
        return false;
    }

    /**
     * The rule selection contributed artifacts are asked for.
     *
     * The same one the engine resolves, which configuredRules() alone is not:
     * that answers null when a domain declares nothing, and a null meant
     * emitContributed returned without asking anybody. A project relying on
     * the default bundle therefore got no contributed artifact at all, and
     * silently - the run said nothing because nothing had been asked to
     * decline. It stayed invisible only because the bundles that had
     * contributors were also the ones every sample names explicitly.
     */
    private java.util.List<String> contributingRules() {
        java.util.List<String> declared = configuredRules();
        java.util.List<String> selected = declared != null ? declared
                : java.util.Collections.singletonList(defaultBundle());
        return withAddedRules(selected);
    }

    /**
     * The selection plus the rule sets the project adds (the plugin's rules
     * list). Null stays null when nothing is added, so the engine still falls
     * through to the project property and the default bundle as before.
     * TypeScript is another program and takes none of them: a server rule
     * set would write JVM code into .ts files.
     */
    private java.util.List<String> withAddedRules(java.util.List<String> selected) {
        java.util.List<String> added = RulesConfig.addedRules();
        if (added.isEmpty() || typescript) return selected;
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (selected != null) {
            out.addAll(selected);
        } else {
            String prop = System.getProperty(RulesConfig.PROP_RULES);
            if (prop != null && !prop.trim().isEmpty()) {
                out.addAll(RulesConfig.configuredList(prop));
            } else {
                out.add(defaultBundle());
            }
        }
        for (String name : added) {
            if (!out.contains(name)) out.add(name);
        }
        return out;
    }

    private java.util.List<String> configuredRules() {
        String key = typescript ? "publisher.rules.ts"
                : kotlin ? "publisher.rules.kt" : null;

        if (key != null) {
            java.util.List<String> declared = domainConfig(key);
            if (declared != null) return declared;
        }
        return typescript ? null : domainConfig("publisher.rules");
    }

    /**
     * -PlistRules: the rules this domain's selection runs, by artifact and in
     * the order they run, instead of generating. The ids are what
     * publisher.suppress takes, and the orders are where a project's own rule
     * has to sit to come before or after one.
     */
    private void listRules(String domainDirName) {
        java.util.List<String> names = contributingRules();
        java.util.List<String> off = RulesConfig.resolveSuppress(domainConfig("publisher.suppress"));
        System.out.println("[rules] " + domainDirName + ": " + String.join(" + ", names)
                + (off.isEmpty() ? "" : "   (suppressed: " + String.join(", ", off) + ")"));
        // The listing ends before the warnings are shown: an unread key is said with it.
        String unread = RulesConfig.unreadRulesKeys(currentModel);
        if (unread != null) System.out.println("  " + unread);
        // With blueprint/env.yml, the settings the domain runs with, the inherited ones marked.
        for (String line : io.elasticore.base.model.loader.RootEnv.listing(domainDir)) System.out.println(line);
        java.util.Map<String, java.util.List<String[]>> byTarget = new java.util.TreeMap<String, java.util.List<String[]>>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (String name : names) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                for (java.lang.reflect.Method m : rs.getClass().getDeclaredMethods()) {
                    io.elasticore.base.model.pub.rules.Rule r = m.getAnnotation(io.elasticore.base.model.pub.rules.Rule.class);
                    if (r == null || !seen.add(r.target() + "/" + r.value() + "/" + rs.getClass().getName())) continue;
                    Class<?>[] params = m.getParameterTypes();
                    // A rule taking a domain, an enum or a port runs once, by order alone.
                    String when = params.length == 0 ? "?"
                            : params.length == 2 ? "field"
                            : params[0] != EntitySpec.class ? "once"
                            : r.phase() == io.elasticore.base.model.pub.rules.Rule.Phase.TAIL ? "tail" : "head";
                    java.util.List<String[]> rows = byTarget.get(r.target());
                    if (rows == null) byTarget.put(r.target(), rows = new java.util.ArrayList<String[]>());
                    rows.add(new String[]{String.format("%5d", r.order()), when, r.value(),
                            rs.getClass().getSimpleName(), off.contains(r.value()) ? "  (suppressed)" : "",
                            String.valueOf(seen.size()),
                            rs.getClass().getName().startsWith("io.elasticore.") ? "0" : "1"});
                }
            }
        }
        for (java.util.Map.Entry<String, java.util.List<String[]>> t : byTarget.entrySet()) {
            java.util.List<String[]> rows = t.getValue();
            // The order they run in: head rules, then field rules, then tail
            // rules, each by order.
            java.util.Collections.sort(rows, new java.util.Comparator<String[]>() {
                public int compare(String[] a, String[] b) {
                    // head, field, tail as the engine runs them; whole-model
                    // rules are their own run and listed after them. Within a
                    // stage by order, then as registered - the engine's ties.
                    int pa = rank(a[1]), pb = rank(b[1]);
                    if (pa != pb) return pa - pb;
                    // The project's rules after ElastiCORE's in the same stage, as the engine runs them.
                    if (!a[6].equals(b[6])) return a[6].compareTo(b[6]);
                    int oa = Integer.parseInt(a[0].trim()), ob = Integer.parseInt(b[0].trim());
                    if (oa != ob) return oa < ob ? -1 : 1;
                    return Integer.parseInt(a[5]) - Integer.parseInt(b[5]);
                }

                private int rank(String when) {
                    return "head".equals(when) ? 0 : "field".equals(when) ? 1 : "tail".equals(when) ? 2 : 3;
                }
            });
            System.out.println("  " + t.getKey());
            for (String[] row : rows) {
                System.out.println(String.format("    %s %-5s %-36s %s%s", row[0], row[1], row[2], row[3], row[4]));
            }
        }
    }

    /** A rule selection this domain declares in its own env.yml, or null. */
    private java.util.List<String> domainConfig(String key) {
        java.util.List<String> named = RulesConfig.domainList(currentModel, key);
        // A MyBatis domain naming its architecture's bundle gets the MyBatis
        // one of it: mode says the persistence, the bundle the architecture.
        if (named != null
                && ("publisher.rules".equals(key) || (kotlin && "publisher.rules.kt".equals(key)))
                && persistence() == RulesConfig.Persistence.MYBATIS) {
            java.util.List<String> out = new ArrayList<String>();
            for (String rule : named) {
                String mybatis = RulesConfig.mybatisBundleOf(
                        rule, kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA);
                out.add(mybatis != null ? mybatis : rule);
            }
            return out;
        }
        if (named != null
                && ("publisher.rules".equals(key) || (kotlin && "publisher.rules.kt".equals(key)))
                && persistence() == RulesConfig.Persistence.MONGO) {
            java.util.List<String> out = new ArrayList<String>();
            for (String rule : named) {
                String mongo = RulesConfig.mongoBundleOf(
                        rule, kotlin ? RulesConfig.Language.KOTLIN : RulesConfig.Language.JAVA);
                out.add(mongo != null ? mongo : rule);
            }
            return out;
        }
        return named;
    }

    /**
     * Why a Kotlin build cannot generate a domain with the rules it names, or
     * null when it can: a set or bundle written in Java, under the key the
     * Kotlin run reads (publisher.rules.kt, else publisher.rules). Said with
     * the Kotlin name to write instead, where there is one.
     */
    static String javaRulesInKotlin(ECoreModel model) {
        String key = "publisher.rules.kt";
        java.util.List<String> named = RulesConfig.domainList(model, key);
        if (named == null) {
            key = "publisher.rules";
            named = RulesConfig.domainList(model, key);
        }
        String where = String.format("domain '%s' names", model.getInternalDomainName());
        if (named == null) {
            // The project's own list, which a domain that names none runs.
            key = RulesConfig.PROP_RULES;
            named = RulesConfig.configuredList(System.getProperty(key));
            where = "the build names";
        }
        RuleCatalog catalog = RuleCatalog.standard();
        String refusal = named == null ? null : javaRuleIn(catalog, named, where, key);
        // And the rule sets the build adds to every domain (the plugin's rules list).
        return refusal != null
                ? refusal
                : javaRuleIn(catalog, RulesConfig.addedRules(), "the build adds", RulesConfig.PROP_RULES_ADD);
    }

    /** The refusal for the first of the names that writes Java, or null. */
    private static String javaRuleIn(RuleCatalog catalog, java.util.List<String> names, String where, String key) {
        for (String rule : names) {
            String set = RulesConfig.javaOnlySetOf(catalog, rule);
            if (set == null) continue;
            String kotlin = RulesConfig.kotlinCounterpartOf(rule);
            return String.format(
                    "%s %s in %s, which writes Java%s, but the build's language is"
                            + " kotlin - %s, or leave %s out for the bundle the build's architecture names.",
                    where,
                    rule.trim(),
                    key,
                    set.equals(rule.trim()) ? "" : " (its set " + set + ")",
                    kotlin != null ? "name " + kotlin + " instead" : "take it out",
                    key);
        }
        return null;
    }

    /**
     * Over MyBatis and MongoDB an entity that has only the key it inherits is served by nothing (EntitySpec.servedKey),
     * and is told so. MyBatis refuses one whose parent has a table of its own, and says why itself.
     */
    private void sayInheritedKeyNotServed(EntitySpec spec, String annotation) {
        List<io.elasticore.base.model.pub.rules.FieldSpec> inherited = spec.pkFieldsOrInherited();
        if (inherited.isEmpty()) return;
        if (persistence() == RulesConfig.Persistence.MYBATIS
                && !io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.unsupported(spec)
                        .isEmpty()) return;
        String declaring = inherited.get(0).declaringName();
        io.elasticore.base.util.ConsoleLog.storeLog(
                "DSL_WARN",
                String.format(
                        "[%s] @%s gives it no repository, service or controller over mode: %s: its key %s is %s's -"
                                + " declare the key in %s itself, or keep this domain on JPA.",
                        spec.getName(),
                        annotation,
                        persistence() == RulesConfig.Persistence.MYBATIS ? "mybatis" : "mongo",
                        inherited.get(0).name(),
                        declaring == null ? spec.parentName() : declaring,
                        spec.getName()));
    }

    /**
     * The entities of a domain with a description (desc:) and no label, which nothing else says: desc: is not the
     * label, a screen's title (issue 569). One line for the domain; null when there are none.
     */
    static String describedWithoutLabel(String domain, List<EntitySpec> specs) {
        List<String> names = new ArrayList<String>();
        for (EntitySpec spec : specs) {
            String label = spec.docLabel();
            if (spec.describedAs() != null && (label == null || label.trim().isEmpty())) names.add(spec.getName());
        }
        if (names.isEmpty()) return null;
        return "[elcore3] " + domain + ": " + String.join(", ", names) + " - a description (desc:) and no label. The"
                + " label, the title on a screen, goes after -- on the meta line: " + names.get(0)
                + ": meta: entity ... -- <label>";
    }

    /** The @jpa: lines of the class that do not hold: a filter another stands before, and all of them without JPA. */
    private void sayClassLinesNotRead(EntitySpec spec, Entity entity) {
        io.elasticore.base.model.pub.rules.ClassLines lines = spec.classLines();
        if (lines == null || spec.isMappedSuperclass() || entity.getMetaInfo().hasMetaAnnotation("embeddable")) return;
        RulesConfig.Persistence persistence = persistence();
        List<String> said = persistence == RulesConfig.Persistence.JPA
                ? lines.warnings()
                : lines.unreadWithoutJpa(entity, spec.tableName(), persistence == RulesConfig.Persistence.MYBATIS);
        for (String warning : said) {
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce("[" + spec.domainClassName() + "] " + warning);
        }
    }

    /**
     * The developer's half of a split entity lacks a line the DSL has for it. Hibernate reads it on this class alone,
     * so a filter that is not there hides nothing, and the file is not the generator's to write: said by every build
     * until the class has it.
     */
    private void warnIfClassLinesMissing(EntitySpec spec, ArtifactTarget out) {
        File file = canonical(new File(rootFor(out) + "/" + out.relativePath()));
        String has = preview == null ? null : preview.written().get(file);
        if (has == null) has = readLf(file);
        if (has == null || writtenLast == null) return;
        for (String line : spec.writtenClassLines()) {
            // Not one orm.xml has now.
            if (!io.elasticore.base.model.pub.rules.ClassLines.onTheEntity(line)
                    || !io.elasticore.base.model.pub.rules.ClassLines.has(writtenLast, out.fileName(), line)
                    || io.elasticore.base.model.pub.rules.ClassLines.has(has, out.fileName(), line)) continue;
            boolean filter = io.elasticore.base.model.pub.rules.ClassLines.isFilter(line);
            boolean another = io.elasticore.base.model.pub.rules.ClassLines.hasSameName(has, out.fileName(), line);
            // Hibernate 7 has it from the generated half, or from the abstract parent, where the class has none.
            if (filter && !another && RulesConfig.jackson3()) continue;
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] %s @jpa:%s: %s is yours and has %s, and Hibernate reads it on this class alone%s."
                            + " Put it above the class: %s",
                    spec.domainClassName(),
                    spec.getName(),
                    line.trim().substring(1),
                    out.relativePath(),
                    another
                            ? "another @" + io.elasticore.base.model.pub.rules.ClassLines.nameOf(line) + " than this"
                            : "no such line",
                    filter ? " - the rows it hides are read" : "",
                    io.elasticore.base.model.pub.rules.ClassLines.inFull(line)));
        }
    }

    /** The text the last source was to be written with, after the style and orm.xml. */
    private String writtenLast;

    /** The lines the DSL has for the class of the artifact being written (@jpa:), not a rule. */
    private List<String> dslLines = java.util.Collections.emptyList();

    /** What the root of a hierarchy cannot be generated as, said before its code is written. */
    private static void checkAbstractEntity(EntitySpec spec, String name) {
        String at = String.format("[elcore3] %s.%s: @abstract(entity) ", spec.domainClassName(), name);
        io.elasticore.base.model.pub.rules.FieldSpec key = spec.pkField();
        if (key == null) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(at + "is the root of a hierarchy, and a root has the key"
                    + " - give it one, or use plain @abstract for a frame with no table");
            return;
        }
        // Every subclass is written with a table of its own. SINGLE_TABLE, which is also what
        // no strategy means, has none of them: the schema and the Ossie export would name tables that are not there.
        String inheritance = String.join(" ", spec.nativeEntityAnnotationLines());
        boolean perClass = inheritance.contains("TABLE_PER_CLASS");
        if (!perClass && !inheritance.contains("JOINED")) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(at
                    + "needs @jpa:Inheritance(strategy = InheritanceType.TABLE_PER_CLASS) or JOINED: each subclass"
                    + " is written with a table of its own, which SINGLE_TABLE, the default, does not give it");
            return;
        }
        String generation = key.dslValue("sequence");
        if (perClass
                && key.hasDsl("sequence")
                && (generation == null || generation.isEmpty() || "IDENTITY".equalsIgnoreCase(generation.trim()))) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(at
                    + "under TABLE_PER_CLASS cannot have an identity key, and @sequence means IDENTITY: Hibernate"
                    + " refuses it at startup. Write @sequence(SEQUENCE), or a key the application sets");
        }
    }

    /**
     * An entity of a MongoDB domain, in Java or Kotlin: the document, the
     * service and the controller. The repository waits for the search DTO's
     * conditions and is written with the domain (emitMongoRepositories).
     */
    private void generateMongoArtifacts(
            EntitySpec spec,
            ECoreModel model,
            String name,
            boolean exposed,
            boolean serviced,
            boolean repositoryOnly,
            boolean hasPk) {
        // What the MongoDB code does not write yet is refused, not written
        // so that it loses data quietly.
        java.util.List<String> unsupported = io.elasticore.base.model.pub.rules.mongo.MongoDocs.unsupported(spec);
        if (!unsupported.isEmpty() && !spec.hasMeta("embeddable") && !spec.isMappedSuperclass()) {
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[elcore3] %s.%s: mode: mongo does not write %s yet - model it otherwise,"
                            + " or keep this domain on JPA",
                    spec.domainClassName(), name, String.join("; ", unsupported)));
            return;
        }
        // A member of an aggregate the domain rules bound is its root's to write, inside the
        // root's document (MyBatisSql.hasOwnService): no repository, service or API of its own.
        if (io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.aggregatesBound()
                && !io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.hasOwnService(name)) {
            serviced = false;
            exposed = false;
        }
        if (kotlin) {
            emit(
                    spec,
                    "entity",
                    target(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "mongo-entity-file",
                    "jpa-entity-file-kt");
        } else {
            emit(
                    spec,
                    "entity",
                    target(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "mongo-entity-file");
        }
        if ((serviced || repositoryOnly) && hasPk) {
            // The repository waits for the search DTO's conditions, which
            // the DTO pass reads: it is written with the domain.
            spec.config(
                    io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.SERVICED_CONFIG,
                    String.valueOf(serviced));
            mongoStored.add(spec);
        }
        boolean coreOk = true;
        if (kotlin && serviced && hasPk && spec.testCode()) {
            // Said, not skipped quietly: Kotlin writes the test for JPA, whose skeleton it is.
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] testCode is not written for mode: mongo - no service test is generated for its entities;"
                            + " test the MongoDB service against a database (Testcontainers) instead.",
                    model.getInternalDomainName()));
        }
        if (serviced && hasPk) {
            coreOk = emitSucceeded(
                    spec,
                    "service",
                    target(model.getNamespace("service"), String.format("%sCoreService", name)),
                    "mongo-service-file");
            if (coreOk) {
                emit(
                        spec,
                        "service_extend",
                        target(model.getNamespace("service"), String.format("%sService", name)),
                        "spring-service-extend");
            }
        }
        if (exposed && hasPk && coreOk && controlPackage(model, spec) != null) {
            emit(
                    spec,
                    "control",
                    target(model.getNamespace("control"), String.format("%sController", name)),
                    "spring-controller");
            contractServed.add(ContractTestSource.key(model, name));
        }
    }

    /** The @expose entities of the domain being generated that got no controller: it names no namespace.control. */
    private final java.util.List<String> withoutControl = new ArrayList<String>();

    /**
     * The package an @expose entity's controller is written to, or null when
     * the domain names none - no namespace.control, and no namespace.base to
     * lay one out from (FileBasedModelLoader.withBaseLayout). 2.x writes no
     * controller then (ControlSrcPublisher), and a namespace key left out
     * generates nothing; written anyway, the class went to the default package,
     * where component scanning never finds it (issue 477). The entity is noted
     * for the warning the domain gets once (warnWithoutControl) - unless its
     * controller is declined anyway, as an aggregate member's is (ddd-controller).
     */
    private String controlPackage(ECoreModel model, EntitySpec spec) {
        String pkg = model.getNamespace("control");
        if (pkg == null && (spec.aggregateRoot() || !selectsNamed("DddAggregateRules"))) {
            withoutControl.add(spec.getName());
        }
        return pkg;
    }

    /**
     * A @searchFlag of an entity no search DTO searches - no @expose, no @searchable DTO of it - is said. An @abstract
     * class is searched by nobody and its flags are those of the entities that extend it: said of each of them.
     */
    private static void warnFlagsWithoutSearch(ECoreModel model, List<EntitySpec> specs) {
        ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
        for (EntitySpec spec : specs) {
            if (spec.hasMeta("abstract")) continue;
            Entity entity = entities.findByName(spec.getName());
            if (entity != null && SpecFactory.searchDtoOf(entity, model) == null) {
                io.elasticore.base.model.pub.rules.base.SearchFlags.sayNoSearchDto(spec);
            }
        }
    }

    /** One warning per domain for the @expose entities that got no controller (controlPackage). */
    private void warnWithoutControl(ECoreModel model) {
        if (withoutControl.isEmpty()) return;
        String names = String.join(", ", withoutControl);
        boolean one = withoutControl.size() == 1;
        withoutControl.clear();
        io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                "[%s] %s %s @expose but namespace.control is not set - no controller is generated",
                model.getInternalDomainName(), names, one ? "is" : "are"));
    }

    private void generateEntityArtifacts(Entity entity, EntitySpec spec, ECoreModel model) {
        String name = entity.getIdentity().getName();
        boolean exposed = entity.getMetaInfo().hasMetaAnnotation("expose");
        boolean serviced = exposed || entity.getMetaInfo().hasMetaAnnotation("service");
        boolean hasPk = spec.served();
        // @repository: the repository and the helper's getter, no service and no API -
        // an entity code of the developer's reads and writes, as every keyed entity was in 2.x.
        boolean repositoryOnly = !serviced && entity.getMetaInfo().hasMetaAnnotation("repository");

        System.out.println("  " + name);

        if ((v3 || kotlin) && !typescript) readBehaviorOverrides(spec, model);
        if ((v3 || kotlin) && !typescript) {
            LanguageWords.methodsOf(spec, kotlin, this::shapes);
        }
        if (kotlin && !typescript)
            spec.config(KotlinOpen.CONFIG, closedEntities().get(fullName(entity, model)));
        if ((v3 || kotlin) && !typescript && spec.isAbstractEntity()) checkAbstractEntity(spec, name);
        if ((v3 || kotlin) && !typescript) sayClassLinesNotRead(spec, entity);
        // An @table that starts with the prefix gets it twice, as 2.x named it - right for a 2.x
        // database, a slip for one made to the name written. Only the database knows which, so the
        // build says nothing; the migration check lists the table it maps to, once.
        if ((v3 || kotlin) && !typescript && preview != null) {
            String twice = io.elasticore.base.model.pub.rules.base.EntityChecks.prefixTwice(spec);
            if (twice != null) preview.note(twice);
        }
        if ((v3 || kotlin) && !typescript && persistence() == RulesConfig.Persistence.JPA) {
            String reserved = io.elasticore.base.model.pub.rules.base.EntityChecks.reservedNames(spec);
            if (reserved != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(reserved);
        }
        if ((v3 || kotlin) && !typescript && serviced && !hasPk) {
            String root = spec.abstractEntityAbove();
            if (root != null) {
                io.elasticore.base.util.ConsoleLog.storeLog(
                        "DSL_WARN",
                        String.format(
                                "[%s] @%s gives a subclass of the @abstract(entity) %s no repository, service or controller:"
                                        + " its key is %s's, and its rows are served through %s.",
                                name, exposed ? "expose" : "service", root, root, root));
            } else if (!entity.getMetaInfo().hasMetaAnnotation("abstract")
                    && !entity.getMetaInfo().hasMetaAnnotation("embeddable")) {
                String problem = io.elasticore.base.model.pub.rules.base.EntityChecks.servedWithoutKey(
                        spec, exposed ? "expose" : "service");
                if (problem != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(problem);
            }
        }

        // @expose(methods="...") and the @restExclude it replaces, said once per
        // entity by the server's run - the client's run reads the same DSL.
        if ((v3 || kotlin) && !typescript && exposed) {
            for (String problem : io.elasticore.base.model.pub.rules.base.ControllerBaseRules.exposeProblems(spec)) {
                io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", problem);
            }
        }

        // Over MyBatis the artifacts a rule set contributes - the repository
        // adapter writing the aggregate's members - read the related entities.
        // A MyBatis and a MongoDB domain in Kotlin too.
        if (!typescript
                && (v3 || kotlin)
                && (persistence() == RulesConfig.Persistence.MYBATIS
                        || persistence() == RulesConfig.Persistence.MONGO)) {
            relateMyBatisEarly(spec);
            if ((serviced || repositoryOnly) && !hasPk && spec.abstractEntityAbove() == null) {
                sayInheritedKeyNotServed(spec, exposed ? "expose" : serviced ? "service" : "repository");
            }
        }

        // What the configured rule sets bring of their own, before the
        // built-in list. The built-ins are what every project gets; these
        // exist only where a selection declared them, so a project that
        // configures nothing reaches this loop zero times and its output
        // is untouched.
        emitContributed(spec, model);

        // Kotlin covers the entity and, through generateDtos, the DTOs. The
        // service, repository, controller and mapper are not in the kt bundle
        // yet - their rules still write Java signatures - so they are left
        // unwritten rather than emitted in the wrong language.
        if (typescript) {
            // The client for what the controller exposes. Only an entity the
            // DSL exposed has endpoints to call - and only where the server
            // writes its controller: a domain with no namespace.control has none.
            if (exposed && hasPk && model.getNamespace("control") != null) {
                emit(spec, "api", target("", String.format("%sApi", name)), "ts-api");
            }
            // The shape of a value object the server's DTOs carry inline.
            if (entity.getMetaInfo().hasMetaAnnotation("embeddable") && SpecFactory.valueObjectsInDto()) {
                // One interface with every value, those it inherits after its own, as its JSON has them.
                java.util.Set<String> own = new java.util.HashSet<String>();
                for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.ownFields()) own.add(f.name());
                for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.allFields()) {
                    if (own.add(f.name())) spec.addField(f.raw());
                }
                emit(spec, "valueObject", target("", name), "jpa-dto-file-ts");
            }
            return;
        }

        // The files written once are written from what the core service is.
        // Written while it failed, they keep a constructor for a service that
        // was never generated, and are the developer's from then on - so they
        // wait for a run in which it succeeds.
        boolean coreOk = true;

        if ((v3 || kotlin) && persistence() == RulesConfig.Persistence.MONGO) {
            generateMongoArtifacts(spec, model, name, exposed, serviced, repositoryOnly, hasPk);
            return;
        }

        if ((v3 || kotlin) && persistence() == RulesConfig.Persistence.MYBATIS) {
            generateMyBatisArtifacts(spec, model, name, exposed, serviced, repositoryOnly, hasPk);
            return;
        }

        if (kotlin) {
            emit(spec, "entity",
                    target(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity", "jpa-entity-annotations", "jpa-entity-file-kt");
            if (repositoryOnly && hasPk) {
                emit(
                        spec,
                        "repository",
                        target(model.getNamespace("repository"), String.format("%sRepository", name)),
                        "jpa-repository",
                        "jpa-repository-file-v3");
            }
            if (serviced && hasPk) {
                emit(spec, "repository",
                        target(model.getNamespace("repository"),
                                String.format("%sRepository", name)),
                        "jpa-repository", "jpa-repository-file-v3");
                coreOk = emitSucceeded(spec, "service",
                        target(model.getNamespace("service"),
                                String.format("%sCoreService", name)),
                        "jpa-service-file");
                if (coreOk) emit(spec, "service_extend",
                        target(model.getNamespace("service"),
                                String.format("%sService", name)),
                        "spring-service-extend");
            }
            if (exposed && hasPk && coreOk && controlPackage(model, spec) != null) {
                emit(spec, "control",
                        target(model.getNamespace("control"),
                                String.format("%sController", name)),
                        "spring-controller");
                contractServed.add(ContractTestSource.key(model, name));
            }
            // The generated test sits in the test tree, in the language it
            // exercises. Only a domain that asks for it in env.yml gets one.
            if (serviced && hasPk && coreOk && spec.testCode()) {
                emit(spec, "service_test",
                        ArtifactTarget.of("kotlin", "src/test/kotlin", "kt",
                                model.getNamespace("service"),
                                String.format("%sServiceTest", name), true),
                        "spring-service-test");
            }
            if (spec.pkCount() > 1) {
                // The class the entity's @IdClass names; Java gets it from
                // emitIdentity, in the Kotlin form here.
                emit(spec, "identity",
                        target(model.getNamespace("entity"),
                                String.format("%sIdentity", name)),
                        "jpa-entity", "jpa-identity-kt");
            }
            return;
        }

        if (v3) {
            emit(
                    spec,
                    "entity",
                    ArtifactTarget.java(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "jpa-entity-file");
            emitIdentity(spec, model);

            if (repositoryOnly && hasPk) {
                emit(
                        spec,
                        "repository",
                        ArtifactTarget.java(model.getNamespace("repository"), String.format("%sRepository", name)),
                        "jpa-repository",
                        "jpa-repository-file-v3");
            }
            if (serviced && hasPk) {
                coreOk = emitSucceeded(
                        spec,
                        "service",
                        ArtifactTarget.java(model.getNamespace("service"), String.format("%sCoreService", name)),
                        "jpa-service-file");
                emit(
                        spec,
                        "repository",
                        ArtifactTarget.java(model.getNamespace("repository"), String.format("%sRepository", name)),
                        "jpa-repository",
                        "jpa-repository-file-v3");
                if (coreOk)
                    emit(
                            spec,
                            "service_extend",
                            ArtifactTarget.java(model.getNamespace("service"), String.format("%sService", name)),
                            "spring-service-extend");
            }
            if (exposed && hasPk && coreOk && controlPackage(model, spec) != null) {
                emit(
                        spec,
                        "control",
                        ArtifactTarget.java(model.getNamespace("control"), String.format("%sController", name)),
                        "spring-controller");
                contractServed.add(ContractTestSource.key(model, name));
            }
            return;
        }
        // 2.x finds the key of a child without one of its own in its parent
        // (Entity.getPkField) - an @extend child, or a @rollup child of its target -
        // and writes such a child a repository and serves it by that key (issue 475).
        generateCompatibleArtifacts(
                spec, entity, model, name, !spec.pkFieldsOrInherited().isEmpty());
    }

    /**
     * A MyBatis domain's entity, service and controller, in Java or Kotlin
     * (issue 411); the mappers and their XML wait for the search DTO's
     * conditions and are written with the domain (emitMyBatisMappers).
     */
    private void generateMyBatisArtifacts(
            EntitySpec spec,
            ECoreModel model,
            String name,
            boolean exposed,
            boolean serviced,
            boolean repositoryOnly,
            boolean hasPk) {
        boolean coreOk = true;
            // What the MyBatis code does not write yet is refused, not written
            // so that it loses data quietly.
            relateMyBatisEarly(spec);
            java.util.List<String> unsupported =
                    io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.unsupported(spec);
            if (!unsupported.isEmpty() && !spec.hasMeta("embeddable") && !spec.isMappedSuperclass()) {
                io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                        "[elcore3] %s.%s: mode: mybatis does not write %s yet - model it otherwise,"
                                + " or keep this domain on JPA", spec.domainClassName(), name,
                        String.join("; ", unsupported)));
                return;
            }
        // A root the domain rules split (OrderBase + Order) is written as its base.
        if (kotlin) {
            emit(
                    spec,
                    "entity",
                    target(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "mybatis-entity-file",
                    "jpa-entity-file-kt");
        } else {
            emit(
                    spec,
                    "entity",
                    ArtifactTarget.java(model.getNamespace("entity"), entityClassName(spec)),
                    "jpa-entity",
                    "mybatis-entity-file");
        }
        if (kotlin && serviced && hasPk && spec.testCode()) {
            // Said, not skipped quietly: Kotlin writes the test for JPA, whose skeleton it is.
            io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(String.format(
                    "[%s] testCode is not written for mode: mybatis - no service test is generated for its"
                            + " entities; test the MyBatis service against a database instead.",
                    model.getInternalDomainName()));
        }
        // @repository: the mapper alone, written with the domain as a member's is.
        if (repositoryOnly && io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.isBoundMember(name)) {
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] @repository gives a member of an aggregate no mapper of its own: %s is read and written"
                                    + " through its root",
                            name, name));
        } else if (repositoryOnly && hasPk) {
            spec.config(io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.SERVICED_CONFIG, "false");
            mybatisMapped.add(spec);
        }
            // A member of a bound aggregate is its root's to write (hasOwnService).
            serviced = serviced && io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.hasOwnService(name);
            exposed = exposed && serviced;
            if (serviced && hasPk) {
            coreOk = emitSucceeded(
                    spec,
                    "service",
                    target(model.getNamespace("service"), String.format("%sCoreService", name)),
                    "mybatis-service-file");
                // The mapper and its XML wait for the search DTO's conditions,
                // which the DTO pass reads: they are written with the domain.
                mybatisMapped.add(spec);
            if (coreOk)
                emit(
                        spec,
                        "service_extend",
                        target(model.getNamespace("service"), String.format("%sService", name)),
                        "spring-service-extend");
            }
        if (exposed && hasPk && coreOk && controlPackage(model, spec) != null) {
            emit(
                    spec,
                    "control",
                    target(model.getNamespace("control"), String.format("%sController", name)),
                    "spring-controller");
            contractServed.add(ContractTestSource.key(model, name));
        }
    }

    /** The code 2.x generates for an entity: the compatibility mode's artifacts. */
    private void generateCompatibleArtifacts(
            EntitySpec spec, Entity entity, ECoreModel model, String name, boolean hasPk) {
        // Compatibility mode: the artifacts whose whole file the rules render.
        // The entity renders through the compat file rules of the configured
        // selection (jpa-entity / jpa-entity-class / jpa-entity-file-compat).
        emit(spec, "entity", ArtifactTarget.java(model.getNamespace("entity"), name));
        emitIdentity(spec, model);

        // Whether 2.x writes the service pair, and with which DTOs: the ones
        // declared @template / @searchable of the entity, whatever they are
        // called (ServiceSrcPublisher.publish).
        String[] dtoPair = compatDtoPair(entity, model);
        if (dtoPair != null) {
            spec.config(COMPAT_SERVICE_DTO, dtoPair[0]);
            spec.config(COMPAT_SERVICE_SRCH_DTO, dtoPair[1]);
        }
        boolean servicePair = dtoPair != null && compatWritesService(entity, model);

        // Every entity with a key has a repository in 2.x: the loader gives
        // each one a repository model whether repository.yml names it or not.
        if (hasPk) {
            emit(spec, "repository",
                    ArtifactTarget.java(model.getNamespace("repository"),
                            String.format("%sRepository", name)),
                    "jpa-repository");
        }
        // The CoreService in its 2.x form ("jpa-service-compat"), not the v3
        // one "jpa-service-file" writes - a different artifact.
        if (servicePair) {
            emit(spec, "service",
                    ArtifactTarget.java(model.getNamespace("service"),
                            String.format("%sCoreService", name)),
                    "jpa-service-compat");
            emit(spec, "service_extend",
                    ArtifactTarget.java(model.getNamespace("service"),
                            String.format("%sService", name)),
                    "spring-service-extend");

            // The service's test: a skeleton the developer takes over.
            // Maven convention puts it under src/test/java, and like the
            // service it is written once and never regenerated. Only a
            // domain that asks for it in env.yml gets one.
            if (spec.testCode()) emit(spec, "service_test",
                    ArtifactTarget.of("java", "src/test/java", "java",
                            model.getNamespace("service"),
                            String.format("%sServiceTest", name), true),
                    "spring-service-test");
        }
        // Not without namespace.control, as 2.x (ControlSrcPublisher): said nowhere, as there.
        if (dtoPair != null && compatWritesController(entity, model) && model.getNamespace("control") != null) {
            emit(spec, "control",
                    ArtifactTarget.java(model.getNamespace("control"),
                            String.format("%sController", name)),
                    "spring-controller");
        }
    }

    /** Where the compatible service rules find the DTOs 2.x chose for the entity. */
    public static final String COMPAT_SERVICE_DTO = "compat.service.dto";
    public static final String COMPAT_SERVICE_SRCH_DTO = "compat.service.srchdto";

    /**
     * The DTO and search DTO 2.x writes an entity's service and controller
     * with, or null when it writes neither (ServiceSrcPublisher.publish,
     * ControlSrcPublisher.publish): not for a @runtime entity or one without
     * a key; only with a DTO declared @template of the entity and one
     * declared @searchable of it, whatever they are called.
     */
    static String[] compatDtoPair(Entity entity, ECoreModel model) {
        io.elasticore.base.model.MetaInfo meta = entity.getMetaInfo();
        if (meta != null && meta.hasMetaAnnotation("runtime")) return null;
        if (entity.getPkField() == null) return null;

        io.elasticore.base.model.core.RelationshipManager relations =
                io.elasticore.base.model.core.RelationshipManager.getInstance(entity.getIdentity().getDomainId());
        String name = entity.getIdentity().getName();
        String dto = firstDto(relations.findByToNameAndType(name,
                io.elasticore.base.model.relation.RelationType.TEMPLATE), model);
        String srch = firstDto(relations.findByToNameAndType(name,
                io.elasticore.base.model.relation.RelationType.SEARCHABLE), model);
        return dto == null || srch == null ? null : new String[]{dto, srch};
    }

    /**
     * Not when @service(false) / @expose(false) says so, or when
     * defaultGeneration.service is false and the entity asked for neither.
     */
    static boolean compatWritesService(Entity entity, ECoreModel model) {
        io.elasticore.base.model.MetaInfo meta = entity.getMetaInfo();
        boolean asked = meta.hasMetaAnnotation("service") || meta.hasMetaAnnotation("expose");
        String isGen = meta.getInfoAnnotationValue("service");
        if (isGen == null) isGen = meta.getInfoAnnotationValue("expose");
        boolean defaultGen = !"false".equals(model.getConfig("defaultGeneration.service", "true"));
        return !("false".equals(isGen) || (!asked && !defaultGen));
    }

    /**
     * Not for a @service entity, which is used from other code rather than
     * over HTTP; not when @api(false) says so, or when defaultGeneration.api
     * is false and the entity did not ask with @api.
     */
    static boolean compatWritesController(Entity entity, ECoreModel model) {
        io.elasticore.base.model.MetaInfo meta = entity.getMetaInfo();
        if (meta.hasMetaAnnotation("service")) return false;
        boolean asked = meta.hasMetaAnnotation("api");
        String isGen = meta.getInfoAnnotationValue("api");
        boolean defaultGen = !"false".equals(model.getConfig("defaultGeneration.api", "true"));
        return !("false".equals(isGen) || (!asked && !defaultGen));
    }

    private static String firstDto(java.util.List<io.elasticore.base.model.relation.ModelRelationship> relations,
                                   ECoreModel model) {
        for (io.elasticore.base.model.relation.ModelRelationship r : relations) {
            String dtoName = r.getFromName();
            io.elasticore.base.model.dto.DataTransfer dto = model.getDataTransferModels() == null
                    ? null
                    : model.getDataTransferModels().findByName(dtoName);
            if (dto != null && !io.elasticore.base.model.dto.TemplateList.leavesOutTheKey(dto)) return dtoName;
        }
        return null;
    }

    /**
     * The class a composite key's @IdClass names. Without it a Java project
     * whose entity declares two @id fields did not compile: the entity named
     * a class nothing wrote.
     */
    private void emitIdentity(EntitySpec spec, ECoreModel model) {
        if (spec.pkCount() <= 1) return;
        emit(spec, "identity",
                ArtifactTarget.java(model.getNamespace("entity"),
                        String.format("%sIdentity", spec.getName())),
                "jpa-identity");
    }

    /**
     * The commands the developer's behavior class overrides, read from the
     * file on disk: a lifecycle command overridden there keeps its parameters
     * in the override, so the rules do not say they are dropped (issue 229).
     */
    private void readBehaviorOverrides(EntitySpec spec, ECoreModel model) {
        if (spec.getName().equals(entityClassName(spec))) return;
        ArtifactTarget out = target(model.getNamespace("entity"), spec.getName());
        File file = new File(rootFor(out) + "/" + out.relativePath());
        if (!file.isFile()) return;
        String source = readLf(file);
        if (source == null) return;
        java.util.Set<String> names = io.elasticore.base.model.pub.rules.BehaviorOverrides.in(source, kotlin);
        spec.config(io.elasticore.base.model.pub.rules.BehaviorOverrides.CONFIG, String.join(",", names));
    }

    /** How far each of the Kotlin entities is opened, by the full name of its class (KotlinOpen.CONFIG). */
    private Map<String, String> closedEntities;

    /** Those that stay as they were for what the developer has written (ClosedEntities), named in one note. */
    private Map<String, String> closedEntities() {
        if (closedEntities != null) return closedEntities;
        Map<String, Entity> entities = new java.util.LinkedHashMap<String, Entity>();
        java.util.IdentityHashMap<Entity, String> names = new java.util.IdentityHashMap<Entity, String>();
        final Map<String, ECoreModel> models = new java.util.HashMap<String, ECoreModel>();
        for (ECoreModel m : placeOf.keySet()) {
            if (m.getEntityModels() == null
                    || RulesConfig.persistenceOfMode(m.getConfig("mode", "jpa")) != RulesConfig.Persistence.JPA)
                continue;
            for (int i = 0; i < m.getEntityModels().getItems().size(); i++) {
                Entity e = m.getEntityModels().getItems().get(i);
                if (e.getMetaInfo().hasMetaAnnotation("embeddable")) continue;
                String name = fullName(e, m);
                entities.put(name, e);
                models.put(name, m);
                names.put(e, name);
            }
        }
        Map<String, String> parents = new java.util.HashMap<String, String>();
        java.util.Set<String> belowTheirs = new java.util.HashSet<String>();
        for (Map.Entry<String, Entity> en : entities.entrySet()) {
            String parent = SpecFactory.parentOf(en.getValue(), models.get(en.getKey()));
            if (parent == null) continue;
            if (parent.indexOf('.') > 0) belowTheirs.add(en.getKey());
            else parents.put(en.getKey(), names.get(entityNamed(parent, en.getValue())));
        }
        ClosedEntities.Files files = new ClosedEntities.Files() {
            @Override
            public String onDisk(String entity, String type) {
                File file = along().onDisk(entityFile(type, models.get(entity)));
                return file.isFile() ? readLf(file) : null;
            }

            @Override
            public String written(String entity, String type) {
                String key = cacheKey(canonical(entityFile(type, models.get(entity))));
                return cache == null || key == null ? null : cache.get(key);
            }

            @Override
            public boolean untouched(String entity, String type) {
                HashUtils.Response st = readStatus(along().onDisk(entityFile(type, models.get(entity))));
                return st != null && st.getStatus() == HashUtils.NO_MODIFIED;
            }
        };
        java.util.Set<String> asked = new java.util.TreeSet<String>(
                cache == null ? java.util.Collections.<String>emptySet() : cache.closed());
        ClosedEntities closed = new ClosedEntities(
                entities, parents, belowTheirs, extendedByHand(models), openedByBuild(), asked, files);
        if (cache != null) cache.closed(asked);
        for (String said : closed.notes(cache != null)) notes.add("[elcore3] " + said);
        closedEntities = closed.config();
        return closedEntities;
    }

    private static String fullName(Entity e, ECoreModel model) {
        return model.getNamespace("entity") + "." + e.getIdentity().getName();
    }

    /** The entity a name stands for in the domain of this one; null where it is no entity's. */
    private static Entity entityNamed(String name, Entity from) {
        io.elasticore.base.model.DataModelComponent found =
                io.elasticore.base.model.core.BaseECoreModelContext.findFrom(
                        from.getIdentity().getDomainId(), name);
        return found instanceof Entity ? (Entity) found : null;
    }

    private File entityFile(String type, ECoreModel model) {
        ArtifactTarget out = target(model.getNamespace("entity"), type);
        return new File(rootOf(out, model) + "/" + out.relativePath());
    }

    /** The entities that a class of the project's own extends, one that no model names. */
    private java.util.Set<String> extendedByHand(Map<String, ECoreModel> models) {
        // The entity's class and its generated half, by their full names.
        Map<String, String> entityOf = new java.util.HashMap<String, String>();
        java.util.Set<File> its = new java.util.HashSet<File>();
        for (Map.Entry<String, ECoreModel> en : models.entrySet()) {
            for (String full : new String[] {en.getKey(), en.getKey() + "Base"}) {
                entityOf.put(full, en.getKey());
                its.add(canonical(entityFile(full.substring(full.lastIndexOf('.') + 1), en.getValue())));
            }
        }
        java.util.Set<String> out = new java.util.TreeSet<String>();
        for (Map.Entry<File, String> en : projectSources().entrySet()) {
            String path = en.getKey().getPath().replace('\\', '/');
            if (its.contains(en.getKey()) || !path.contains("/src/main/")) continue;
            for (String full : KotlinOwnCode.extendedIn(en.getValue(), path.endsWith(".kt"), entityOf.keySet()))
                out.add(entityOf.get(full));
        }
        return out;
    }

    /** The annotations whose classes the build opens (the all-open plugin), by their simple names; null where it does not say. */
    private static java.util.Set<String> openedByBuild() {
        String said = System.getProperty(BuildSettings.KOTLIN_ALL_OPEN);
        if (said == null) return null;
        java.util.Set<String> out = new java.util.HashSet<String>();
        for (String name : said.split(",", -1)) {
            if (!name.trim().isEmpty() && !name.trim().equals(BuildSettings.KOTLIN_NONE_OPEN))
                out.add(name.trim().substring(name.trim().lastIndexOf('.') + 1));
        }
        return out;
    }

    /** The module folder a file of the model's domain is in, whichever domain is written now. */
    private String rootOf(ArtifactTarget out, ECoreModel model) {
        String[] place = placeOf.get(model);
        return place == null || moduleNamed(out) != null ? rootFor(out) : place[1];
    }

    /**
     * The class an entity's regenerated file is written as: its own name, or
     * its base when ddd-behavior splits it and the concrete class - the one
     * with the entity's name - is the developer's (DddBehaviorRules).
     */
    private String entityClassName(EntitySpec spec) {
        for (String name : contributingRules()) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                if (!(rs instanceof io.elasticore.base.model.pub.rules.EntityClassNamer)) continue;
                String named = ((io.elasticore.base.model.pub.rules.EntityClassNamer) rs).entityClassName(spec);
                if (named != null) return named;
            }
        }
        return spec.getName();
    }

    /** Whether a rule set of this kind is in the current domain's selection. */
    private boolean selects(Class<?> kind) {
        for (String name : contributingRules()) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs : RuleCatalog.standard().rulesOf(name)) {
                if (kind.isInstance(rs)) return true;
            }
        }
        return false;
    }

    /** Whether the model declares a DTO of the given name. */
    private static boolean hasDataTransfer(ECoreModel model, String name) {
        if (model.getDataTransferModels() == null) return false;
        return model.getDataTransferModels().getItems().findByName(name) != null;
    }

    /**
     * Renders one artifact and writes it when the file may be touched.
     * The template is resolved from the target name, so no template path
     * appears at the call site.
     */
    /** @return whether the artifact was written. */
    /**
     * The artifacts the configured rule sets declare beyond the built-in
     * list.
     *
     * The runner never learns their names: it asks each configured set what
     * it adds for this entity and emits the answers. Conditions live in the
     * set's own code - an empty answer is the artifact not applying - and
     * the rules that write the content are the set's own, found through the
     * same engine as everything else, so a contributed artifact is declined,
     * styled and ownership-checked exactly like a built-in one.
     */
    /**
     * The artifacts the configured rule sets declare for the domain itself.
     *
     * The same walk as the entity form, over the other interface. Neither
     * mentions a rule set: the runner asks what is configured and emits the
     * answers, so a new kind of domain-level file lives entirely inside the
     * set that wants it.
     */
    private void emitContributedDomain(io.elasticore.base.model.pub.rules.DomainSpec domain,
                                       ECoreModel model) {
        // A rule set selected twice - in a bundle and by name - declares its files once.
        java.util.Set<Class<?>> asked = new java.util.HashSet<Class<?>>();
        for (String name : contributingRules()) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs
                    : RuleCatalog.standard().rulesOf(name)) {
                if (!(rs instanceof io.elasticore.base.model.pub.rules.DomainArtifactContributor)) {
                    continue;
                }
                if (!asked.add(rs.getClass())) continue;

                for (io.elasticore.base.model.pub.rules.ContributedArtifact a
                        : ((io.elasticore.base.model.pub.rules.DomainArtifactContributor) rs)
                                .artifactsFor(domain)) {
                    emitDomain(domain, a.target(),
                            target(namespaceFor(a, model), a.className()),
                            name);
                    // The handler says its messages through the domain's bundle.
                    if ("apiErrors".equals(a.target())) {
                        writeMessages(domain.getName(), target(namespaceFor(a, model), a.className()));
                        writeLabels(domain.getName(), target(namespaceFor(a, model), a.className()), model);
                    }
                }
            }
        }
    }

    /** Where a contributed artifact goes: its own namespace, or its fallback. */
    private String namespaceFor(io.elasticore.base.model.pub.rules.ContributedArtifact a,
                                ECoreModel model) {
        String pkg = model.getNamespace(a.namespaceKey());
        if (pkg == null && a.fallbackNamespaceKey() != null) {
            pkg = model.getNamespace(a.fallbackNamespaceKey());
        }
        return pkg;
    }

    private void emitContributed(EntitySpec spec, ECoreModel model) {
        java.util.List<String> names = contributingRules();
        java.util.Set<Class<?>> asked = new java.util.HashSet<Class<?>>();

        for (String name : names) {
            for (io.elasticore.base.model.pub.rules.CodeRules rs
                    : RuleCatalog.standard().rulesOf(name)) {
                if (!(rs instanceof io.elasticore.base.model.pub.rules.ArtifactContributor)) continue;
                if (!asked.add(rs.getClass())) continue;

                for (io.elasticore.base.model.pub.rules.ContributedArtifact a
                        : ((io.elasticore.base.model.pub.rules.ArtifactContributor) rs).artifactsFor(spec)) {
                    contributedPackage = true;
                    try {
                        emit(spec, a.target(), target(namespaceFor(a, model), a.className()));
                    } finally {
                        contributedPackage = false;
                    }
                }
            }
        }
    }

    /** The test-tree twin of {@link #target}, for a contributed test artifact. */
    private ArtifactTarget testTarget(String packageName, String className) {
        return kotlin
                ? ArtifactTarget.of("kotlin", "src/test/kotlin", "kt", packageName, className, true)
                : ArtifactTarget.of("java", "src/test/java", "java", packageName, className, true);
    }

    /** Whether an artifact did not fail - written, unchanged, owned or declined by a rule. */
    private boolean emitSucceeded(EntitySpec spec, String target,
                                  ArtifactTarget out, String... ruleSets) {
        int before = failed;
        emit(spec, target, out, ruleSets);
        return failed == before;
    }

    /** Whether the artifact being emitted is a contributed one, whose rules are handed its package. */
    private boolean contributedPackage;

    private boolean emit(EntitySpec spec, String target,
                      ArtifactTarget out, String... ruleSets) {
        String label = String.format("    %-12s %s", target, out.relativePath());
        if ("srchdto".equals(target)) searchDtoFiles.add(out.fileName());
        try {
            // Rule sets required by this artifact are added on top of the
            // configured selection so a project-level choice cannot silently
            // disable the artifact being generated.
            SourceCode code = engine(ruleSets)
                    .artifactName(out.fileName())
                    .packageName(contributedPackage ? out.packageName() : null)
                    .run(spec, target);
            if (!code.isMake()) {
                skipped++;
                System.out.println(label + "  SKIP(dontMake)");
                return false;
            }
            String text = code.render();
            if (REPOSITORIES.contains(target) && (v3 || kotlin) && !typescript) repositoryWritten(spec);
            dslLines = spec.writtenClassLines();
            write(label, out, text);
            if ("behavior".equals(target) && (v3 || kotlin)) warnIfClassLinesMissing(spec, out);
            dslLines = java.util.Collections.emptyList();
            recordSchemaInfo(spec, target, out, code, text);
            refuseWithoutKey(spec, target, out, code);
            if (!code.declaredFields().isEmpty()) wrote(out, spec.getName(), text, code.declaredFields());
            // POST /export, PUT /batch and POST /delete where the controller has them: a rule set may leave them out
            // (excludeMethod), and a controller the merge keeps as the developer's is read as it is on disk.
            if ("control".equals(target) && currentModel != null) {
                String kept = readText(new File(rootFor(out) + "/" + out.relativePath()));
                String controller = kept != null ? kept : text;
                String key = ContractTestSource.key(currentModel, spec.getName());
                if (controller.contains("@PostMapping(\"/"
                        + io.elasticore.base.model.pub.rules.base.ControllerBaseRules.EXPORT + "\")")) {
                    contractExported.add(key);
                }
                if (controller.contains("@PutMapping(\"/batch\")")) contractBatchUpdated.add(key);
                if (controller.contains("@PostMapping(\"/delete\")")) contractBatchDeleted.add(key);
            }
            return true;
        } catch (RuntimeException e) {
            failed(label, out, e);
            return false;
        }
    }

    /** The targets of the three stores' repositories. */
    private static final java.util.Set<String> REPOSITORIES = new java.util.HashSet<String>(java.util.Arrays.asList(
            "repository",
            io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.TARGET,
            io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.REPOSITORY));

    /**
     * What an entity cannot have a repository with. Asked where one is written: a member under ddd or hexagonal gets none,
     * whatever the DSL says of it.
     */
    private void repositoryWritten(EntitySpec spec) {
        if (persistence() != RulesConfig.Persistence.MONGO) LanguageWords.queriesOf(spec, kotlin);
        LanguageWords.repositoryOf(
                spec, persistence(), shapes(io.elasticore.base.model.pub.rules.ReferencesById.class), kotlin);
        // A key of several fields the other two stores refuse themselves.
        if (persistence() != RulesConfig.Persistence.JPA && spec.servedKey().size() != 1) return;
        String word = spec.hasMeta("expose") ? "expose" : spec.hasMeta("service") ? "service" : "repository";
        String problem = io.elasticore.base.model.pub.rules.base.EntityChecks.relationInServedKey(spec, word);
        if (problem != null) io.elasticore.base.model.pub.rules.ModelCheck.fail(problem);
    }

    /**
     * Records an artifact that could not be generated, and keeps going.
     *
     * Not thrown: one broken rule set should not hide what the others would
     * have said, and a run that stops at the first failure has to be run
     * again to learn the second. The run ends non-zero instead, so a build
     * that asked for these files does not proceed as though it got them.
     */
    private void failed(String label, ArtifactTarget out, Exception e) {
        failed++;
        notes.add(out.relativePath() + ": " + e);
        System.out.println(label + "  ERROR " + e.getMessage());
    }

    /**
     * A user-owned file the generator no longer writes can still have to
     * agree with one it does.
     *
     * The extension service is generate-once and calls its core service's
     * constructor; when a rule changes what the core service is given - the
     * hexagonal bundle handing it ports instead of the repository helper - the
     * owned file keeps the old call and the build fails far from the cause.
     * So the call the generator would write now is compared with the one the
     * file has, and a difference is said here, with the line to write.
     */
    /**
     * An entity class the developer owns - the concrete half of a split
     * entity - carries the table annotations, so a DSL change to the table
     * name, schema or indexes is not applied to it. It is said instead, with
     * the lines the generator would write now.
     */
    /**
     * A file the developer owns that the generator would now write as the
     * subclass of a regenerated base - a behaviour class written before the
     * entity was split - does not extend that base. Kept, it stops following
     * the DSL: a change reaches only the base nobody extends, and nothing
     * fails. So it is said, with what to do.
     */
    private void warnIfBaseNotExtended(ArtifactTarget out, File file, String wouldWrite) {
        String base = out.fileName() + "Base";
        if (!extendsBase(wouldWrite, out.fileName(), kotlin)) return;
        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return;
        }
        if (extendsBase(existing, out.fileName(), kotlin)) return;
        String message = String.format(
                "[elcore3] %s does not extend %s, which is regenerated from the DSL - so a change"
                        + " to the DSL does not reach it. Make it extend %s (Kotlin: ': %s()'), or delete the file to"
                        + " have it generated anew.",
                out.relativePath(), base, base, base);
        io.elasticore.base.util.ConsoleLog.printWarn(message);
        notes.add(message);
    }

    /** Whether the class in the file extends its generated base; in a file that is not understood, whether it seems to. */
    static boolean extendsBase(String source, String cls, boolean kotlin) {
        ClassHead head = ClassHead.of(source, cls, kotlin);
        if (head != null) return head.isBelow(cls + "Base");
        return source.contains("extends " + cls + "Base") || source.contains(": " + cls + "Base(");
    }

    private void warnIfClassAnnotationsDrifted(ArtifactTarget out, File file, String wouldWrite) {
        String cls = out.fileName();
        // With mapping: xml the class says nothing of its table, so an owned
        // class that still does is brought in line - to no annotations.
        if (!wouldWrite.contains("@Entity") && !(xmlMapping() && inDomainModel(out))) return;
        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return;
        }
        // @behavior taken away: the generator now writes the whole entity
        // here, but the file is the developer's split half and is kept - so
        // the entity's fields stop following the DSL until they decide.
        String base = cls + "Base";
        if (extendsBase(existing, cls, kotlin) && !extendsBase(wouldWrite, cls, kotlin)) {
            String message = String.format("[elcore3] %s extends %s, but the DSL no longer splits the entity"
                    + " (@editable added, @behavior removed, or the rule set changed)."
                    + " The entity is not regenerated while this file is yours: move its methods elsewhere and delete it"
                    + " to generate the whole entity here again, or undo the DSL change.", out.relativePath(), base);
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            return;
        }
        ClassHead now = ClassHead.of(wouldWrite, cls, kotlin);
        ClassHead yours = ClassHead.of(existing, cls, kotlin);
        if (yours == null) {
            String message = String.format(
                    "[elcore3] %s: no class %s is read in this file, so its annotations are not"
                            + " compared with the DSL, which now says:%n    %s",
                    out.relativePath(), cls, String.join(System.lineSeparator() + "    ", annotationsOf(now)));
            System.out.println(message);
            notes.add(message);
            failIfSoftDeleteMissing(out, existing, wouldWrite);
            return;
        }
        java.util.List<String> would = annotationsOf(now);
        java.util.List<String> have = annotationsOf(yours);
        // Only the table's annotations are kept in line. One a rule set adds
        // besides - a project's own, like a DDD role marker - is said once
        // missing and never written into the developer's file: comparing it
        // too made the file differ on every run, and writing it put a second
        // copy beside one the developer had already added.
        boolean deletes = writesDelete(would);
        java.util.List<String> expected = managedOnly(would, deletes);
        // Compared as written: a name in full (@org.jmolecules.ddd.annotation.Entity)
        // is not the same annotation as another of its simple name (@Entity).
        java.util.Set<String> haveNames = new java.util.HashSet<String>();
        for (String h : have) haveNames.add(annotationToken(h));
        java.util.List<String> notCarried = new java.util.ArrayList<String>();
        for (String w : would) {
            // A line of the DSL is said on its own, by each build (warnIfClassLinesMissing).
            if (!managed(w, deletes) && !haveNames.contains(annotationToken(w)) && !isDslLine(w)) {
                notCarried.add(w);
            }
        }
        if (!notCarried.isEmpty()) {
            String message = String.format("[elcore3] %s: the rules also put these on the class, which this file"
                            + " does not have - it is yours, so add them by hand if they apply:%n    %s",
                    out.relativePath(), String.join(System.lineSeparator() + "    ", notCarried));
            System.out.println(message);
            notes.add(message);
        }
        // Compared as sets: the developer may order them differently, and a
        // reordering is not a difference worth rewriting their file for.
        // Compared as sorted lists rather than sets: a repeated line is a
        // difference - an annotation written twice does not compile.
        java.util.List<String> want = said(now, deletes);
        java.util.List<String> got = said(yours, deletes);
        java.util.Collections.sort(want);
        java.util.Collections.sort(got);
        if (want.equals(got)) return;

        String synced = withClassAnnotations(existing, wouldWrite, cls, expected, kotlin);
        if (synced != null && xmlMapping()) synced = OrmMapping.withoutUnusedPersistenceImports(synced, kotlin);
        // The file keeps the stamp it had. It holds the developer's code, and
        // a stamp taken of it would make the next run read it as the
        // generator's own, untouched output - and write the template over it.
        int eol = existing.indexOf('\n');
        String stamp = existing.startsWith("//ecd:") && eol > 0
                ? existing.substring(0, eol).replace("\r", "") + "\n" : null;
        if (synced != null && stamp != null && writeWithStamp(file, stamp, synced)) {
            String message = String.format("[elcore3] %s: table annotations brought in line with the DSL"
                    + " - the rest of the file, your own annotations included, is as it was", out.relativePath());
            System.out.println(message);
            return;
        }
        String message = String.format("[elcore3] %s: the class annotations differ from what the DSL now says"
                        + " - this file is yours, so update them by hand:%n    %s",
                out.relativePath(), String.join(System.lineSeparator() + "    ", expected));
        System.out.println(message);
        notes.add(message);
        failIfSoftDeleteMissing(out, existing, wouldWrite);
    }

    /**
     * Without the @deleted statement on the class Hibernate maps, a delete removes the row after all - for
     * a JOINED subclass, its own table's row, leaving the root's kept and unreadable. A file of the
     * developer's that lacks it is not a note to be missed: the build stops.
     */
    private void failIfSoftDeleteMissing(ArtifactTarget out, String existing, String wouldWrite) {
        if (existing == null || !wouldWrite.contains("SQLDelete(")) return;
        String cls = out.fileName();
        ClassHead yours = ClassHead.of(existing, cls, kotlin);
        if (yours == null && existing.contains("SQLDelete(")) return;
        for (String h : annotationsOf(yours)) {
            if (h.contains("SQLDelete(")) return;
        }
        for (String w : annotationsOf(ClassHead.of(wouldWrite, cls, kotlin))) {
            if (!w.contains("SQLDelete(") || isDslLine(w)) continue;
            io.elasticore.base.model.pub.rules.ModelCheck.fail(String.format(
                    "[elcore3] %s: the class has no %s, which @deleted needs - a delete would remove the row."
                            + " The file is yours: add the line.",
                    out.relativePath(), w));
            return;
        }
    }

    /**
     * The persistence annotations the generator states for an entity class.
     * Anything else above the class is the developer's and is kept.
     */
    private static final java.util.Set<String> MANAGED_CLASS_ANNOTATIONS = new java.util.HashSet<String>(
            java.util.Arrays.asList("Entity", "Table", "DynamicUpdate", "DynamicInsert", "Immutable",
                    "Audited", "Inheritance", "DiscriminatorColumn", "DiscriminatorValue", "IdClass",
                    "PersistentModel"));

    /**
     * Whether the generator keeps this class annotation in line. @SQLDelete only
     * where it writes one (@deleted): one the developer wrote by hand is theirs.
     */
    private static boolean managed(String line, boolean writesDelete) {
        String name = annotationName(line);
        return MANAGED_CLASS_ANNOTATIONS.contains(name) || (writesDelete && "SQLDelete".equals(name));
    }

    private boolean writesDelete(java.util.List<String> would) {
        for (String w : would) {
            if ("SQLDelete".equals(annotationName(w)) && !isDslLine(w)) return true;
        }
        return false;
    }

    private boolean isDslLine(String line) {
        for (String own : dslLines) if (own.trim().equals(line.trim())) return true;
        return false;
    }

    /** The annotation's name as written, qualified or not: "AggregateRoot", "org.jmolecules.ddd.annotation.Entity". */
    private static String annotationToken(String line) {
        String t = line.trim();
        if (!t.startsWith("@")) return null;
        int end = 1;
        while (end < t.length() && (Character.isJavaIdentifierPart(t.charAt(end)) || t.charAt(end) == '.')) end++;
        return t.substring(1, end);
    }

    private static String annotationName(String line) {
        String t = line.trim();
        if (!t.startsWith("@")) return null;
        int end = 1;
        while (end < t.length() && (Character.isJavaIdentifierPart(t.charAt(end)) || t.charAt(end) == '.')) end++;
        String name = t.substring(1, end);
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private static java.util.List<String> managedOnly(java.util.List<String> lines, boolean writesDelete) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (String l : lines) {
            if (managed(l, writesDelete)) out.add(l);
        }
        return out;
    }

    /**
     * The owned file with the managed class annotations replaced by the ones
     * the DSL now states, the developer's own kept after them, and any import
     * the new ones need added. Null when the class cannot be read safely -
     * and a warning is given instead.
     */
    static String withClassAnnotations(
            String existing, String wouldWrite, String cls, java.util.List<String> expected, boolean kotlin) {
        String source = existing.replace("\r\n", "\n");
        // The ecd line is the writer's to put back, not the content's.
        if (source.startsWith("//ecd:")) source = source.substring(source.indexOf('\n') + 1);
        ClassHead head = ClassHead.of(source, cls, kotlin);
        if (head == null) return null;
        StringBuilder text = new StringBuilder(source);
        for (int i = head.annotations.size() - 1; i >= 0; i--) {
            ClassHead.Annotation a = head.annotations.get(i);
            // One of a DSL line is not among the expected, and would be taken off and not written again.
            if (!managed(a.text, String.join("\n", expected).contains("@SQLDelete("))) continue;
            if (a.grouped) return null;
            int from = a.at;
            int to = a.to;
            while (to < text.length() && " \t".indexOf(text.charAt(to)) >= 0) to++;
            if (to < text.length() && text.charAt(to) == '\n') {
                // The rest of its line, or the line whole.
                while (from > 0 && " \t".indexOf(text.charAt(from - 1)) >= 0) from--;
                if (from == 0 || text.charAt(from - 1) == '\n') to++;
            }
            text.delete(from, to);
        }
        StringBuilder above = new StringBuilder();
        for (String a : expected) above.append(a).append('\n');
        text.insert(source.lastIndexOf('\n', head.at) + 1, above);
        return withImports(text.toString(), wouldWrite, expected);
    }

    /** The file with the imports of the generated one that the annotations written into it name and it does not have. */
    private static String withImports(String source, String wouldWrite, java.util.List<String> expected) {
        String[] lines = source.split("\n", -1);
        java.util.Set<String> have = new java.util.HashSet<String>();
        int first = -1;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].trim().startsWith("import ")) continue;
            have.add(lines[i].trim());
            if (first < 0) first = i;
        }
        StringBuilder missing = new StringBuilder();
        for (String l : wouldWrite.split("\\r?\\n")) {
            if (!l.trim().startsWith("import ") || have.contains(l.trim())) continue;
            // Only what the annotations written here name: the file would
            // otherwise gain imports for things it does not use.
            String imported = l.trim().replaceAll(";$", "");
            String simple = imported.substring(imported.lastIndexOf('.') + 1);
            boolean used = false;
            for (String e : expected) {
                if (e.contains("@" + simple) || e.contains(simple + "(") || e.contains(simple + ".")) used = true;
            }
            if (used) missing.append(l.trim()).append('\n');
        }
        // New imports join the existing ones - before the first - or, where
        // there are none, follow the package line.
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i == first) out.append(missing);
            out.append(lines[i]);
            if (i < lines.length - 1) out.append('\n');
            if (first < 0 && missing.length() > 0 && lines[i].trim().startsWith("package ")) {
                out.append('\n').append(missing);
                missing.setLength(0);
            }
        }
        return out.toString();
    }

    /** The annotations of a class as they are written; none of one that was not read. */
    private static java.util.List<String> annotationsOf(ClassHead head) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (head != null) for (ClassHead.Annotation a : head.annotations) out.add(a.text);
        return out;
    }

    /** What those of them say that the generator keeps in line, however they are written. */
    private static java.util.List<String> said(ClassHead head, boolean writesDelete) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (head == null) return out;
        for (ClassHead.Annotation a : head.annotations) if (managed(a.text, writesDelete)) out.add(a.says);
        return out;
    }

    /**
     * A controller of the developer's that the DSL has since given more to
     * serve - a lifecycle command, the sign-in of @signin. The file is left
     * alone, so the endpoint would not exist while the TypeScript client
     * (always regenerated) calls it. Said as a DSL warning, naming each one.
     *
     * Not in the 2.x-compatible mode: it regenerates no generate-once file and
     * has no TypeScript client, so nothing there is new or called.
     */
    private void warnIfEndpointsMissing(ArtifactTarget out, File file, String wouldWrite) {
        if (!(v3 || kotlin)) return;
        if (out.fileName() == null || !out.fileName().endsWith("Controller")) return;
        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }
        java.util.List<String> missing = missingEndpoints(existing, wouldWrite, out.fileName());
        if (missing.isEmpty()) return;
        io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", out.relativePath() + " is yours and does not serve "
                + String.join(", ", missing) + ", which the DSL gives it - add them as the generator would write"
                + " them (delete the file and build to see that), or the TypeScript client calls endpoints that do not exist");
    }

    /**
     * A controller of the developer's, kept because the DSL's changes to it
     * do not merge, that still serves endpoints the DSL has since taken away -
     * {@code @expose(methods)}, {@code @readonly}, {@code @restExclude}. The TypeScript client, which
     * is regenerated, no longer calls them, and nothing says the API is wider
     * than the model. Only what the generator wrote last and writes no more is
     * named: an endpoint the developer added was never in what it wrote.
     */
    private void warnIfEndpointsDropped(ArtifactTarget out, String disk, String base, String generated) {
        if (!(v3 || kotlin)) return;
        if (out.fileName() == null || !out.fileName().endsWith("Controller")) return;
        java.util.List<String> dropped = droppedEndpoints(disk, base, generated, out.fileName());
        if (dropped.isEmpty()) return;
        io.elasticore.base.util.ConsoleLog.storeLog(
                "DSL_WARN",
                out.relativePath() + " is yours and still serves "
                        + String.join(", ", dropped)
                        + ", which the DSL no longer generates (for example @expose(methods)"
                        + " or @readonly took them away) - remove them by hand, or give them back in the DSL");
    }

    /** What the generator wrote last and no longer writes, that the developer's file still maps, as written. */
    static java.util.List<String> droppedEndpoints(String disk, String base, String generated, String className) {
        Endpoints was = Endpoints.of(base, className);
        Endpoints now = Endpoints.of(generated, className);
        Endpoints have = Endpoints.of(disk, className);
        java.util.List<String> dropped = new java.util.ArrayList<String>();
        for (java.util.Map.Entry<String, String> en : was.mapped.entrySet()) {
            if (!now.serves(en.getKey()) && have.serves(en.getKey())) dropped.add(en.getValue());
        }
        return dropped;
    }

    /**
     * A controller of the developer's that still signs in where the DSL no
     * longer would: @signin moved to another entity or refused, or a role no
     * longer one only the administrator writes. The file is left alone, so
     * its sign-in keeps starting sessions every generated check trusts - and
     * the build's own @signin warning would read as if nothing signed in.
     */
    private void warnIfSignInLeft(ArtifactTarget out, File file, String wouldWrite) {
        if (out.fileName() == null || !out.fileName().endsWith("Controller")) return;
        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }
        if (!existing.contains("SessionCurrentUser")) return;
        Endpoints have = Endpoints.of(existing, out.fileName());
        Endpoints given = Endpoints.of(wouldWrite, out.fileName());
        java.util.List<String> left = new java.util.ArrayList<String>();
        for (String endpoint : new String[]{"POST /signin", "GET /me"}) {
            if (have.serves(endpoint) && !given.serves(endpoint)) left.add(endpoint);
        }
        if (!left.isEmpty()) {
            io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", out.relativePath() + " is yours and still serves "
                    + String.join(", ", left) + ", which the DSL does not generate now (the entity no longer says @signin,"
                    + " or a @signin warning says why): the sessions it starts are trusted by every generated access"
                    + " check. Remove them, or give the entity what @signin needs.");
        } else if (passesRole(existing) && !passesRole(wouldWrite)) {
            io.elasticore.base.util.ConsoleLog.storeLog("DSL_WARN", out.relativePath() + " is yours and still puts a role in"
                    + " the session (SessionCurrentUser.signIn(request, id, role)), which the DSL does not do now: the role"
                    + " is not a field only the administrator writes (@access(admin)), so a member who sets their own"
                    + " role signs in as the administrator. Drop the role argument, or mark the field @access(admin).");
        }
    }

    /** Whether a SessionCurrentUser.signIn call of the source passes a role - a third argument. */
    static boolean passesRole(String source) {
        String call = "SessionCurrentUser.signIn(";
        for (int at = source.indexOf(call); at >= 0; at = source.indexOf(call, at + 1)) {
            int depth = 0;
            int args = 1;
            char quote = 0;
            for (int i = at + call.length(); i < source.length(); i++) {
                char ch = source.charAt(i);
                if (quote != 0) {
                    if (ch == '\\') i++;
                    else if (ch == quote) quote = 0;
                } else if (ch == '"' || ch == '\'') {
                    quote = ch;
                } else if (ch == '(' || ch == '[' || ch == '{') {
                    depth++;
                } else if (ch == ')' || ch == ']' || ch == '}') {
                    if (depth == 0) break;
                    depth--;
                } else if (ch == ',' && depth == 0) {
                    args++;
                }
            }
            if (args >= 3) return true;
        }
        return false;
    }

    /**
     * What the DSL would have the controller serve and the developer's file
     * does not, as "VERB /path" in the generator's own spelling. A mapping of
     * theirs the reader cannot follow (a constant, a concatenation) answers
     * for its method - better unsaid than said wrongly.
     */
    static java.util.List<String> missingEndpoints(String existing, String wouldWrite, String className) {
        Endpoints have = Endpoints.of(existing, className);
        java.util.List<String> missing = new java.util.ArrayList<String>();
        Endpoints given = Endpoints.of(wouldWrite, className);
        for (java.util.Map.Entry<String, String> en : given.mapped.entrySet()) {
            if (!have.mayServe(en.getKey())) missing.add(en.getValue());
        }
        return missing;
    }

    private static final java.util.regex.Pattern MAPPING = java.util.regex.Pattern.compile(
            "@(?:org\\.springframework\\.web\\.bind\\.annotation\\.)?(Get|Post|Put|Delete|Patch|Request)Mapping\\b");
    private static final java.util.regex.Pattern STRING_LITERAL = java.util.regex.Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final java.util.regex.Pattern REQUEST_METHOD = java.util.regex.Pattern.compile(
            "\\b(GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS|TRACE)\\b");

    /**
     * The endpoints a controller source maps, read from its method-level
     * mapping annotations: @GetMapping("/x"), path = "/x", value = ["/x"]
     * (Kotlin), {"/x", "/y"}, a bare @PostMapping, and @RequestMapping with
     * or without method = RequestMethod.X. A path is compared with each
     * {placeholder} as {} - /{id} serves what the generator calls
     * /{customerId} - and without a trailing slash. Comments are not read.
     */
    static final class Endpoints {
        /** "VERB /path" normalised -> as written; VERB "*" for a @RequestMapping that takes any method. */
        final java.util.Map<String, String> mapped = new java.util.LinkedHashMap<String, String>();
        /** Methods ("*" for any) of a mapping that could not be read. */
        final java.util.Set<String> unreadable = new java.util.HashSet<String>();

        static Endpoints of(String source, String className) {
            Endpoints found = new Endpoints();
            String code = withoutComments(source);
            int classAt = -1;
            if (className != null) {
                java.util.regex.Matcher cls = java.util.regex.Pattern.compile(
                        "\\bclass\\s+" + java.util.regex.Pattern.quote(className) + "\\b").matcher(code);
                if (cls.find()) classAt = cls.start();
            }
            java.util.regex.Matcher m = MAPPING.matcher(code);
            while (m.find()) {
                // The class's own @RequestMapping is the base path every endpoint shares.
                if (m.start() < classAt) continue;
                String args = argumentsAfter(code, m.end());
                found.read(m.group(1), args);
            }
            return found;
        }

        private void read(String kind, String args) {
            java.util.List<String> paths = new java.util.ArrayList<String>();
            java.util.List<String> verbs = new java.util.ArrayList<String>();
            boolean pathsRead = true;
            boolean verbsRead = true;
            boolean pathSaid = false;
            boolean methodSaid = false;
            if (args != null) {
                for (String element : topLevel(args, ',')) {
                    String e = element.trim();
                    if (e.isEmpty()) continue;
                    int eq = topLevelEquals(e);
                    String key = eq < 0 ? "value" : e.substring(0, eq).trim();
                    String val = eq < 0 ? e : e.substring(eq + 1).trim();
                    if ("value".equals(key) || "path".equals(key)) {
                        pathSaid = true;
                        java.util.List<String> literals = literalsOnly(val);
                        if (literals == null) pathsRead = false;
                        else paths.addAll(literals);
                    } else if ("method".equals(key) && "Request".equals(kind)) {
                        methodSaid = true;
                        java.util.regex.Matcher rm = REQUEST_METHOD.matcher(val);
                        while (rm.find()) verbs.add(rm.group(1));
                        String rest = val.replaceAll("(?:org\\.springframework\\.web\\.bind\\.annotation\\.)?RequestMethod\\.", "")
                                .replaceAll(REQUEST_METHOD.pattern(), "").replace("arrayOf(", "").replaceAll("[\\s\\[\\]{},()]", "");
                        if (verbs.isEmpty() || !rest.isEmpty()) verbsRead = false;
                    }
                }
            }
            // No path is the class's base path itself; @RequestMapping without a method takes any.
            if (!pathSaid) paths.add("");
            if (!"Request".equals(kind)) verbs.add(kind.toUpperCase(java.util.Locale.ROOT));
            else if (!methodSaid) verbs.add("*");
            if (!verbsRead) {
                unreadable.add("*");
            } else if (!pathsRead) {
                unreadable.addAll(verbs);
            } else {
                for (String verb : verbs) {
                    for (String path : paths) mapped.put(verb + " " + normal(path), verb + " " + (path.isEmpty() ? "(base path)" : path));
                }
            }
        }

        /** Whether the source maps this endpoint, read as written. */
        boolean serves(String endpoint) {
            int space = endpoint.indexOf(' ');
            String path = normal(endpoint.substring(space + 1));
            return mapped.containsKey(endpoint.substring(0, space) + " " + path) || mapped.containsKey("* " + path);
        }

        /** Whether it does, or has a mapping for that method the reader could not follow. */
        boolean mayServe(String normalisedEndpoint) {
            String verb = normalisedEndpoint.substring(0, normalisedEndpoint.indexOf(' '));
            return serves(normalisedEndpoint) || unreadable.contains(verb) || unreadable.contains("*");
        }

        /** {anything} as {}, no trailing slash, a leading one. */
        static String normal(String path) {
            StringBuilder sb = new StringBuilder();
            int depth = 0;
            for (int i = 0; i < path.length(); i++) {
                char ch = path.charAt(i);
                if (ch == '{') {
                    if (depth++ == 0) sb.append("{}");
                } else if (ch == '}') {
                    if (depth > 0) depth--;
                } else if (depth == 0) {
                    sb.append(ch);
                }
            }
            String p = sb.toString().trim();
            while (p.endsWith("/")) p = p.substring(0, p.length() - 1);
            return p.isEmpty() || p.startsWith("/") ? p : "/" + p;
        }

        /** The string literals of a value that is nothing else - "x", {"x", "y"}, ["x"], arrayOf("x"); null otherwise. */
        private static java.util.List<String> literalsOnly(String val) {
            java.util.List<String> literals = new java.util.ArrayList<String>();
            java.util.regex.Matcher lit = STRING_LITERAL.matcher(val);
            StringBuilder rest = new StringBuilder();
            int last = 0;
            while (lit.find()) {
                // A Kotlin template ("$base/x") is not a literal path.
                if (lit.group(1).contains("$")) return null;
                literals.add(lit.group(1));
                rest.append(val, last, lit.start());
                last = lit.end();
            }
            rest.append(val.substring(last));
            String left = rest.toString().replace("arrayOf(", "").replaceAll("[\\s\\[\\]{},()]", "");
            return left.isEmpty() ? literals : null;
        }

        /** The text between the parentheses that follow position at, or null for a bare annotation. */
        private static String argumentsAfter(String code, int at) {
            int i = at;
            while (i < code.length() && Character.isWhitespace(code.charAt(i)) && code.charAt(i) != '\n') i++;
            if (i >= code.length() || code.charAt(i) != '(') return null;
            int depth = 0;
            char quote = 0;
            for (int j = i; j < code.length(); j++) {
                char ch = code.charAt(j);
                if (quote != 0) {
                    if (ch == '\\') j++;
                    else if (ch == quote) quote = 0;
                } else if (ch == '"' || ch == '\'') {
                    quote = ch;
                } else if (ch == '(' || ch == '[' || ch == '{') {
                    depth++;
                } else if (ch == ')' || ch == ']' || ch == '}') {
                    if (--depth == 0) return code.substring(i + 1, j);
                }
            }
            return null;
        }

        /** The parts of s between top-level separators - outside quotes and brackets. */
        private static java.util.List<String> topLevel(String s, char separator) {
            java.util.List<String> parts = new java.util.ArrayList<String>();
            int depth = 0;
            char quote = 0;
            int start = 0;
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                if (quote != 0) {
                    if (ch == '\\') i++;
                    else if (ch == quote) quote = 0;
                } else if (ch == '"' || ch == '\'') {
                    quote = ch;
                } else if (ch == '(' || ch == '[' || ch == '{') {
                    depth++;
                } else if (ch == ')' || ch == ']' || ch == '}') {
                    depth--;
                } else if (ch == separator && depth == 0) {
                    parts.add(s.substring(start, i));
                    start = i + 1;
                }
            }
            parts.add(s.substring(start));
            return parts;
        }

        /** The index of a named argument's '=', or -1 when the element is positional. */
        private static int topLevelEquals(String element) {
            java.util.regex.Matcher named = java.util.regex.Pattern.compile("^(\\w+)\\s*=").matcher(element);
            return named.find() ? named.end() - 1 : -1;
        }

        /** The source without // and block comments, string literals kept. */
        static String withoutComments(String source) {
            StringBuilder sb = new StringBuilder(source.length());
            char quote = 0;
            for (int i = 0; i < source.length(); i++) {
                char ch = source.charAt(i);
                char next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
                if (quote != 0) {
                    sb.append(ch);
                    if (ch == '\\' && next != 0) {
                        sb.append(next);
                        i++;
                    } else if (ch == quote) {
                        quote = 0;
                    }
                } else if (ch == '"' || ch == '\'') {
                    quote = ch;
                    sb.append(ch);
                } else if (ch == '/' && next == '/') {
                    while (i < source.length() && source.charAt(i) != '\n') i++;
                    sb.append('\n');
                } else if (ch == '/' && next == '*') {
                    int end = source.indexOf("*/", i + 2);
                    i = end < 0 ? source.length() : end + 1;
                    sb.append(' ');
                } else {
                    sb.append(ch);
                }
            }
            return sb.toString();
        }
    }

    private void warnIfConstructorDrifted(ArtifactTarget out, File file, String wouldWrite) {
        ClassHead now = ClassHead.of(wouldWrite, out.fileName(), kotlin);
        if (now == null || now.handed.isEmpty()) return;

        String existing;
        try {
            existing = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return;
        }
        ClassHead yours = ClassHead.of(existing, out.fileName(), kotlin);
        // A file that calls no core-service constructor at all is not one this can judge.
        if (yours == null || yours.handed.isEmpty()) return;

        boolean drifted = !yours.handed.containsAll(now.handed);
        if (drifted && untouchedApartFromWiring(existing, wouldWrite, out.fileName(), kotlin)) {
            // Nothing in it is the developer's yet - the first run that wrote
            // it failed or ran in another mode - so the file is simply written
            // again, still generate-once, rather than left for a hand fix.
            if (rewriteOwned(file, wouldWrite)) {
                String msg = out.relativePath() + ": constructor was out of date and the file was never edited"
                        + " - written again with (" + now.handed.get(0) + ")";
                System.out.println("[elcore3] " + msg);
            }
            return;
        }
        for (String args : now.handed) {
            if (yours.handed.contains(args)) continue;
            String msg = out.relativePath() + ": constructor out of date with its core service - "
                    + "the generator now calls it with (" + args + "); update this file by hand "
                    + "(it is yours, so it is not rewritten). See the rule guide, repository ports.";
            notes.add(msg);
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + msg);
        }
    }

    /**
     * Whether an owned file holds nothing of the developer's beyond what the
     * generator would write now, its constructor wiring and imports aside:
     * the code lines outside the constructor are the same.
     */
    static boolean untouchedApartFromWiring(String existing, String wouldWrite, String className, boolean kotlin) {
        String mine = outsideWiring(existing, className, kotlin);
        return mine != null && mine.equals(outsideWiring(wouldWrite, className, kotlin));
    }

    /**
     * The parameters a generated extension's constructor ever takes: the
     * repository helper of the compatible mode, or the ports and the entity
     * manager of the hexagonal one. A constructor naming anything else was
     * given a dependency by the developer and is not the generator's.
     */
    private static final java.util.Set<String> WIRING_PARAMETERS = new java.util.HashSet<String>(
            java.util.Arrays.asList("helper", "repository", "query", "entityManager"));

    /**
     * The file with only the constructor's wiring taken out - what it takes
     * and what it hands to that of the core service - and null when that
     * wiring names anything but the generator's own parameters. Everything
     * else but the imports, comments and what else the class extends
     * included, has to match for the file to count as untouched.
     */
    private static String outsideWiring(String source, String className, boolean kotlin) {
        ClassHead head = ClassHead.of(source, className, kotlin);
        if (head == null || !WIRING_PARAMETERS.containsAll(head.parameters)) return null;
        StringBuilder text = new StringBuilder(source);
        for (int i = head.wiring.size() - 1; i >= 0; i--) {
            int[] place = head.wiring.get(i);
            text.delete(place[0], place[1]);
        }
        StringBuilder out = new StringBuilder();
        for (String line : text.toString().split("\\r?\\n", -1)) {
            String t = line.trim();
            if (t.startsWith("//ecd:") || t.isEmpty() || t.startsWith("import ")) continue;
            out.append(t.replaceAll("\\s+", " ")).append('\n');
        }
        return out.toString();
    }

    /**
     * Whether an owned file is still byte for byte what the generator wrote:
     * the hash on its first line was taken of the content when it was
     * written, and the content still has it. A file without that line, or
     * with custom blocks added, is taken as edited.
     */
    static boolean neverEdited(HashUtils.Response st) {
        if (st == null || st.getEcd() == null || st.getOldEcdLine() == null) return false;
        if (st.hasCustomizedScopeContent()) return false;
        try {
            return HashUtils.checkHashCode(st.getPreSourceContent(), st.getEcd(),
                    HashUtils.getVersion(st.getOldEcdLine()));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Writes content under a given first line (the ecd stamp it already had). */
    private boolean writeWithStamp(File file, String stamp, String content) {
        if (preview != null) {
            preview.wrote(canonical(file), content.replace("\r\n", "\n"));
            return true;
        }
        Writer w = null;
        try {
            w = FileBasedSourceFileAccessFactory.newPlatformLineWriter(file);
            w.write(stamp.endsWith("\n") ? stamp : stamp + "\n");
            w.write(content);
            return true;
        } catch (IOException e) {
            notes.add(file + ": " + e);
            return false;
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignore) { }
            }
        }
    }

    /** Writes an owned file again, keeping it owned (the template carries the marker). */
    private boolean rewriteOwned(File file, String content) {
        // A merged file has no stamp to keep: the cache holds what was written.
        String key = cache != null ? cacheKey(file) : null;
        if (key != null && cache.get(key) != null) {
            String text = content.replace("\r\n", "\n");
            if (!writeLf("  " + key, file, text)) return false;
            cache.put(key, text);
            return true;
        }
        if (preview != null) {
            preview.wrote(canonical(file), content.replace("\r\n", "\n"));
            return true;
        }
        Writer w = null;
        try {
            w = FileBasedSourceFileAccessFactory.newPlatformLineWriter(file);
            w.write(HashUtils.makeEcdCode(content));
            w.write(content);
            return true;
        } catch (IOException e) {
            notes.add(file + ": " + e);
            return false;
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignore) { }
            }
        }
    }

    // ---- mapping: xml ------------------------------------------------------

    /** The JPA mapping moved out of the domain classes, per module root. */
    private final Map<String, OrmMapping> ormByRoot = new java.util.LinkedHashMap<String, OrmMapping>();

    /**
     * A run over some domains only (-Pdomain): the domain model packages of the
     * domains it leaves out, whose classes the module's orm.xml keeps. Null for
     * a whole run.
     */
    private java.util.Set<String> otherDomainPackages;

    /** The entities of those domains, by their full names: a package may be the generated domain's too. */
    private java.util.Set<String> otherDomainTypes = java.util.Collections.emptySet();

    /** Whether the domain being generated keeps its JPA mapping in orm.xml. */
    private boolean xmlMapping() {
        return currentModel != null && !typescript && (v3 || kotlin)
                && "xml".equalsIgnoreCase(currentModel.getConfig("mapping", ""));
    }

    private OrmMapping orm(ArtifactTarget out) {
        String root = rootFor(out);
        OrmMapping m = ormByRoot.get(root);
        if (m == null) {
            m = new OrmMapping();
            ormByRoot.put(root, m);
        }
        return m;
    }

    /** Where the persistence side of the domain goes: the persistence namespace, else the repository's. */
    private String persistencePackage() {
        return io.elasticore.base.model.pub.rules.base.QBaseRules.persistencePackage(currentModel);
    }

    /**
     * Where the query metadata class Q goes. It is written in JPA's terms
     * (Specification, criteria), so with mapping: xml it leaves the domain
     * model for the persistence side.
     */
    private String queryPackage(ECoreModel model) {
        return xmlMapping()
                ? io.elasticore.base.model.pub.rules.base.QBaseRules.queryPackage(model)
                : model.getNamespace("entity");
    }

    /** The Q class, rendered for the entity package, moved to the one it is written to. */
    private String movedQuery(ArtifactTarget out, String content) {
        String entityPkg = currentModel.getNamespace("entity");
        if (!"Q".equals(out.fileName()) || entityPkg == null || entityPkg.equals(out.packageName())) return content;
        String semi = kotlin ? "" : ";";
        String from = "package " + entityPkg + semi;
        int at = content.indexOf(from);
        if (at < 0) return content;
        String imports = "\n\nimport " + entityPkg + ".*" + semi;
        // A package nothing is written into is an error of both compilers.
        boolean enums = currentModel.getEnumModels() != null
                && currentModel.getEnumModels().getItems().size() > 0;
        String enumPkg = enums ? currentModel.getNamespace("enumeration") : null;
        if (enumPkg != null && !enumPkg.equals(entityPkg)) imports += "\nimport " + enumPkg + ".*" + semi;
        return content.substring(0, at) + "package " + out.packageName() + semi + imports
                + content.substring(at + from.length());
    }

    // ---- one Q for the domains that share its package ----------------------------------------

    @SuppressWarnings("ReferenceEquality") // two modules may each have a domain of one name
    private static boolean same(ECoreModel one, ECoreModel other) {
        return one == other;
    }

    /** The types the domains take from each other, and where. */
    private List<ContextMap.Reference> crossing = java.util.Collections.emptyList();

    /** The domains of this run that are not generated yet. */
    private final java.util.Set<ECoreModel> toGenerate =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ECoreModel, Boolean>());

    /**
     * The file of each entity's class, and the domain this run wrote it for last. Two domains that both have a Customer
     * in one package write one file, and that domain's is what is left of it.
     */
    private final Map<String, ECoreModel> classOf = new java.util.HashMap<String, ECoreModel>();

    /** The names of Q this run has said something of two modules about. */
    private final java.util.Set<String> queriesSaid = new java.util.HashSet<String>();

    /** What the generator answers while it is at another domain. */
    private <T> T at(ECoreModel model, java.util.function.Supplier<T> question) {
        ECoreModel savedModel = currentModel;
        Map<String, String> savedModules = packageModuleMap;
        String savedRoot = domainRoot;
        packageModuleMap = model.getNamespaceModuleRedirectMap();
        domainRoot = placeOf.containsKey(model) ? placeOf.get(model)[1] : domainRoot;
        try {
            return io.elasticore.base.model.core.BaseECoreModelContext.workingOn(model, () -> {
                workOn(model);
                return question.get();
            });
        } finally {
            workOn(savedModel);
            packageModuleMap = savedModules;
            domainRoot = savedRoot;
        }
    }

    private String fileOf(ArtifactTarget out) {
        return canonical(new File(rootFor(out) + "/" + out.relativePath())).getPath();
    }

    private String entityFile(ECoreModel model, EntitySpec spec) {
        return at(model, () -> fileOf(target(model.getNamespace("entity"), entityClassName(spec))));
    }

    private String domainOf(ECoreModel model) {
        String key = placeOf.containsKey(model) ? placeOf.get(model)[0] : model.getInternalDomainName();
        return key.substring(key.lastIndexOf('/') + 1);
    }

    /** The entities of a domain as its Q names them; none where it has no Q: over MyBatis, over MongoDB, without a table. */
    private List<EntitySpec> queried(ECoreModel model) {
        return at(model, () -> {
            List<EntitySpec> out = new ArrayList<EntitySpec>();
            if (persistence() != RulesConfig.Persistence.JPA || model.getEntityModels() == null) return out;
            ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
            for (int i = 0; i < entities.size(); i++) {
                EntitySpec spec = entitySpec(entities.get(i), domainOf(model), model, runModels);
                if (!spec.isMappedSuperclass()) out.add(spec);
            }
            return out;
        });
    }

    /**
     * The Q of a domain. Domains of one module whose Q is one file get one text, made of the models of all of them in
     * their order, so it is the same whichever of them this run generates; the last of those writes it, when the class of
     * every entity is there.
     */
    private void emitQuery(io.elasticore.base.model.pub.rules.DomainSpec domain, ECoreModel model, String ruleSet) {
        ArtifactTarget out = target(queryPackage(model), "Q");
        if (!v3 && !kotlin) {
            emitDomain(domain, "Q", out, ruleSet);
            return;
        }
        String label = String.format("    %-12s %s", "Q", out.relativePath());
        String file = fileOf(out);
        List<ECoreModel> sharing = new ArrayList<ECoreModel>();
        java.util.IdentityHashMap<ECoreModel, List<EntitySpec>> entities =
                new java.util.IdentityHashMap<ECoreModel, List<EntitySpec>>();
        List<ECoreModel> elsewhere = new ArrayList<ECoreModel>();
        for (ECoreModel m : runModels) {
            ArtifactTarget its = m == null ? null : at(m, () -> target(queryPackage(m), "Q"));
            if (its == null || !out.relativePath().equals(its.relativePath())) continue;
            List<EntitySpec> specs = queried(m);
            if (specs.isEmpty()) continue;
            boolean here = file.equals(at(m, () -> fileOf(its)));
            (here ? sharing : elsewhere).add(m);
            entities.put(m, specs);
        }
        if (!elsewhere.isEmpty() && !sharing.isEmpty()) {
            sayOneQueryInTwoModules(out, model, entities.get(model), sharing, elsewhere);
        }
        for (ECoreModel m : sharing) {
            if (!toGenerate.contains(m)) continue;
            skipped++;
            System.out.println(label + "  SKIP(written with " + domainOf(m) + ", which shares it)");
            return;
        }
        if (notWrittenTo(out) == null && new File(file).isFile() && leftOut().writesQuery(relative(new File(file)))) {
            leftWhole.add(relative(new File(file)) + " (without what changed in " + domainOf(model) + ")");
            skipped++;
            System.out.println(label + "  SKIP(names entities of a module that is not among this run's)");
            return;
        }
        domain.queryPackage(out.packageName());
        // The last to write it may have no table, only an @abstract entity: the Q is the others'.
        if (sharing.size() > 1 || (sharing.size() == 1 && !same(sharing.get(0), model)))
            domain = shared(out, model, sharing, entities);
        emitDomain(domain, "Q", out, ruleSet);
    }

    private io.elasticore.base.model.pub.rules.DomainSpec shared(
            ArtifactTarget out,
            ECoreModel model,
            List<ECoreModel> sharing,
            java.util.IdentityHashMap<ECoreModel, List<EntitySpec>> entities) {
        Map<String, List<ECoreModel>> having = new java.util.HashMap<String, List<ECoreModel>>();
        for (ECoreModel m : sharing) {
            for (EntitySpec e : entities.get(m)) {
                having.computeIfAbsent(e.getName(), k -> new ArrayList<ECoreModel>())
                        .add(m);
            }
        }
        List<io.elasticore.base.model.pub.rules.DomainSpec> domains =
                new ArrayList<io.elasticore.base.model.pub.rules.DomainSpec>();
        io.elasticore.base.model.pub.rules.DomainSpec own = null;
        for (ECoreModel m : sharing) {
            List<EntitySpec> named = new ArrayList<EntitySpec>();
            for (EntitySpec e : entities.get(m)) {
                List<ECoreModel> of = having.get(e.getName());
                if (of.size() == 1 || same(leftOf(e.getName(), of, entities), m)) named.add(e);
            }
            io.elasticore.base.model.pub.rules.DomainSpec d = SpecFactory.fromDomain(domainOf(m), m, named);
            domains.add(d.queryPackage(out.packageName()));
            if (own == null || same(m, model)) own = d;
        }
        SpecFactory.shareQuery(out.packageName(), domains);
        return own;
    }

    /**
     * Of domains that each have an entity of one name, the one whose class is on disk: the last this run wrote the file
     * for (classOf). Where it generates none of them, the file is of an earlier run, and says it by its fields.
     */
    private ECoreModel leftOf(
            String name, List<ECoreModel> of, java.util.IdentityHashMap<ECoreModel, List<EntitySpec>> entities) {
        ECoreModel left = null;
        ECoreModel read = null;
        for (ECoreModel m : of) {
            for (EntitySpec e : entities.get(m)) {
                if (!e.getName().equals(name)) continue;
                if (same(classOf.get(entityFile(m, e)), m)) left = m;
                String text = at(m, () -> entityOnDisk(m, entityClassName(e)));
                boolean its = text != null;
                for (io.elasticore.base.model.pub.rules.FieldSpec f : e.ownFields()) {
                    its = its
                            && java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(f.name()) + "\\b")
                                    .matcher(text)
                                    .find();
                }
                if (its) read = m;
            }
        }
        return left != null ? left : read != null ? read : of.get(of.size() - 1);
    }

    /**
     * Two modules whose Q has one full name. A domain that takes a type of the other's has both on its class path, where
     * the one hides the other: a DSL warning. Without such a type they may be two applications, and it is a note.
     */
    private void sayOneQueryInTwoModules(
            ArtifactTarget out,
            ECoreModel model,
            List<EntitySpec> specs,
            List<ECoreModel> sharing,
            List<ECoreModel> elsewhere) {
        String name = out.packageName() + ".Q";
        String write = xmlMapping() ? "namespace: persistence:" : "namespace: entity:";
        boolean taken = false;
        for (ECoreModel other : elsewhere) {
            boolean said = false;
            for (ContextMap.Reference r : crossing) {
                boolean from = r.from().equals(domainOf(model)) && r.to().equals(domainOf(other));
                for (ECoreModel m : sharing) {
                    taken |= (r.from().equals(domainOf(m)) && r.to().equals(domainOf(other)))
                            || (r.from().equals(domainOf(other)) && r.to().equals(domainOf(m)));
                }
                if (!from) continue;
                String method = specs == null ? null : navigation(specs, r);
                if (method == null && said) continue;
                said = true;
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce("[" + model.getInternalDomainName() + "] "
                        + r.where() + ": " + r.type() + " is of the domain " + domainOf(other) + " in the module "
                        + moduleNameOf(other) + ", and the Q of both domains is " + name
                        + ": one class name in two modules, where one hides the other. "
                        + (method == null ? "" : "Q is written without " + method + "() of it. ") + "Write " + write
                        + " with a package of its own in the env.yml of one of them");
            }
        }
        if (taken || !queriesSaid.add(name)) return;
        java.util.Set<String> modules = new java.util.LinkedHashSet<String>();
        for (ECoreModel m : runModels) {
            if (sharing.contains(m) || elsewhere.contains(m)) modules.add(moduleNameOf(m) + " (" + domainOf(m) + ")");
        }
        notes.add("[elcore3] " + name + " is written in the modules " + String.join(", ", modules)
                + ": if these modules run as one application, one of them hides the other - write " + write
                + " with a package of its own in the env.yml of one domain");
    }

    /** The method of Q that would go on into the entity: ticket, of Member.ticket; null where there is none. */
    private static String navigation(List<EntitySpec> specs, ContextMap.Reference r) {
        for (EntitySpec e : specs) {
            for (io.elasticore.base.model.pub.rules.FieldSpec f : e.ownFields()) {
                if (!r.where().equals(e.getName() + "." + f.name()) || f.isList()) continue;
                return io.elasticore.base.model.pub.rules.base.QBaseRules.foreignQueryPackage(r.type(), false) == null
                        ? null
                        : f.name();
            }
        }
        return null;
    }

    private String moduleNameOf(ECoreModel model) {
        String root = placeOf.get(model)[1];
        String module = moduleOf(root);
        return module == null || module.isEmpty() ? new File(root).getName() : module.replaceFirst("/$", "");
    }

    /** A class of the domain model package: the entity or the enumeration namespace. */
    private boolean inDomainModel(ArtifactTarget out) {
        String pkg = out.packageName();
        if (pkg == null) return false;
        return pkg.equals(currentModel.getNamespace("entity")) || pkg.equals(currentModel.getNamespace("enumeration"));
    }

    /** The DTOs the domain's run wrote, by class name, for GET /schema/info from the model (issue 373). */
    private final Map<String, io.elasticore.base.model.pub.rules.SchemaCatalog.Dto> schemaDtos =
            new java.util.HashMap<String, io.elasticore.base.model.pub.rules.SchemaCatalog.Dto>();

    /** The domain's controllers that serve GET /schema/info, in the order they were written. */
    private final List<io.elasticore.base.model.pub.rules.SchemaCatalog.Served> schemaServed =
            new ArrayList<io.elasticore.base.model.pub.rules.SchemaCatalog.Served>();

    /** The domain's entities whose controller serves POST /search. */
    private final java.util.Set<String> schemaSearched = new java.util.HashSet<String>();

    /** The search DTOs the domain's run wrote, by class name: what POST /search takes. */
    private final Map<String, io.elasticore.base.model.pub.rules.SchemaSearch.Dto> schemaSearchDtos =
            new java.util.HashMap<String, io.elasticore.base.model.pub.rules.SchemaSearch.Dto>();

    /** What each entity's MyBatis mapper or MongoDB repository applies of its search, by entity name. */
    private final Map<String, io.elasticore.base.model.pub.rules.SchemaSearch.Query> schemaQueries =
            new java.util.HashMap<String, io.elasticore.base.model.pub.rules.SchemaSearch.Query>();

    /** The operations a row's state decides, by entity name, as each entity's rules wrote them. */
    private final Map<String, java.util.Set<String>> schemaStateBound =
            new java.util.HashMap<String, java.util.Set<String>>();

    /** Whether each entity's service checks anything, by entity name, as the service was written. */
    private final Map<String, Boolean> schemaChecked = new java.util.HashMap<String, Boolean>();

    /** The module the domain's controllers are written to: the schema file goes beside them. */
    private String schemaRoot;

    /** The name of that module, where this run was not told about it; null for any other. */
    private String schemaModule;

    /**
     * What GET /schema/info answers from, with config: schemaInfo: model in the 3.0 code: each DTO as it was
     * written (the fields its class declares) and each controller that serves the endpoint. A controller the
     * developer keeps without the runtime's call is said, by its file.
     */
    private void recordSchemaInfo(
            EntitySpec spec,
            String target,
            ArtifactTarget out,
            io.elasticore.base.model.pub.rules.SourceCode code,
            String text) {
        if (currentModel == null
                || !(v3 || kotlin)
                || typescript
                || code.compatible()
                || !io.elasticore.base.model.pub.rules.SchemaCatalog.asked(
                        currentModel.getConfig(io.elasticore.base.model.pub.rules.SchemaCatalog.SETTING))) return;
        if ("dto".equals(target)) {
            List<io.elasticore.base.model.pub.rules.FieldSpec> fields =
                    new ArrayList<io.elasticore.base.model.pub.rules.FieldSpec>();
            for (io.elasticore.base.model.pub.rules.FieldSpec f : spec.ownFields()) {
                io.elasticore.base.model.pub.rules.FieldCode fc = code.field(f);
                if (fc != null && !fc.isRemoved()) fields.add(f);
            }
            schemaDtos.put(
                    out.fileName(),
                    new io.elasticore.base.model.pub.rules.SchemaCatalog.Dto(
                            out.packageName() + "." + out.fileName(), spec, fields));
        } else if ("srchdto".equals(target)) {
            // The properties as the search DTO rule decided them, those still declared; its page and its sort.
            List<io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.SearchProperty> properties =
                    new ArrayList<io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.SearchProperty>();
            for (io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.SearchProperty p :
                    io.elasticore.base.model.pub.rules.base.SearchDtoBaseRules.properties(spec)) {
                io.elasticore.base.model.pub.rules.FieldCode fc = code.field(p.field());
                if (fc != null && !fc.isRemoved()) properties.add(p);
            }
            // Its @searchFlag properties, the ones the rule declared (SearchFlags.of says and leaves out the rest).
            List<io.elasticore.base.model.pub.rules.SchemaSearch.Flag> flags =
                    new ArrayList<io.elasticore.base.model.pub.rules.SchemaSearch.Flag>();
            for (io.elasticore.base.model.pub.rules.base.SearchFlags.Flag flag :
                    io.elasticore.base.model.pub.rules.base.SearchFlags.of(spec)) {
                flags.add(new io.elasticore.base.model.pub.rules.SchemaSearch.Flag(
                        flag.property,
                        io.elasticore.base.model.pub.rules.base.SearchFlags.dottedPath(spec, flag.field),
                        flag.condition));
            }
            schemaSearchDtos.put(
                    out.fileName(),
                    new io.elasticore.base.model.pub.rules.SchemaSearch.Dto(
                            properties,
                            spec.searchPageSize(),
                            io.elasticore.base.model.pub.rules.base.SearchSortList.listed(spec),
                            flags));
        } else if (io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.REPOSITORY.equals(target)
                && !"false"
                        .equals(spec.config(
                                io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.SERVICED_CONFIG))) {
            schemaQueries.put(
                    spec.getName(),
                    new io.elasticore.base.model.pub.rules.SchemaSearch.Query(
                            io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.searched(spec),
                            io.elasticore.base.model.pub.rules.mybatis.MyBatisMapperRules.sortable(spec)));
        } else if (io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.TARGET.equals(target)
                && "true"
                        .equals(spec.config(
                                io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.SERVICED_CONFIG))) {
            schemaQueries.put(
                    spec.getName(),
                    new io.elasticore.base.model.pub.rules.SchemaSearch.Query(
                            io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.searched(spec),
                            io.elasticore.base.model.pub.rules.mongo.MongoRepositoryRules.sortable(spec)));
        } else if ("entity".equals(target)) {
            // What the lifecycle decides: the moves and the delete guard the entity's rules wrote.
            schemaStateBound.put(
                    spec.getName(), io.elasticore.base.model.pub.rules.SchemaActions.stateBound(spec, code));
        } else if ("service".equals(target)) {
            schemaChecked.put(spec.getName(), io.elasticore.base.model.pub.rules.SchemaActions.checked(spec, code));
        } else if ("control".equals(target) && !code.isMethodExcluded("schemaInfo")) {
            java.util.Set<String> stateBound = schemaStateBound.get(spec.getName());
            schemaServed.add(new io.elasticore.base.model.pub.rules.SchemaCatalog.Served(
                    spec,
                    String.format(
                            "%s/%s/%s",
                            code.varValue("apiPath"), code.varValue("domainName"), code.varValue("entityName")),
                    code.varValue("dtoClassName"),
                    code.varValue("searchDTOClassName"),
                    "Page".equals(code.varValue("searchReturnType")),
                    io.elasticore.base.model.pub.rules.SchemaActions.of(
                            spec,
                            io.elasticore.base.model.pub.rules.SchemaActions.served(spec, code),
                            stateBound == null ? java.util.Collections.<String>emptySet() : stateBound,
                            io.elasticore.base.model.pub.rules.SchemaActions.deleteReadsFirst(code),
                            Boolean.TRUE.equals(schemaChecked.get(spec.getName())))));
            if (!code.isMethodExcluded("search")) schemaSearched.add(spec.getName());
            if (schemaRoot == null) {
                schemaRoot = rootFor(out);
                schemaModule = notWrittenTo(out) == null ? null : moduleNamed(out);
            }
            // A preview writes nothing: the file on disk is not yet what this run would leave.
            if (preview != null) return;
            String problem = io.elasticore.base.model.pub.rules.SchemaCatalog.keptControllerProblem(
                    out.relativePath(), text, readText(new File(rootFor(out) + "/" + out.relativePath())));
            if (problem != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(problem);
        }
    }

    /**
     * src/main/resources/elasticore/<domain>-schema.json, with config: schemaInfo: model: what each controller's
     * GET /schema/info answers (SchemaCatalog), beside the controllers. A value the setting does not take, and
     * the setting in a domain of the 2.x code, are said.
     */
    private void writeSchemaInfo(ECoreModel model) {
        try {
            String domain = model.getInternalDomainName();
            String setting = model.getConfig(io.elasticore.base.model.pub.rules.SchemaCatalog.SETTING);
            String problem = io.elasticore.base.model.pub.rules.SchemaCatalog.settingProblem(domain, setting);
            if (problem != null) io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(problem);
            if (!io.elasticore.base.model.pub.rules.SchemaCatalog.asked(setting)) return;
            if (!(v3 || kotlin)) {
                io.elasticore.base.model.pub.rules.SourceCode.dslWarnOnce(
                        io.elasticore.base.model.pub.rules.SchemaCatalog.compatibleProblem(domain));
                return;
            }
            if (schemaServed.isEmpty() || schemaRoot == null || captured != null) return;
            String name = schemaServed.get(0).entity().domainName();
            // A MyBatis or MongoDB search is the query its mapper or repository writes; JPA's is the mapper's toSpec.
            final boolean queried = persistence() != RulesConfig.Persistence.JPA;
            String text = io.elasticore.base.model.pub.rules.SchemaCatalog.json(
                    name, schemaServed, new io.elasticore.base.model.pub.rules.SchemaCatalog.Model() {
                        @Override
                        public io.elasticore.base.model.pub.rules.SchemaCatalog.Dto dto(String className) {
                            return schemaDtos.get(className);
                        }

                        @Override
                        public EntitySpec entity(String entityName) {
                            EntitySpec own = ownModelSpec(entityName);
                            return own != null ? own : foreignSpec(entityName);
                        }

                        @Override
                        public io.elasticore.base.model.pub.rules.EnumSpec enumeration(String enumName) {
                            ECoreModel m = modelOfEnum(enumName);
                            return m == null
                                    ? null
                                    : SpecFactory.fromEnum(
                                            m.getEnumModels().getItems().findByName(enumName), m);
                        }

                        @Override
                        public String enumerationDomain(String enumName) {
                            ECoreModel m = modelOfEnum(enumName);
                            // The domain being written is named as its controllers are; another by its own name.
                            return m == null
                                    ? null
                                    : java.util.Objects.equals(m, currentModel) ? name : m.getInternalDomainName();
                        }

                        @Override
                        public boolean searches(EntitySpec entity) {
                            if (entity.domainName() != null
                                    && entity.domainName().equals(name)) {
                                return schemaSearched.contains(entity.getName());
                            }
                            // Another domain serves it only where it names namespace.control (issue 477).
                            for (ECoreModel m : runModels) {
                                if (entity.domainName() != null
                                        && entity.domainName().equals(m.getInternalDomainName())
                                        && m.getNamespace("control") == null) return false;
                            }
                            return entity.hasMeta("expose")
                                    && !io.elasticore.base.model.pub.rules.base.ControllerBaseRules.exposeOmitted(
                                                    entity)
                                            .contains("search")
                                    && !io.elasticore.base.model.pub.rules.base.ControllerBaseRules.restExcluded(
                                                    entity, true)
                                            .contains("search");
                        }

                        @Override
                        public io.elasticore.base.model.pub.rules.SchemaSearch.Dto searchDto(String className) {
                            return schemaSearchDtos.get(className);
                        }

                        @Override
                        public io.elasticore.base.model.pub.rules.SchemaSearch.Query query(EntitySpec entity) {
                            if (!queried) return null;
                            io.elasticore.base.model.pub.rules.SchemaSearch.Query q =
                                    schemaQueries.get(entity.getName());
                            // No query written for it: it searches by nothing.
                            return q != null
                                    ? q
                                    : new io.elasticore.base.model.pub.rules.SchemaSearch.Query(
                                            java.util.Collections.<String[]>emptyList(),
                                            java.util.Collections.<String>emptyList());
                        }
                    });
            File file = new File(schemaRoot + "/src/main/resources/"
                    + io.elasticore.base.model.pub.rules.SchemaCatalog.resource(name));
            if (schemaModule != null) leaveIn(schemaModule, file);
            else writeResource("schema", file, text);
        } catch (RuntimeException e) {
            // As a failed artifact: said, counted, and the run goes on to say the rest.
            failed++;
            String message = String.format(
                    "src/main/resources/%s: %s",
                    io.elasticore.base.model.pub.rules.SchemaCatalog.resource(model.getInternalDomainName()), e);
            notes.add(message);
            System.out.println("    schema       " + message + "  ERROR");
        } finally {
            schemaDtos.clear();
            schemaServed.clear();
            schemaSearched.clear();
            schemaSearchDtos.clear();
            schemaQueries.clear();
            schemaStateBound.clear();
            schemaChecked.clear();
            schemaRoot = null;
            schemaModule = null;
        }
    }

    /** The model of the run that declares an enumeration, the domain being written first; null when none does. */
    private ECoreModel modelOfEnum(String enumName) {
        List<ECoreModel> models = new ArrayList<ECoreModel>();
        if (currentModel != null) models.add(currentModel);
        models.addAll(runModels);
        for (ECoreModel m : models) {
            if (m == null || m.getEnumModels() == null) continue;
            if (m.getEnumModels().getItems().findByName(enumName) != null) return m;
        }
        return null;
    }

    /**
     * src/main/resources/i18n/<domain>-messages.properties: every message the
     * domain's API can answer with, by code, in its default wording - beside
     * the error handler that reads it (same module). Regenerated with the model;
     * a translation is a file beside it (..._ko.properties), never this one.
     */
    private void writeMessages(String domainName, ArtifactTarget handler) {
        if (typescript || captured != null) return;
        String text = io.elasticore.base.model.pub.rules.ErrorCatalog.properties(domainName,
                io.elasticore.base.model.pub.rules.ErrorCatalog.shared(),
                io.elasticore.base.model.pub.rules.ErrorCatalog.recorded());
        File file = new File(rootFor(handler) + "/src/main/resources/i18n/" + domainName + "-messages.properties");
        if (notWrittenTo(handler) != null) leaveIn(moduleNamed(handler), file);
        else writeResource("messages", file, text);
    }

    /**
     * src/main/resources/i18n/<domain>-labels.properties and one
     * <domain>-labels_<language>.properties for each language a label is
     * written in (@label(en="Unit cost") -- ...): the model's labels as a
     * resource bundle, beside the message bundle; an enumeration's label_en
     * columns count as translations too. Nothing when no label has a
     * translation, so a model without one writes what it always did.
     */
    private void writeLabels(String domainName, ArtifactTarget handler, ECoreModel model) {
        if (typescript || captured != null || model == null) return;
        String labelLanguage = labelLanguage(domainName, model);
        java.util.Set<String> languages =
                io.elasticore.base.model.pub.rules.LabelCatalog.languages(model, labelLanguage);
        if (languages.isEmpty()) return;
        java.util.List<String> all = new java.util.ArrayList<String>();
        all.add(null);
        all.addAll(languages);
        for (String language : all) {
            String text = io.elasticore.base.model.pub.rules.LabelCatalog.properties(
                    domainName,
                    language,
                    io.elasticore.base.model.pub.rules.LabelCatalog.labels(model, language, labelLanguage),
                    io.elasticore.base.model.pub.rules.LabelCatalog.hasConstants(model, language, labelLanguage),
                    labelLanguage);
            File file = new File(rootFor(handler) + "/src/main/resources/i18n/"
                    + io.elasticore.base.model.pub.rules.LabelCatalog.fileName(domainName, language) + ".properties");
            if (notWrittenTo(handler) != null) leaveIn(moduleNamed(handler), file);
            else writeResource("labels", file, text);
        }
    }

    /**
     * env.yml {@code config: labelLanguage: ko}: the language the DSL's "--"
     * labels are written in, as an @label key is read (ko_KR is ko-KR); null
     * when it is not set, or not a language tag - which is said, and ignored.
     */
    private static String labelLanguage(String domainName, ECoreModel model) {
        String value = model.getConfig("labelLanguage");
        if (value == null || value.trim().isEmpty()) return null;
        String tag = value.trim();
        if (!io.elasticore.base.model.core.LabelTranslations.isLanguage(tag)) {
            io.elasticore.base.util.ConsoleLog.storeLog(
                    "DSL_WARN",
                    String.format(
                            "[%s] env.yml config.labelLanguage '%s' is not a language tag (ko, en, pt-BR); it is ignored",
                            domainName, tag));
            return null;
        }
        return io.elasticore.base.model.core.LabelTranslations.normalized(tag);
    }

    /** A generated resource file: merged against the cache base when there is one, else written when it differs. */
    private void writeResource(String what, File file, String text) {
        if (!comesAlong(file, domainDir == null ? null : domainDir.getName(), this::staysThere, true)) return;
        String label = String.format("    %-12s %s", what, relative(file));
        String key = cache != null ? cacheKey(file) : null;
        if (key != null) {
            writeMerged(label, file, key, text, true);
            return;
        }
        if (file.isFile()) {
            try {
                String existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                if (equalsIgnoringLineEndings(existing, text)) {
                    unchanged++;
                    System.out.println(label + "  UNCHANGED");
                    return;
                }
            } catch (IOException e) {
                // unreadable: write it again
            }
        }
        if (preview != null) {
            preview.wrote(canonical(file), text.replace("\r\n", "\n"));
            wrote++;
            System.out.println(label + "  WROTE");
            return;
        }
        File dir = file.getParentFile();
        if (dir != null && !dir.exists()) dir.mkdirs();
        try {
            java.nio.file.Files.write(file.toPath(), io.elasticore.base.model.pub.rules.ErrorCatalog.bytes(text));
            wrote++;
            System.out.println(label + "  WROTE");
        } catch (IOException e) {
            failed++;
            notes.add(file + ": " + e.getMessage());
        }
    }

    /** Writes each module's orm.xml. Not ours to overwrite if someone else wrote it. */
    private void writeOrmXml() {
        for (Map.Entry<String, OrmMapping> en : ormByRoot.entrySet()) {
            OrmMapping m = en.getValue();
            for (String w : m.warnings()) {
                String message = "[elcore3] mapping: xml - " + w;
                io.elasticore.base.util.ConsoleLog.printWarn(message);
                notes.add(message);
            }
            if (m.isEmpty()) continue;
            File file = new File(en.getKey() + "/src/main/resources/META-INF/orm.xml");
            String key = cache != null ? cacheKey(file) : null;
            if (key != null) {
                // An orm.xml of the developer's own - not the generator's, not
                // in the cache - keeps its place, and the mapping goes beside it.
                if (!comesAlong(file, null, was -> stillMapped(was, m), false)) continue;
                if (file.isFile() && cache.get(key) == null && !ownOrmXml(file)) {
                    file = new File(en.getKey() + "/src/main/resources/META-INF/elasticore-orm.xml");
                    key = cacheKey(file);
                    notes.add("META-INF/orm.xml is yours, so the mapping went to META-INF/elasticore-orm.xml:"
                            + " add spring.jpa.mapping-resources=META-INF/elasticore-orm.xml");
                }
                // The other domains' classes as last generated: the merge then
                // sees no change to them, and the developer's edits stay.
                String previous = cache.get(key);
                if (previous == null && file.isFile() && ownOrmXml(file)) previous = readLf(file);
                // Named as the cache or the file had it: renamed as this run's text is.
                if (previous != null) previous = renamed(key, previous);
                java.util.Set<String> kept = keptInOrm(m, previous);
                if (kept == null) previous = null;
                String merged = m.toXml(previous, kept);
                // The sources it is taken from are rewritten already, and the other domains' part above.
                if (runtimePackages != null) merged = runtimePackages.rewrite(merged);
                if (tracksRuntime()) runtimeFiles.add(file);
                writeMerged("  " + relative(file), file, key, merged, true);
                continue;
            }
            if (!comesAlong(file, null, was -> stillMapped(was, m), false)) continue;
            String xml = m.toXml();
            if (file.isFile()) {
                String existing;
                try {
                    existing = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    existing = "";
                }
                if (!existing.contains("Generated by ElastiCORE (mapping: xml)")) {
                    file = new File(en.getKey() + "/src/main/resources/META-INF/elasticore-orm.xml");
                    notes.add("META-INF/orm.xml is yours, so the mapping went to META-INF/elasticore-orm.xml:"
                            + " add spring.jpa.mapping-resources=META-INF/elasticore-orm.xml");
                    if (file.isFile() && ownOrmXml(file)) {
                        String previous = readLf(file);
                        java.util.Set<String> kept = keptInOrm(m, previous);
                        if (kept != null) xml = m.toXml(previous, kept);
                    }
                } else {
                    java.util.Set<String> kept = keptInOrm(m, existing);
                    if (kept != null) xml = m.toXml(existing, kept);
                    if (runtimePackages != null) xml = runtimePackages.rewrite(xml);
                    if (equalsIgnoringLineEndings(existing, xml)) {
                        if (tracksRuntime()) runtimeFiles.add(file);
                        unchanged++;
                        System.out.println("  " + relative(file) + "  UNCHANGED");
                        continue;
                    }
                }
            }
            if (runtimePackages != null) xml = runtimePackages.rewrite(xml);
            if (tracksRuntime()) runtimeFiles.add(file);
            if (preview != null) {
                preview.wrote(canonical(file), xml.replace("\r\n", "\n"));
                wrote++;
                System.out.println("  " + relative(file) + "  WROTE");
                continue;
            }
            File dir = file.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();
            Writer w = null;
            try {
                w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(file), StandardCharsets.UTF_8);
                w.write(xml);
                wrote++;
                System.out.println("  " + relative(file) + "  WROTE");
            } catch (IOException e) {
                failed++;
                notes.add(file + ": " + e.getMessage());
            } finally {
                if (w != null) {
                    try { w.close(); } catch (IOException ignore) { }
                }
            }
        }
    }

    /**
     * The classes an orm.xml keeps as it has them: the other domains' of a run of one (-Pdomain), and those of a module
     * the run was not told about, whose entities are written into this one. Null: none, in a run of every domain.
     */
    private java.util.Set<String> keptInOrm(OrmMapping m, String previous) {
        List<String> classes = OrmMapping.classesOf(previous);
        java.util.Set<String> packages = new java.util.HashSet<String>();
        if (otherDomainPackages != null) packages.addAll(otherDomainPackages);
        for (String cls : classes) {
            if (!m.maps(cls) && leftOut().declares(cls)) packages.add(OrmMapping.packageOf(cls));
        }
        java.util.Set<String> kept = new java.util.HashSet<String>();
        for (String cls : classes) {
            if (packages.contains(OrmMapping.packageOf(cls)) || isOfAnotherDomain(cls)) kept.add(cls);
        }
        return kept.isEmpty() && otherDomainPackages == null ? null : kept;
    }

    /** What is added to an entity's name for the other classes it is mapped with: its key, its generated half. */
    private static final String[] CLASSES_OF_AN_ENTITY = {"", "Identity", "Base"};

    /** Whether a class is of an entity that a domain this run leaves out declares. */
    private boolean isOfAnotherDomain(String cls) {
        for (String more : CLASSES_OF_AN_ENTITY) {
            if (cls.endsWith(more) && otherDomainTypes.contains(cls.substring(0, cls.length() - more.length()))) {
                return true;
            }
        }
        return false;
    }

    /** Whether a module's orm.xml is still written there, or maps no class this one takes over. */
    private boolean stillMapped(String was, OrmMapping m) {
        String module = was.substring(0, ("/" + was).indexOf("/src/"));
        for (Map.Entry<String, OrmMapping> en : ormByRoot.entrySet()) {
            if (!en.getValue().isEmpty() && module.equals(moduleOf(en.getKey()))) return true;
        }
        String text = cache != null ? cache.get(was) : readLf(new File(projectRoot, was));
        boolean takesOver = false;
        for (String cls : OrmMapping.classesOf(text)) {
            if (m.maps(cls)) takesOver = true;
            // One of a domain this run does not write, or was not told of: the file is still that domain's.
            else if (otherDomainPackages != null || leftOut().declares(cls)) return true;
        }
        return !takesOver;
    }

    /**
     * A run of one domain (-Pdomain) that is in another module now: where its classes were mapped, only they go. The
     * other domains of that module, which this run does not write, keep their part.
     */
    private void leaveOrmXml() {
        for (String module : along().modules()) {
            String key = module + "src/main/resources/META-INF/orm.xml";
            File file = new File(projectRoot, key);
            String text = cache != null ? cache.get(key) : file.isFile() && ownOrmXml(file) ? readLf(file) : null;
            if (text == null) continue;
            java.util.Set<String> gone = new java.util.HashSet<String>();
            for (Map.Entry<String, OrmMapping> en : ormByRoot.entrySet()) {
                if (module.equals(moduleOf(en.getKey()))) {
                    gone.clear();
                    break;
                }
                for (String cls : OrmMapping.classesOf(text)) if (en.getValue().maps(cls)) gone.add(cls);
            }
            if (gone.isEmpty()) continue;
            if (cache != null) writeMerged("  " + key, file, key, OrmMapping.without(text, gone), true);
            else if (writeLf("  " + key, file, OrmMapping.without(text, gone)))
                System.out.println("  " + key + "  WROTE");
        }
    }

    /** A line of the comment every orm.xml this generator writes starts with. */
    static final String ORM_XML = "Generated by ElastiCORE (mapping: xml)";

    /** Whether an orm.xml is one this generator wrote: it says so in its comment. */
    private static boolean ownOrmXml(File file) {
        String text = readLf(file);
        return text != null && text.contains(ORM_XML);
    }

    /** Every file this run produced or considered, and the directories they are in. */
    private final java.util.Set<String> produced = new java.util.HashSet<String>();
    private final java.util.Set<File> generatedDirs = new java.util.LinkedHashSet<File>();

    private void remember(File file) {
        try {
            produced.add(file.getCanonicalPath());
        } catch (IOException e) {
            produced.add(file.getAbsolutePath());
        }
        if (file.getParentFile() != null) generatedDirs.add(file.getParentFile());
    }

    /**
     * Removes what the generator wrote and no longer would.
     *
     * A file the DSL stopped asking for - the invariants of a root whose last
     * bound moved into a value type, the command DTO of a command renamed -
     * stayed on disk, still compiled against a base that had changed shape,
     * and broke the build on nothing the developer did. Only a file that is
     * provably the generator's is removed: a 3.0 hash line, not handed over
     * ("Initially generated"), and still byte for byte what was written. One
     * that was edited is reported instead.
     *
     * Only after a run over every domain: a run over one cannot tell another
     * domain's file from a stale one.
     */
    private void removeStale() {
        Map<File, String> unedited = new java.util.LinkedHashMap<File, String>();
        for (File dir : generatedDirs) {
            // Only a directory this run is the one generator of: the project's
            // own, or a module the run was told about. A module a namespace
            // redirects into may be generated by another run as well, which
            // this one cannot tell from a stale file.
            if (!ownsDirectory(dir)) continue;
            File[] files = FileOrder.list(dir);
            if (files == null) continue;
            for (File f : files) {
                String name = f.getName();
                if (!f.isFile() || !(name.endsWith(".java") || name.endsWith(".kt") || name.endsWith(".ts")
                        || name.endsWith("-http-services.properties")
                        // a MyBatis mapper and the schema beside it; a file of the
                        // developer's has no stamp and is passed over below
                        || name.endsWith(".xml") || name.matches("(.*-)?schema(-[a-z0-9]+)?\\.sql"))) continue;
                HashUtils.Response st = notProduced(f);
                if (st == null) continue;
                // An edited browser copy of a specification, still under its 3.0 stamp: handed over as an
                // unedited one is (an edited stamped file is otherwise passed over below).
                if (st.getStatus() == HashUtils.MODIFIED && stamped3(f) && handOver(f, false, relative(f))) {
                    continue;
                }
                if (!stamped3(st)) continue;
                String rel = relative(f);
                if (leftAlone(rel, readLf(f))) continue;
                if (neverEdited(st)) {
                    unedited.put(f, rel);
                } else {
                    String text = readLf(f);
                    File twin = text == null ? null : twinOf(f, text);
                    String message = "[elcore3] " + rel + " was generated, the DSL no longer produces it,"
                            + " and it has been edited - delete it, or move what you wrote."
                            + (twin == null
                                    ? ""
                                    : " " + relative(twin) + " declares the same class now, so the"
                                            + " build has it twice until this one goes.");
                    io.elasticore.base.util.ConsoleLog.printWarn(message);
                    notes.add(message);
                }
            }
        }
        // Removed by removeUnused, together with what removeStaleMerged finds.
        for (Map.Entry<File, String> en : unedited.entrySet()) staleStamped.put(canonical(en.getKey()), en.getValue());
    }

    /** What a file's stamp says, when this run did not produce the file; null for one it did, or without a stamp. */
    private HashUtils.Response notProduced(File f) {
        String path;
        try {
            path = f.getCanonicalPath();
        } catch (IOException e) {
            path = f.getAbsolutePath();
        }
        if (produced.contains(path)) return null;
        // A base a developer's class still extends is not stale: the
        // class is theirs and kept, and removing its parent breaks it.
        // A merging run asks removeUnused instead, which lets a base go
        // with a class that is going too.
        if (cache == null && stillExtended(f)) return null;
        try {
            return readStatus(f);
        } catch (RuntimeException e) {
            // A stamp that cannot be read: not a stamped file, so not this pass's. A merged one is removeStaleMerged's.
            return null;
        }
    }

    /** Whether a 3.x generator stamped the file, and the stamp still stands. */
    private static boolean stamped3(HashUtils.Response st) {
        if (st == null
                || st.getOldEcdLine() == null
                || st.getStatus() == HashUtils.UNTRACKED
                || st.getStatus() == HashUtils.NO_ECD) return false;
        String version;
        try {
            version = HashUtils.getVersion(st.getOldEcdLine());
        } catch (RuntimeException e) {
            return false;
        }
        return version != null && version.trim().startsWith("3");
    }

    /**
     * The Java and Kotlin sources this run removes behind the DDL step (removeUnused), which reads the tables off the
     * sources: an entity renamed or taken out of the model had its table in the DDL of that build once more, and the
     * next build, with nothing changed, wrote the migration that lets it go. One that was edited stays, and so does one
     * a source that stays still uses.
     */
    private java.util.Set<File> goingSources() {
        java.util.Set<File> stale = new java.util.LinkedHashSet<File>();
        if (cache != null) {
            for (String key : cache.paths()) {
                if (mergedKeys.contains(key) || !ownsEntry(key) || !isSource(key)) continue;
                // A module's this run was not told about: they stay, and so do their tables.
                if (isLeftOut(key, cache.get(key))) continue;
                File f = new File(projectRoot, key);
                String disk = f.isFile() ? readLf(f) : null;
                if (disk != null && disk.equals(cache.get(key))) stale.add(canonical(f));
            }
        }
        for (File dir : generatedDirs) {
            File[] files = ownsDirectory(dir) ? FileOrder.list(dir) : null;
            if (files == null) continue;
            for (File f : files) {
                if (!f.isFile() || !isSource(f.getName())) continue;
                HashUtils.Response st = notProduced(f);
                if (st == null || !stamped3(st) || !neverEdited(st) || isLeftOut(relative(f), "")) continue;
                stale.add(canonical(f));
            }
        }
        if (stale.isEmpty()) return stale;
        stale.removeAll((cache != null ? stillUsed(stale) : stillUsed(stale, specificationsClasses(stale))).keySet());
        return stale;
    }

    private static boolean isSource(String name) {
        return name.endsWith(".java") || name.endsWith(".kt");
    }

    /** Set by elcoreMigrationCheck, which runs neither the DDL step nor orm.xml (issue 448). */
    private boolean ddlNotRun;

    /** Unedited stale files, by canonical file: stamped ones (removeStale) with their path, merged ones with their cache key. */
    private final Map<File, String> staleStamped = new java.util.LinkedHashMap<File, String>();
    private final Map<File, String> staleMerged = new java.util.LinkedHashMap<File, String>();

    /**
     * The unedited stale files both passes found go - but, in a merging run,
     * not one a kept source still uses, nor a file named like a class kept so
     * (the mapper XML of a kept mapper). It stays, and stays known, and goes
     * on a later run once nothing uses it. The code 2.x generates (no merge)
     * tidies up as it always has.
     */
    private void removeUnused() {
        java.util.Set<File> all = new java.util.LinkedHashSet<File>(staleStamped.keySet());
        all.addAll(staleMerged.keySet());
        // A project that does not merge asks only for the specifications classes, and every
        // other stale file goes as it always has - so it never counts as one of their users.
        Map<File, File> used = cache != null ? stillUsed(all) : stillUsed(all, specificationsClasses(all));
        Map<String, File> keptNames = new java.util.HashMap<String, File>();
        for (Map.Entry<File, File> en : used.entrySet()) keptNames.put(baseName(en.getKey()), en.getValue());
        int removed = 0;
        int removedMerged = 0;
        // elcoreMigrationCheck runs neither the DDL step nor orm.xml: what they write is not stale for that.
        java.util.Set<File> notRun =
                preview != null && ddlNotRun ? ddlAndOrmFiles() : java.util.Collections.<File>emptySet();
        // Nor is one they would bring along from another module (MovedFiles).
        java.util.Set<String> notRunAt = new java.util.HashSet<String>();
        for (File f : notRun) notRunAt.add(belowItsModule(f));
        for (File f : all) {
            boolean merged = staleMerged.containsKey(f);
            String label = merged ? staleMerged.get(f) : staleStamped.get(f);
            if (notRunAt.contains(belowItsModule(f))) {
                preview.notChecked(label);
                System.out.println("  " + label + "  not checked (the DDL step or orm.xml writes it; the check runs"
                        + " neither)");
                continue;
            }
            File user = used.get(f);
            String n = f.getName();
            // The browser copy of a specification is the project's whatever JVM class shares its name.
            if (user == null && handOver(f, merged, label)) continue;
            if (user == null && !n.endsWith(".java") && !n.endsWith(".kt")) user = keptNames.get(baseName(f));
            if (user != null) {
                keptInUse(label, user);
                // Not written by this run, so as generated then: what it names is the report's too.
                if (tracksRuntime()) runtimeFiles.add(f);
                continue;
            }
            if (preview != null) {
                preview.removed(f, label);
                System.out.println("  " + label + "  REMOVED(the DSL no longer produces it)");
                continue;
            }
            if (!f.delete()) continue;
            System.out.println("  " + label + "  REMOVED(the DSL no longer produces it)");
            if (merged) {
                cache.remove(label);
                removedMerged++;
            } else {
                removed++;
            }
        }
        if (removed > 0) notes.add(removed + " generated file(s) the DSL no longer produces were removed.");
        if (removedMerged > 0) notes.add(removedMerged + " merged file(s) the DSL no longer produces were removed.");
    }

    private static String baseName(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot < 0 ? n : n.substring(0, dot);
    }

    /**
     * The stale OrderSpecifications.java / .kt among these: what @specification
     * generated until 3.1 (issue 370). A project's code calls them, and a
     * project that does not merge would otherwise lose them with no
     * question asked, as it loses every stale stamped file - so for these
     * alone the stamped run asks what still uses them too. Told by the name
     * and by the comment 3.0 wrote on each rule, so a class of another kind
     * that happens to be named so (an entity ProductSpecifications) goes as
     * it always has.
     */
    private static java.util.List<File> specificationsClasses(java.util.Collection<File> stale) {
        java.util.List<File> out = new ArrayList<File>();
        for (File f : stale) {
            String n = f.getName();
            if (!n.endsWith("Specifications.java") && !n.endsWith("Specifications.kt")) continue;
            String text = readLf(f);
            if (text != null && text.contains(SPECIFICATION_RULE)) out.add(f);
        }
        return out;
    }

    /** A line of the comment 3.0 wrote on each rule of a Java or Kotlin specifications class. */
    static final String SPECIFICATION_RULE = "Combine it rather than restating it - and() and or() are why this";

    /** Whether a file's first line is a 3.x stamp. */
    private static boolean stamped3(File f) {
        String text = readLf(f);
        if (text == null || !text.startsWith("//ecd:")) return false;
        int eol = text.indexOf('\n');
        String first = eol < 0 ? text : text.substring(0, eol);
        try {
            String version = HashUtils.getVersion(first);
            return version != null && version.trim().startsWith("3");
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** A line of the header 3.0 wrote into every browser copy of an entity's @specification. */
    static final String SPECIFICATIONS_TS =
            "Stated once on the server and generated here, so the browser asks the same";

    /** The line that hands a stamped file over to the project (HashUtils reads it as not managed). */
    private static final String HANDED_OVER =
            "// Initially generated by ElastiCORE; no longer managed - do not remove this line.";

    /**
     * The browser copy of an entity's @specification (OrderSpecifications.ts),
     * as 3.0 wrote it. 3.1 no longer generates it (issue 370), and the screens
     * that import it are TypeScript, which stillUsed does not read - deleted,
     * they would stop compiling. So it is handed over instead, whether
     * imported or not: kept as it is, no longer tracked as generated, and
     * said. Any other stale file goes the way it always has.
     *
     * @return whether the file was handed over
     */
    private boolean handOver(File f, boolean merged, String label) {
        if (!f.getName().endsWith("Specifications.ts")) return false;
        String text = readLf(f);
        if (text == null || !text.contains(SPECIFICATIONS_TS)) return false;
        String message = "[elcore3] " + label + " is no longer generated (@specification was removed in 3.1)"
                + " - it is yours now: kept as it is, and ElastiCORE no longer updates or removes it.";
        io.elasticore.base.util.ConsoleLog.printWarn(message);
        notes.add(message);
        // A check writes nothing: the build hands it over.
        if (preview != null) return true;
        if (merged) {
            cache.remove(label);
        } else {
            // A stamped copy keeps its stamp line, followed by the line that says it is the project's.
            int eol = text.indexOf('\n');
            String handed = eol < 0
                    ? text + "\n" + HANDED_OVER + "\n"
                    : text.substring(0, eol + 1) + HANDED_OVER + "\n" + text.substring(eol + 1);
            writeLf(label, f, handed);
        }
        return true;
    }

    /**
     * Of the stale generated classes about to be removed, the ones a kept
     * source still uses, each with one such source. Removing those breaks the
     * build: a class of the developer's - or one generated by an older bundle -
     * that names a class the DSL no longer produces. A source counts when it
     * names the class and can see it: same package, an import of it or of its
     * package, or its full name. Sources that are themselves going are not
     * counted, so a dropped entity's files still go together.
     */
    Map<File, File> stillUsed(java.util.Collection<File> stale) {
        return stillUsed(stale, null);
    }

    /**
     * The same, where only some of the stale files may be kept: the others go
     * whatever names them, and so never count as a user of one that could
     * stay. Null: any of them may be kept.
     */
    Map<File, File> stillUsed(java.util.Collection<File> stale, java.util.Collection<File> keepable) {
        java.util.Set<File> mayStay = null;
        if (keepable != null) {
            mayStay = new java.util.HashSet<File>();
            for (File f : keepable) mayStay.add(canonical(f));
        }
        Map<File, File> used = new java.util.LinkedHashMap<File, File>();
        // Nothing may stay: nothing to ask, and no source tree to read.
        if (mayStay != null && mayStay.isEmpty()) return used;
        java.util.Set<File> going = new java.util.HashSet<File>();
        for (File f : stale) {
            if (f.getName().endsWith(".java") || f.getName().endsWith(".kt")) going.add(canonical(f));
        }
        if (going.isEmpty()) return used;
        Map<File, String> sources = projectSources();
        // The code of a module this run was not told about uses them all the same - of one that is left out, and of
        // the one they are in, which has no domain any more.
        if (cache != null) {
            sources = new java.util.LinkedHashMap<File, String>(sources);
            java.util.Set<File> dirs = new java.util.LinkedHashSet<File>();
            for (File dir : leftOut().sources()) dirs.add(canonical(dir));
            for (File f : going) {
                String path = f.getPath().replace('\\', '/');
                String below = belowItsModule(f);
                if (path.endsWith("/" + below) && below.startsWith("src/"))
                    dirs.add(new File(path.substring(0, path.length() - below.length()) + "src"));
            }
            for (String root : moduleRoots.values()) dirs.remove(canonical(new File(root, "src")));
            dirs.remove(canonical(new File(projectRoot, "src")));
            for (File dir : dirs) sourcesUnder(dir, sources);
        }
        // A class this run wrote in the other language - the project changed
        // it - or in another module - its domain moved - is there whatever
        // names it: the old file breaks nothing by going, and kept, the build
        // has the class twice. Its twin names the class it declares, which
        // counted as a use, so it stayed every run.
        java.util.Set<File> twinned = new java.util.HashSet<File>();
        for (File f : going) {
            String text = sources.get(f);
            if (text == null) text = readLf(f);
            if (text != null && (twinOf(f, text) != null || writtenElsewhere(f) != null)) twinned.add(f);
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (File f : new ArrayList<File>(going)) {
                if (twinned.contains(f)) continue;
                if (mayStay != null && !mayStay.contains(f)) continue;
                String text = sources.get(f);
                if (text == null) text = readLf(f);
                if (text == null) continue;
                String name = f.getName();
                String cls = name.substring(0, name.lastIndexOf('.'));
                String pkg = packageOf(text);
                java.util.regex.Pattern word = java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(cls) + "\\b");
                for (Map.Entry<File, String> src : sources.entrySet()) {
                    File s = src.getKey();
                    if (going.contains(s)) continue;
                    String t = src.getValue();
                    if (!word.matcher(t).find()) continue;
                    boolean sees = pkg.equals(packageOf(t))
                            || (!pkg.isEmpty() && (t.contains(pkg + "." + cls) || t.contains("import " + pkg + ".*")));
                    if (!sees || hasItsOwn(s, f)) continue;
                    // Kept: and from now on a source that can keep others.
                    used.put(f, s);
                    going.remove(f);
                    changed = true;
                    break;
                }
            }
        }
        Map<File, File> byGiven = new java.util.LinkedHashMap<File, File>();
        for (File f : stale) {
            File user = used.get(canonical(f));
            if (user != null) byGiven.put(f, user);
        }
        return byGiven;
    }

    /**
     * Whether the source is of another module, which has the class at the same place itself: then it means that one.
     * Two modules may each hold the same domain, one built at a time.
     */
    private boolean hasItsOwn(File source, File file) {
        String path = relative(source);
        int src = ("/" + path).indexOf("/src/");
        if (src < 0) return false;
        File own = new File(path.substring(0, src) + belowItsModule(file));
        if (!own.isAbsolute()) own = new File(projectRoot, own.getPath());
        return own.isFile() && !canonical(own).equals(canonical(file));
    }

    /**
     * The file this run wrote that declares the class of a Java or Kotlin
     * source in the other of the two languages - X.kt for X.java and the
     * reverse, in the same package - or null. What a project whose language
     * changed has in place of the old file.
     */
    File twinOf(File file, String text) {
        String name = file.getName();
        String other = name.endsWith(".java") ? ".kt" : name.endsWith(".kt") ? ".java" : null;
        if (other == null) return null;
        String cls = name.substring(0, name.lastIndexOf('.'));
        String pkg = quotedPackageOf(text);
        java.util.regex.Pattern declares = java.util.regex.Pattern.compile(
                "\\b(?:class|interface|object|enum|record)\\s+" + java.util.regex.Pattern.quote(cls) + "\\b");
        for (String path : produced) {
            File twin = new File(path);
            if (!twin.getName().equals(cls + other)) continue;
            String written = preview != null ? preview.written().get(canonical(twin)) : null;
            if (written == null) written = readLf(twin);
            if (written == null) continue;
            if (!pkg.equals(quotedPackageOf(written))) continue;
            if (declares.matcher(withoutComments(written)).find()) return twin;
        }
        return null;
    }

    /** The package of a source, a Kotlin one's quoted segments (adapter.`in`.web) read as Java names them. */
    private static String quotedPackageOf(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*package\\s+([\\w.`]+)")
                .matcher(text);
        return m.find() ? m.group(1).replace("`", "") : "";
    }

    /**
     * The end of a migration check: what the build would remove, the files 2.x
     * wrote that it would leave - with the code of the developer's that uses
     * them - and the report. Nothing of it is written but the report.
     */
    private static int finishMigrationCheck(RulesGenRunner runner, String basePath, java.io.PrintStream shown) {
        boolean modelChecked =
                io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        String databases = System.getProperty("elasticore.ddl.databases");
        if ((databases != null && !databases.trim().isEmpty()) || runner.xmlMapping()) {
            // The build writes these before it removes what is stale, and a failure there keeps the files.
            preview.note("The check does not write the DDL or orm.xml; what they write is listed as not checked."
                    + " Should the build's DDL step fail its model"
                    + " check, the build keeps the files listed as removed until that is fixed.");
        }
        boolean generated = runner.succeeded();
        int notesOfTheGeneration = runner.notes.size();
        io.elasticore.base.model.pub.rules.schema.EnumKeyCodes keys = null;
        if (generated && modelChecked) {
            keys = runner.enumKeysToCode(runner.goingSources());
            runner.removeStale();
            runner.removeStaleMerged();
            runner.ddlNotRun = true;
            runner.removeUnused();
            // Nothing is written or removed from here on: the checks below read the sources once.
            runner.heldSources = runner.projectSources();
            runner.findLeftBehind();
            runner.checkAdviceOrder();
            runner.checkStringLobs();
            runner.checkNewApiErrors();
            runner.checkServerSetWrites();
            runner.checkPagedSearches();
        } else {
            // Said at the report's top, in the console's words, and the sections it did not reach say so (issue 481).
            preview.stopped(
                    io.elasticore.base.model.pub.rules.ModelCheck.failures(),
                    runner.failed,
                    new ArrayList<String>(runner.notes));
        }
        for (String line : runner.moduleLines()) preview.note(line);
        runner.printSummary();
        runner.sayOfTheModules();
        // Read before they are printed: printing clears them.
        List<String> warned = io.elasticore.base.util.ConsoleLog.storedLogs("DSL_WARN");
        List<String> notices = io.elasticore.base.util.ConsoleLog.storedLogs(RemovedDsl.NOTICE);
        io.elasticore.base.util.ConsoleLog.printRemainingAsOrphans(
                "DSL_WARN", "[elcore3] DSL validation warnings:", "  ", true);
        RemovedDsl.print();
        DeprecatedDsl.print();
        List<String> texts = UpgradeSection.texts(warned);
        preview.texts(texts.size());
        // A project 2.x generated gets its first 3.0 build; one 3.x generated is told what 3.1 changes (issue 406).
        if (runner.upgradeBases != null) {
            preview.firstThreeZeroBuild();
            List<String> columns = UpgradeSection.renamedColumns(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                    io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.NAMED_COLUMN));
            if (!columns.isEmpty()) {
                preview.note("2.x does not read `@column` on an enumeration field, and the 3.0 code does: rename these"
                        + " in the database before it runs, and in SQL you wrote yourself (" + UpgradeSection.GUIDE
                        + ", \"" + UpgradeSection.COLUMN + "\") - " + String.join("; ", columns) + ".");
            }
            String changes = UpgradeSection.inverseSection(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                    io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.INVERSE_ONE_TO_ONE));
            if (!texts.isEmpty()) changes += UpgradeSection.textSection(texts);
            if (keys != null) changes += "\n" + UpgradeSection.enumKeys(keys.toString(), runner.enumKeySql(keys));
            if (!changes.isEmpty()) preview.upgrade(changes);
        } else {
            try {
                UpgradeSection section = runner.upgradeSection(basePath, warned, notices);
                if (keys != null) section.enumKeys = UpgradeSection.enumKeys(keys.toString(), runner.enumKeySql(keys));
                preview.upgrade(section.render());
            } catch (RuntimeException | StackOverflowError e) {
                preview.upgrade("\n## " + UpgradeSection.HEADING + "\n\nCould not be listed (" + e + "); see "
                        + UpgradeSection.GUIDE + ".\n");
            }
        }
        System.setOut(shown);
        MigrationPreview done = preview;
        preview = null;
        merging = null;
        File report = new File(basePath, BuildDir.file("migration-check.md"));
        String text = done.report(basePath);
        System.out.println("[elcore3] migration check (nothing was written):");
        for (Map.Entry<String, Integer> en : done.counts().entrySet()) {
            System.out.println("  " + en.getKey() + ": " + en.getValue());
        }
        if (!texts.isEmpty()) System.out.println("  " + MigrationPreview.TEXTS + texts.size());
        if (done.isStopped()) {
            System.out.println(
                    "  removed, and used by your code: not checked - the run stopped; files losing an import: "
                            + done.droppedImports().size());
        } else {
            System.out.println("  removed: " + done.removed().size()
                    + ", removed or no longer written and used by your code: " + done.usedLeftBehind()
                    + ", files losing an import: " + done.droppedImports().size());
        }
        boolean written = MigrationPreview.write(report, text);
        if (written) {
            System.out.println("[elcore3] the report: " + report.getPath());
        } else {
            System.out.println(text);
        }
        if (!done.isStopped()) {
            if (runner.succeeded()) return 0;
            // A file the checks after the generation could not read fails it too: its note is the reason.
            writeFailure(
                    afterTheGeneration(runner.failed, runner.notes, notesOfTheGeneration), written ? report : null);
            return 1;
        }
        // Why it stopped, again at the end - as elcore3 says it - and for the build that ran it (issue 481).
        refusedByModelCheck("run the check again");
        if (!generated) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] the migration check did not finish: "
                    + runner.failed + " artifact(s) could not be generated - see the notes above.");
        }
        writeFailure(done.firstReason(), written ? report : null);
        return 1;
    }

    /**
     * For elcoreMigrationCheck (issue 406): the @OneToOne(mappedBy) sides the 3.0 JPA code - layered, ddd or
     * hexagonal, Java - gives no column of its own since 3.1 (issue 407). Not under MyBatis or MongoDB, which read
     * the line as the inverse side already, nor in the 2.x-compatible output, which keeps both columns.
     */
    private void noteInverseOneToOnes(ECoreModel model, List<EntitySpec> specs) {
        String mode = model.getConfig("mode");
        if (RulesConfig.mybatis(mode)
                || RulesConfig.mongo(mode)
                || contributingRules().contains("jpa-springboot")) {
            return;
        }
        for (EntitySpec e : specs) {
            // A column of the row's table, which an @abstract class has none of.
            if (e.isMappedSuperclass()) continue;
            for (io.elasticore.base.model.pub.rules.FieldSpec f : e.rowFields()) {
                String mappedBy =
                        io.elasticore.base.model.pub.rules.base.JpaEntityAnnotationRules.inverseOneToOne(e, f);
                if (mappedBy == null) continue;
                io.elasticore.base.model.pub.rules.UpgradeNotes.record(
                        io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.INVERSE_ONE_TO_ONE,
                        "[" + e.domainClassName() + "] " + e.getName() + "." + f.name(),
                        e.tableName() + "\t" + f.coreItemType() + "." + mappedBy);
            }
        }
    }

    /** The classes this run writes as search DTOs: one the DSL declares has the name it was given. */
    private final java.util.Set<String> searchDtoFiles = new java.util.HashSet<String>();

    /** Search DTOs whose properties differ from the merge base 3.x wrote, by cache key (issue 406). */
    private final Map<String, String> searchDtoChanges = new java.util.TreeMap<String, String>();

    /**
     * A search DTO against the merge base: the migration check lists what it gains and loses, and the build that takes a
     * property away says so - the next one has the new base and says nothing.
     */
    private void noteSearchDto(String key, String base, String generated) {
        if (!searchDtoFiles.contains(baseName(new File(key)))) return;
        try {
            if (preview == null) {
                String lost = UpgradeSection.lostFromSearch(key, base, generated);
                if (lost != null) io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + lost);
                return;
            }
            String change = UpgradeSection.searchDtoChange(key, base, generated);
            if (change != null) searchDtoChanges.put(key, change);
        } catch (RuntimeException | StackOverflowError e) {
            // The report is a help: what it cannot read never fails the check (issue 406).
        }
    }

    /**
     * What 3.1 writes differently from 3.0 in a project 3.x generated (issue 406), from what the run found: the
     * rules' records, the search DTOs against the merge base, the owned services, the root env.yml, the stored
     * warnings and notices, the statuses.
     */
    UpgradeSection upgradeSection(String basePath, List<String> warned, List<String> notices) {
        UpgradeSection s = new UpgradeSection();
        Map<String, String> carried = io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.CARRIED_ROW);
        s.carriedRows.putAll(carried);
        s.embeddedDtos.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.EMBEDDED_DTO));
        s.searchCompared = cache != null && cache.existed();
        s.searchDtos.putAll(searchDtoChanges);
        Map<String, String> pairs = io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.CLEAN_PAIR);
        Map<String, String> hooks = io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.SERVICE_HOOK);
        if (!pairs.isEmpty() || !hooks.isEmpty()) {
            Map<String, String> sources = new java.util.TreeMap<String, String>();
            for (Map.Entry<File, String> en : projectSources().entrySet())
                sources.put(relative(en.getKey()), en.getValue());
            s.cleanClashes.addAll(UpgradeSection.cleanClashes(pairs, sources));
            s.hookClashes.addAll(UpgradeSection.hookClashes(hooks, sources));
        }
        lifecyclesByHand(s);
        java.util.Set<File> blueprints = new java.util.LinkedHashSet<File>();
        blueprints.add(canonical(new File(basePath, "src/main/resources/blueprint")));
        for (String r : moduleRoots.values()) blueprints.add(canonical(new File(r, "src/main/resources/blueprint")));
        for (File dir : blueprints) {
            File root = io.elasticore.base.model.loader.RootEnv.fileIn(dir);
            if (root != null) s.rootEnvs.add("`" + relative(root) + "`");
        }
        for (String n : notices) s.notices.add(n.trim());
        s.inverseOneToOnes.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.INVERSE_ONE_TO_ONE));
        s.namedColumns.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.NAMED_COLUMN));
        s.lifecycles.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.LAYERED_LIFECYCLE));
        s.wordsSearches.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.WORDS_SEARCH));
        s.transients.putAll(io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.TRANSIENT));
        s.grpcClients.putAll(UpgradeSection.grpcClientsChanging(
                io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                        io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.GRPC_CLIENT),
                preview.statuses()));
        s.texts.addAll(UpgradeSection.texts(warned));
        for (String w : warned) {
            if (w.contains(UpgradeSection.UNKNOWN_ANNOTATION)) s.unknownAnnotations.add(w.trim());
        }
        for (Map.Entry<String, String> en : preview.statuses().entrySet()) {
            String status = en.getValue();
            if (en.getKey().endsWith("ApiErrors.java")
                    && (status.startsWith("KEPT") || status.startsWith("SKIP") || status.startsWith("CONFLICT"))) {
                s.apiErrorsKept.add("`" + en.getKey() + "` (" + status + ")");
            }
        }
        return s;
    }

    /**
     * What a project wrote itself for a layered lifecycle, which 3.0 wrote nothing for: a method of its service with a
     * command's name, a controller of its own at the command's path, and a line that sets the state on a DTO - the
     * update no longer stores it.
     */
    private void lifecyclesByHand(UpgradeSection s) {
        Map<String, String> commands = new java.util.TreeMap<String, String>();
        Map<String, java.util.Set<String>> closed = new java.util.TreeMap<String, java.util.Set<String>>();
        for (Map.Entry<String, String> en : io.elasticore.base.model.pub.rules.UpgradeNotes.of(
                        io.elasticore.base.model.pub.rules.UpgradeNotes.Kind.LAYERED_LIFECYCLE)
                .entrySet()) {
            String entity = en.getKey().substring(en.getKey().indexOf(']') + 1).trim();
            String[] v = en.getValue().split("\t", -1);
            for (String command : v[0].split(",", 0)) {
                if (!command.trim().isEmpty()) commands.put(entity + "#" + command.trim(), entity + "DTO");
            }
            java.util.Set<String> fields = new java.util.TreeSet<String>();
            for (String field : (v.length > 1 ? v[1] : "").split(",", 0)) {
                if (!field.trim().isEmpty()) fields.add(field.trim());
            }
            if (!fields.isEmpty()) closed.put(entity + "DTO", fields);
        }
        if (commands.isEmpty() && closed.isEmpty()) return;
        Map<String, String> bases = new java.util.TreeMap<String, String>();
        Map<String, String> sources = sourcesAsTheyAre(bases);
        s.commandClashes.addAll(UpgradeSection.commandClashes(commands, sources));
        // What the generator wrote last is not the developer's: only the lines added to it are.
        for (String path : sources.keySet()) {
            String last = cache == null ? null : cache.get(path);
            if (last != null) bases.put(path, last);
        }
        s.stateWrites.addAll(settersOf(closed, sources, bases));
    }

    /** The lines that set one of the fields on a DTO of theirs, a file and DTO each. */
    static java.util.List<String> settersOf(
            Map<String, java.util.Set<String>> fieldsByDto, Map<String, String> sources, Map<String, String> bases) {
        java.util.List<String> out = new ArrayList<String>();
        for (String[] hit : settersFound(fieldsByDto, sources, bases))
            out.add("`" + hit[0] + "`: sets " + hit[1] + " on a `" + hit[2] + "`");
        return out;
    }

    /**
     * The end of elcoreValidate: what the build would remove too, then the
     * verdict. It fails when the generation or the model check fails, when a
     * generated file is not what the DSL generates now (one it would write,
     * merge, regenerate or remove), on a conflict - and, with -Pstrict, on a DSL
     * warning. A file the developer edited and the run leaves alone passes, and
     * is listed. A project that keeps no generated file in its tree (generated
     * by each build) is checked for its DSL only. Nothing is written but the report.
     */
    private static int finishValidate(RulesGenRunner runner, String basePath, java.io.PrintStream shown) {
        boolean generated = runner.succeeded();
        boolean modelChecked =
                io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        if (generated && modelChecked) {
            runner.writeOrmXml();
            runner.writeDdl(runner.goingSources());
            modelChecked =
                    io.elasticore.base.model.pub.rules.ModelCheck.failures().isEmpty();
        }
        if (runner.succeeded() && modelChecked) {
            runner.removeStale();
            runner.removeStaleMerged();
            runner.removeUnused();
        }
        generated = runner.succeeded();
        runner.notes.addAll(runner.moduleLines());
        runner.printSummary();
        int warnings = io.elasticore.base.util.ConsoleLog.countStoredLogkey("DSL_WARN");
        // The warnings printed next, for validate.json (printing them clears them).
        List<String> warned = io.elasticore.base.util.ConsoleLog.storedLogs("DSL_WARN");
        io.elasticore.base.util.ConsoleLog.printRemainingAsOrphans(
                "DSL_WARN", "[elcore3] DSL validation warnings:", "  ", true);
        // Listed in the report, and never a reason to fail: -Pstrict counts the warnings above only.
        List<String> deprecated = io.elasticore.base.util.ConsoleLog.storedLogs(RemovedDsl.NOTICE);
        RemovedDsl.print();
        List<String> stillGenerated = io.elasticore.base.util.ConsoleLog.storedLogs(DeprecatedDsl.NOTICE);
        DeprecatedDsl.print();
        System.setOut(shown);
        MigrationPreview done = preview;
        preview = null;
        merging = null;

        boolean strict = Boolean.getBoolean(PROP_VALIDATE_STRICT);
        List<String> conflicts = new ArrayList<String>(done.withStatus("CONFLICT"));
        conflicts.addAll(done.withStatus("ERROR"));
        List<String> removed = done.removed();
        List<String> edited = new ArrayList<String>(done.withStatus("SKIP(user-modified"));
        edited.addAll(done.withStatus("UNCHANGED(your edits kept)"));
        edited.addAll(done.withStatus("KEPT"));
        edited.addAll(done.withStatus("RENAMED"));
        List<String> unchanged = done.withStatus("UNCHANGED");
        int upToDate =
                unchanged.size() - done.withStatus("UNCHANGED(your edits kept)").size();
        // What the run would write: a file there whose text would change, or one not there.
        List<String> changed = new ArrayList<String>();
        List<String> missing = new ArrayList<String>();
        for (Map.Entry<File, String> w : done.written().entrySet()) {
            File f = w.getKey();
            if (!f.isFile()) {
                // A migration is counted on its own, whatever the project keeps.
                if (!runner.wouldMigrate.contains(runner.relative(f))) missing.add(runner.relative(f));
                continue;
            }
            String disk = readLf(f);
            if (disk == null || !withoutStamp(disk).equals(withoutStamp(w.getValue()))) {
                changed.add(runner.relative(f));
            } else {
                upToDate++;
            }
        }
        // A file not there is stale where the project keeps its generated sources in the tree - one of the
        // sources the generator owns (not a generate-once skeleton, which is committed either way) is there;
        // one whose build generates them gets them from that build.
        boolean keepsSources = false;
        for (String path : runner.produced) {
            if (keepsSources) break;
            if (!path.endsWith(".java") && !path.endsWith(".kt") && !path.endsWith(".ts")) continue;
            File f = new File(path);
            String text = f.isFile() ? readLf(f) : null;
            keepsSources = text != null && !owned(text);
        }
        boolean inTree = keepsSources;
        if (keepsSources) changed.addAll(missing);
        // A file the build moves is there, in the module its domain was in before.
        for (File moved : runner.along().going().keySet()) {
            if (!changed.contains(runner.relative(moved))) changed.add(runner.relative(moved));
            missing.remove(runner.relative(moved));
        }
        java.util.Collections.sort(changed);
        List<String> failures = io.elasticore.base.model.pub.rules.ModelCheck.failures();

        List<String> reasons = new ArrayList<String>();
        if (!generated) reasons.add("the generation failed");
        if (!failures.isEmpty()) reasons.add(failures.size() + " model check failure(s)");
        if (!changed.isEmpty()) reasons.add(changed.size() + " generated file(s) not up to date");
        if (!removed.isEmpty()) reasons.add(removed.size() + " generated file(s) the DSL no longer produces");
        if (!runner.wouldMigrate.isEmpty()) reasons.add(runner.wouldMigrate.size() + " migration(s) not written yet");
        if (!conflicts.isEmpty()) reasons.add(conflicts.size() + " file(s) with a conflict or an error");
        if (strict && warnings > 0) reasons.add(warnings + " DSL warning(s) (-Pstrict)");

        StringBuilder b = new StringBuilder("# elcoreValidate\n\n");
        b.append(reasons.isEmpty() ? "**Passed.**" : "**Failed:** " + String.join(", ", reasons) + ".")
                .append(" Nothing was written but this report.\n\n");
        if (!inTree && !missing.isEmpty()) {
            b.append("The project keeps no generated source in its tree (each build generates them): ")
                    .append(missing.size())
                    .append(" file(s) the run would write are not there and were not counted; the DSL, the"
                            + " generation and the generated files that are there were checked.\n\n");
        }
        if (!failures.isEmpty()) {
            b.append("## Model check failures\n\n");
            for (String f : failures)
                b.append("- ").append(f.replace("\n", " ")).append('\n');
            b.append('\n');
        }
        if (!warned.isEmpty()) {
            b.append("## DSL warnings\n\n");
            for (String w : warned) b.append("- ").append(w.replace("\n", " ")).append('\n');
            b.append('\n');
        }
        validateSection(b, "Not up to date - run ./gradlew elcore3 and commit", changed);
        validateSection(b, "No longer produced by the DSL - run ./gradlew elcore3 and commit", removed);
        validateSection(b, "Migrations the build would write - run ./gradlew elcore3 and commit", runner.wouldMigrate);
        validateSection(b, "Conflicts and errors", conflicts);
        validateSection(b, "Edited by you and left as they are (not a failure)", edited);
        // Neither a header nor a base in .elasticore/generated-base.zip: the build leaves them alone, and so
        // this check - a project whose base is not committed meets every generated file here.
        List<String> unchecked = new ArrayList<String>(done.withStatus("SKIP(no ElastiCORE header"));
        unchecked.addAll(done.withStatus("SKIP(not in the cache"));
        validateSection(
                b,
                "Not checked - no ElastiCORE header and no base in " + GeneratedCache.PATH + ", so yours" + " (commit "
                        + GeneratedCache.PATH + " with the generated files)",
                unchecked);
        if (!runner.notes.isEmpty()) {
            b.append("## Notes of the run\n\n");
            for (String n : runner.notes)
                b.append("- ").append(n.replace("\n", " ")).append('\n');
            b.append('\n');
        }
        if (!deprecated.isEmpty()) {
            b.append("## DSL no longer read since 3.1 - remove it (not a failure; -Pstrict does not count it)\n\n");
            for (String d : deprecated)
                b.append("- ").append(d.replace("\n", " ")).append('\n');
            b.append('\n');
        }
        if (!stillGenerated.isEmpty()) {
            b.append("## Deprecated DSL - still generated (not a failure; -Pstrict does not count it)\n\n");
            for (String d : stillGenerated)
                b.append("- ").append(d.replace("\n", " ")).append('\n');
            b.append('\n');
        }
        b.append("Up to date: ")
                .append(Math.max(upToDate, 0))
                .append(" file(s). DSL warnings: ")
                .append(warnings)
                .append(strict ? " (fail with -Pstrict).\n" : " (they fail only with -Pstrict).\n");

        File report = new File(basePath, BuildDir.file("validate.md"));
        String text = b.toString();
        if (reasons.isEmpty()) {
            System.out.println("[elcore3] validate (nothing was written): PASSED");
        } else {
            io.elasticore.base.util.ConsoleLog.printNote("[elcore3] validate (nothing was written): FAILED");
        }
        for (String r : reasons) io.elasticore.base.util.ConsoleLog.printNote("  - " + r);
        for (String f : changed) io.elasticore.base.util.ConsoleLog.printNote("  stale: " + f);
        for (String f : removed) io.elasticore.base.util.ConsoleLog.printNote("  no longer produced: " + f);
        for (String f : conflicts) io.elasticore.base.util.ConsoleLog.printNote("  conflict or error: " + f);
        boolean written = MigrationPreview.write(report, text);
        if (!written) {
            io.elasticore.base.util.ConsoleLog.printNote(text);
        } else if (reasons.isEmpty()) {
            System.out.println("[elcore3] the report: " + report.getPath());
        } else {
            io.elasticore.base.util.ConsoleLog.printNote("[elcore3] the report: " + report.getPath());
        }
        // The same findings for a tool, from the same lists.
        String json = new ValidateJson()
                .messages("modelCheckFailure", "modelCheckFailures", failures, true, true)
                .files("stale", "stale", changed, true)
                .files("noLongerProduced", "noLongerProduced", removed, true)
                .files("migration", "migrations", runner.wouldMigrate, true)
                .files("conflict", "conflicts", conflicts, true)
                .messages("dslWarning", "dslWarnings", warned, strict, true)
                .files("edited", "edited", edited, false)
                .files("notChecked", "notChecked", unchecked, false)
                .messages("removedDsl", "removedDsl", deprecated, false, false)
                .messages("deprecatedDsl", "deprecatedDsl", stillGenerated, false, false)
                .messages("note", "notes", runner.notes, false, false)
                .count("upToDate", Math.max(upToDate, 0))
                .count("notCounted", inTree ? 0 : missing.size())
                .text(strict, generated, reasons);
        MigrationPreview.write(new File(basePath, BuildDir.file("validate.json")), json);
        if (reasons.isEmpty()) return 0;
        // For the build that ran it: the first model check failure in its words, or the reasons (issue 481).
        writeFailure(
                failures.isEmpty()
                        ? String.join(", ", reasons)
                        : failures.get(0) + (failures.size() > 1 ? " (and " + (failures.size() - 1) + " more)" : ""),
                written ? report : null);
        return 1;
    }

    /** A text without the //ecd: stamp line a 2.x-style file starts with. */
    static String withoutStamp(String text) {
        return text.startsWith("//ecd:") && text.indexOf('\n') >= 0 ? text.substring(text.indexOf('\n') + 1) : text;
    }

    private static void validateSection(StringBuilder b, String title, List<String> files) {
        if (files.isEmpty()) return;
        b.append("## ").append(title).append("\n\n");
        for (String f : files) b.append("- `").append(f).append("`\n");
        b.append('\n');
    }

    /**
     * The sources 2.x stamped that this run does not produce: they stay, as
     * removeStale leaves every stamp but its own generation's. A repository
     * among them is also gone from the domain's helper, so code that calls
     * helper.getXxx() for it breaks as well as code that names it.
     */
    private void findLeftBehind() {
        Map<File, String> twoX = new java.util.LinkedHashMap<File, String>();
        for (File dir : generatedDirs) {
            if (!ownsDirectory(dir)) continue;
            File[] files = FileOrder.list(dir);
            if (files == null) continue;
            for (File f : files) {
                String name = f.getName();
                if (!f.isFile() || !name.endsWith(".java")) continue;
                File c = canonical(f);
                if (produced.contains(c.getPath()) || produced.contains(f.getAbsolutePath())) continue;
                HashUtils.Response st = readStatus(f);
                if (st == null || st.getOldEcdLine() == null) continue;
                String version;
                try {
                    version = HashUtils.getVersion(st.getOldEcdLine());
                } catch (RuntimeException e) {
                    continue;
                }
                if (version == null || version.trim().startsWith("3")) continue;
                if (isLeftOut(relative(f), "")) continue;
                twoX.put(c, relative(f));
            }
        }
        java.util.Set<File> going = new java.util.HashSet<File>(twoX.keySet());
        for (File removed : preview.removedFiles()) going.add(canonical(removed));
        Map<File, String> sources = projectSources();
        for (Map.Entry<File, String> en : twoX.entrySet()) {
            preview.leftBehind(en.getValue(), usersOf(en.getKey(), sources, going));
        }
        // And what the build would remove: code of the developer's that uses it breaks.
        for (File removed : preview.removedFiles()) {
            preview.removedUsers(relative(removed), usersOf(removed, sources, going));
        }
    }

    /**
     * A generated XxxApiErrors and an advice of the application's that answers
     * every exception (Throwable, Exception, RuntimeException), both last in
     * line: Spring consults advice beans of the same order in no set order,
     * and the first one with a handler that matches answers - so the
     * application's catch-all could turn the generated controllers' 404 or 409
     * into its own 500. Said, with the line that settles it.
     */
    private void checkAdviceOrder() {
        Map<File, String> sources = projectSources();
        Map<String, String> byPath = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> en : sources.entrySet()) byPath.put(relative(en.getKey()), en.getValue());
        for (String message : adviceOrderClashes(byPath)) {
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            if (preview != null) preview.note(message);
        }
    }

    /**
     * A String field with @Lob in the project's code, which the 3.0 code no
     * longer writes (clob is long text in the row): on PostgreSQL Hibernate
     * keeps such a value apart as a large object and the column holds only its
     * number, which SQL cannot read and ddl-auto=validate refuses against a text
     * column. Typically one added by hand to a 2.x file. Said, with the file.
     */
    private void checkStringLobs() {
        if (!v3 && !kotlin) return;
        Map<File, String> sources = projectSources();
        Map<String, String> byPath = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> en : sources.entrySet()) byPath.put(relative(en.getKey()), en.getValue());
        for (String message : stringLobs(byPath)) {
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            if (preview != null) preview.note(message);
        }
    }

    private static final java.util.regex.Pattern STRING_LOB = java.util.regex.Pattern.compile(
            "@(?:jakarta\\.persistence\\.|javax\\.persistence\\.)?Lob\\b(?:\\s*\\(\\s*\\))?"
                    + "((?:\\s*@[\\w.]+(?:\\([^)]*\\))?)*)\\s*"
                    + "(?:(?:private|protected|public)\\s+)?(?:java\\.lang\\.)?String\\s+(\\w+)\\s*[;=]"
                    + "|@(?:jakarta\\.persistence\\.|javax\\.persistence\\.)?Lob\\b(?:\\s*\\(\\s*\\))?"
                    + "(?:\\s*@[\\w.:]+(?:\\([^)]*\\))?)*\\s*(?:(?:private|protected|public)\\s+)?va[rl]\\s+(\\w+)\\s*:"
                    + "\\s*String\\??");

    /** The messages for String fields with @Lob, by relative path. */
    static java.util.List<String> stringLobs(Map<String, String> sources) {
        java.util.List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> en : sources.entrySet()) {
            String text = withoutComments(en.getValue());
            java.util.regex.Matcher m = STRING_LOB.matcher(text);
            java.util.List<String> fields = new ArrayList<String>();
            while (m.find()) fields.add(m.group(2) != null ? m.group(2) : m.group(3));
            if (fields.isEmpty()) continue;
            out.add("[elcore3] " + en.getKey() + ": " + String.join(", ", fields) + " - a String with @Lob. On"
                    + " PostgreSQL Hibernate keeps it apart as a large object and the column holds only its number"
                    + " (oid), which SQL cannot read and ddl-auto=validate refuses against a text column. The DSL's"
                    + " text or clob keeps the value in the row: remove the @Lob, and move the rows it wrote"
                    + " (elasticore-migration-guide.md).");
        }
        return out;
    }

    private static final java.util.regex.Pattern ADVICE =
            java.util.regex.Pattern.compile("@(?:Rest)?ControllerAdvice\\b");
    private static final java.util.regex.Pattern CATCH_ALL = java.util.regex.Pattern.compile(
            "@ExceptionHandler\\s*\\([^)]*\\b(?:java\\.lang\\.)?(?:Throwable|Exception|RuntimeException)(?:\\.class|::class)");
    private static final java.util.regex.Pattern ORDER = java.util.regex.Pattern.compile("@Order\\s*\\(([^)]*)\\)");

    /** The messages for advice of the application's that tie with a generated one; by relative path. */
    static java.util.List<String> adviceOrderClashes(Map<String, String> sources) {
        java.util.List<String> generated = new ArrayList<String>();
        java.util.List<String> catchAll = new ArrayList<String>();
        for (Map.Entry<String, String> en : sources.entrySet()) {
            String path = en.getKey();
            String text = withoutComments(en.getValue());
            if (!ADVICE.matcher(text).find() || !lastInLine(text)) continue;
            String name = baseName(new File(path));
            if (name.endsWith("ApiErrors") && text.contains("RequestShapeErrors")) {
                generated.add(path);
            } else if (CATCH_ALL.matcher(text).find()) {
                catchAll.add(path);
            }
        }
        java.util.List<String> out = new ArrayList<String>();
        if (generated.isEmpty()) return out;
        for (String c : catchAll) {
            out.add("[elcore3] " + c + " answers every exception and is last in line, as "
                    + String.join(", ", generated) + " is: Spring consults the two in no set order, so it may answer"
                    + " the generated controllers' 404 / 409 / 400 with its own. Give each generated ApiErrors"
                    + " @Order(Ordered.LOWEST_PRECEDENCE - 1), or this advice an @Order of its own after that"
                    + " (elasticore-rule-guide.md, API error responses).");
        }
        return out;
    }

    /**
     * A migration check's: by DTO class, its fields the 3.0 mapper does not
     * copy to the entity because the server sets them - @readonly / @noinput,
     * on the entity's field (every DTO of it) or on the DTO's own (issue 487).
     */
    private final Map<String, java.util.Set<String>> serverSetFields =
            new java.util.TreeMap<String, java.util.Set<String>>();

    /** The DTO's fields this mapper section took the reverse write of away for being @readonly / @noinput. */
    private void noteServerSet(String dtoName, EntitySpec spec, SourceCode code) {
        List<io.elasticore.base.model.pub.rules.FieldSpec> fields =
                new ArrayList<io.elasticore.base.model.pub.rules.FieldSpec>(spec.allFields());
        fields.addAll(spec.dtoFields());
        for (io.elasticore.base.model.pub.rules.FieldSpec f : fields) {
            if (!io.elasticore.base.model.pub.rules.base.WriteGuardRules.serverSet(f)
                    || !code.isSystemManaged(f.name())) continue;
            java.util.Set<String> names = serverSetFields.get(dtoName);
            if (names == null) {
                names = new java.util.TreeSet<String>();
                serverSetFields.put(dtoName, names);
            }
            names.add(f.name());
        }
    }

    /**
     * The first 3.0 build of a project 2.x generated (issue 487): code of the
     * developer's that sets a @readonly / @noinput field on a DTO - which the
     * 2.x mapper copied to the entity, so save / update stored it, and the 3.0
     * mapper does not. Read off the files as they are; in a file 2.x generated,
     * only the lines the code 2.x generates for it does not have.
     */
    private void checkServerSetWrites() {
        if (upgradeBases == null || serverSetFields.isEmpty()) return;
        Map<String, String> bases = new java.util.TreeMap<String, String>();
        Map<String, String> sources = sourcesAsTheyAre(bases);
        for (String message : serverSetWrites(serverSetFields, sources, bases)) {
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            preview.note(message);
        }
    }

    /**
     * A service or controller 2.x wrote whose search answers a List, which this build writes with a Page (issue
     * 570): said with the lines of the developer's that call it.
     */
    private void checkPagedSearches() {
        Map<String, String> disk = new java.util.TreeMap<String, String>();
        Map<String, String> written = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> en : preview.written().entrySet()) {
            String text = readLf(en.getKey());
            if (text == null) continue;
            disk.put(relative(en.getKey()), text);
            written.put(relative(en.getKey()), en.getValue());
        }
        Map<String, String> bases = new java.util.TreeMap<String, String>();
        Map<String, String> sources = sourcesAsTheyAre(bases);
        for (String message : PagedSearches.of(disk, written, sources, bases)) {
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            preview.note(message);
        }
    }

    /**
     * The project's sources by relative path, as they are on disk, for a check of the developer's code - and, put into
     * bases, the code 2.x generates for those it generated, whose lines are not the developer's.
     */
    private Map<String, String> sourcesAsTheyAre(Map<String, String> bases) {
        Map<String, String> sources = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> en : projectSources().entrySet()) {
            File f = en.getKey();
            // The file as it is: for one the build would write, the sources hold what it would leave.
            String disk = preview.written().containsKey(f) ? readLf(f) : en.getValue();
            if (disk == null) continue;
            String rel = relative(f);
            String base = upgradeBases == null ? null : upgradeBases.get(rel);
            // Stamped by 2.x, and not what its code of today generates: no base to tell its lines from.
            if (base == null && disk.startsWith("//ecd:")) continue;
            sources.put(rel, disk);
            if (base != null) bases.put(rel, base);
        }
        return sources;
    }

    /**
     * The messages for setters of server-set fields called on a DTO: by
     * relative path, the fields of each DTO class, the sources, and - for a
     * file 2.x generated - the code 2.x generates for it, whose lines are not
     * the developer's. A call counts on a variable the source declares of the
     * DTO's type: Java dto.setDeptCd( and Kotlin dto.deptCd = . By name, so
     * each is a line to check.
     */
    static java.util.List<String> serverSetWrites(
            Map<String, java.util.Set<String>> fieldsByDto, Map<String, String> sources, Map<String, String> bases) {
        java.util.List<String> out = new ArrayList<String>();
        for (String[] hit : settersFound(fieldsByDto, sources, bases)) {
            out.add("[elcore3] " + hit[0] + ": sets " + hit[1] + " on a " + hit[2]
                    + " - @readonly / @noinput, which the 3.0 code does not copy from a DTO to the entity: save"
                    + " and update no longer store what is set there. Check each; a value the server decides"
                    + " goes on the entity, in the service's beforeSave(entity, request)"
                    + " (elasticore-migration-guide.md).");
        }
        return out;
    }

    /** Per source and DTO class: the path, the fields set with their lines, the DTO. */
    private static java.util.List<String[]> settersFound(
            Map<String, java.util.Set<String>> fieldsByDto, Map<String, String> sources, Map<String, String> bases) {
        // Per DTO, once: how a source declares a variable of it, and which field each setter name sets.
        Map<String, java.util.regex.Pattern[]> declarations =
                new java.util.HashMap<String, java.util.regex.Pattern[]>();
        Map<String, Map<String, String>> setters = new java.util.HashMap<String, Map<String, String>>();
        for (Map.Entry<String, java.util.Set<String>> dto : fieldsByDto.entrySet()) {
            declarations.put(dto.getKey(), declarationsOf(dto.getKey()));
            Map<String, String> bySetter = new java.util.HashMap<String, String>();
            for (String field : dto.getValue()) {
                bySetter.put(Character.toUpperCase(field.charAt(0)) + field.substring(1), field);
            }
            setters.put(dto.getKey(), bySetter);
        }
        java.util.List<String[]> out = new ArrayList<String[]>();
        for (Map.Entry<String, String> src : sources.entrySet()) {
            String text = null;
            String[] lines = null;
            java.util.Set<String> generated = null;
            for (Map.Entry<String, java.util.Set<String>> dto : fieldsByDto.entrySet()) {
                // A source that never names the DTO declares no variable of it.
                if (src.getValue().indexOf(dto.getKey()) < 0) continue;
                if (text == null) {
                    text = blankComments(src.getValue());
                    lines = text.split("\n", -1);
                    generated = linesOf(bases.get(src.getKey()));
                }
                java.util.Set<String> variables = variablesOf(declarations.get(dto.getKey()), text);
                if (variables.isEmpty()) continue;
                Map<String, String> bySetter = setters.get(dto.getKey());
                java.util.List<String> fieldNames = new ArrayList<String>();
                for (String field : dto.getValue()) fieldNames.add(java.util.regex.Pattern.quote(field));
                java.util.List<String> setterNames = new ArrayList<String>();
                for (String setter : bySetter.keySet()) setterNames.add(java.util.regex.Pattern.quote(setter));
                // dto.setDeptCd( or dto.deptCd = , for every field of the DTO at once.
                java.util.regex.Pattern sets = java.util.regex.Pattern.compile("\\b(?:" + String.join("|", variables)
                        + ")\\s*\\.\\s*(?:set(" + String.join("|", setterNames) + ")\\s*\\(|("
                        + String.join("|", fieldNames) + ")\\s*=(?!=))");
                java.util.List<String> hits = new ArrayList<String>();
                for (int i = 0; i < lines.length; i++) {
                    if (generated.contains(lines[i].trim())) continue;
                    java.util.regex.Matcher m = sets.matcher(lines[i]);
                    while (m.find()) {
                        hits.add((m.group(1) != null ? bySetter.get(m.group(1)) : m.group(2)) + " (line " + (i + 1)
                                + ")");
                    }
                }
                if (hits.isEmpty()) continue;
                out.add(new String[] {src.getKey(), String.join(", ", hits), dto.getKey()});
            }
        }
        return out;
    }

    /** How a source declares a variable of a type: Java "Dto name" and var name = new Dto, Kotlin name: Dto and = Dto(. */
    static java.util.regex.Pattern[] declarationsOf(String type) {
        String t = java.util.regex.Pattern.quote(type);
        return new java.util.regex.Pattern[] {
            java.util.regex.Pattern.compile("\\b" + t + "(?:\\s*<[^<>]*>)?\\s+([A-Za-z_$][\\w$]*)\\s*[=;,):]"),
            java.util.regex.Pattern.compile("\\bvar\\s+([A-Za-z_$][\\w$]*)\\s*=\\s*new\\s+" + t + "\\b"),
            java.util.regex.Pattern.compile("\\b([A-Za-z_][\\w]*)\\s*:\\s*" + t + "\\b(?!\\s*\\()"),
            java.util.regex.Pattern.compile("\\bva[lr]\\s+([A-Za-z_][\\w]*)\\s*=\\s*" + t + "\\s*\\(")
        };
    }

    /** The names a source declares by these patterns, quoted for a pattern. */
    static java.util.Set<String> variablesOf(java.util.regex.Pattern[] declarations, String text) {
        java.util.Set<String> names = new java.util.TreeSet<String>();
        for (java.util.regex.Pattern declaration : declarations) {
            java.util.regex.Matcher m = declaration.matcher(text);
            while (m.find()) names.add(java.util.regex.Pattern.quote(m.group(1)));
        }
        return names;
    }

    /** The lines of a text, trimmed - those of the code 2.x generates for a file; none for null. */
    static java.util.Set<String> linesOf(String text) {
        java.util.Set<String> lines = new java.util.HashSet<String>();
        if (text != null) {
            for (String l : text.replace("\r\n", "\n").split("\n", -1)) lines.add(l.trim());
        }
        return lines;
    }

    /** The source with its comments blanked, their line breaks kept: a line number stays the line's. */
    static String blankComments(String text) {
        java.util.regex.Matcher m = COMMENT.matcher(text);
        StringBuilder b = new StringBuilder();
        int last = 0;
        while (m.find()) {
            String breaks = m.group().replaceAll("[^\\n]", "");
            b.append(text, last, m.start()).append(breaks.isEmpty() ? " " : breaks);
            last = m.end();
        }
        return b.append(text.substring(last)).toString();
    }

    /**
     * A migration check whose run writes a new XxxApiErrors (issue 486): the
     * advice classes of the application's that cover the package it answers
     * for and come after it - no @Order, or the lowest. For the controllers
     * there, the application's own among them, the generated one then answers
     * first, and the status and body a client reads change. Said, with the two
     * ways out.
     */
    private void checkNewApiErrors() {
        Map<String, String> written = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> w : preview.written().entrySet()) {
            if (!w.getKey().isFile()) written.put(relative(w.getKey()), w.getValue());
        }
        Map<String, String> byPath = new java.util.TreeMap<String, String>();
        for (Map.Entry<File, String> en : projectSources().entrySet()) byPath.put(relative(en.getKey()), en.getValue());
        for (String message : answeredBefore(written, byPath)) {
            io.elasticore.base.util.ConsoleLog.printWarn(message);
            notes.add(message);
            preview.note(message);
        }
    }

    /**
     * The messages for advice of the application's that a generated ApiErrors
     * the run writes anew answers before, one for each advice: by relative
     * path, the files the run writes that are not there yet, and the project's
     * sources. An advice counts when it is in src/main (Spring Boot leaves a
     * test's out of its scan), handles an exception (@ExceptionHandler, or a
     * ResponseEntityExceptionHandler), comes after the generated one or ties
     * with it, and covers its package - or may: a scope not written out as
     * names cannot be read here.
     */
    static java.util.List<String> answeredBefore(Map<String, String> written, Map<String, String> sources) {
        // Each new generated advice: its name, path and package.
        java.util.List<String[]> generated = new ArrayList<String[]>();
        for (Map.Entry<String, String> g : written.entrySet()) {
            String name = baseName(new File(g.getKey()));
            if (!name.endsWith("ApiErrors")) continue;
            String text = withoutComments(g.getValue());
            if (!text.contains("RequestShapeErrors") || !ADVICE.matcher(text).find()) continue;
            generated.add(new String[] {name, g.getKey(), quotedPackageOf(g.getValue())});
        }
        java.util.List<String> out = new ArrayList<String>();
        if (generated.isEmpty()) return out;
        for (Map.Entry<String, String> s : sources.entrySet()) {
            String path = s.getKey();
            if (!("/" + path.replace('\\', '/')).contains("/src/main/")
                    || !s.getValue().contains("ControllerAdvice")) {
                continue;
            }
            String own = withoutComments(s.getValue());
            java.util.regex.Matcher advice = ADVICE_ARGUMENTS.matcher(own);
            if (!advice.find()) continue;
            String ownName = baseName(new File(path));
            // Another domain's generated one: one of the same order, not the application's.
            if (ownName.endsWith("ApiErrors") && own.contains("RequestShapeErrors")) continue;
            // A body envelope or a binder only: it answers no exception, so nothing changes for it.
            if (!own.contains("@ExceptionHandler")
                    && !EXCEPTION_HANDLER_BASE.matcher(own).find()) continue;
            int order = orderAgainstGenerated(own);
            if (order == ORDERED_BEFORE) continue;
            java.util.List<String[]> covered = new ArrayList<String[]>();
            java.util.List<String[]> mayCover = new ArrayList<String[]>();
            for (String[] g : generated) {
                Scope scope = covers(advice.group(1), own, g[2]);
                if (scope == Scope.COVERS) covered.add(g);
                else if (scope == Scope.MAY) mayCover.add(g);
            }
            boolean may = covered.isEmpty();
            java.util.List<String[]> met = may ? mayCover : covered;
            if (met.isEmpty()) continue;
            out.add(answeredBeforeMessage(path, ownName, order == TIED, may, met));
        }
        return out;
    }

    /** The note for one advice of the application's and the new generated ones it meets: name, path, package. */
    private static String answeredBeforeMessage(
            String path, String ownName, boolean tied, boolean may, java.util.List<String[]> met) {
        boolean one = met.size() == 1;
        java.util.Set<String> packages = new java.util.LinkedHashSet<String>();
        java.util.List<String> adds = new ArrayList<String>();
        for (String[] g : met) {
            packages.add(g[2]);
            adds.add(g[0] + (one ? " there" : "") + " (" + g[1] + ")");
        }
        String it = one ? "it" : "they";
        String handles = one ? "it handles" : "they handle";
        String its = one ? "its" : "their";
        return "[elcore3] " + path + ": an advice of yours "
                + (tied
                        ? "at @Order(Ordered.LOWEST_PRECEDENCE - 1), the generated advice's own order,"
                        : "with no @Order (or the lowest)")
                + " that " + (may ? "may cover " : "covers ") + String.join(", ", packages)
                + (may ? " (its scope is not written out as package or class names)" : "")
                + ". This build adds " + String.join(", ", adds) + (one ? "" : " there")
                + " at @Order(Ordered.LOWEST_PRECEDENCE - 1): for the controllers in "
                + (one ? met.get(0)[2] : "those packages") + " and below, yours too, "
                + (tied
                        ? "the two orders are the same and Spring consults the advice in no set order, so the"
                                + " exceptions " + handles + " - not found, conflicts, invalid values - may get " + its
                        : it + (one ? " answers" : " answer") + " first, so the exceptions " + handles
                                + " - not found, conflicts, invalid values - get " + its)
                + " status and problem body, not yours. To keep yours, give " + ownName
                + " @Order(Ordered.LOWEST_PRECEDENCE - 2), or switch the generated file" + (one ? "" : "s")
                + " off with suppress: [spring-api-errors] (elasticore-migration-guide.md).";
    }

    /** An advice annotation and what is inside its parentheses (group 1, null without). */
    private static final java.util.regex.Pattern ADVICE_ARGUMENTS = java.util.regex.Pattern.compile(
            "@(?:org\\.springframework\\.web\\.bind\\.annotation\\.)?(?:Rest)?ControllerAdvice\\b"
                    + "(?:\\s*\\(([^)]*)\\))?");

    /** An advice that handles exceptions by extending Spring MVC's base class, Java or Kotlin. */
    private static final java.util.regex.Pattern EXCEPTION_HANDLER_BASE =
            java.util.regex.Pattern.compile("(?:\\bextends|:)\\s*(?:[\\w.]+\\.)?ResponseEntityExceptionHandler\\b"
                    + "|,\\s*(?:[\\w.]+\\.)?ResponseEntityExceptionHandler\\s*\\(");

    private static final java.util.regex.Pattern QUOTED_NAME = java.util.regex.Pattern.compile("\"([\\w.]+)\"");
    private static final java.util.regex.Pattern CLASS_NAME =
            java.util.regex.Pattern.compile("([\\w.$]+)\\s*(?:\\.class|::class)");

    /** The attributes of @RestControllerAdvice / @ControllerAdvice that select controllers; name does not. */
    private static final java.util.Set<String> SELECTORS = new java.util.HashSet<String>(
            java.util.Arrays.asList("value", "basePackages", "basePackageClasses", "assignableTypes", "annotations"));

    /** Whether an advice answers for the controllers of a package: yes, no, or it may - its scope is not names. */
    private enum Scope {
        COVERS,
        MAY,
        NOT
    }

    /**
     * Whether an advice with these arguments answers for controllers in the
     * package or below it. Spring takes a controller any selector names: its
     * package (basePackages, value, basePackageClasses - one over the package
     * or under it), its type (assignableTypes - read as the package of the
     * type), or an annotation it carries (RestController, Controller). With no
     * selector, or only empty ones, every controller. A selector whose value is
     * not a name - a constant - may cover it.
     */
    private static Scope covers(String arguments, String source, String pkg) {
        if (arguments == null || arguments.trim().isEmpty()) return Scope.COVERS;
        boolean selects = false;
        boolean unread = false;
        for (String part : topLevel(arguments)) {
            int eq = part.indexOf('=');
            String key = eq < 0 ? "value" : part.substring(0, eq).trim();
            if (!SELECTORS.contains(key)) continue;
            String value = (eq < 0 ? part : part.substring(eq + 1)).trim();
            String inner = value.replaceAll("^(?:arrayOf\\s*\\(|[\\[{])", "")
                    .replaceAll("[)\\]}]$", "")
                    .trim();
            for (String item : topLevel(inner)) {
                selects = true;
                boolean names = key.equals("value") || key.equals("basePackages");
                java.util.regex.Matcher m = (names ? QUOTED_NAME : CLASS_NAME).matcher(item);
                if (!m.matches()) {
                    unread = true;
                } else if (names || key.equals("basePackageClasses")) {
                    String p = names ? m.group(1) : packageOfClass(m.group(1), source);
                    if (p.equals(pkg) || pkg.startsWith(p + ".") || p.startsWith(pkg + ".")) return Scope.COVERS;
                } else if (key.equals("assignableTypes")) {
                    String p = packageOfClass(m.group(1), source);
                    if (p.equals(pkg) || p.startsWith(pkg + ".")) return Scope.COVERS;
                } else {
                    String simple = m.group(1).substring(m.group(1).lastIndexOf('.') + 1);
                    if (simple.equals("RestController") || simple.equals("Controller")) return Scope.COVERS;
                }
            }
        }
        if (!selects) return Scope.COVERS;
        return unread ? Scope.MAY : Scope.NOT;
    }

    /** The parts of an annotation's arguments between the commas outside braces, brackets and parentheses. */
    private static java.util.List<String> topLevel(String arguments) {
        java.util.List<String> parts = new ArrayList<String>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < arguments.length(); i++) {
            char c = arguments.charAt(i);
            if (c == '{' || c == '[' || c == '(') depth++;
            else if (c == '}' || c == ']' || c == ')') depth--;
            else if (c == ',' && depth == 0) {
                parts.add(arguments.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(arguments.substring(start));
        java.util.List<String> out = new ArrayList<String>();
        for (String p : parts) if (!p.trim().isEmpty()) out.add(p.trim());
        return out;
    }

    /** The package of a class a source names: its full name, its import, or the source's own package. */
    private static String packageOfClass(String reference, String source) {
        int dot = reference.lastIndexOf('.');
        if (dot > 0 && Character.isLowerCase(reference.charAt(0))) return reference.substring(0, dot);
        java.util.regex.Matcher imported = java.util.regex.Pattern.compile(
                        "(?m)^\\s*import\\s+([\\w.]+)\\." + java.util.regex.Pattern.quote(reference) + "\\s*;?\\s*$")
                .matcher(source);
        return imported.find() ? imported.group(1) : quotedPackageOf(source);
    }

    private static final java.util.regex.Pattern CLASS_DECLARATION =
            java.util.regex.Pattern.compile("(?<![.:\\w])(?:class|object)\\s+[A-Za-z_$]");
    private static final java.util.regex.Pattern COMMENT =
            java.util.regex.Pattern.compile("/\\*.*?\\*/|//[^\\n]*", java.util.regex.Pattern.DOTALL);

    /**
     * The source without its comments, so a word in a comment - "in this
     * class", "with no @Order (...)" - is not read as the declaration.
     */
    static String withoutComments(String text) {
        return COMMENT.matcher(text).replaceAll(" ");
    }

    /** No @Order on the class, or the lowest precedence: last in line. */
    private static boolean lastInLine(String text) {
        return orderAgainstGenerated(text) == LAST;
    }

    /** Where an advice stands against a generated ApiErrors (LOWEST_PRECEDENCE - 1). */
    private static final int LAST = 1;

    private static final int TIED = 0;
    private static final int ORDERED_BEFORE = -1;

    /**
     * Where an advice's order puts it against a generated ApiErrors: LAST (no
     * order annotation, or the lowest), TIED (LOWEST_PRECEDENCE - 1, the
     * generated one's: Spring consults the two in no set order), or
     * ORDERED_BEFORE - another order, or one the source does not write as an
     * order annotation (a priority, Ordered implemented), which is taken as
     * the developer's choice.
     */
    private static int orderAgainstGenerated(String text) {
        java.util.regex.Matcher cls = CLASS_DECLARATION.matcher(text);
        boolean declared = cls.find();
        String head = declared ? text.substring(0, cls.start()) : text;
        if (head.contains("@Priority")) return ORDERED_BEFORE;
        if (declared) {
            int body = text.indexOf('{', cls.start());
            String declaration = text.substring(cls.start(), body < 0 ? text.length() : body);
            if (java.util.regex.Pattern.compile("\\bOrdered\\b")
                    .matcher(declaration)
                    .find()) return ORDERED_BEFORE;
        }
        java.util.regex.Matcher m = ORDER.matcher(head);
        String order = null;
        while (m.find()) order = m.group(1).replaceAll("\\s", "");
        if (order == null) return LAST;
        if (order.endsWith("LOWEST_PRECEDENCE")
                || order.endsWith(String.valueOf(Integer.MAX_VALUE))
                || order.endsWith("Integer.MAX_VALUE")) {
            return LAST;
        }
        if (order.endsWith("LOWEST_PRECEDENCE-1")
                || order.endsWith(String.valueOf(Integer.MAX_VALUE - 1))
                || order.endsWith("Integer.MAX_VALUE-1")) {
            return TIED;
        }
        return ORDERED_BEFORE;
    }

    private void keptInUse(String rel, File user) {
        String message = "[elcore3] " + rel + " is no longer generated, but " + relative(user)
                + " still uses it - kept; it goes on a later run once nothing uses it.";
        io.elasticore.base.util.ConsoleLog.printWarn(message);
        notes.add(message);
    }

    /** The Java and Kotlin sources under src of the project and its modules, by canonical file. */
    private Map<File, String> projectSources() {
        if (heldSources != null) return heldSources;
        java.util.Set<File> roots = new java.util.LinkedHashSet<File>();
        roots.add(canonical(new File(projectRoot, "src")));
        if (domainRoot != null) roots.add(canonical(new File(domainRoot, "src")));
        for (String r : moduleRoots.values()) roots.add(canonical(new File(r, "src")));
        Map<File, String> sources = new java.util.LinkedHashMap<File, String>();
        for (File root : roots) sourcesUnder(root, sources);
        // A migration check wrote nothing: a source is what the build would leave in it.
        if (preview != null) {
            for (Map.Entry<File, String> w : preview.written().entrySet()) {
                if (sources.containsKey(w.getKey())) sources.put(w.getKey(), w.getValue());
            }
        }
        return sources;
    }

    /** A source as it was read, and the time and size it had: read again only where one of them is another. */
    private static final class ReadSource {
        final String text;
        final java.nio.file.attribute.FileTime changed;
        final long size;

        ReadSource(String text, java.nio.file.attribute.FileTime changed, long size) {
            this.text = text;
            this.changed = changed;
            this.size = size;
        }
    }

    /** The sources read so far. The contract tests of each domain ask for all of them. */
    private final Map<File, ReadSource> readSources = new java.util.HashMap<File, ReadSource>();

    /** A file changed this short a time ago may change once more without its time telling: it is not kept. */
    private static final long MAY_CHANGE_UNSEEN_MILLIS = 100;

    /**
     * Whether a later change of a file has another time than the one it has now. A time in whole seconds, as JDK 8 gives
     * it on macOS, stands for every change within its second.
     */
    static boolean everyChangeShows(long changed, long now) {
        return now - changed > MAY_CHANGE_UNSEEN_MILLIS + (changed % 1000 == 0 ? 1000 : 0);
    }

    /** Adds the sources under a canonical directory. */
    private void sourcesUnder(File root, Map<File, String> sources) {
        if (!root.isDirectory()) return;
        try {
            java.nio.file.Files.walkFileTree(root.toPath(), new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(
                        java.nio.file.Path path, java.nio.file.attribute.BasicFileAttributes attributes) {
                    File f = path.toFile();
                    String n = f.getName();
                    if (n.endsWith(".java") || n.endsWith(".kt")) source(f, attributes, sources);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // what could be read is used; a source missed only lets a file go
        }
    }

    private void source(File f, java.nio.file.attribute.BasicFileAttributes attributes, Map<File, String> sources) {
        // Below a canonical directory only a link has another name.
        if (!attributes.isRegularFile()) {
            if (!f.isFile()) return;
            File c = canonical(f);
            String text = sources.containsKey(c) ? null : readLf(f);
            if (text != null) sources.put(c, text);
            return;
        }
        if (sources.containsKey(f)) return;
        ReadSource read = readSources.get(f);
        if (read == null || read.size != attributes.size() || !read.changed.equals(attributes.lastModifiedTime())) {
            long now = System.currentTimeMillis();
            String text = readLf(f);
            if (text == null) return;
            read = new ReadSource(text, attributes.lastModifiedTime(), attributes.size());
            if (everyChangeShows(read.changed.toMillis(), now)) readSources.put(f, read);
            else readSources.remove(f);
        }
        sources.put(f, read.text);
    }

    /**
     * A migration check's sources once nothing more is written or removed: the
     * checks that follow the generation read them from here, not each from
     * the disk again. Null until then.
     */
    private Map<File, String> heldSources;

    /**
     * The sources that use a class: name it, or - for a repository - call
     * the domain helper's getter of it (helper.getCode()), which goes with it.
     */
    java.util.List<String> usersOf(File file, Map<File, String> sources, java.util.Set<File> going) {
        File f = canonical(file);
        String cls = baseName(f);
        java.util.regex.Pattern names =
                java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(cls) + "\\b");
        java.util.regex.Pattern getter = cls.endsWith("Repository")
                ? java.util.regex.Pattern.compile(
                        "\\.get" + java.util.regex.Pattern.quote(cls.substring(0, cls.length() - "Repository".length()))
                                + "\\(\\)")
                : null;
        String own = sources.get(f);
        if (own == null) own = readLf(f);
        String pkg = own == null ? "" : packageOf(own);
        // helper.getCode() counts in a source that names a domain helper, not order.getCode() anywhere.
        java.util.regex.Pattern helper = java.util.regex.Pattern.compile("\\w+RepositoryHelper\\b");
        java.util.Set<String> users = new java.util.TreeSet<String>();
        for (Map.Entry<File, String> src : sources.entrySet()) {
            if (src.getKey().equals(f) || going.contains(src.getKey())) continue;
            String t = src.getValue();
            // A name counts where the source can see the class, as stillUsed reads it.
            boolean named = names.matcher(t).find()
                    && (pkg.equals(packageOf(t))
                            || (!pkg.isEmpty() && (t.contains(pkg + "." + cls) || t.contains("import " + pkg + ".*"))));
            boolean called = getter != null
                    && getter.matcher(t).find()
                    && helper.matcher(t).find();
            if (named || called) users.add(relative(src.getKey()));
        }
        return new ArrayList<String>(users);
    }

    private static String packageOf(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)").matcher(text);
        return m.find() ? m.group(1) : "";
    }

    private static File canonical(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException e) {
            return f.getAbsoluteFile();
        }
    }

    private boolean ownsDirectory(File dir) {
        String d = dir.getAbsolutePath().replace('\\', '/');
        java.util.List<String> roots = new java.util.ArrayList<String>();
        roots.add(new File(projectRoot).getAbsolutePath());
        if (domainRoot != null) roots.add(new File(domainRoot).getAbsolutePath());
        for (String r : moduleRoots.values()) roots.add(new File(r).getAbsolutePath());
        // Without a module list, a redirected module is someone else's too.
        boolean multiModule = !moduleRoots.isEmpty();
        String project = roots.get(0).replace('\\', '/');
        for (String r : roots) {
            String root = r.replace('\\', '/');
            if (!multiModule && !root.equals(project)) continue;
            if (!d.startsWith(root + "/")) continue;
            // A module nested inside the project root is only the project's
            // when the run knows the modules.
            if (!multiModule && root.equals(project)) {
                String rest = d.substring(root.length() + 1);
                if (!rest.startsWith("src/")) return false;
            }
            return true;
        }
        return false;
    }

    /** Whether f is XxxBase and a kept Xxx beside it still extends it. */
    static boolean stillExtended(File f) {
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String cls = name.substring(0, dot);
        if (!cls.endsWith("Base")) return false;
        File sibling = new File(f.getParentFile(), cls.substring(0, cls.length() - 4) + name.substring(dot));
        if (!sibling.isFile()) return false;
        try {
            String s = new String(java.nio.file.Files.readAllBytes(sibling.toPath()), StandardCharsets.UTF_8);
            return extendsBase(s, cls.substring(0, cls.length() - 4), name.endsWith(".kt"));
        } catch (IOException e) {
            return true;
        }
    }

    private String relative(File f) {
        String p = f.getAbsolutePath().replace('\\', '/');
        String root = new File(projectRoot).getAbsolutePath().replace('\\', '/');
        if (p.startsWith(root + "/")) return p.substring(root.length() + 1);
        // A canonical file (stillUsed's) under a root given another way: through
        // a link, /var for /private/var on macOS, an 8.3 short name on Windows.
        String c = canonical(f).getPath().replace('\\', '/');
        String croot = canonical(new File(projectRoot)).getPath().replace('\\', '/');
        return c.startsWith(croot + "/") ? c.substring(croot.length() + 1) : p;
    }

    /** What was generated last (elasticore.merge), or null when the project does not merge. */
    private GeneratedCache cache;

    /** A validation, a migration check or a listing: the base is read, never saved. */
    private boolean readOnly;

    /** The run of this JVM that holds a cache, for run() to save it whatever ends the run. */
    private static RulesGenRunner merging;

    /** While twoXBases runs: what each file would be, by cache key, instead of writing it. */
    private static Map<String, String> captured;

    /**
     * elcoreMigrationCheck: the next build - the first 3.0 build of a project
     * 2.x generated, or the 3.1 build of one 3.x generated (issue 406) - run
     * with nothing written - no source, no delete, no cache, no DDL - and a
     * report of what it would do (build/elasticore/migration-check.md).
     */
    static final String PROP_MIGRATION_CHECK = "elasticore.migration.check";

    /**
     * elcoreValidate: the build as configured, run with nothing written, failing
     * when the DSL does not pass or the project's generated files are not what
     * the DSL generates now (build/elasticore/validate.md). For a CI step.
     */
    static final String PROP_VALIDATE = "elasticore.validate";

    /** With elcoreValidate: a DSL warning fails it too (-Pstrict). */
    static final String PROP_VALIDATE_STRICT = "elasticore.validate.strict";

    /**
     * Where elcoreMigrationCheck and elcoreValidate write, when they fail, the
     * first reason and the report's path - one line each - for the Gradle
     * plugin to fail the task with, rather than with the exit value alone
     * (issue 481). Unset, nothing is written.
     */
    static final String PROP_FAILURE_FILE = "elasticore.failure.file";

    /**
     * Why a migration check failed after the generation succeeded - a file the
     * checks that follow could not read: the first note said since then, or
     * the count when there is none.
     */
    static String afterTheGeneration(int failed, List<String> notes, int from) {
        return notes.size() > from ? notes.get(from) : failed + " file(s) could not be checked after the generation";
    }

    /** Writes why the check failed where the build asked for it (PROP_FAILURE_FILE); report null: none written. */
    private static void writeFailure(String reason, File report) {
        String path = System.getProperty(PROP_FAILURE_FILE);
        if (path == null || path.trim().isEmpty()) return;
        MigrationPreview.write(
                new File(path.trim()),
                reason.replace("\r", "").replace('\n', ' ') + "\n" + (report == null ? "" : report.getPath()) + "\n");
    }

    /** While the migration check runs: what the run would do, gathered instead of done. */
    private static MigrationPreview preview;

    /** For a project moving from the code 2.x generates: that code, by cache key - bases to confirm by hash. */
    private Map<String, String> upgradeBases;

    /**
     * The code 2.x generates for this project as its model is now, by cache
     * key: a run of the 2.x bundle inside this run that writes nothing. Its
     * texts are bases only where a stamp's hash says so (confirmedBase) - the
     * code a 2.x project was generated with, before the developer edited it.
     */
    private static Map<String, String> twoXBases(String basePath) {
        String[] keys = {
            // the modules' loader leaves the last module's folder here: the bases are named by the project's
            "elasticore.base.path",
            "elasticore.rules.v2",
            "elasticore.rules.v3",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.merge",
            "elasticore.ddl.databases",
            "elasticore.ddl.migration",
            "elasticore.ddl.only",
            io.elasticore.base.model.pub.rules.schema.DdlConfig.ERD,
            io.elasticore.base.model.pub.rules.schema.DdlConfig.SQUASH,
            "elasticore.rules.ts",
            "elasticore.rules.kt",
            "elasticore.rules.list",
            // the bases are what 2.x wrote, with its own package names
            RuntimePackages.PROPERTY,
            // and with its own table and column names
            io.elasticore.base.model.pub.rules.naming.PhysicalNames.DICTIONARY,
            io.elasticore.base.model.pub.rules.naming.PhysicalNames.TABLE,
            io.elasticore.base.model.pub.rules.naming.PhysicalNames.UNKNOWN_WORD,
            io.elasticore.base.model.pub.rules.naming.PhysicalNames.LETTER_CASE,
            // a migration check's: the bases are the 2.x code, generated as the 2.x code
            PROP_MIGRATION_CHECK,
            PROP_VALIDATE,
            PROP_VALIDATE_STRICT
        };
        Map<String, String> saved = new java.util.HashMap<String, String>();
        for (String k : keys) saved.put(k, System.getProperty(k));
        Object logs = io.elasticore.base.util.ConsoleLog.snapshot();
        List<String> failures = io.elasticore.base.model.pub.rules.ModelCheck.failures();
        java.io.PrintStream out = System.out;
        java.io.PrintStream err = System.err;
        Map<String, String> found = new java.util.HashMap<String, String>();
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", basePath);
            System.setProperty("elasticore.rules.v2", "true");
            System.setProperty("elasticore.merge", "false");
            java.io.PrintStream quiet = new java.io.PrintStream(new java.io.ByteArrayOutputStream());
            System.setOut(quiet);
            System.setErr(quiet);
            io.elasticore.base.util.ConsoleLog.mute(true);
            captured = found;
            generateAll(new String[0]);
        } catch (RuntimeException e) {
            found.clear();
        } finally {
            captured = null;
            io.elasticore.base.util.ConsoleLog.mute(false);
            System.setOut(out);
            System.setErr(err);
            for (String k : keys) {
                if (saved.get(k) == null) System.clearProperty(k);
                else System.setProperty(k, saved.get(k));
            }
            io.elasticore.base.util.ConsoleLog.restore(logs);
            io.elasticore.base.model.pub.rules.ModelCheck.reset();
            for (String f : failures) io.elasticore.base.model.pub.rules.ModelCheck.failSaid(f);
            SpecFactory.applicationSignIns(-1, null);
            SpecFactory.compatibleServer(false);
            // Said once per run: what that run said, this one says again.
            io.elasticore.base.model.pub.rules.SourceCode.resetWarnings();
        }
        return found;
    }

    /** The cache entries this run wrote or kept - the rest are stale after a whole run. */
    private final java.util.Set<String> mergedKeys = new java.util.HashSet<String>();

    /** Sources this merging run left to their stamp: edited, and their base not confirmed. */
    private final java.util.Set<String> stampKept = new java.util.TreeSet<String>();

    /** Sources a merging run found without a stamp and outside the cache: no base, so left as they are. */
    private final java.util.Set<String> unbased = new java.util.TreeSet<String>();

    /** How the merge went, for the summary: merged with edits, edits kept as they are, conflicts. */
    private int mergedWithEdits;
    private int keptAsYours;
    private int conflicts;

    /**
     * Whether this run merges: the 3.0 code does unless the build said
     * merge = false (elasticore.merge); the code 2.x generates keeps its
     * stamps, and stays byte for byte what 2.x wrote, unless it was asked.
     */
    static boolean merges(boolean v3, boolean kotlin) {
        String said = System.getProperty("elasticore.merge");
        if (said == null || said.trim().isEmpty()) return v3 || kotlin;
        return Boolean.parseBoolean(said.trim());
    }

    /**
     * Whether a file is merged as text rather than as a source: every file
     * but the Java and Kotlin sources, which mergesSource takes.
     */
    private boolean merges(ArtifactTarget out) {
        return cache != null && !"java".equals(out.extension()) && !"kt".equals(out.extension());
    }

    /** Whether a Java or Kotlin source is merged: by its imports as a set and its lines (ThreeWayMerge.mergeSource). */
    private boolean mergesSource(ArtifactTarget out) {
        return cache != null && ("java".equals(out.extension()) || "kt".equals(out.extension()));
    }

    /** The generate-once marker a skeleton carries: the developer's from the first write. */
    static final String OWNED_MARKER = "// Initially generated by ElastiCORE;";

    private static boolean owned(String content) {
        int at = content.indexOf(OWNED_MARKER);
        return at >= 0 && at < 300;
    }

    /**
     * A Java or Kotlin source, merged. True when it was dealt with; false
     * leaves it to the stamp's rules (write), which is what happens to a file
     * whose base cannot be known - stamped, edited, and no generation of the
     * generator this run has, or of the code 2.x generates, is what its
     * stamp's hash says was written.
     *
     * A generated file is merged as any other, conflicts failing the build. A
     * skeleton (generate-once) follows the DSL until it is edited, and after
     * that takes the DSL's changes where they merge cleanly; where they do
     * not, the developer's file is left as it is and the warnings a file of
     * theirs has always had say what the DSL now wants - never conflict
     * marks in code that is the developer's own.
     */
    /**
     * A file whose code of the developer's is in preserved blocks, put back
     * into the new text: the blocks keep their lines, not the imports above
     * them. An import the file had that the new text has not, and that a
     * block's line may need, is said - by the check in its report, by the
     * build as a warning - with where it goes: the header's preserved block.
     */
    private void blockImports(String key, String base, String asOnDisk, String written) {
        if (preview != null) {
            preview.merged(key, base, asOnDisk, written);
            return;
        }
        java.util.List<String> lost = MigrationPreview.dropped(base, asOnDisk, written);
        if (lost.isEmpty()) return;
        String message = "[elcore3] " + key + ": the code in its preserved blocks may need "
                + String.join(", ", lost) + ", which the generated code no longer imports - put the import(s) in the"
                + " header's preserved block (elasticore-migration-guide.md)";
        io.elasticore.base.util.ConsoleLog.printWarn(message);
        notes.add(message);
    }

    /**
     * Why a mapping cannot be applied to these domains, or null. A key names a
     * package of the runtime: one over a namespace of the project's would
     * rename the project. A value is the project's copy of the runtime: one
     * that is a namespace, or holds one, would put the runtime's packages
     * among the project's (its {@code entity} package beside the project's)
     * - and renaming back from it, when the mapping changes, would rename the
     * project's classes too. Every namespace of every domain is checked.
     */
    static String refusedByNamespaces(RuntimePackages mapping, java.util.Collection<ECoreModel> models) {
        // The keys first, then a value that is a namespace, then one that holds one: the plainest reason.
        for (int pass = 0; pass < 3; pass++) {
            for (ECoreModel m : models) {
                Map<String, String> namespaces = new java.util.TreeMap<String, String>(m.getNamespaceMap());
                for (Map.Entry<String, String> ns : namespaces.entrySet()) {
                    String pkg = ns.getValue() == null ? "" : ns.getValue().trim();
                    if (pkg.isEmpty()) continue;
                    String where =
                            pkg + ", the " + ns.getKey() + " namespace of domain '" + m.getInternalDomainName() + "'";
                    for (Map.Entry<String, String> en : mapping.mapping().entrySet()) {
                        String key = en.getKey();
                        String value = en.getValue();
                        if (pass == 0 && (pkg.equals(key) || pkg.startsWith(key + "."))) {
                            return "[elcore3] runtimePackages: the key '" + key + "' covers " + where
                                    + " - a key names a package of the ElastiCORE runtime, not one of the project's.";
                        }
                        if ((pass == 1 && pkg.equals(value)) || (pass == 2 && pkg.startsWith(value + "."))) {
                            return "[elcore3] runtimePackages: the value '" + value + "' of '" + key + "' "
                                    + (pass == 1 ? "is " : "holds ") + where + " - the copy of the runtime"
                                    + " goes in a package of its own, e.g. '" + value + ".runtime'.";
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * The mappings other than this run's that cached texts were renamed with
     * (GeneratedCache.mappingOf), by the spec the cache records - those a text
     * can be renamed back from. Each cached text carries its own: a run of one
     * domain, one that stopped half way, one whose model check failed, leave
     * every text paired with the mapping it was renamed with.
     */
    private final Map<String, RuntimePackages> reversible = new java.util.HashMap<String, RuntimePackages>();

    /** Every other mapping the cache holds that can be read: what the files may still name. */
    private final List<RuntimePackages> previousMappings = new ArrayList<RuntimePackages>();

    /** This run's mapping as the cache records it; empty: none. */
    private String currentSpec = "";

    /**
     * The mappings the cache's texts were renamed with, against this run's.
     * Compared as mappings, not as text. One that cannot be read, that a key
     * or value of it would rename the project by (refusedByNamespaces), or
     * that has no way back (two keys on one value), is said; its files are
     * renamed with this run's mapping only, and from then on recorded with it.
     */
    private void readCachedMappings(java.util.Collection<ECoreModel> models) {
        currentSpec = runtimePackages == null ? "" : runtimePackages.spec();
        cache.putMapping(currentSpec);
        List<String> changedFrom = new ArrayList<String>();
        for (String said : cache.mappingsHeld()) {
            RuntimePackages previous;
            try {
                previous = RuntimePackages.parse(said);
            } catch (IllegalArgumentException e) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + cache.path()
                        + " records a mapping that cannot be read ('" + said + "': " + e.getMessage() + ") - its files"
                        + " are renamed with this run's mapping only, and recorded with it from now on");
                continue;
            }
            if (previous == null || previous.spec().equals(currentSpec)) {
                if (previous != null) reversible.put(said, null);
                continue;
            }
            previousMappings.add(previous);
            String refused = refusedByNamespaces(previous, models);
            if (refused != null || previous.inverse() == null) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] runtimePackages: the files of the previous"
                        + " mapping " + previous.describe() + " are not renamed back from it - "
                        + (refused != null
                                ? refused.replace("[elcore3] runtimePackages: ", "")
                                : "it cannot be undone by name: two keys share a value, or one value is under another")
                        + " They are renamed with this run's mapping only, and recorded with it from now on;"
                        + " what still names the previous one is said at the end.");
                continue;
            }
            reversible.put(said, previous);
            changedFrom.add(previous.describe());
        }
        if (!changedFrom.isEmpty()) {
            System.out.println("[elcore3] runtime   : changed since the last run - " + String.join(" | ", changedFrom)
                    + "  =>  " + (runtimePackages == null ? "io.elasticore" : runtimePackages.describe())
                    + "; each merged file is renamed from the mapping it was written with");
        }
    }

    private static void addTo(Map<String, java.util.Set<String>> map, String key, String value) {
        java.util.Set<String> values = map.get(key);
        if (values == null) {
            values = new java.util.TreeSet<String>();
            map.put(key, values);
        }
        values.add(value);
    }

    /** Whether this run renames or reports runtime package names at all. */
    private boolean tracksRuntime() {
        return runtimePackages != null || !previousMappings.isEmpty();
    }

    /**
     * A text of a file - its cached base, or the file as it is - renamed as
     * this run's new text is: back from the mapping the cache records for that
     * file, when it is another one that can be undone, and on to this run's.
     * With this run's mapping alone otherwise; as it is without any; null for null.
     */
    private String renamed(String key, String text) {
        if (text == null) return null;
        String was = cache == null || key == null ? "" : cache.mappingOf(key);
        RuntimePackages previous = was.isEmpty() ? null : reversible.get(was);
        if (previous != null) return RuntimePackages.transit(text, previous, runtimePackages);
        return runtimePackages == null ? text : runtimePackages.rewrite(text);
    }

    /**
     * The generated text without runtimePackages' renaming - the text a stamp
     * of a 3.0 run before the setting has the hash of - or null when there is
     * no mapping, or no way back.
     */
    private String unrenamed(String generated) {
        if (runtimePackages == null) return null;
        RuntimePackages back = runtimePackages.inverse();
        return back == null ? null : back.rewrite(generated);
    }

    /**
     * withBlocks, and the blocks renamed: they come from a stamp's file, which
     * names io.elasticore; the text around them is renamed already.
     */
    private String withBlocksRenamed(String text, HashUtils.Response blocks) {
        if (blocks == null || runtimePackages == null) return withBlocks(text, blocks);
        return runtimePackages.rewrite(withCustomBlocks(text, blocks));
    }

    /**
     * The generated text without a line of the DSL that is new to the class and whose annotation the developer has
     * written on it: merged in, it would stand there twice, which does not compile. Theirs stays.
     */
    private String withoutTheirLines(String base, String disk, String generated, String cls) {
        String text = generated;
        for (String line : dslLines) {
            if (io.elasticore.base.model.pub.rules.ClassLines.hasSameName(base, cls, line)
                    || !io.elasticore.base.model.pub.rules.ClassLines.hasSameName(disk, cls, line)) continue;
            text = text.replaceFirst("(?m)^" + java.util.regex.Pattern.quote(line.trim()) + "\\n", "");
        }
        return text;
    }

    private boolean writeMergedSource(String label, ArtifactTarget out, File file, String key, String content) {
        String generated = content.replace("\r\n", "\n");
        boolean skeleton = owned(generated);
        String base = cache.get(key);
        if (upgradeBases == null && cache.existed()) noteSearchDto(key, base, generated);
        String disk = null;
        // Another file only in a run that writes nothing, for one the build would move here (MovedFiles).
        File at = along().onDisk(file);
        if (at.isFile()) {
            if (notUtf8(label, at, key)) return true;
            disk = readLf(at);
            if (disk == null) return false;
        }
        if (disk == null) {
            mergedKeys.add(key);
            if (writeLf(label, file, generated)) {
                cache.put(key, generated);
                wrote++;
                System.out.println(label + "  WROTE");
            }
            return true;
        }
        boolean stamped = false;
        HashUtils.Response blocks = null;
        // With blocks: the file as it was, blocks where the developer put them - what is
        // written where the run keeps the developer's text rather than making a new one.
        String asOnDisk = null;
        if (base == null) {
            HashUtils.Response st = readStatus(at);
            if (st == null || st.getEcd() == null || st.getPreSourceContent() == null) {
                // No stamp: the developer's - unless it is exactly what is generated now (renamed as it is).
                if (!renamed(key, disk).equals(generated)) return false;
                base = disk;
            } else {
                int eol = disk.indexOf('\n');
                String stamp = eol < 0 ? disk : disk.substring(0, eol);
                String stripped = disk.substring(eol + 1);
                if (st.getStatus() == HashUtils.NO_MODIFIED
                        || (st.getStatus() == HashUtils.UNTRACKED && neverEdited(st))) {
                    base = st.getPreSourceContent().replace("\r\n", "\n");
                } else if (st.getStatus() == HashUtils.UNTRACKED && !skeleton) {
                    // A managed file the developer marked as their own (the generate-once marker) and
                    // edited: theirs, whatever base a hash could confirm - the stamp's rules leave it,
                    // SKIP(user-owned), as the migration guide says of a 2.x gRPC client kept on 3.0
                    // (issue 485). A skeleton the developer edited is merged as before.
                    return false;
                } else {
                    // With runtimePackages the stamp's hash is of the text before the renaming: that, too.
                    base = confirmedBase(
                            stamp,
                            st.getEcd(),
                            generated,
                            unrenamed(generated),
                            upgradeBases == null ? null : upgradeBases.get(key));
                    if (base == null) return false;
                }
                disk = stripped;
                stamped = true;
                if (st.hasCustomizedScopeContent() && blocksPutBackWhole(stripped)) {
                    // The custom blocks are out of the hash, and out of this merge too: the text around
                    // them is merged, and they go back where the stamp's generator writes them on a
                    // rewrite. Merged as edits, wherever the developer put them, they conflicted with
                    // what the new text changes beside them - the closing line, the imports. A file
                    // whose blocks would not all come back as they are stays on the merge as edits.
                    disk = st.getPreSourceContent().replace("\r\n", "\n");
                    blocks = st;
                    asOnDisk = stripped;
                }
            }
        }
        // runtimePackages: the base and the file renamed as the new text is, so the merge sees the
        // developer's edits and the DSL's changes, not the renaming - which would conflict wherever
        // an edit is next to a runtime name. A renamed file is written even where nothing else changed.
        String asRead = disk;
        String asOnDiskRead = asOnDisk;
        base = renamed(key, base);
        disk = renamed(key, disk);
        asOnDisk = renamed(key, asOnDisk);
        // Renamed on disk by this run: the file is written, and the run says so.
        boolean renamedHere = !disk.equals(asRead) || (asOnDisk != null && !asOnDisk.equals(asOnDiskRead));
        // The same for the word open of a Kotlin entity (KotlinOpen), which every member of one takes, or gives back.
        boolean opened = false;
        if ("kt".equals(out.extension())) {
            String yours = KotlinOpen.asGenerated(disk, base, generated, out.fileName());
            opened = !yours.equals(disk);
            if (asOnDisk != null) asOnDisk = KotlinOpen.asGenerated(asOnDisk, base, generated, out.fileName());
            base = KotlinOpen.asGenerated(base, base, generated, out.fileName());
            disk = yours;
        }
        boolean rewrite = stamped || renamedHere || opened || !at.equals(file);
        mergedKeys.add(key);
        if (disk.equals(base)) {
            // Nor did the DSL change it: the file as it was, its blocks where they stand.
            String text = asOnDisk != null && base.equals(generated) ? asOnDisk : withBlocksRenamed(generated, blocks);
            if (asOnDisk != null) blockImports(key, base, asOnDisk, text);
            if ((rewrite || !disk.equals(generated)) && !writeLf(label, file, text)) return true;
            cache.put(key, generated);
            if (disk.equals(generated) && !rewrite) {
                unchanged++;
                System.out.println(label + "  UNCHANGED");
            } else {
                wrote++;
                System.out.println(label + "  WROTE");
            }
            return true;
        }
        if (io.elasticore.base.util.ThreeWayMerge.hasConflictMarks(disk)) {
            failed++;
            System.out.println(label + "  CONFLICT(unresolved)");
            notes.add("[elcore3] " + key + " still has conflict marks (<<<<<<< yours) - resolve them first");
            return true;
        }
        if (disk.equals(generated) || (base.equals(generated) && !opened)) {
            if (rewrite && !writeLf(label, file, asOnDisk != null ? asOnDisk : disk)) return true;
            cache.put(key, generated);
            if (renamedHere) {
                wrote++;
                System.out.println(label + "  RENAMED(your edits kept; the runtime's packages, runtimePackages)");
            } else {
                unchanged++;
                System.out.println(label + (disk.equals(generated) ? "  UNCHANGED" : "  UNCHANGED(your edits kept)"));
            }
            return true;
        }
        String merging = withoutTheirLines(base, disk, generated, out.fileName());
        io.elasticore.base.util.ThreeWayMerge.Result merged =
                io.elasticore.base.util.ThreeWayMerge.mergeSource(base, disk, merging);
        if (merged.conflicts() > 0 && asOnDisk != null) {
            // Conflict marks around the end of the file would leave a block put back there on one
            // side of them: a conflict is the merge with the blocks as edits, where they stand.
            merged = io.elasticore.base.util.ThreeWayMerge.mergeSource(base, asOnDisk, merging);
            disk = asOnDisk;
            blocks = null;
        }
        if (merged.conflicts() == 0 && blocks != null) {
            blockImports(key, base, asOnDisk, withBlocksRenamed(merged.text(), blocks));
        } else if (preview != null && merged.conflicts() == 0) {
            preview.merged(key, base, disk, merged.text());
        }
        if (merged.conflicts() == 0) {
            if (!writeLf(label, file, withBlocksRenamed(merged.text(), blocks))) return true;
            cache.put(key, generated);
            wrote++;
            mergedWithEdits++;
            System.out.println(label + "  MERGED(your edits kept)");
            return true;
        }
        if (skeleton) {
            // The developer's own code: left as it is, against the base it
            // was written from, so the next run tries again - renamed, with runtimePackages.
            if (rewrite && !writeLf(label, file, disk)) return true;
            cache.put(key, base);
            skipped++;
            keptAsYours++;
            System.out.println(label + "  KEPT(yours - the DSL's changes to it do not merge"
                    + (renamedHere ? "; the runtime's packages renamed" : "") + ")");
            notes.add("[elcore3] " + key + ": the DSL changes this file of yours where you changed it too ("
                    + merged.conflicts() + " place(s), at line(s) " + joinLines(merged.lines())
                    + ") - it is left as it is"
                    + (renamedHere ? " but for the runtime's package names (runtimePackages)" : "")
                    + "; take the changes over by hand");
            warnIfEndpointsDropped(out, disk, base, generated);
            warnIfEndpointsMissing(out, at, content);
            if ((v3 || kotlin) && !typescript) warnIfSignInLeft(out, at, content);
            warnIfConstructorDrifted(out, at, content);
            warnIfClassAnnotationsDrifted(out, at, content);
            warnIfBaseNotExtended(out, at, content);
            return true;
        }
        if (!writeLf(label, file, merged.text())) return true;
        cache.put(key, generated);
        failed++;
        conflicts++;
        System.out.println(label + "  CONFLICT");
        notes.add("[elcore3] " + key + ": " + merged.conflicts() + " place(s) where your edits and the DSL's"
                + " change the same lines - marked <<<<<<< yours / >>>>>>> elasticore in the file; resolve them"
                + " and run again");
        return true;
    }

    /** "12", "12, 40": where the conflicts of a kept file start. */
    static String joinLines(java.util.List<Integer> lines) {
        StringBuilder sb = new StringBuilder();
        for (Integer line : lines) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(line);
        }
        return sb.toString();
    }

    /**
     * The base of a stamped file that was edited: what was generated into it
     * then, if this run can produce it again - the text this generator writes
     * now, or, for a project moving from the code 2.x generates, that code.
     * Only a text whose hash is the one on the stamp is taken: a guessed base
     * would merge the wrong changes in silently.
     */
    static String confirmedBase(String stampLine, String ecd, String... candidates) {
        String version;
        try {
            version = HashUtils.getVersion(stampLine.trim());
        } catch (RuntimeException e) {
            return null;
        }
        for (String c : candidates) {
            if (c == null) continue;
            String text = c.endsWith("\n") ? c : c + "\n";
            try {
                if (HashUtils.checkHashCode(text, ecd, version)) return text;
            } catch (RuntimeException e) {
                // not this one
            }
        }
        return null;
    }

    /**
     * Whether a cache entry is this run's to call stale: the client run
     * (TypeScript) and the server run write into one project and one cache,
     * and neither produces the other's files.
     */
    private boolean ownsEntry(String key) {
        return key.endsWith(".ts") == typescript;
    }

    /** The files the cache holds, by absolute path; empty when this run does not merge. */
    private java.util.Set<String> cachedFiles() {
        java.util.Set<String> files = new java.util.HashSet<String>();
        if (cache == null) return files;
        for (String key : cache.paths()) files.add(absolute(new File(projectRoot, key)));
        return files;
    }

    private static String absolute(File f) {
        return f.getAbsoluteFile().toPath().normalize().toString().replace('\\', '/');
    }

    /** The file's path in the cache: relative to the project, or null outside it. */
    private String cacheKey(File file) {
        String p = absolute(file);
        String root = absolute(new File(projectRoot));
        return p.startsWith(root + "/") ? p.substring(root.length() + 1) : null;
    }

    /**
     * A generated file without a stamp, kept in step with the DSL and with
     * whatever the developer wrote into it.
     *
     * The base is what this generator wrote into the file last time, from the
     * cache. The developer's edits are what the file has and the base has
     * not; the DSL's are what the new text has and the base has not. Both are
     * kept - whatever kind of edit it was - unless they touch the same lines:
     * then the file gets git's conflict marks and the run fails, as a merge
     * would. The cache takes the new text either way, so the file, resolved,
     * is the developer's against it.
     */
    private void writeMerged(String label, File file, String key, String content) {
        writeMerged(label, file, key, content, false);
    }

    /**
     * overwritten: a file the generator used to write over on every run
     * (orm.xml, the messages) - on the project's first merging run, one it
     * finds is its own last output, not something to leave alone. Once there
     * is a cache, one it does not hold is treated as any other.
     */
    private void writeMerged(String label, File file, String key, String content, boolean overwritten) {
        mergedKeys.add(key);
        String generated = content.replace("\r\n", "\n");
        String base = cache.get(key);
        String disk = null;
        // Another file only in a run that writes nothing, for one the build would move here (MovedFiles).
        File at = along().onDisk(file);
        if (at.isFile()) {
            if (notUtf8(label, at, key)) return;
            disk = readLf(at);
            if (disk == null) {
                failed++;
                notes.add(key + ": cannot be read");
                System.out.println(label + "  ERROR cannot read " + key);
                return;
            }
        }
        if (disk == null) {
            if (writeLf(label, file, generated)) {
                cache.put(key, generated);
                wrote++;
                System.out.println(label + "  WROTE");
            }
            return;
        }
        boolean stamped = false;
        HashUtils.Response blocks = null;
        String asOnDisk = null;
        if (base == null) {
            // Written before the project merged: the stamp says whether it is
            // still what was generated then. That text is the base - custom
            // blocks are left out of the hash and out of the merge, and go back
            // where the stamp's generator writes them (writeMergedSource) - and
            // the stamp goes with this run.
            HashUtils.Response st = readStatus(at);
            if (st != null && st.getStatus() == HashUtils.NO_MODIFIED && st.getPreSourceContent() != null) {
                base = st.getPreSourceContent().replace("\r\n", "\n");
                disk = disk.substring(disk.indexOf('\n') + 1);
                stamped = true;
                if (st.hasCustomizedScopeContent() && blocksPutBackWhole(disk)) {
                    asOnDisk = disk;
                    disk = base;
                    blocks = st;
                }
            } else if (overwritten && !cache.existed()) {
                // The first merging run: the file holds what the last run wrote over it.
                base = disk;
            } else if (!renamed(key, disk).equals(generated)) {
                skipped++;
                System.out.println(label + "  SKIP(not in the cache)");
                notes.add("[elcore3] " + key + ": not in " + cache.path()
                        + " - edited before merging was turned on, or not written by ElastiCORE - so what to merge"
                        + " it with is not known; left as it is (delete it to have it generated)");
                return;
            }
        }
        // -Pforce does not reach here: builds leave it on to regenerate every
        // run, which merging does anyway, and an edit is never thrown away by
        // a setting. Deleting the file is how to have it generated afresh.
        // runtimePackages: the base and the file renamed as the new text is (writeMergedSource).
        String asRead = disk;
        String asOnDiskRead = asOnDisk;
        base = renamed(key, base);
        disk = renamed(key, disk);
        asOnDisk = renamed(key, asOnDisk);
        boolean renamedHere = !disk.equals(asRead) || (asOnDisk != null && !asOnDisk.equals(asOnDiskRead));
        boolean rewrite = stamped || renamedHere || !at.equals(file);
        if (base == null || disk.equals(base)) {
            // Nor did the DSL change it: the file as it was, its blocks where they stand.
            String text = asOnDisk != null && base.equals(generated) ? asOnDisk : withBlocksRenamed(generated, blocks);
            if ((rewrite || !disk.equals(generated)) && !writeLf(label, file, text)) return;
            cache.put(key, generated);
            if (disk.equals(generated) && !rewrite) {
                unchanged++;
                System.out.println(label + "  UNCHANGED");
            } else {
                wrote++;
                System.out.println(label + "  WROTE");
            }
            return;
        }
        if (io.elasticore.base.util.ThreeWayMerge.hasConflictMarks(disk)) {
            failed++;
            String message = "[elcore3] " + key + " still has conflict marks (<<<<<<< yours) - resolve them first";
            System.out.println(label + "  CONFLICT(unresolved)");
            notes.add(message);
            return;
        }
        if (disk.equals(generated) || base.equals(generated)) {
            // The developer's text already is the new one, or the DSL did not
            // change this file: nothing to write - but a stamp to take off, or names to rename.
            if (rewrite && !writeLf(label, file, disk)) return;
            cache.put(key, generated);
            if (renamedHere) {
                wrote++;
                System.out.println(label + "  RENAMED(your edits kept; the runtime's packages, runtimePackages)");
            } else {
                unchanged++;
                System.out.println(label + (disk.equals(generated) ? "  UNCHANGED" : "  UNCHANGED(your edits kept)"));
            }
            return;
        }
        io.elasticore.base.util.ThreeWayMerge.Result merged = io.elasticore.base.util.ThreeWayMerge.merge(base, disk, generated);
        if (!writeLf(label, file, merged.text())) return;
        cache.put(key, generated);
        if (merged.conflicts() == 0) {
            wrote++;
            mergedWithEdits++;
            System.out.println(label + "  MERGED(your edits kept)");
        } else {
            failed++;
            String message = "[elcore3] " + key + ": " + merged.conflicts() + " place(s) where your edits and the DSL's"
                    + " change the same lines - marked <<<<<<< yours / >>>>>>> elasticore in the file; resolve them"
                    + " and run again";
            conflicts++;
            System.out.println(label + "  CONFLICT");
            notes.add(message);
        }
    }

    /**
     * After a whole run: a merged file the DSL no longer produces is removed
     * when it is still what was generated, and kept with a warning when the
     * developer edited it - then it is theirs, and leaves the cache.
     */
    private void removeStaleMerged() {
        if (cache == null) return;
        Map<File, String> unedited = new java.util.LinkedHashMap<File, String>();
        for (String key : cache.paths()) {
            if (mergedKeys.contains(key) || !ownsEntry(key) || leftAlone(key, cache.get(key))) continue;
            File f = new File(projectRoot, key);
            // A base a developer's class still extends stays, and stays known:
            // removeUnused finds the class using it - unless that is going too.
            String disk = f.isFile() ? readLf(f) : null;
            if (disk != null && disk.equals(cache.get(key))) {
                unedited.put(f, key);
                continue;
            } else if (disk != null && handOver(f, true, key)) {
                // An edited browser copy of a specification: handed over, and said so, as an unedited one.
                continue;
            } else if (disk != null) {
                File twin = twinOf(f, disk);
                if (twin == null) twin = writtenElsewhere(f);
                String message = "[elcore3] " + key + " was generated, the DSL no longer produces it,"
                        + " and it has been edited - it is yours now; delete it, or move what you wrote."
                        + (twin == null
                                ? ""
                                : " " + relative(twin) + " declares the same class now, so the"
                                        + " build has it twice until this one goes.");
                io.elasticore.base.util.ConsoleLog.printWarn(message);
                notes.add(message);
            }
            cache.remove(key);
        }
        // Removed by removeUnused - one a kept source still uses stays known.
        for (Map.Entry<File, String> en : unedited.entrySet()) staleMerged.put(canonical(en.getKey()), en.getValue());
    }

    private void saveCache() {
        // elcoreMigrationCheck writes nothing: the cache would say the project has moved.
        // Nor does a listing (-PlistRules), a validation or a check refused before it began (readOnly), which would
        // otherwise move a base read from the old name.
        if (cache == null || preview != null || readOnly) return;
        boolean renaming = cache.renaming();
        try {
            cache.save();
            if (renaming && cache.oldKeptBecause() == null) {
                System.out.println("[elcore3] " + GeneratedCache.OLD_PATH + " was renamed to " + GeneratedCache.PATH
                        + " - commit both changes (the delete and the new file)");
            } else if (renaming) {
                io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] " + GeneratedCache.PATH + " was written, but "
                        + GeneratedCache.OLD_PATH + " could not be removed (" + cache.oldKeptBecause() + ") - it is no"
                        + " longer read; delete it, and commit the delete and the new file");
            }
        } catch (IOException e) {
            failed++;
            notes.add(cache.file() + " cannot be written: " + e.getMessage()
                    + " - the next run merges against what it held before");
        }
    }

    /** A file's text with LF line ends, or null when it cannot be read. */
    private static String readLf(File file) {
        try {
            String text = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
            // A byte order mark an editor put there: before the package line, it hid that line from the merge.
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Whether an edited file is UTF-8. Saved in another charset (MS949 on a Korean Windows), its text would be read
     * with a mark in place of each letter, and the merge would write that back: it is left as it is, and the run fails.
     */
    private boolean notUtf8(String label, File file, String key) {
        try {
            StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(java.nio.file.Files.readAllBytes(file.toPath())));
            return false;
        } catch (java.nio.charset.CharacterCodingException e) {
            failed++;
            mergedKeys.add(key);
            notes.add("[elcore3] " + key + " is not in UTF-8, so what you wrote in it cannot be merged - it is left as"
                    + " it is; save it in UTF-8 and build again");
            System.out.println(label + "  ERROR not in UTF-8");
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** LF text written with the line ends a stamped file would get, in UTF-8. */
    private boolean writeLf(String label, File file, String text) {
        // elcoreMigrationCheck: what would be written, held back.
        if (preview != null) {
            preview.wrote(canonical(file), text);
            return true;
        }
        File dir = file.getParentFile();
        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            failed++;
            notes.add(file + ": cannot create " + dir);
            System.out.println(label + "  ERROR cannot create " + dir);
            return false;
        }
        String eol = style.lineEnding() == null ? System.lineSeparator() : style.lineEnding();
        try {
            java.nio.file.Files.write(file.toPath(), text.replace("\n", eol).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            failed++;
            notes.add(file + ": " + e);
            System.out.println(label + "  ERROR " + e.getMessage());
            return false;
        }
    }

    private void write(String label, ArtifactTarget out, String rendered) {
        if (moduleNamed(out) != null && (v3 || kotlin || typescript)) {
            // Where a build without that module wrote it until 3.1.
            File here = new File(ownRoot(), out.relativePath()).getParentFile();
            if (here != null && here.isDirectory()) generatedDirs.add(here);
        }
        if (leftToItsModule(label, out)) return;
        File file = new File(rootFor(out) + "/" + out.relativePath());
        remember(file);
        if (!comesAlong(file)) return;
        if (v3 || kotlin) LanguageWords.packageOf(currentModel, out);

        // elasticore { runtimePackages }: before the style, the merge, the cache
        // and the stamp, so all of them see the text that lands on disk.
        if (runtimePackages != null) rendered = runtimePackages.rewrite(rendered);

        // What would actually land on disk, so that a file already carrying
        // the house style is recognised as unchanged - and one that does not
        // is rewritten.
        //
        // 2.x always terminates the file with a newline; templates do not
        // necessarily end with one.
        String content = rendered.endsWith("\n") ? rendered : rendered + "\n";
        if (v3 && !kotlin && !typescript) content = HiddenPackages.shown(content, file.getName());
        content = style.apply(content);
        // mapping: xml - the domain class says nothing of JPA; orm.xml does.
        if (xmlMapping() && inDomainModel(out) && ("java".equals(out.scheme()) || "kotlin".equals(out.scheme()))) {
            content = orm(out).extract(content, out.packageName(), out.fileName(), kotlin);
        }
        if (xmlMapping()) content = movedQuery(out, content);
        writtenLast = content;
        if (runtimePackages != null) {
            // Again: the XML mapping puts the runtime's PersistentModel on a Kotlin domain class by its
            // full name. A text rewritten already is as it was (RuntimePackages.parse).
            if (xmlMapping()) content = runtimePackages.rewrite(content);
            // A class of the project's in a package a key covers would have its own package renamed:
            // refused before the run (refusedByNamespaces) for every namespace; this is any other package.
            // Nor one in the package of the project's copy of the runtime, or under it: the two would mix.
            String pkg = out.packageName();
            boolean underKey = pkg != null && runtimePackages.covers(pkg);
            if (underKey || (pkg != null && runtimePackages.isUnderValue(pkg))) {
                failed++;
                notes.add("[elcore3] " + out.relativePath() + ": its package " + pkg + " is under a runtimePackages "
                        + (underKey
                                ? "key - a key names a package of the ElastiCORE runtime"
                                : "value - the copy of the runtime goes in a package of its own"));
                System.out.println(label + "  ERROR package under a runtimePackages " + (underKey ? "key" : "value"));
                return;
            }
        }
        if (tracksRuntime()) {
            runtimeFiles.add(file);
            boolean source = "java".equals(out.extension()) || "kt".equals(out.extension());
            if (source && out.packageName() != null) writtenPackages.add(out.packageName());
        }

        keepOfOneName(file, content);

        // Gathering what the code 2.x generates, for an upgrade's bases: nothing is written.
        if (captured != null) {
            String key = cacheKey(file);
            if (key != null) captured.put(key, content.replace("\r\n", "\n"));
            return;
        }
        if (currentModel != null) oneFile.wrote(currentModel.getInternalDomainName(), file, out.fileName(), content);
        if (merges(out)) {
            String key = cacheKey(file);
            if (key != null) {
                writeMerged(label, file, key, content);
                return;
            }
        }
        if (mergesSource(out)) {
            String key = cacheKey(file);
            if (key != null && writeMergedSource(label, out, file, key, content)) return;
            // Left to the stamp below: a file whose base no run could confirm -
            // or, without a stamp, one the cache does not know.
            if (key != null && file.isFile()) {
                String text = readLf(file);
                if (text != null && text.startsWith("//ecd:")) stampKept.add(key);
                else unbased.add(key);
            }
        }

        HashUtils.Response st = null;
        if (file.isFile()) {
            st = readStatus(file);
            if (st != null && st.getStatus() == HashUtils.UNTRACKED && (v3 || kotlin)
                    && neverEdited(st) && !equalsIgnoringLineEndings(st.getPreSourceContent(), content)) {
                // Written once and handed over - but nobody took it: the file
                // is still exactly what the generator wrote, as its own hash
                // says. Left alone it would keep what the DSL said then - a
                // controller calling a save that @readonly has since removed -
                // and break the build on nothing the developer did. So it
                // follows the DSL until the first edit makes it theirs.
                System.out.println(label + "  REGENERATED(owned, never edited)");
            } else if (st != null && st.getStatus() == HashUtils.NO_ECD) {
                // No hash line: not a file ElastiCORE wrote, or one whose
                // header the developer removed. Either way it is theirs - 2.x
                // skips it too - and writing over it would lose their code.
                skipped++;
                System.out.println(label + "  SKIP(no ElastiCORE header - yours)");
                if ((v3 || kotlin) && !typescript) failIfSoftDeleteMissing(out, readLf(file), content);
                return;
            } else if (st != null && st.getStatus() == HashUtils.UNTRACKED) {
                skipped++;
                System.out.println(label + "  SKIP(user-owned)");
                warnIfEndpointsMissing(out, file, content);
                if ((v3 || kotlin) && !typescript) warnIfSignInLeft(out, file, content);
                warnIfConstructorDrifted(out, file, content);
                warnIfClassAnnotationsDrifted(out, file, content);
                warnIfBaseNotExtended(out, file, content);
                return;
            }
            if (st != null && st.getStatus() == HashUtils.MODIFIED && !force) {
                skipped++;
                System.out.println(label + "  SKIP(user-modified; -Pforce to overwrite)");
                return;
            }
            if (st != null && st.getPreSourceContent() != null
                    && equalsIgnoringLineEndings(st.getPreSourceContent(), content)) {
                unchanged++;
                System.out.println(label + "  UNCHANGED");
                return;
            }
        }

        if (preview != null) {
            preview.wrote(canonical(file), content.replace("\r\n", "\n"));
            wrote++;
            System.out.println(label + "  WROTE");
            return;
        }
        File dir = file.getParentFile();
        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            failed++;
            notes.add(out.relativePath() + ": cannot create " + dir);
            System.out.println(label + "  ERROR cannot create " + dir);
            return;
        }
        // UTF-8 always; never FileWriter, which uses the platform charset.
        //
        // Line endings come from the platform unless the build named a house
        // style, in which case the style owns them and the converting writer
        // would undo its choice.
        Writer w = null;
        try {
            w = style.lineEnding() == null
                    ? FileBasedSourceFileAccessFactory.newPlatformLineWriter(file)
                    : new java.io.OutputStreamWriter(
                            new java.io.FileOutputStream(file), java.nio.charset.StandardCharsets.UTF_8);

            // The hash covers the generated text only, so the user's blocks
            // are put back after it is taken - where 2.x puts them.
            w.write(HashUtils.makeEcdCode(content, out.extension()));
            w.write(st != null && st.hasCustomizedScopeContent() ? withCustomBlocks(content, st) : content);
            w.flush();
            wrote++;
            System.out.println(label + "  WROTE");
        } catch (IOException e) {
            failed(label, out, e);
        } finally {
            if (w != null) {
                try { w.close(); } catch (IOException ignore) { }
            }
        }
    }

    /** A merged text with the custom blocks of the stamped file it replaces put back; as it is when there are none. */
    private static String withBlocks(String text, HashUtils.Response blocks) {
        return blocks == null ? text : withCustomBlocks(text, blocks);
    }

    /**
     * Whether every custom block of a stamped file comes back whole when put
     * back as the stamp's generator puts it (withCustomBlocks over HashUtils):
     * at most one block of imports, and that one first. HashUtils keeps only
     * the last block of imports, and takes the blocks above one into it - two
     * blocks of imports lost the first, and a block of code above the imports
     * went into the import area. Such a file merges its blocks as edits, where
     * they stand.
     */
    static boolean blocksPutBackWhole(String text) {
        int index = 0;
        int imports = 0;
        boolean inBlock = false;
        boolean hasImport = false;
        for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
            if (line.contains("// !----------")) {
                inBlock = true;
                hasImport = false;
            } else if (inBlock && line.contains("------------!") && line.contains("//")) {
                if (hasImport && (++imports > 1 || index > 0)) return false;
                index++;
                inBlock = false;
            } else if (inBlock && line.startsWith("import ")) {
                hasImport = true;
            }
        }
        // A block never closed runs, for HashUtils, to the end of the file - the closing brace with it.
        return !inBlock;
    }

    /**
     * The generated text with the user's custom blocks (from a line holding
     * "// !----------" to one holding "------------!") put back.
     *
     * The blocks are left out of the hash and the comparison, so a file that
     * carries them reads as unchanged while the DSL is. When the DSL changed
     * the file was rewritten without them, losing code the user had been told
     * was safe there. Placement is 2.x's: a block of imports after the second
     * line, the rest before the closing line.
     */
    static String withCustomBlocks(String content, HashUtils.Response st) {
        String[] lines = content.split("\n", -1);
        int last = lines.length - 1;
        while (last > 0 && lines[last].trim().isEmpty()) last--;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i == last && st.getCustomizedScopeContent() != null) {
                out.append(st.getCustomizedScopeContent());
            }
            out.append(lines[i]);
            if (i < lines.length - 1) out.append("\n");
            if (i == 1 && st.getCustomizedScopeContent4Header() != null) {
                out.append(st.getCustomizedScopeContent4Header());
            }
        }
        return out.toString();
    }

    private HashUtils.Response readStatus(File file) {
        Reader r = null;
        try {
            r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8);
            return HashUtils.checkContentModified(r);
        } catch (IOException e) {
            return null;
        } finally {
            if (r != null) {
                try { r.close(); } catch (IOException ignore) { }
            }
        }
    }

    /**
     * Where an artifact is written: the module its namespace redirects to,
     * otherwise the module that owns the domain, otherwise the project root.
     *
     * The redirect is what "app-admin://com.acme.shop.domain.service" in an
     * env.yml namespace asks for; the package it names arrives here clean,
     * so the mapping is kept beside it.
     */
    private String rootFor(ArtifactTarget out) {
        String module = moduleNamed(out);
        if (module == null) return ownRoot();
        if (moduleRoots.containsKey(module)) return moduleRoots.get(module);
        String root = notWrittenTo(out);
        return root == null ? ownRoot() : root;
    }

    private String ownRoot() {
        return domainRoot != null ? domainRoot : projectRoot;
    }

    /** The module the namespace of a file names, when there is one of the name; null for the domain's own. */
    private String moduleNamed(ArtifactTarget out) {
        if (packageModuleMap == null || out.packageName() == null) return null;
        for (Map.Entry<String, String> en : packageModuleMap.entrySet()) {
            if (out.packageName().startsWith(en.getKey()) && rootOf(en.getValue()) != null) return en.getValue();
        }
        return null;
    }

    /** The root of a module by its name, whether the run was told about it or not; null when there is none. */
    private String rootOf(String module) {
        String root = moduleRoots.get(module);
        return root != null ? root : leftOutRoot(module);
    }

    private static boolean equalsIgnoringLineEndings(String a, String b) {
        return a.replace("\r\n", "\n").trim().equals(b.replace("\r\n", "\n").trim());
    }

    private void printSummary() {
        System.out.println();
        System.out.println("=== elcore3: " + wrote + " written / "
                + unchanged + " unchanged / " + skipped + " skipped / "
                + failed + " failed ===");
        // Where each generated file stands, now that a stamp no longer says it.
        if (cache != null) {
            System.out.println("=== merge: " + mergedWithEdits + " merged with your edits / " + keptAsYours
                    + " kept as yours / " + conflicts + " conflict(s) / " + stampKept.size()
                    + " still stamped (edited, base not confirmed) ===");
            for (String k : stampKept) System.out.println("  still stamped: " + k);
            if (!unbased.isEmpty()) {
                // Without a stamp and unknown to the cache there is no base: left as it is.
                System.out.println("  " + unbased.size() + " source(s) without a stamp that " + cache.path()
                        + " does not hold were left as they are"
                        // "the cache is missing" stays: tools read the line by these words.
                        + (cache.existed() ? "" : " - the cache is missing: take it from git and run again"));
            }
        }
        // testCode: contract - what was written, and what the generator knew it could not test, with why.
        if (contract != null) System.out.println("=== " + contract.summary() + " ===");
        for (String n : notes) {
            io.elasticore.base.util.ConsoleLog.printNote("  " + n);
        }
        if (failed > 0) {
            System.out.println();
            io.elasticore.base.util.ConsoleLog.printNote(
                    "[elcore3] " + failed + " artifact(s) could not be generated - see the notes above.");
        }
    }

    /** elasticore { runtimePackages }, when this run rewrites the runtime's packages; null otherwise. */
    private RuntimePackages runtimePackages;

    /**
     * With runtimePackages: the files this run generated, or kept because a
     * source still uses them - read from disk at the end, not held in memory.
     */
    private final java.util.Set<File> runtimeFiles = new java.util.LinkedHashSet<File>();

    /** With runtimePackages: the packages this run wrote Java or Kotlin classes into - the project's own. */
    private final java.util.Set<String> writtenPackages = new java.util.TreeSet<String>();

    /**
     * With runtimePackages, after the run: what the generated files still name
     * under io.elasticore - a mapping missing, or a file the run did not
     * write: the developer's, or one kept because a source of theirs uses it -
     * and the runtime classes they now name under the project's packages,
     * which the project has to provide. The list is also written to
     * build/elasticore/runtime-classes.txt by a run of every domain. Each file
     * is read as it is on disk; one that could not be written is not there,
     * and the run has failed already.
     */
    private void reportRuntimePackages(String basePath, boolean wholeRun) {
        if (!tracksRuntime() || runtimeFiles.isEmpty()) return;
        java.util.Set<String> own = RuntimePackages.ownRoots(writtenPackages);
        Map<String, java.util.Set<String>> leftovers = new java.util.TreeMap<String, java.util.Set<String>>();
        // What files still name of the previous run's mapping, where this run maps elsewhere or not at all.
        Map<String, java.util.Set<String>> previousNames = new java.util.TreeMap<String, java.util.Set<String>>();
        java.util.Set<String> required = new java.util.TreeSet<String>();
        for (File file : runtimeFiles) {
            String text = file.isFile() ? readLf(file) : null;
            if (text == null) continue;
            if (runtimePackages != null) {
                for (String pkg : RuntimePackages.leftovers(text, own)) addTo(leftovers, pkg, relative(file));
                required.addAll(runtimePackages.requiredClasses(text, own));
            }
            for (RuntimePackages previous : previousMappings) {
                for (String pkg : previous.packagesNamed(text, own)) {
                    if (runtimePackages == null || !runtimePackages.isUnderValue(pkg)) {
                        addTo(previousNames, pkg, relative(file));
                    }
                }
            }
        }
        for (Map.Entry<String, java.util.Set<String>> en : previousNames.entrySet()) {
            io.elasticore.base.util.ConsoleLog.printWarn("[elcore3] runtimePackages: " + en.getKey() + ", a package of"
                    + " the previous run's mapping, is still named in "
                    + en.getValue().size() + " file(s), e.g. "
                    + en.getValue().iterator().next() + " - a file the run did not rename; change its imports by hand");
        }
        if (runtimePackages == null) return;
        for (Map.Entry<String, java.util.Set<String>> en : leftovers.entrySet()) {
            String pkg = en.getKey();
            java.util.Set<String> files = en.getValue();
            String where = files.size() + " file(s), e.g. " + files.iterator().next();
            io.elasticore.base.util.ConsoleLog.printWarn(
                    runtimePackages.covers(pkg)
                            ? "[elcore3] runtimePackages: " + pkg + " is still named in " + where
                                    + " - a file the run did not write (yours, or kept because a source of yours"
                                    + " uses it); change its imports by hand"
                            : "[elcore3] runtimePackages: the generated code still names " + pkg + " (" + where
                                    + ") - no" + " mapping covers it; add one to elasticore { runtimePackages }");
        }
        File report = new File(basePath, RuntimePackages.REPORT);
        System.out.println("[elcore3] runtimePackages: the generated code uses " + required.size()
                + " runtime class(es) your packages have to provide"
                + (wholeRun ? " - " + RuntimePackages.REPORT : ""));
        StringBuilder list = new StringBuilder();
        for (String cls : required) {
            System.out.println("  " + cls);
            list.append(cls).append('\n');
        }
        // A run of one domain lists that domain's classes: the file is the whole project's.
        if (wholeRun) writeText(report, list.toString());
    }

    /** Whether the run produced everything it was asked for. */
    private boolean succeeded() {
        return failed == 0;
    }
}
