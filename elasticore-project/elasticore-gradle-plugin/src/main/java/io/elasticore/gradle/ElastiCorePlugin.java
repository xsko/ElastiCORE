package io.elasticore.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.TaskProvider;

import io.elasticore.base.plugin.BuildSettings;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The generation tasks a project would otherwise write out by hand.
 *
 * What this replaces is twenty-odd lines of {@code JavaExec} copied between
 * projects, and in a multi-module build those lines name a specific module for
 * their classpath - the guide's own example says
 * {@code project(':core-domain').sourceSets.main.runtimeClasspath}. Renaming
 * that module breaks generation, and the failure points nowhere near the
 * cause. The plugin resolves its own tools configuration instead, so it
 * depends on no module of yours.
 *
 * <p><strong>Applying it changes nothing on its own.</strong> With no
 * {@code elasticore} block, no rule property is passed and the generator takes
 * the path it always took. That is deliberate and it is why the extension's
 * defaults are absent rather than set to their old values: sending "layered"
 * down a channel that used to be silent would be a different thing than
 * silence, however identical it looks.
 */
public class ElastiCorePlugin implements Plugin<Project> {

    private static final String EXTENSION = "elasticore";
    private static final String TOOLS_CONFIGURATION = "elasticore";
    private static final String GROUP = "elasticore";

    private static final String EXTRACTOR = BuildSettings.EXTRACTOR;
    private static final String RULE_ENGINE = BuildSettings.RULE_ENGINE;

    /** In the runtime library, so it runs on the application's own classpath. */
    private static final String GRAPHQL_WRITER = BuildSettings.GRAPHQL_WRITER;

    /** Where a module keeps its DSL. A subproject with this takes part. */
    private static final String BLUEPRINT = BuildSettings.BLUEPRINT;

