package io.elasticore.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Issue 621: what the ElastiCORE dependencies bring and the application does not use. */
public class UnusedLibrariesTest {

    private static final String DBMS =
            "port:\n  RowPort:\n    meta: dbms @datasource(\"x\")\n    methods:\n      find:\n        meta: query\n";

    private static final String HTTP = "port:\n  RatePort:\n    meta: http @url(\"http://x\")\n";

    /** More of the build script. */
    private String more = "";

    @TempDir
    Path projectDir;

    @Test
    @DisplayName("a port is an HTTP port unless its own meta line says dbms")
    public void whatAnHttpPortIs() {
        assertFalse(UnusedLibraries.declaresHttpPort("entity:\n  Port:\n    meta: entity\n"));
        assertFalse(UnusedLibraries.declaresHttpPort(DBMS));
        assertFalse(UnusedLibraries.declaresHttpPort(DBMS.replace("\n", "\r\n")));
        assertFalse(UnusedLibraries.declaresHttpPort("# port:\n" + DBMS + "\n# RatePort:\n#   meta: http\n"));
        assertFalse(UnusedLibraries.declaresHttpPort(DBMS + "  Other:\n    methods:\n      a:\n    meta: dbms\n"));
        assertTrue(UnusedLibraries.declaresHttpPort(HTTP));
        assertTrue(UnusedLibraries.declaresHttpPort(DBMS + HTTP.substring(6)));
        assertTrue(UnusedLibraries.declaresHttpPort(HTTP + DBMS.substring(6)));
        assertTrue(UnusedLibraries.declaresHttpPort(DBMS.replace("dbms", "proto")));
        // Not read for sure: the libraries stay.
        assertTrue(UnusedLibraries.declaresHttpPort("port:\n  RowPort:\n    methods:\n      find:\n"));
        assertTrue(UnusedLibraries.declaresHttpPort("port: {RowPort: {meta: dbms}}\n"));
        assertTrue(UnusedLibraries.declaresHttpPort("port:\n  RowPort: {meta: dbms}\nentity:\n"));
    }

    @Test
    @DisplayName("without an HTTP port a servlet application does not take its libraries")
    public void aServletApplication() throws IOException {
        assertEquals(
                "[com.github.javaparser:*, com.google.guava:*, io.github.java-diff-utils:*, io.netty:*,"
                        + " com.fasterxml.jackson.dataformat:jackson-dataformat-xml,"
                        + " org.springframework.boot:spring-boot-starter-webflux,"
                        + " tools.jackson.dataformat:jackson-dataformat-xml]",
                excluded(DBMS, "web"));
        assertEquals(excluded(DBMS, "web"), excluded("entity:\n", "webmvc"));
    }

    @Test
    @DisplayName("with one, or where nothing else serves the application, they stay")
    public void theyStay() throws IOException {
        String generator = "[com.github.javaparser:*, com.google.guava:*, io.github.java-diff-utils:*]";
        assertEquals(generator, excluded(HTTP, "web"));
        assertEquals(generator, excluded(DBMS, "data-jpa"));
        more = "elasticore { output = 'v2' }\n";
        assertEquals("[]", excluded(DBMS, "web"));
    }

    @Test
    @DisplayName("the configuration cache holds, and a new HTTP port brings the libraries back")
    public void theConfigurationCache() throws IOException {
        excluded(DBMS, "web");
        assertTrue(run("--configuration-cache").contains("Configuration cache entry stored"));
        assertTrue(run("--configuration-cache").contains("Reusing configuration cache"));
        write("src/main/resources/blueprint/shop/model/port.yml", DBMS + "# a comment\n");
        assertTrue(run("--configuration-cache").contains("Reusing configuration cache"));
        write("src/main/resources/blueprint/shop/model/port.yml", HTTP);
        String again = run("--configuration-cache");
        assertFalse(again.contains("Reusing configuration cache"), again);
        assertFalse(again.contains("spring-boot-starter-webflux"), again);
    }

    /** The rules on elasticore-springboot4, by group:module; the build is checked to leave every other dependency alone. */
    private String excluded(String port, String starter) throws IOException {
        write("settings.gradle", "rootProject.name = 'app'\n");
        write("src/main/resources/blueprint/shop/model/port.yml", port);
        write(
                "build.gradle",
                "plugins {\n  id 'java'\n  id 'io.elasticore'\n}\n"
                        + more
                        + "dependencies {\n  implementation 'io.elasticore:elasticore-base:1'\n"
                        + "  implementation 'io.elasticore.springboot4:elasticore-springboot4:1'\n"
                        + "  implementation 'org.springframework.boot:spring-boot-starter-" + starter + ":1'\n}\n"
                        + "def rules = []\n// After the plugin, which waits for the build script too.\nafterEvaluate { rules.addAll(configurations.implementation.dependencies.collect { d -> d.name + '='"
                        + " + d.excludeRules.collect { it.group + ':' + (it.module ?: '*') }"
                        + ".sort { a, b -> (a.endsWith('*') ? 0 : 1) <=> (b.endsWith('*') ? 0 : 1) ?: a <=> b } }) }\n"
                        + "tasks.register('rules') { doLast { rules.each { println it } } }\n");
        String output = run();
        String base = line(output, "elasticore-base=");
        assertEquals(base, line(output, "elasticore-springboot4="));
        assertEquals("[]", line(output, "spring-boot-starter-" + starter + "="));
        return base;
    }

    private static String line(String output, String start) {
        for (String line : output.split("\\R")) if (line.startsWith(start)) return line.substring(start.length());
        throw new AssertionError(start + " is not in " + output);
    }

    private String run(String... more) {
        String[] arguments = new String[more.length + 1];
        arguments[0] = "rules";
        System.arraycopy(more, 0, arguments, 1, more.length);
        return GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments(arguments)
                .build()
                .getOutput();
    }

    private void write(String file, String text) throws IOException {
        Path path = projectDir.resolve(file);
        Files.createDirectories(path.getParent());
        Files.write(path, text.getBytes(StandardCharsets.UTF_8));
    }
}
