package io.elasticore.maven;

import io.elasticore.base.plugin.BuildSettings;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;

/**
 * A goal that runs the generator: once for the project that holds the plugin, for every module of it with a blueprint.
 *
 * <p>In Gradle one root task generates for all modules and every module's compile waits for it. Maven has no such task:
 * a plugin in a root POM is inherited, and runs in each module. So the first of them to run does it for all, from the
 * root's directory, and the others are passed over - also when the root itself is not in the run ({@code mvn -pl app},
 * or {@code mvn} in the module's folder). A module that holds the plugin alone, its parent not, is generated alone.
 */
abstract class GeneratorMojo extends ElasticoreMojo {

    /** The modules of a parallel build (-T) take turns: the second waits until the code it compiles is written. */
    private static final Object ONE_AT_A_TIME = new Object();

    private static final String NAMES_IN_MESSAGES = "Where a message above names Gradle: ./gradlew elcore and elcore3"
            + " are mvn elasticore:generate, elcore3ts is elasticore:ts, elcoreDdl elasticore:ddl, elcoreValidate"
            + " elasticore:validate, elcoreMigrationCheck elasticore:migration-check; -P<name> is"
            + " -Delasticore.<name>; a setting of elasticore { } is an element of the plugin's <configuration>.";

    private MavenProject holder;
    private List<String> moduleDirs;
    private BuildSettings settings;

    @Override
    final void run(BuildSettings settings) throws MojoExecutionException, MojoFailureException {
        this.settings = settings;
        if (isLeftToTheDeveloper()) return;
        holder = holderOf(project(), plugin());
        if (holder.getPlugin(plugin()) == null && othersHoldIt()) {
            getLog().info("not set up here - the modules that hold the plugin run it");
            return;
        }
        synchronized (ONE_AT_A_TIME) {
            if (!first()) {
                getLog().info("done for " + holder.getArtifactId() + " already, with this module");
                return;
            }
            moduleDirs = settings.moduleDirs(holder.getBasedir(), modulesOf(holder));
            boolean typedHere = !inTheLifecycle() && project().equals(session().getTopLevelProject());
            if (!hasDomain() && !(typedHere && startsAProject())) {
                File blueprint = new File(base(), BuildSettings.BLUEPRINT);
                String none = "no blueprint domain in " + blueprint;
                if (typedHere || declares(project())) {
                    throw new MojoFailureException(none + " - run mvn elasticore:generate to create one, or write"
                            + " <domain>/env.yml and model/ there by hand");
                }
                // The plugin is a parent's, and not every module has a model. One that looks as if it had is told so.
                if (blueprint.isDirectory() || !holder.getModules().isEmpty()) getLog().warn(none + " - nothing to do");
                else getLog().info(none + " - nothing to do");
                return;
            }
            for (String warning : settings.warnings()) getLog().warn(warning);
            generate(settings);
        }
    }

    /** What the goal runs, for the whole of the project that holds the plugin. */
    abstract void generate(BuildSettings settings) throws MojoExecutionException, MojoFailureException;

    /** Whether the build passes the goal over, which the developer runs by hand. */
    boolean isLeftToTheDeveloper() {
        return false;
    }

    /** Whether the goal, typed in a project without a domain, asks for one. */
    boolean startsAProject() {
        return false;
    }

    /** The project whose run covers this one: the topmost parent that lists it as a module and holds the plugin. */
    static MavenProject holderOf(MavenProject project, String plugin) {
        MavenProject holder = project;
        MavenProject child = project;
        MavenProject parent = child.getParent();
        while (parent != null && parent.getBasedir() != null && lists(parent, child)) {
            if (parent.getPlugin(plugin) != null) holder = parent;
            child = parent;
            parent = child.getParent();
        }
        return holder;
    }

    private static boolean lists(MavenProject parent, MavenProject child) {
        for (String module : parent.getModules()) {
            if (moduleDir(parent.getBasedir(), module).equals(normal(child.getBasedir()))) return true;
        }
        return false;
    }

    /** A module's directory: a POM's {@code <module>} names it, or the POM file in it. */
    private static File moduleDir(File parent, String module) {
        File named = new File(parent, module);
        return normal(named.isFile() ? named.getParentFile() : named);
    }

    private static File normal(File dir) {
        return dir.toPath().toAbsolutePath().normalize().toFile();
    }

    private boolean othersHoldIt() {
        for (MavenProject each : session().getProjects()) {
            if (each.getPlugin(plugin()) != null) return true;
        }
        return false;
    }