    @Override
    public void apply(Project project) {
        ElastiCoreExtension extension =
                project.getExtensions().create(EXTENSION, ElastiCoreExtension.class);
        extension.getGenerateBeforeCompile().convention(Boolean.TRUE);
        extension.getTypescriptClient().convention(Boolean.FALSE);

        Configuration tools = toolsConfiguration(project);

        TaskProvider<JavaExec> elcore = project.getTasks().register("elcore", JavaExec.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Generates the code the project is set to: the 3.0 code, or 2.x's with output = 'v2'"
                    + " (-Pv2 for one run); in a project without a domain, asks for one and writes it");
            task.setClasspath(tools);
            task.getMainClass().set(EXTRACTOR);

            // The initialization wizard asks questions on the console. Without
            // this it reads end-of-stream and reports a non-interactive
            // environment, which is what a first-time user meets.
            task.setStandardInput(System.in);
        });

        TaskProvider<JavaExec> elcore3 = project.getTasks().register("elcore3", JavaExec.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Generates sources through the 3.0 rule engine");
            task.setClasspath(tools);
            task.getMainClass().set(RULE_ENGINE);
        });

        // The TypeScript client is a second output rather than a different
        // one: a browser model coexists with whatever the server is written
        // in, so it gets its own task instead of a language a project has to
        // choose between. Registered always, run only when asked for.
        TaskProvider<JavaExec> elcore3ts = project.getTasks().register("elcore3ts", JavaExec.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Generates the TypeScript client model");
            task.setClasspath(tools);
            task.getMainClass().set(RULE_ENGINE);
            task.systemProperty("elasticore.rules.ts", "true");
            // Both named in one build: the server's code first, as where the client comes with the build.
            task.mustRunAfter(elcore3);
        });

        // The DDL alone, read off the code another task wrote: a project that
        // keeps 2.x's code gets it after elcore (elcore3 writes it itself).
        // What else comes from the same tables is an option of it, not a task:
        // --erd, the diagrams; --squash, one migration in place of the
        // uncommitted ones.
        TaskProvider<ElcoreDdlTask> elcoreDdl = project.getTasks().register("elcoreDdl", ElcoreDdlTask.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Writes the DDL of the project's tables (elasticore { ddl }); --erd: as ChartDB"
                    + " diagrams instead; --squash: the uncommitted migrations as one");
            task.setClasspath(tools);
            task.getMainClass().set(RULE_ENGINE);
            task.systemProperty("elasticore.ddl.only", "true");
            task.mustRunAfter(elcore, elcore3);
        });

        // Before a project 2.x generated moves to the 3.0 code: the first 3.0
        // build run with nothing written, and a report of what it would do -
        // conflicts, imports a merge takes out, the files 2.x wrote that the
        // 3.0 code does not and the code that uses them. Whatever output the
        // build keeps; run only when asked for.
        TaskProvider<JavaExec> elcoreMigrationCheck = project.getTasks()
                .register("elcoreMigrationCheck", JavaExec.class, task -> {
                    task.setGroup(GROUP);
                    task.setDescription("Reports what the next build would do - the first 3.0 build of a project"
                            + " 2.x generated, or what 3.1 changes in a project 3.0 generated - writing nothing"
                            + " (build/elasticore/migration-check.md)");
                    task.setClasspath(tools);
                    task.getMainClass().set(RULE_ENGINE);
                    task.systemProperty("elasticore.migration.check", "true");
                });

        // For CI: the build as configured, nothing written, failing when the DSL
        // does not pass or a generated file is not what the DSL generates now.
        // Run only when asked for; -Pstrict fails on a DSL warning too.
        TaskProvider<JavaExec> elcoreValidate = project.getTasks().register("elcoreValidate", JavaExec.class, task -> {
            task.setGroup(GROUP);
            task.setDescription("Checks the DSL and that the generated files are up to date, writing nothing"
                    + " (build/elasticore/validate.md, and validate.json for tools); -Pstrict fails on a DSL"
                    + " warning too");
            task.setClasspath(tools);
            task.getMainClass().set(RULE_ENGINE);
            task.systemProperty("elasticore.validate", "true");
        });

        // The GraphQL schema, written from the compiled controllers and the
        // classes they take and answer - so after compiling, before the
        // resources are copied. Wired only where a domain's env.yml (or
        // blueprint/env.yml) names graphql, or a schema it wrote is still there to be removed.
        // A step of the build, not a command: no group, so `gradle tasks`
        // does not list it among the ones a developer runs.
        TaskProvider<JavaExec> elcoreGraphQl = project.getTasks().register("elcoreGraphQl", JavaExec.class, task -> {
            task.setDescription("Writes and checks the GraphQL schema (src/main/resources/graphql) of the generated"
                    + " GraphQL controllers, from the compiled classes");
            task.getMainClass().set(GRAPHQL_WRITER);
        });

        for (TaskProvider<? extends JavaExec> each : java.util.Arrays.asList(
                elcore, elcore3, elcore3ts, elcoreDdl, elcoreMigrationCheck, elcoreValidate, elcoreGraphQl)) {
            each.configure(task -> task.getJvmArgumentProviders().add(new Quiet()));
        }

        // The arguments are settled here, while the build is being configured,
        // and not inside a task action. An action that reaches for the project
        // is the one thing the configuration cache refuses, so the lazier
        // version of this was the less compatible one.
        project.afterEvaluate(evaluated -> {
            // Checked here, so a mistyped mapping fails the build before any task runs - and said once
            // where the build keeps 2.x's code, which the 2.x generator writes as it always did.
            BuildSettings declared = settings(extension);
            try {
                declared.check();
            } catch (IllegalArgumentException refused) {
                throw new org.gradle.api.GradleException(refused.getMessage());
            }
            for (String warning : declared.warnings()) evaluated.getLogger().warn("[elasticore] " + warning);
            elcore.configure(task -> {
                arguments(task, evaluated, extension);

                // Where the sources go, which the extractor takes as an
                // argument rather than a property. Only for a single module:
                // in a multi-module run each module's own root is derived from
                // the blueprint it holds, and one path here would send them all
                // to the same tree.
                if (modulesOf(evaluated, extension).isEmpty()) {
                    task.args(new File(evaluated.getProjectDir(), "src/main/java").getAbsolutePath());
                }
            });
            // The DSL as the generation tasks' inputs, so a continuous build
            // (gradle -t) regenerates when a blueprint file is saved - also after
            // a build that failed before the resources were copied. They declare
            // no outputs, so they still run every time, as before.
            List<File> blueprints = blueprintsOf(evaluated, extension);
            elcore.configure(task -> watchBlueprints(task, evaluated, blueprints));
            elcore3.configure(task -> {
                ruleEngineArguments(task, evaluated, extension);
                watchBlueprints(task, evaluated, blueprints);
            });
            elcore3ts.configure(task -> {
                ruleEngineArguments(task, evaluated, extension);
                watchBlueprints(task, evaluated, blueprints);
            });
            reloadTrigger(evaluated);
            // A build that keeps 2.x's code keeps its class path too.
            if (!keepsTwoX(extension)) UnusedLibraries.leaveOut(evaluated, blueprints);
            elcoreDdl.configure(task -> ruleEngineArguments(task, evaluated, extension));
            elcoreMigrationCheck.configure(task -> {
                ruleEngineArguments(task, evaluated, extension);
                failWithTheReason(
                        task, new File(evaluated.getProjectDir(), "build/elasticore/migration-check.failure"));
            });
            elcoreValidate.configure(task -> {
                ruleEngineArguments(task, evaluated, extension);
                failWithTheReason(task, new File(evaluated.getProjectDir(), "build/elasticore/validate.failure"));
                flag(evaluated, task, "strict", "elasticore.validate.strict");
                // A build that keeps 2.x's code is generated by the 2.x generator: its own check, -Pmode=valid.
                if (keepsTwoX(extension)) {
                    task.getMainClass().set(EXTRACTOR);
                    task.systemProperty("mode", "valid");
                    if (modulesOf(evaluated, extension).isEmpty()) {
                        task.args(new File(evaluated.getProjectDir(), "src/main/java").getAbsolutePath());
                    }
                }
            });

            // elcore is the command a developer types, and it generates what the build does: where that is the
            // 3.0 code it is the build's own task under another name. It used to be the 2.x generator in every
            // project, which wrote 2.x's code over the 3.0 code - the developer's edits with it - without a word.
            if (!runsTheExtractor(evaluated, extension)) {
                TaskProvider<JavaExec> meant = "valid".equals(modeOf(evaluated)) ? elcoreValidate : elcore3;
                elcore.configure(task -> {
                    task.dependsOn(meant);
                    task.setEnabled(false);
                });
            }

            boolean ddl = !extension
                    .getDdl()
                    .getDatabases()
                    .getOrElse(new ArrayList<>())
                    .isEmpty();
            if (ddl && keepsTwoX(extension)) {
                elcore.configure(task -> task.finalizedBy(elcoreDdl));
                // The schema is a resource: it is there before the resources are copied - in a
                // build that generates before it compiles. One that turned that off generates
                // only when elcore is run, and the DDL with it: elcoreDdl loads the model, and a
                // remote diagram (resource:) would be fetched again by every build.
                if (Boolean.TRUE.equals(extension.getGenerateBeforeCompile().get())) {
                    evaluated
                            .getTasks()
                            .matching(t -> t.getName().equals("processResources"))
                            .configureEach(t -> t.dependsOn(elcoreDdl));
                }
            }

            // The client written with the server, where the build asks for it:
            // elcore3 says so to the generator, which otherwise warns that the
            // client it finds is not refreshed by this run.
            boolean client = Boolean.TRUE.equals(extension.getTypescriptClient().get());
            if (client) {
                elcore3.configure(task -> {
                    task.systemProperty("elasticore.rules.tsWithBuild", "true");
                    task.finalizedBy(elcore3ts);
                });
                // And the client's run, so that what the server's run said about the DSL is not said twice.
                elcore3ts.configure(task -> {
                    task.systemProperty("elasticore.rules.tsWithBuild", "true");
                    task.mustRunAfter(elcore3);
                });
            }

            if (BuildSettings.usesGraphQl(evaluated.getProjectDir())) wireGraphQl(evaluated, elcoreGraphQl);
            // The writer is a runtime class: with runtimePackages it is the project's copy, under its package.
            String writer = declared.graphQlWriter();
            if (!GRAPHQL_WRITER.equals(writer))
                elcoreGraphQl.configure(task -> task.getMainClass().set(writer));
            boolean inAModule = false;
            for (String module : modulesOf(evaluated, extension))
                inAModule |= BuildSettings.usesGraphQl(new File(module));
            if (inAModule) wireGraphQlOfTheModules(evaluated, writer);

            if (Boolean.TRUE.equals(extension.getGenerateBeforeCompile().get())) {
                // Whichever task this project actually runs: the rule engine,
                // unless the build keeps 2.x's code - then the 2.x generator
                // itself, which writes it exactly. Waiting for the other one
                // would let compilation start against a tree nothing had
                // written.
                dependOnGeneration(evaluated, keepsTwoX(extension) ? elcore : elcore3);
                if (client) dependOnGeneration(evaluated, elcore3ts);
            }
        });
    }

    /**
     * The framework, resolved without going through a module of the project.
     *
     * The version is the plugin's own, so a project names it once - applying
     * the plugin - rather than in three dependency lines that can drift apart.
     */
    private Configuration toolsConfiguration(Project project) {
        Configuration tools = project.getConfigurations().maybeCreate(TOOLS_CONFIGURATION);
        tools.setVisible(false);
        tools.setDescription("The ElastiCORE generator this project runs");

        // The framework, also when the project adds its own rules module
        // here: defaultDependencies dropped it as soon as anything else was
        // declared, and the generator's main class went missing. Decided once
        // the build script has been read, and only when the project did not
        // declare the framework itself - a pinned version, or a jar of it for
        // an offline build, is left as the project wrote it.
        project.afterEvaluate(evaluated -> {
            for (org.gradle.api.artifacts.Dependency d : tools.getDependencies()) {
                if ("elasticore-base".equals(d.getName())) return;
                if (d instanceof org.gradle.api.artifacts.FileCollectionDependency) {
                    for (File f : ((org.gradle.api.artifacts.FileCollectionDependency) d).getFiles()) {
                        if (f.getName().startsWith("elasticore-base")) return;
                    }
                }
            }
            evaluated.getDependencies().add(TOOLS_CONFIGURATION, "io.elasticore:elasticore-base:" + version());
        });
        return tools;
    }

    /** The plugin's own version, which is the framework version it was built with. */
    private String version() {
        String implementation = ElastiCorePlugin.class.getPackage().getImplementationVersion();
        return implementation != null ? implementation : Versions.ELASTICORE;
    }

    /**
     * The settings of elasticore { } as both build tools read them: what they mean to the generator is decided there,
     * once for Gradle and Maven. Read each time, and not once: a build script may still set one after this plugin
     * looked.
     */
    private static BuildSettings settings(ElastiCoreExtension extension) {
        BuildSettings settings = new BuildSettings(BuildSettings.Tool.GRADLE);
        settings.architecture = extension.getArchitecture().getOrNull();
        settings.language = extension.getLanguage().getOrNull();
        settings.output = extension.getOutput().getOrNull();
        settings.modules = extension.getModules().getOrNull();
        settings.rules = extension.getRules().getOrNull();
        settings.suppress = extension.getSuppress().getOrNull();
        settings.ossieName = extension.getOssieName().getOrNull();
        settings.runtimePackages = extension.getRuntimePackages().getOrNull();
        settings.guides = extension.getGuides().getOrNull();
        settings.merge = extension.getMerge().getOrNull();
        settings.ddlDatabases = extension.getDdl().getDatabases().getOrNull();
        settings.ddlMigration = extension.getDdl().getMigration().getOrNull();
        settings.ddlComments = extension.getDdl().getComments().getOrNull();
        settings.ddlOracleVersion = extension.getDdl().getOracleVersion().getOrNull();
        settings.namingDictionary = extension.getNaming().getDictionary().getOrNull();
        settings.namingTable = extension.getNaming().getTable().getOrNull();
        settings.namingUnknownWord = extension.getNaming().getUnknownWord().getOrNull();
        settings.namingLetterCase = extension.getNaming().getLetterCase().getOrNull();
        return settings;
    }

    /** A {@code -P} on the command line, by its name: its value, or null when it was not given. */
    private static Function<String, String> commandLine(Project project) {
        return name -> project.hasProperty(name) ? String.valueOf(project.property(name)) : null;
    }

    /** Whether this build keeps the code 2.x generates: {@code output = 'v2'}. */
    private static boolean keepsTwoX(ElastiCoreExtension extension) {
        return settings(extension).keepsTwoX();
    }

    /** Whether elcore runs the 2.x generator's entry point (ModelExtractor) itself. */
    private static boolean runsTheExtractor(Project project, ElastiCoreExtension extension) {
        return settings(extension)
                .runsTheExtractor(project.getProjectDir(), modulesOf(project, extension), commandLine(project));
    }

    /** -Pmode, or null. */
    private static String modeOf(Project project) {
        return project.hasProperty("mode") ? String.valueOf(project.property("mode")) : null;
    }

    /**
     * The generator's arguments for a task that runs the rule engine, with
     * runtimePackages and the naming dictionary: the 2.x generator (elcore,
     * and elcoreValidate of a build keeping 2.x's code) neither rewrites nor
     * renames, so it is not told.
     */
    private void ruleEngineArguments(JavaExec task, Project project, ElastiCoreExtension extension) {
        BuildSettings settings = settings(extension);
        settings.springBoot = springBootOf(project, extension);
        settings.kotlinAllOpen = kotlinAllOpen(project);
        settings.ruleEngineProperties(project.getProjectDir(), modulesOf(project, extension), commandLine(project))
                .forEach(task::systemProperty);
        // The dictionary is an input as the blueprint's files are: a continuous build writes the names again when a
        // word is added.
        if (settings.namingDictionary != null && !settings.keepsTwoX()) {
            task.getInputs()
                    .files(project.file(settings.namingDictionary))
                    .withPropertyName("namingDictionary")
                    .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE);
        }
    }

    /** What the generator is told, decided once the build script has been read. */
    private void arguments(JavaExec task, Project project, ElastiCoreExtension extension) {
        BuildSettings settings = settings(extension);
        settings.springBoot = springBootOf(project, extension);
        settings.kotlinAllOpen = kotlinAllOpen(project);
        settings.generatorProperties(project.getProjectDir(), modulesOf(project, extension), commandLine(project))
                .forEach(task::systemProperty);
    }

    /**
     * Tells the generator that the build is quiet (gradle -q, or -w): asked when the task runs, as a build taken from
     * the configuration cache may be run with another log level than the one that wrote it.
     */
    static final class Quiet implements org.gradle.process.CommandLineArgumentProvider {
        @Override
        public Iterable<String> asArguments() {
            boolean quiet = !org.gradle.api.logging.Logging.getLogger(ElastiCorePlugin.class)
                    .isLifecycleEnabled();
            return quiet
                    ? java.util.Collections.singletonList("-D" + BuildSettings.QUIET + "=true")
                    : java.util.Collections.<String>emptyList();
        }
    }

    /** Where the generator writes why a check failed (RulesGenRunner.PROP_FAILURE_FILE). */
    static final String FAILURE_FILE = BuildSettings.FAILURE_FILE;

    /**
     * A check that fails says why: the first reason and the report, which the
     * generator writes to a file named here - not Gradle's "finished with
     * non-zero exit value 1", which named neither (issue 481). The file is
     * fixed while the build is configured and the actions hold only it, the
     * task's name and what the build said, as the configuration cache requires.
     *
     * Configured after the build script: a build that set ignoreExitValue on
     * the task itself keeps it - the task then does not fail on the exit value
     * either, as before.
     */
    private static void failWithTheReason(JavaExec task, File failure) {
        String name = task.getName();
        String key = failure.getAbsolutePath();
        boolean ignored = task.isIgnoreExitValue();
        task.systemProperty(FAILURE_FILE, key);
        task.setIgnoreExitValue(true);
        task.doFirst(t -> {
            STARTED.put(key, System.currentTimeMillis());
            // A reason an earlier run left must not stand for this one.
            try {
                java.nio.file.Files.deleteIfExists(failure.toPath());
            } catch (java.io.IOException e) {
                // Held open (Windows): left as it is, and read only when this run wrote it (failureMessage).
            }
        });
        task.doLast(t -> {
            Long started = STARTED.remove(key);
            int exit = ((JavaExec) t).getExecutionResult().get().getExitValue();
            if (exit != 0 && !ignored) {
                throw new org.gradle.api.GradleException(
                        failureMessage(name, exit, failure, started == null ? 0L : started));
            }
        });
    }

    /**
     * When each check started, by the file it writes its reason to: from the
     * task's first action to its last, in the JVM that runs both - nothing the
     * configuration cache has to keep.
     */
    private static final java.util.Map<String, Long> STARTED =
            new java.util.concurrent.ConcurrentHashMap<String, Long>();

    /** What a failed check says: its first reason and the report, as the generator wrote them. */
    static String failureMessage(String task, int exitValue, File failure, long started) {
        return BuildSettings.failureMessage(task, exitValue, failure, started);
    }

    /** A {@code -P} with no value, present or absent. */
    private void flag(Project project, JavaExec task, String property, String systemProperty) {
        if (project.hasProperty(property)) {
            task.systemProperty(systemProperty, "true");
        }
    }

    /** The blueprint directories generation reads: each module's, or the project's own. */
    private static List<File> blueprintsOf(Project project, ElastiCoreExtension extension) {
        List<File> out = new ArrayList<File>();
        List<String> modules = modulesOf(project, extension);
        if (modules.isEmpty())
            modules =
                    java.util.Collections.singletonList(project.getProjectDir().getAbsolutePath());
        for (String module : modules) out.add(new File(module, BLUEPRINT));
        return out;
    }

    /**
     * The DSL files as a task's inputs - what a continuous build watches. The
     * two files generation writes into the blueprint itself are left out, so
     * a run does not set off the next one.
     */
    private static void watchBlueprints(JavaExec task, Project project, List<File> blueprints) {
        for (int i = 0; i < blueprints.size(); i++) {
            File dir = blueprints.get(i);
            task.getInputs()
                    .files(project.fileTree(dir, tree -> {
                        tree.include("**/*.yml", "**/*.yaml");
                        // Written by generation: the schema, the Ossie model, a remote diagram's copy.
                        tree.exclude("schema.yml", "semantic_model.yml", "**/_resource/**");
                    }))
                    .withPropertyName("blueprint" + i)
                    .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE);
        }
    }

    /**
     * A module's resources output without the guides generation copies into
     * the blueprint root (blueprint/*.md, the guide index too): the running
     * application does not read them, and processResources writes them again
     * on every build - a continuous build that watched them ran a second build
     * after a save (issue 450).
     */
    private static org.gradle.api.file.FileTree withoutGuides(Project project, File resources) {
        return project.fileTree(resources, tree -> tree.exclude("blueprint/*.md"));
    }

    /** The file the build touches once the classes and resources of every module are written. */
    static final String RELOAD_TRIGGER = ".reloadtrigger";

    /**
     * After {@code classes}: build/elasticore/reload/.reloadtrigger in each
     * module, touched when the classes or resources of any module changed
     * (up to date otherwise). Spring Boot DevTools pointed at it (trigger-file)
     * restarts once, on the whole build, instead of while the compiler is
     * still writing - which started the application on half a build. Every
     * module's trigger follows every module's output, so an application
     * module restarts on a change generation made in another one.
     *
     * One task, in the project that runs generation: a module that applies the
     * plugin itself has its own and is left to it. Registered in every build,
     * not only a continuous one, so the configuration cache cannot hand a
     * continuous build a graph without it; nothing else reads the file.
     */
    private void reloadTrigger(Project project) {
        List<Project> targets = new ArrayList<Project>(project.getSubprojects());
        targets.add(project);
        // The directories as files, not as the tasks' outputs: depending on them would compile
        // every module whenever one module's classes are built. Ordered after them instead.
        java.util.concurrent.Callable<List<Object>> outputs = () -> {
            List<Object> out = new ArrayList<Object>();
            for (Project target : reloadTargets(project, targets)) {
                org.gradle.api.tasks.SourceSetOutput output = mainOf(target).getOutput();
                File resources = output.getResourcesDir();
                for (File f : output.getFiles()) {
                    if (f.equals(resources)) out.add(withoutGuides(project, f));
                    else out.add(f);
                }
            }
            return out;
        };
        java.util.concurrent.Callable<List<Object>> classesTasks = () -> {
            List<Object> out = new ArrayList<Object>();
            for (Project target : reloadTargets(project, targets)) {
                out.add(target.getTasks().named("classes"));
                out.add(target.getTasks().named(mainOf(target).getCompileJavaTaskName()));
                out.add(target.getTasks().named(mainOf(target).getProcessResourcesTaskName()));
                if (target.getTasks().getNames().contains("compileKotlin")) {
                    out.add(target.getTasks().named("compileKotlin"));
                }
            }
            return out;
        };
        java.util.concurrent.Callable<List<File>> triggers = () -> {
            List<File> out = new ArrayList<File>();
            for (Project target : reloadTargets(project, targets)) {
                out.add(new File(
                        target.getLayout().getBuildDirectory().get().getAsFile(),
                        "elasticore/reload/" + RELOAD_TRIGGER));
            }
            return out;
        };
        TaskProvider<org.gradle.api.Task> touch = project.getTasks().register("elcoreReloadTrigger", task -> {
            // A step of the build, not a command: no group (as elcoreGraphQl).
            task.setDescription("Touches build/elasticore/reload/" + RELOAD_TRIGGER
                    + " when the classes or resources changed (Spring Boot DevTools trigger-file)");
            task.getInputs()
                    .files(outputs)
                    .withPropertyName("output")
                    .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE);
            task.getOutputs().files(triggers).withPropertyName("triggers");
            task.mustRunAfter(classesTasks);
            task.doLast(t -> {
                byte[] now =
                        String.valueOf(System.currentTimeMillis()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                for (File trigger : t.getOutputs().getFiles()) {
                    try {
                        java.nio.file.Files.createDirectories(
                                trigger.getParentFile().toPath());
                        java.nio.file.Files.write(trigger.toPath(), now);
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
            });
        });
        for (Project target : targets) {
            target.getPluginManager().withPlugin("java", applied -> target.getTasks()
                    .named("classes")
                    // Decided when the task graph is built: a module of the generator's own
                    // classpath compiles before generation and is not followed by it -
                    // running elcore3 alone would otherwise compile the whole application.
                    .configure(classes -> classes.finalizedBy(project.provider(() -> {
                        boolean own =
                                target != project && target.getPluginManager().hasPlugin("io.elasticore");
                        boolean generator = generatorModules(project).contains(target.getPath());
                        return own || generator
                                ? java.util.Collections.emptyList()
                                : java.util.Collections.singletonList(touch.get());
                    }))));
        }
    }

    /** The modules whose trigger this project keeps: those with main classes, not applying the plugin themselves. */
    private static List<Project> reloadTargets(Project project, List<Project> targets) {
        List<Project> out = new ArrayList<Project>();
        for (Project target : targets) {
            if (target != project && target.getPluginManager().hasPlugin("io.elasticore")) continue;
            if (mainOf(target) != null) out.add(target);
        }
        return out;
    }

    private static org.gradle.api.tasks.SourceSet mainOf(Project project) {
        org.gradle.api.tasks.SourceSetContainer sets =
                project.getExtensions().findByType(org.gradle.api.tasks.SourceSetContainer.class);
        return sets == null ? null : sets.findByName("main");
    }

    /**
     * The module directories to generate across, or empty for a single module.
     *
     * Empty is the single-module answer rather than a special case: the
     * generator reads its own project directory when told about no modules,
     * which is what a one-module project wants.
     */
    private static List<String> modulesOf(Project project, ElastiCoreExtension extension) {
        List<File> subprojects = new ArrayList<File>();
        for (Project subproject : project.getSubprojects()) subprojects.add(subproject.getProjectDir());
        return settings(extension).moduleDirs(project.getProjectDir(), subprojects);
    }

    /**
     * Compilation waits for generation.
     *
     * Gradle is otherwise free to compile first, and it then compiles the
     * previous tree - a failure this project has had, whose symptom is a
     * compile error in generated code that no longer matches the model and
     * whose cause is invisible from there. Applied to every module, since in a
     * multi-module build one root task generates for all of them.
     */
    /** The modules on the generator's classpath: those declared in it, and theirs, transitively. */
    private static java.util.Set<String> generatorModules(Project root) {
        java.util.Set<String> found = new java.util.LinkedHashSet<String>();
        java.util.Deque<org.gradle.api.artifacts.Configuration> todo = new java.util.ArrayDeque<org.gradle.api.artifacts.Configuration>();
        todo.add(root.getConfigurations().getByName(TOOLS_CONFIGURATION));
        while (!todo.isEmpty()) {
            for (org.gradle.api.artifacts.Dependency d : todo.poll().getAllDependencies()) {
                if (!(d instanceof org.gradle.api.artifacts.ProjectDependency)) continue;
                String path = projectPath((org.gradle.api.artifacts.ProjectDependency) d);
                if (!found.add(path)) continue;
                Project module = root.findProject(path);
                if (module == null) continue;
                for (String name : new String[]{"compileClasspath", "runtimeClasspath", "api", "implementation", "runtimeOnly", "compileOnly"}) {
                    org.gradle.api.artifacts.Configuration c = module.getConfigurations().findByName(name);
                    if (c != null) todo.add(c);
                }
            }
        }
        return found;
    }

    /**
     * The path of a project dependency: getPath() where Gradle has it (8.11+),
     * getDependencyProject(), deprecated there, before that.
     */
    private static String projectPath(org.gradle.api.artifacts.ProjectDependency d) {
        try {
            return (String) d.getClass().getMethod("getPath").invoke(d);
        } catch (ReflectiveOperationException e) {
            return d.getDependencyProject().getPath();
        }
    }

    /**
     * The writer runs on the compiled classes and the application's runtime
     * classpath - the runtime library and Spring for GraphQL are on it - and
     * the resources are copied after it.
     */
    private void wireGraphQl(Project project, TaskProvider<JavaExec> task) {
        org.gradle.api.tasks.SourceSetContainer sets =
                project.getExtensions().findByType(org.gradle.api.tasks.SourceSetContainer.class);
        if (sets == null || sets.findByName("main") == null) return;
        org.gradle.api.tasks.SourceSet main = sets.getByName("main");
        org.gradle.api.file.FileCollection classes = main.getOutput().getClassesDirs();
        task.configure(t -> {
            t.setClasspath(classes.plus(project.getConfigurations().getByName("runtimeClasspath")));
            t.args(new File(project.getProjectDir(), "src/main/resources").getAbsolutePath());
            t.getArgumentProviders().add(() -> {
                List<String> dirs = new ArrayList<String>();
                for (File f : classes.getFiles()) dirs.add(f.getAbsolutePath());
                return dirs;
            });
        });
        project.getTasks().matching(t -> t.getName().equals("processResources")).configureEach(t -> t.dependsOn(task));
    }

    /**
     * The same in each module of the build: the schema belongs to the module that has the controllers, which the
     * namespace of a domain may put into another one than its blueprint. One without any has nothing to write.
     */
    private void wireGraphQlOfTheModules(Project project, String writer) {
        for (Project module : project.getSubprojects()) {
            module.getPluginManager().withPlugin("java", java -> {
                if (module.getTasks().getNames().contains("elcoreGraphQl")) return;
                File sources = new File(module.getProjectDir(), "src/main");
                TaskProvider<JavaExec> task = module.getTasks().register("elcoreGraphQl", JavaExec.class, t -> {
                    t.setDescription("Writes and checks the GraphQL schema (src/main/resources/graphql) of the"
                            + " generated GraphQL controllers, from the compiled classes");
                    t.getMainClass().set(writer);
                    t.getJvmArgumentProviders().add(new Quiet());
                    t.onlyIf("the module has a GraphQL controller, or the schema of one", new HasGraphQl(sources));
                });
                wireGraphQl(module, task);
            });
        }
    }

    /** Asked when the task is about to run: the controllers are generated by then. */
    private static final class HasGraphQl
            implements org.gradle.api.specs.Spec<org.gradle.api.Task>, java.io.Serializable {

        private static final long serialVersionUID = 1L;

        private final File sources;

        HasGraphQl(File sources) {
            this.sources = sources;
        }

        @Override
        public boolean isSatisfiedBy(org.gradle.api.Task task) {
            File[] schemas =
                    new File(sources, "resources/graphql").listFiles((dir, name) -> name.endsWith(".graphqls"));
            if (schemas != null) for (File schema : schemas) if (BuildSettings.ownsGraphQl(schema)) return true;
            if (!sources.isDirectory()) return false;
            try (java.util.stream.Stream<java.nio.file.Path> all = java.nio.file.Files.walk(sources.toPath())) {
                return all.anyMatch(p -> p.getFileName().toString().matches(".*GraphQlController\\.(java|kt)"));
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }

    private void dependOnGeneration(Project project, TaskProvider<JavaExec> generation) {
        List<Project> targets = new ArrayList<Project>(project.getSubprojects());
        targets.add(project);

        // A module the generator runs - the project's own rules, declared as
        // "elasticore project(':rules')" - is compiled before generation, so
        // it cannot also wait for it: that is a cycle Gradle refuses. The same
        // for the modules it depends on in turn. Decided when a compile task
        // is configured, by which time every project has declared its own.
        for (Project target : targets) {
            target.getTasks()
                    .matching(task -> task.getName().equals("compileJava")
                            || task.getName().equals("compileKotlin")
                            // Generation writes resources too - the defaults of
                            // Spring HTTP ports - which have to be there when
                            // they are copied to the classpath.
                            || task.getName().equals("processResources")
                            // What reads the sources before the Kotlin compiler does, and what packs them.
                            || task.getName().equals("kaptGenerateStubsKotlin")
                            || task.getName().equals("kspKotlin")
                            || task.getName().equals("sourcesJar"))
                    .configureEach(task -> task.dependsOn(project.provider(() -> {
                        // Asked when the task graph is built, after every build script
                        // has declared its dependencies - also when a script
                        // configures compile tasks eagerly.
                        if (!generatorModules(project).contains(target.getPath())) {
                            return java.util.Collections.singletonList(generation.get());
                        }
                        if (new File(target.getProjectDir(), BLUEPRINT).isDirectory()) {
                            target.getLogger()
                                    .warn(
                                            "[elasticore] " + target.getPath() + " holds a blueprint but is on the"
                                                    + " generator's classpath, so it compiles before generation and without the generated sources.");
                        }
                        return java.util.Collections.emptyList();
                    })));
        }
    }

    /**
     * The annotations whose classes the Kotlin compiler opens in a Kotlin project of the build, whichever holds the
     * entities: {@code allOpen { annotation(...) }} of the all-open plugin. The plugin is the build's own, so its
     * extension is asked by name. Null where it is not known - a project not read yet, an extension made another way -
     * and where no project has Kotlin.
     */
    static java.util.List<String> kotlinAllOpen(Project project) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        boolean kotlin = false;
        for (Project p : project.getRootProject().getAllprojects()) {
            if (!p.equals(project) && !p.getState().getExecuted()) return null;
            Object allOpen = p.getExtensions().findByName("allOpen");
            kotlin |= allOpen != null || p.getExtensions().findByName("kotlin") != null;
            if (allOpen == null) continue;
            boolean read = false;
            for (java.lang.reflect.Method m : allOpen.getClass().getMethods()) {
                if (!m.getName().startsWith("getMyAnnotations") || m.getParameterCount() != 0) continue;
                try {
                    if (m.invoke(allOpen) instanceof Iterable<?> each) {
                        each.forEach(n -> out.add(String.valueOf(n)));
                        read = true;
                    }
                } catch (ReflectiveOperationException e) {
                    project.getLogger().debug("[elasticore] allOpen of {} was not read", p.getPath(), e);
                }
            }
            if (!read) return null;
        }
        return kotlin ? new java.util.ArrayList<>(out) : null;
    }

    /**
     * The Spring Boot version the generated code is compiled against: what
     * the elasticore block declares, or the version of the Spring Boot Gradle
     * plugin applied anywhere in the build - a root that only declares it
     * (apply false) and the modules that apply it alike. Null when the build
     * has no Spring Boot plugin, which the generator reads as Spring Boot 3.
     */
    static String springBootOf(Project project, ElastiCoreExtension extension) {
        if (extension.getSpringBoot().isPresent()) return extension.getSpringBoot().get();
        for (Project p : project.getRootProject().getAllprojects()) {
            Object plugin = p.getPlugins().findPlugin("org.springframework.boot");
            String version = plugin == null ? null : plugin.getClass().getPackage().getImplementationVersion();
            if (version != null) return version;
        }
        try {
            Class<?> type = Class.forName("org.springframework.boot.gradle.plugin.SpringBootPlugin",
                    false, project.getBuildscript().getClassLoader());
            return type.getPackage().getImplementationVersion();
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }
}
