package io.elasticore.gradle;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ModuleDependency;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;

/**
 * Keeps the libraries an application does not use off its runtime classpath: those of the generator, which runs on a
 * classpath of its own, and those of the HTTP ports where the model has none. They are left out of what the ElastiCORE
 * dependencies bring, so one the build declares itself stays.
 */
final class UnusedLibraries {

    private static final String[] DECLARED_IN = {"api", "implementation", "runtimeOnly"};

    /** Group and module; a null module is every one of the group. */
    private static final String[][] OF_THE_GENERATOR = {
        {"com.google.guava", null}, {"com.github.javaparser", null}, {"io.github.java-diff-utils", null}
    };

    private static final String[][] OF_HTTP_PORTS = {
        {"org.springframework.boot", "spring-boot-starter-webflux"},
        {"io.netty", null},
        {"com.fasterxml.jackson.dataformat", "jackson-dataformat-xml"},
        {"tools.jackson.dataformat", "jackson-dataformat-xml"}
    };

    private UnusedLibraries() {}

    static void leaveOut(Project project, List<File> blueprints) {
        boolean http = !servesByServlets(project)
                || project.getProviders()
                        .of(HttpPorts.class, spec -> spec.getParameters()
                                .getBlueprints()
                                .set(blueprints.stream().map(File::getPath).collect(Collectors.toList())))
                        .get();
        for (String name : DECLARED_IN) {
            Configuration declared = project.getConfigurations().findByName(name);
            if (declared == null) continue;
            for (Dependency d : declared.getDependencies()) {
                if (!(d instanceof ModuleDependency) || !isOurs(d.getName())) continue;
                exclude((ModuleDependency) d, OF_THE_GENERATOR);
                if (!http) exclude((ModuleDependency) d, OF_HTTP_PORTS);
            }
        }
    }

    private static boolean isOurs(String name) {
        return "elasticore-base".equals(name) || name.matches("elasticore-springboot[34]");
    }

    private static void exclude(ModuleDependency from, String[][] libraries) {
        for (String[] library : libraries) {
            java.util.Map<String, String> rule = new java.util.HashMap<String, String>();
            rule.put("group", library[0]);
            if (library[1] != null) rule.put("module", library[1]);
            from.exclude(rule);
        }
    }

    /** Without a servlet starter of its own the application may be served by the WebFlux these libraries bring. */
    private static boolean servesByServlets(Project project) {
        for (String name : DECLARED_IN) {
            Configuration declared = project.getConfigurations().findByName(name);
            if (declared == null) continue;
            for (Dependency d : declared.getDependencies()) {
                if (d.getName().matches("spring-boot-starter-(web|webmvc)")) return true;
            }
        }
        return false;
    }

    /**
     * Whether the model has a port that is not a DBMS port. A value source: the configuration cache keeps the answer,
     * so a saved blueprint configures the build again only where the answer is another.
     */
    public abstract static class HttpPorts implements ValueSource<Boolean, HttpPorts.Parameters> {

        /** Gradle makes one: it asks for a public constructor. */
        @Inject
        public HttpPorts() {}

        /** Where the DSL is. */
        public interface Parameters extends ValueSourceParameters {
            ListProperty<String> getBlueprints();
        }

        @Override
        public Boolean obtain() {
            for (String blueprint : getParameters().getBlueprints().get()) {
                Path root = new File(blueprint).toPath();
                if (!Files.isDirectory(root)) continue;
                try (Stream<Path> all = Files.walk(root)) {
                    for (Path file : (Iterable<Path>) all.filter(HttpPorts::isDsl)::iterator) {
                        if (declaresHttpPort(new String(Files.readAllBytes(file), StandardCharsets.UTF_8))) return true;
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            return false;
        }

        private static boolean isDsl(Path file) {
            return file.getFileName().toString().matches(".*\\.ya?ml") && Files.isRegularFile(file);
        }
    }

    private static final Pattern KEY = Pattern.compile("^( *)([^\\s#][^:]*):(.*)$");

    /**
     * A port whose own meta line does not say dbms. What is not read for sure - a port without a meta line, or one in
     * braces - counts as an HTTP port: its libraries stay.
     */
    static boolean declaresHttpPort(String yaml) {
        boolean inPorts = false;
        int portAt = -1;
        int partAt = -1;
        boolean open = false;
        for (String line : yaml.split("\r?\n", -1)) {
            Matcher key = KEY.matcher(line.replace("\ufeff", ""));
            if (!key.matches()) continue;
            int indent = key.group(1).length();
            String name = key.group(2).trim().replaceAll("[\"']", "");
            String value = key.group(3).trim();
            if (indent == 0) {
                if (open) return true;
                inPorts = "port".equals(name);
                portAt = -1;
                if (inPorts && !value.isEmpty() && !value.startsWith("#")) return true;
            } else if (inPorts && (portAt < 0 || indent <= portAt)) {
                if (open) return true;
                portAt = indent;
                partAt = -1;
                open = true;
            } else if (inPorts && (partAt < 0 || indent == partAt)) {
                partAt = indent;
                if ("meta".equals(name)) {
                    if (!value.matches("(?is)[\"']?(port\\s+)?dbms\\b.*")) return true;
                    open = false;
                }
            }
        }
        return open;
    }
}
