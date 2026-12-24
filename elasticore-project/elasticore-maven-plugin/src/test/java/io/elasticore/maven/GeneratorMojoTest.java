package io.elasticore.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.Profile;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the goals find out of the projects of a build; the goals themselves are run by MavenBuildTest. */
class GeneratorMojoTest {

    private static final String PLUGIN = "io.elasticore:elasticore-maven-plugin";

    @TempDir
    Path dir;

    @Test
    @DisplayName("a module is generated with the topmost parent that lists it and holds the plugin")
    void theProjectThatHoldsThePlugin() throws IOException {
        MavenProject root = project("", null, "app", "tools/pom.xml");
        MavenProject app = project("app", root, "web");
        MavenProject web = project("app/web", app);
        MavenProject tools = project("tools", root);
        // Nobody holds it: run by its full name, for the project it was run in.
        assertSame(web, GeneratorMojo.holderOf(web, PLUGIN));

        hold(web);
        hold(app);
        assertSame(app, GeneratorMojo.holderOf(web, PLUGIN));
        hold(root);
        assertSame(root, GeneratorMojo.holderOf(web, PLUGIN));
        // <module> may name the POM file.
        assertSame(root, GeneratorMojo.holderOf(tools, PLUGIN));

        // A parent beside the modules, or one from a repository, generates for none of them.
        MavenProject beside = project("parent", null);
        MavenProject child = project("child", beside);
        hold(beside);
        assertSame(child, GeneratorMojo.holderOf(child, PLUGIN));
        MavenProject remote = new MavenProject(new Model());
        child.setParent(remote);
        assertSame(child, GeneratorMojo.holderOf(child, PLUGIN));
    }

    @Test
    @DisplayName("modules whose parent holds the plugin and does not list them are told of each other")
    void theModulesGeneratedApart() throws IOException {
        MavenProject parent = project("parent", null);
        hold(parent);
        MavenProject core = domain(project("core", parent), "core");
        MavenProject app = domain(project("app", parent), "app");
        MavenProject plain = project("plain", parent);
        plain.setArtifactId("plain");
        hold(plain);
        MavenProject own = domain(project("own", null), "own");
        List<MavenProject> all = List.of(parent, core, app, plain, own);

        assertEquals(List.of("core"), GeneratorMojo.apart(app, PLUGIN, all));
        assertEquals(List.of("app"), GeneratorMojo.apart(core, PLUGIN, all));
        // A project that says the plugin for itself is alone on purpose.
        assertEquals(List.of(), GeneratorMojo.apart(own, PLUGIN, all));

        // Listed by that parent, one run generates for both.
        parent.getModel().addModule("../core");
        parent.getModel().addModule("../app");
        assertSame(parent, GeneratorMojo.holderOf(app, PLUGIN));
        assertEquals(List.of(), GeneratorMojo.apart(parent, PLUGIN, all));
        assertEquals(List.of(), GeneratorMojo.apart(own, PLUGIN, all));
    }

    /** A project with a domain that has the plugin, its parent's or its own. */
    private MavenProject domain(MavenProject project, String name) throws IOException {
        project.setArtifactId(name);
        hold(project);
        write(name + "/src/main/resources/blueprint/" + name + "/env.yml", "elasticore:\n");
        return project;
    }

    @Test
    @DisplayName("the modules at every depth, the nearest first and then by path")
    void theModules() throws Exception {
        MavenProject root = project("", null, "web", "core", "../beside");
        write("web/pom.xml", "<project><modules><module>admin</module><module>../core</module></modules></project>");
        write("core/pom.xml", "<project/>");
        assertEquals(List.of("core", "web", "../beside", "web/admin"), modulesOf(root));
    }

    @Test
    @DisplayName(
            "a module of a profile that is off is one of the project's, at every depth, and the root still its holder")
    void theModulesOfProfiles() throws Exception {
        MavenProject root = project("", null, "core");
        root.getModel().addProfile(profile("app"));
        // The profile that is on: Maven has its modules among the project's own, and once.
        root.getModel().addProfile(profile("core"));
        write(
                "app/pom.xml",
                "<project><profiles><profile><id>w</id><modules><module>web</module>"
                        + "<module>${where}</module></modules></profile></profiles></project>");
        assertEquals(List.of("app", "core", "app/${where}", "app/web"), modulesOf(root));

        // As the POM is written, too: the model Maven worked out may no longer have its profiles.
        MavenProject read = project("", null, "core");
        read.setOriginalModel(new Model());
        read.getOriginalModel().addProfile(profile("app"));
        assertEquals(List.of("app", "core", "app/${where}", "app/web"), modulesOf(read));

        // mvn in the module's own folder, its profile off: the root's run, not one of the module alone.
        MavenProject app = project("app", root);
        hold(app);
        hold(root);
        assertSame(root, GeneratorMojo.holderOf(app, PLUGIN));
    }

    @Test
    @DisplayName("Spring Boot's version is the one a project manages, else that of its plugin")
    void theSpringBootVersion() throws IOException {
        MavenProject plain = project("plain", null);
        assertNull(ElasticoreMojo.springBootOf(List.of(plain)));

        MavenProject plugin = project("plugin", null);
        plugin.getModel().setBuild(new Build());
        plugin.getModel().getBuild().addPlugin(plugin("org.springframework.boot", "spring-boot-maven-plugin", "4.0.9"));
        assertEquals("4.0.9", ElasticoreMojo.springBootOf(List.of(plain, plugin)));

        MavenProject managed = project("managed", null);
        DependencyManagement management = new DependencyManagement();
        management.addDependency(dependency("org.springframework.boot", "spring-boot-starter-web", "1"));
        management.addDependency(dependency("org.springframework.boot", "spring-boot", "4.0.10"));
        managed.getModel().setDependencyManagement(management);
        assertEquals("4.0.10", ElasticoreMojo.springBootOf(List.of(plain, plugin, managed)));
    }