    /** Whether it is the project's own POM that says the plugin, and for itself: not a parent's, or one it is. */
    private boolean declares(MavenProject project) {
        Model own = project.getOriginalModel();
        return !"pom".equals(project.getPackaging())
                && own.getBuild() != null
                && own.getBuild().getPluginsAsMap().containsKey(plugin());
    }

    /** Whether no other module of this build ran this execution of the goal for the project. */
    private boolean first() {
        String key = goal() + "@" + executionId() + " " + holder.getBasedir();
        return session().getRepositorySession().getData().set(key, null, Boolean.TRUE);
    }

    /**
     * The modules below a project, at every depth, whether this run builds them or not: the nearest first, then by
     * path, the order Gradle sees its subprojects in - the first module's blueprint gets schema.yml.
     */
    static List<File> modulesOf(MavenProject project) throws MojoExecutionException {
        List<File> found = new ArrayList<>();
        Path base = normal(project.getBasedir()).toPath();
        collect(base.toFile(), project.getModules(), found);
        found.sort(Comparator.comparing((File f) -> base.relativize(f.toPath()).getNameCount())
                .thenComparing(f -> base.relativize(f.toPath()).toString().replace('\\', '/')));
        return found;
    }

    private static void collect(File parent, List<String> modules, List<File> found) throws MojoExecutionException {
        for (String module : modules) {
            File dir = moduleDir(parent, module);
            if (found.contains(dir)) continue;
            found.add(dir);
            File named = new File(parent, module);
            File pom = named.isFile() ? named : new File(dir, "pom.xml");
            if (!pom.isFile()) continue;
            try (var in = Files.newInputStream(pom.toPath())) {
                collect(dir, new MavenXpp3Reader().read(in).getModules(), found);
            } catch (IOException | XmlPullParserException e) {
                throw new MojoExecutionException(pom + " cannot be read: " + e.getMessage(), e);
            }
        }
    }

    final MavenProject holder() {
        return holder;
    }

    final File base() {
        return holder.getBasedir();
    }

    /** The module directories the generator is told, or none for a project of one module. */
    final List<String> moduleDirs() {
        return moduleDirs;
    }

    final boolean hasDomain() {
        return BuildSettings.hasDomain(base(), moduleDirs);
    }

    /** What the rule engine is told of this project; the goal adds what it asks of it. */
    final Map<String, String> ruleEngineProperties() {
        return withTheBuildDir(settings.ruleEngineProperties(base(), moduleDirs, this::commandLine));
    }

    /** What the 2.x generator is told of it. */
    final Map<String, String> extractorProperties() {
        return withTheBuildDir(settings.generatorProperties(base(), moduleDirs, this::commandLine));
    }

    private Map<String, String> withTheBuildDir(Map<String, String> properties) {
        sayTheBuildDir(holder, properties);
        return properties;
    }

    final void ruleEngine(Map<String, String> properties) throws MojoExecutionException, MojoFailureException {
        stopUnless(fork(base(), generatorClasspath(), BuildSettings.RULE_ENGINE, properties, List.of()));
    }

    final void extractor(Map<String, String> properties) throws MojoExecutionException, MojoFailureException {
        stopUnless(fork(base(), generatorClasspath(), BuildSettings.EXTRACTOR, properties, extractorArguments()));
    }

    /**
     * Where the 2.x generator writes the sources, which it takes as an argument rather than a property. Only for a
     * single module: across modules each one's own root is derived from the blueprint it holds.
     */
    final List<String> extractorArguments() {
        return moduleDirs.isEmpty() ? List.of(new File(base(), "src/main/java").getAbsolutePath()) : List.of();
    }

    private void stopUnless(int exitValue) throws MojoFailureException {
        if (exitValue == 0) return;
        throw failed(goal() + " failed (exit value " + exitValue + ") - the reason is in its output above");
    }

    /**
     * Runs a check, which fails with the reason the generator writes to a file named here: the first one, and the
     * report.
     */
    final void check(String mainClass, Map<String, String> properties, List<String> arguments, String name)
            throws MojoExecutionException, MojoFailureException {
        File failure = new File(reports(holder), name + ".failure");
        long started = System.currentTimeMillis();
        // A reason an earlier run left must not stand for this one.
        delete(failure);
        properties.put(BuildSettings.FAILURE_FILE, failure.getAbsolutePath());
        int exitValue = fork(base(), generatorClasspath(), mainClass, properties, arguments);
        if (exitValue != 0) throw failed(BuildSettings.failureMessage(goal(), exitValue, failure, started));
    }

    private MojoFailureException failed(String message) {
        getLog().info(NAMES_IN_MESSAGES);
        return new MojoFailureException(message);
    }
}
