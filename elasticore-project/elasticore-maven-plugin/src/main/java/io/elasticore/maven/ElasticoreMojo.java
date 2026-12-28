package io.elasticore.maven;

import io.elasticore.base.plugin.BuildSettings;
import io.elasticore.base.util.BuildDir;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.project.MavenProject;

/**
 * What every goal takes and does: the settings of {@code elasticore { }} as {@code <configuration>}, by the same names,
 * and the generator run on them in a process of its own, as the Gradle plugin runs it.
 *
 * <p>The fields are filled by Maven from META-INF/maven/plugin.xml (src/main/plugin); what a setting means to the
 * generator is {@link BuildSettings}, which the Gradle plugin uses too.
 */
abstract class ElasticoreMojo extends AbstractMojo {

    // ---- the settings, named as in elasticore { }

    private String architecture;
    private String language;
    private String output;
    private String springBoot;
    private List<String> modules;
    private List<String> rules;
    private List<String> suppress;
    private String ossieName;
    private Map<String, String> runtimePackages;
    private String guides;
    private Boolean generateBeforeCompile;
    private Boolean typescriptClient;
    private Boolean merge;
    private Ddl ddl;
    private Naming naming;

    /** What a Gradle build gives a task with systemProperty: a property of the generator that has no setting. */
    private Map<String, String> systemProperties;

    private boolean skip;

    // ---- what Maven gives

    private MavenProject project;
    private MavenSession session;
    private MojoExecution execution;

    @Override
    public final void execute() throws MojoExecutionException, MojoFailureException {
        if (skip) {
            getLog().info("skipped (elasticore.skip)");
            return;
        }
        BuildSettings settings = settings();
        try {
            settings.check();
        } catch (IllegalArgumentException refused) {
            throw new MojoExecutionException(refused.getMessage());
        }
        run(settings);
    }

    /** The goal, with the settings read and nothing in them refused. */
    abstract void run(BuildSettings settings) throws MojoExecutionException, MojoFailureException;

    private BuildSettings settings() {
        BuildSettings settings = new BuildSettings(BuildSettings.Tool.MAVEN);
        settings.architecture = architecture;
        settings.language = language;
        settings.output = output;
        settings.springBoot = springBoot != null ? springBoot : springBootOf(projects());
        settings.kotlinAllOpen = kotlinAllOpen(projects());
        settings.modules = modules;
        settings.rules = rules;
        settings.suppress = suppress;
        settings.ossieName = ossieName;
        settings.runtimePackages = runtimePackages;
        settings.guides = guides;
        settings.merge = merge;
        if (ddl != null) {
            settings.ddlDatabases = ddl.databases;
            settings.ddlMigration = ddl.migration;
            settings.ddlComments = ddl.comments;
            settings.ddlOracleVersion = ddl.oracleVersion;
        }
        if (naming != null) {
            settings.namingDictionary = naming.dictionary;
            settings.namingTable = naming.table;
            settings.namingUnknownWord = naming.unknownWord;
            settings.namingLetterCase = naming.letterCase;
        }
        return settings;
    }

    final boolean generatesBeforeCompile() {
        return !Boolean.FALSE.equals(generateBeforeCompile);
    }

    final boolean writesTheClient() {
        return Boolean.TRUE.equals(typescriptClient);
    }

    final MavenProject project() {
        return project;
    }

    final MavenSession session() {
        return session;
    }

    /** Whether the build came to this goal by its lifecycle, rather than a developer typing it. */
    final boolean inTheLifecycle() {
        return execution.getSource() == MojoExecution.Source.LIFECYCLE;
    }

    /** The goal as it is typed. */
    final String goal() {
        return "elasticore:" + execution.getGoal();
    }

    final String executionId() {
        return execution.getExecutionId();
    }

    /** This plugin, as a POM's plugins are looked up. */
    final String plugin() {
        return execution.getGroupId() + ":" + execution.getArtifactId();
    }

    /**
     * A switch of the command line by the name Gradle takes it by: {@code -Delasticore.domain=shop} is {@code
     * -Pdomain=shop}. Null when it was not given, or given as false. {@code mode} is not one here: its uses are goals.
     */
    final String commandLine(String name) {
        String value = "mode".equals(name) ? null : session.getUserProperties().getProperty("elasticore." + name);
        return "false".equals(value) ? null : value;
    }