    @Test
    @DisplayName("the build directory is said relative to the project")
    void theBuildDirectory() throws IOException {
        MavenProject project = project("app", null);
        project.getModel().setBuild(new Build());
        project.getBuild().setDirectory(new File(project.getBasedir(), "out/maven").getPath());
        assertEquals("out/maven", ElasticoreMojo.buildDir(project));
        assertEquals(new File(project.getBasedir(), "out/maven/elasticore"), ElasticoreMojo.reports(project));
        // Elsewhere: the modules each have their own, so it is not a place all of them can be told.
        project.getBuild().setDirectory(dir.resolve("elsewhere").toString());
        assertEquals("target", ElasticoreMojo.buildDir(project));
    }

    @Test
    @DisplayName("the GraphQL schema files of the output follow the sources'; the developer's are left alone")
    void theSchemaFiles() throws IOException {
        String ours = "# Generated by ElastiCORE from the compiled classes - do not edit: ...\n";
        write("src/shop.graphqls", ours + "type A\n");
        write("src/mine.graphqls", "type Mine\n");
        write("out/shop.graphqls", ours + "type Old\n");
        write("out/gone.graphqls", ours + "type Gone\n");
        write("out/mine.graphqls", "type Mine # as Maven filtered it\n");
        Path out = dir.resolve("root/out");

        GraphQlMojo.copy(dir.resolve("root/src").toFile(), out.toFile());

        assertEquals(ours + "type A\n", read(out.resolve("shop.graphqls")));
        assertFalse(Files.exists(out.resolve("gone.graphqls")));
        assertEquals("type Mine # as Maven filtered it\n", read(out.resolve("mine.graphqls")));
        // No schema at all: nothing to do, and no folder made for it.
        GraphQlMojo.copy(
                dir.resolve("root/none").toFile(), dir.resolve("root/new").toFile());
        assertFalse(Files.exists(dir.resolve("root/new")));
    }

    @Test
    @DisplayName("a main class is run with what it was given, and its output and exit value come back")
    void theProcess() throws Exception {
        java.io.PrintStream shown = System.out;
        java.io.ByteArrayOutputStream heard = new java.io.ByteArrayOutputStream();
        int exitValue;
        System.setOut(new java.io.PrintStream(heard, true, StandardCharsets.UTF_8));
        try {
            exitValue = Fork.run(
                    dir.toFile(),
                    List.of(System.getProperty("java.class.path").split(File.pathSeparator)),
                    Said.class.getName(),
                    Map.of("said", "a \"b\" C:\\new folder\\t"),
                    List.of("one two", "\\"));
        } finally {
            System.setOut(shown);
        }
        String output = heard.toString(StandardCharsets.UTF_8);
        assertEquals(3, exitValue, output);
        assertTrue(output.contains("[a \"b\" C:\\new folder\\t][one two][\\]\u00e9\uac00"), output);
        assertTrue(output.contains("on stderr"), output);
    }

    /** Stands in for the generator. */
    public static final class Said {
        public static void main(String[] args) {
            System.err.println("on stderr");
            System.out.print("[" + System.getProperty("said") + "][" + String.join("][", args) + "]\u00e9\uac00");
            System.exit(3);
        }
    }

    // ---- the projects

    private List<String> modulesOf(MavenProject project) throws Exception {
        return GeneratorMojo.modulesOf(project).stream()
                .map(f -> dir.resolve("root").relativize(f.toPath()).toString().replace('\\', '/'))
                .collect(Collectors.toList());
    }

    private static Profile profile(String module) {
        Profile profile = new Profile();
        profile.setId(module);
        profile.addModule(module);
        return profile;
    }

    private MavenProject project(String path, MavenProject parent, String... modules) throws IOException {
        Model model = new Model();
        model.setBuild(new Build());
        for (String module : modules) model.addModule(module);
        MavenProject project = new MavenProject(model);
        write(path + "/pom.xml", "<project/>");
        project.setFile(dir.resolve("root").resolve(path).resolve("pom.xml").toFile());
        project.setParent(parent);
        return project;
    }

    private static void hold(MavenProject project) {
        project.getModel().getBuild().addPlugin(plugin("io.elasticore", "elasticore-maven-plugin", "1"));
        project.getModel().getBuild().flushPluginMap();
    }

    private static Plugin plugin(String group, String artifact, String version) {
        Plugin plugin = new Plugin();
        plugin.setGroupId(group);
        plugin.setArtifactId(artifact);
        plugin.setVersion(version);
        return plugin;
    }

    private static Dependency dependency(String group, String artifact, String version) {
        Dependency dependency = new Dependency();
        dependency.setGroupId(group);
        dependency.setArtifactId(artifact);
        dependency.setVersion(version);
        return dependency;
    }

    private void write(String path, String text) throws IOException {
        Path file = dir.resolve("root").resolve(path.startsWith("/") ? path.substring(1) : path);
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
