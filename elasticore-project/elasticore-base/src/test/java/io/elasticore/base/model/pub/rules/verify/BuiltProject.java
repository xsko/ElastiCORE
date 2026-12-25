package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.plugin.BuildSettings;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A project in a folder of its own that is built as often as a test wants, with the settings a build file gives: one
 * domain or several, whose models may change between two builds. GeneratedProject is the short way for one build.
 */
final class BuiltProject implements AutoCloseable {

    /** Something that generates with the System properties of the moment and gives the exit code. */
    interface Generator {
        int run() throws Exception;
    }

    final File dir;
    final String architecture;
    final String language;
    final String mode;

    private final Map<String, String> settings = new LinkedHashMap<String, String>();

    /** What the last build printed. */
    String log = "";

    BuiltProject(String architecture, String language, String mode) throws IOException {
        this.architecture = architecture;
        this.language = language;
        this.mode = mode;
        this.dir = Files.createTempDirectory("elcore-built").toFile();
        settings.putAll(passedByThePlugin(dir, architecture, language, "3"));
    }

    /**
     * What both plugins pass for a build file that says these words, from the class they have it from: a Kotlin build
     * names no generation, a Java one here says output = 'v3'.
     *
     * @param switches what the command line adds: force, ts
     */
    static Map<String, String> passedByThePlugin(
            File dir, String architecture, String language, String springBoot, String... switches) {
        BuildSettings build = new BuildSettings(BuildSettings.Tool.GRADLE);
        build.architecture = architecture;
        build.language = language;
        build.springBoot = springBoot;
        if (!"kotlin".equals(language)) build.output = "v3";
        List<String> said = Arrays.asList(switches);
        return build.ruleEngineProperties(
                dir, Collections.<String>emptyList(), name -> said.contains(name) ? "" : null);
    }

    /** A setting of the build file, by the property the plugin passes it as; null takes it out. */
    BuiltProject set(String property, String value) {
        if (value == null) settings.remove(property);
        else settings.put(property, value);
        return this;
    }

    /**
     * Writes a domain's blueprint, over the one it has.
     *
     * @param config lines of env.yml's config, each ending in a line break, or ""
     */
    BuiltProject domain(String name, String config, String model) throws IOException {
        write(
                "src/main/resources/blueprint/" + name + "/env.yml",
                "elasticore:\n  enable: true\n  config:\n    domainName: " + name
                        + "\n    framework: springboot\n    mode: " + mode + "\n    j2ee: jakarta\n" + config
                        + "  namespace:\n    base: io.acme." + name + "\n");
        return write("src/main/resources/blueprint/" + name + "/model/model.yml", model);
    }

    BuiltProject write(String path, String text) throws IOException {
        Path f = new File(dir, path).toPath();
        Files.createDirectories(f.getParent());
        Files.write(f, text.getBytes(StandardCharsets.UTF_8));
        return this;
    }

    /** A build, which has to succeed: what it printed. */
    String build() throws Exception {
        return build(CheckedRun::run);
    }

    String build(Generator generator) throws Exception {
        int code = run(generator);
        if (code != 0) throw new AssertionError("the build ended with " + code + ":\n" + said());
        return log;
    }

    /** A build that may fail: its exit code. */
    int run(Generator generator) throws Exception {
        Map<Object, Object> saved = new LinkedHashMap<Object, Object>();
        for (Object key : new ArrayList<Object>(System.getProperties().keySet())) {
            if (String.valueOf(key).startsWith("elasticore."))
                saved.put(key, System.getProperties().remove(key));
        }
        PrintStream out = System.out;
        PrintStream err = System.err;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream both = new PrintStream(bytes, true, "UTF-8");
        try {
            for (Map.Entry<String, String> s : settings.entrySet()) System.setProperty(s.getKey(), s.getValue());
            System.setProperty("elasticore.base.path", dir.getAbsolutePath());
            SourceCode.resetWarnings();
            System.setOut(both);
            System.setErr(both);
            return generator.run();
        } finally {
            System.setOut(out);
            System.setErr(err);
            log = new String(bytes.toByteArray(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            for (Object key : new ArrayList<Object>(System.getProperties().keySet())) {
                if (String.valueOf(key).startsWith("elasticore."))
                    System.getProperties().remove(key);
            }
            System.getProperties().putAll(saved);
            ModelCheck.reset();
        }
    }

    /** What the last build had to say, without the list of the files it wrote. */
    String said() {
        StringBuilder out = new StringBuilder();
        for (String line : log.replaceAll("\\x1B\\[[0-9;]*m", "").split("\n")) {
            if (line.startsWith("[elcore3]")
                    || line.contains(".yml:")
                    || line.contains("ERROR")
                    || line.contains("Exception"))
                out.append("    ").append(line.trim()).append('\n');
        }
        return out.length() == 0 ? log : out.toString();
    }

    /** The text of a file of the project, by its path. */
    String text(String path) throws IOException {
        return text(new File(dir, path).toPath());
    }

    private static String text(Path f) throws IOException {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    /** The files below a folder of the project, by path: none where it is not there. */
    Map<String, String> texts(String folder) throws IOException {
        Map<String, String> out = new TreeMap<String, String>();
        Path from = new File(dir, folder).toPath();
        if (!Files.exists(from)) return out;
        List<Path> files;
        try (Stream<Path> all = Files.walk(from)) {
            files = all.filter(Files::isRegularFile).collect(Collectors.toList());
        }
        for (Path f : files) out.put(dir.toPath().relativize(f).toString().replace('\\', '/'), text(f));
        return out;
    }

    @Override
    public void close() throws IOException {
        List<Path> paths;
        try (Stream<Path> all = Files.walk(dir.toPath())) {
            paths = all.collect(Collectors.toList());
        }
        for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
    }
}