    /** This project and the others of the build, whatever part of it this run builds. */
    private List<MavenProject> projects() {
        List<MavenProject> all = new ArrayList<>();
        all.add(project);
        all.addAll(session.getAllProjects());
        return all;
    }

    /**
     * The annotations whose classes kotlin-maven-plugin opens in a project that has it, whichever holds the entities:
     * all-open:annotation=... among its pluginOptions. Null where no project has it.
     */
    static List<String> kotlinAllOpen(List<MavenProject> projects) {
        java.util.Set<String> out = null;
        for (MavenProject each : projects) {
            org.apache.maven.model.Plugin kotlin = each.getPlugin("org.jetbrains.kotlin:kotlin-maven-plugin");
            if (kotlin == null) continue;
            StringBuilder options = new StringBuilder(String.valueOf(kotlin.getConfiguration()));
            for (org.apache.maven.model.PluginExecution execution : kotlin.getExecutions())
                options.append('\n').append(execution.getConfiguration());
            if (out == null) out = new java.util.LinkedHashSet<>();
            for (String option : options.toString().split("[<>\\n]", -1)) {
                if (option.trim().startsWith(ALL_OPEN)) out.add(option.trim().substring(ALL_OPEN.length()));
            }
        }
        return out == null ? null : new ArrayList<>(out);
    }

    private static final String ALL_OPEN = "all-open:annotation=";

    /**
     * The Spring Boot version the generated code is compiled against: the one the projects manage - by
     * spring-boot-starter-parent, or an import of spring-boot-dependencies - or that of spring-boot-maven-plugin. Null
     * when none says it, which the generator reads as Spring Boot 3.
     */
    static String springBootOf(List<MavenProject> projects) {
        for (MavenProject each : projects) {
            if (each.getDependencyManagement() == null) continue;
            for (org.apache.maven.model.Dependency d :
                    each.getDependencyManagement().getDependencies()) {
                if ("org.springframework.boot:spring-boot:jar".equals(d.getManagementKey())) return d.getVersion();
            }
        }
        for (MavenProject each : projects) {
            org.apache.maven.model.Plugin boot = each.getPlugin("org.springframework.boot:spring-boot-maven-plugin");
            if (boot != null && boot.getVersion() != null) return boot.getVersion();
        }
        return null;
    }

    /** The classpath the generator runs on: this plugin's own, with what the POM adds to it (a rules module). */
    final List<String> generatorClasspath() {
        List<String> classpath = new ArrayList<>();
        for (Artifact artifact :
                execution.getMojoDescriptor().getPluginDescriptor().getArtifacts()) {
            classpath.add(artifact.getFile().getPath());
        }
        return classpath;
    }

    /**
     * Runs a main class with the properties, and answers its exit value. Its output is this build's.
     *
     * @param in the directory it runs in: the one its questions, and the files it answers them with, are about
     */
    final int fork(
            File in, List<String> classpath, String mainClass, Map<String, String> properties, List<String> arguments)
            throws MojoExecutionException {
        // mvn -q: warnings and errors only, as of the build itself.
        if (!getLog().isInfoEnabled()) properties.put(BuildSettings.QUIET, "true");
        if (systemProperties != null) properties.putAll(systemProperties);
        if (getLog().isDebugEnabled()) getLog().debug(mainClass + " " + arguments + " with " + properties);
        try {
            return Fork.run(in, classpath, mainClass, properties, arguments);
        } catch (IOException e) {
            throw new MojoExecutionException(goal() + " could not be run: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MojoExecutionException(goal() + " was interrupted", e);
        }
    }

    /** The build directory as the generator takes it: relative to the project, as in each of its modules. */
    static String buildDir(MavenProject project) {
        Path base = project.getBasedir().toPath();
        Path dir = new File(project.getBuild().getDirectory()).toPath();
        return dir.startsWith(base) && !dir.equals(base)
                ? base.relativize(dir).toString().replace('\\', '/')
                : "target";
    }

    /** The directory of this plugin's reports. */
    static File reports(MavenProject project) {
        return new File(project.getBasedir(), buildDir(project) + "/elasticore");
    }

    static void sayTheBuildDir(MavenProject project, Map<String, String> properties) {
        properties.put(BuildDir.PROPERTY, buildDir(project));
    }

    static void delete(File file) {
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException e) {
            // Held open (Windows): read only when this run wrote it (BuildSettings.failureMessage).
        }
    }
}
