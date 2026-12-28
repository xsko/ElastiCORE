package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;

/** A project of one domain, "crm", generated whole from a model in a folder of its own: for a test to read what was written. */
final class GeneratedProject implements AutoCloseable {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.rules.kt",
        "elasticore.rules.ts",
        io.elasticore.base.model.pub.rules.RulesConfig.PROP_SPRING_BOOT
    };

    /** The run's exit code, what it printed, and what it refused. */
    final int code;

    final String log;
    final List<String> failures;

    final File project;
    private final String architecture;
    private final String extension;

    private GeneratedProject(
            File project, String architecture, String language, int code, String log, List<String> failures) {
        this.project = project;
        this.architecture = architecture;
        this.extension = language.equals("kotlin") ? ".kt" : language.equals("typescript") ? ".ts" : ".java";
        this.code = code;
        this.log = log;
        this.failures = failures;
    }

    /**
     * Generates the model.
     *
     * @param config lines of env.yml's config, each ending in a line break, and "  namespace:" with some of its own, or ""
     */
    static GeneratedProject of(
            String architecture, String language, String mode, String springBoot, String config, String model)
            throws Exception {
        return run(project(mode, config, model), architecture, language, springBoot);
    }

    /** What the 2.x generator writes of it. */
    static GeneratedProject twoX(String mode, String config, String model) throws Exception {
        GeneratedProject p = run(
                project(mode, config, model),
                "layered",
                "java",
                "3",
                "elasticore.rules.v3=",
                "elasticore.rules.v2=true");
        assertEquals(0, p.code, p.log);
        return p;
    }

    /** The 2.x-compatible output of a model over JPA. */
    static GeneratedProject compatible(String model) throws Exception {
        return twoX("jpa", "", model);
    }

    /** The same project generated once more, with these properties besides ({@code elasticore.ddl.databases=h2}). */
    GeneratedProject again(String... properties) throws Exception {
        GeneratedProject p = run(project, architecture, extension.equals(".kt") ? "kotlin" : "java", "3", properties);
        assertEquals(0, p.code, p.log);
        return p;
    }

    /** The same, whatever it answers. */
    GeneratedProject ran(String... properties) throws Exception {
        return run(project, architecture, extension.equals(".kt") ? "kotlin" : "java", "3", properties);
    }

    /** Another domain beside crm, for the next run to read. */
    GeneratedProject beside(String domain, String model) throws IOException {
        domain(project, domain, "jpa", "", model);
        return this;
    }

    /** The same project after a change of its model, or none, as a build does it: over what is there. */
    GeneratedProject from(String model) throws Exception {
        write(new File(project, "src/main/resources/blueprint/crm/model/model.yml"), model);
        return again("elasticore.rules.force=false");
    }

    /** What the developer writes into the class's file. */
    void edit(String className, java.util.function.UnaryOperator<String> edit) throws IOException {
        try (Stream<Path> all = Files.walk(project.toPath())) {
            Path file = all.filter(p -> p.endsWith(className + extension))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no " + className));
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
            String edited = edit.apply(text);
            assertTrue(!edited.equals(text), "nothing edited in " + text);
            write(file.toFile(), edited);
        }
    }

    /** Takes a folder of the project away, .elasticore for one. */
    void delete(String folder) throws IOException {
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> all = Files.walk(project.toPath().resolve(folder))) {
            all.forEach(paths::add);
        }
        for (int i = paths.size() - 1; i >= 0; i--) Files.delete(paths.get(i));
    }

    private static File project(String mode, String config, String model) throws IOException {
        File project = Files.createTempDirectory("elcore-crm").toFile();
        domain(project, "crm", mode, config, model);
        return project;
    }

    private static void domain(File project, String name, String mode, String config, String model) throws IOException {
        File dir = new File(project, "src/main/resources/blueprint/" + name);
        assertTrue(new File(dir, "model").mkdirs());
        write(
                new File(dir, "env.yml"),
                "elasticore:\n  enable: true\n  config:\n    domainName: " + name
                        + "\n    framework: springboot\n    mode: "
                        + mode + "\n    j2ee: jakarta\n" + config
                        + (config.contains("  namespace:\n") ? "" : "  namespace:\n")
                        + "    base: io.acme." + name + "\n");
        write(new File(dir, "model/model.yml"), model);
    }

    private static GeneratedProject run(
            File project, String architecture, String language, String springBoot, String... properties)
            throws Exception {
        Properties saved = new Properties();
        saved.putAll(System.getProperties());
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Object[] models = models();
        try {
            for (String k : KEYS) System.clearProperty(k);
            boolean client = "typescript".equals(language);
            BuiltProject.passedByThePlugin(
                            project, architecture, client ? "java" : language, springBoot, "force", client ? "ts" : "")
                    .forEach(System::setProperty);
            for (String p : properties) {
                String value = p.substring(p.indexOf('=') + 1);
                if (value.isEmpty()) System.clearProperty(p.substring(0, p.indexOf('=')));
                else System.setProperty(p.substring(0, p.indexOf('=')), value);
            }
            SourceCode.resetWarnings();
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            int code = CheckedRun.run();
            List<String> failures = ModelCheck.failures();
            String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            return new GeneratedProject(project, architecture, language, code, log, failures);
        } finally {
            System.setOut(out);
            System.setProperties(saved);
            ModelCheck.reset();
            restore(models);
        }
    }

    private static final String[] LOADED = {"context", "tmpCtx", "STATIC_DOMAIN_MAP"};

    /** The models the JVM holds, put back after the run: a rule another test tries on a spec alone looks into them. */
    private static Object[] models() throws ReflectiveOperationException {
        Object[] held = new Object[LOADED.length];
        for (int i = 0; i < held.length; i++) {
            Object value = loaded(LOADED[i]).get(null);
            held[i] = value instanceof Map ? new HashMap<Object, Object>((Map<?, ?>) value) : value;
        }
        return held;
    }

    private static void restore(Object[] held) throws ReflectiveOperationException {
        for (int i = 0; i < held.length; i++) loaded(LOADED[i]).set(null, held[i]);
    }

    private static Field loaded(String name) throws ReflectiveOperationException {
        Field f = BaseECoreModelContext.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /** The TypeScript client of that server, which has to succeed. */
    static GeneratedProject typescript(String architecture, String mode, String model) throws Exception {
        GeneratedProject p = of(architecture, "typescript", mode, "3", "", model);
        assertEquals(0, p.code, p.log);
        return p;
    }

    /** The same, on Spring Boot 3, that has to succeed. */
    static GeneratedProject ok(String architecture, String language, String mode, String config, String model)
            throws Exception {
        GeneratedProject p = of(architecture, language, mode, "3", config, model);
        assertEquals(0, p.code, p.log);
        return p;
    }

    /** The class's file, or null where none was written. */
    String file(String className) throws IOException {
        return named(className + extension);
    }

    /** The file of that name, or null where none was written. */
    String named(String fileName) throws IOException {
        Path hit = path(fileName);
        return hit == null ? null : new String(Files.readAllBytes(hit), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    /** Where the file of that name is, or null. */
    Path path(String fileName) throws IOException {
        try (Stream<Path> all = Files.walk(project.toPath())) {
            return all.filter(p -> p.getFileName().toString().equals(fileName))
                    .findFirst()
                    .orElse(null);
        }
    }

    /** The lines of a file that have the text. */
    List<String> lines(String fileName, String text) throws IOException {
        List<String> out = new ArrayList<String>();
        for (String line : named(fileName).split("\n", -1)) {
            if (line.contains(text)) out.add(line.trim());
        }
        return out;
    }

    /** Every file of the project, by its path in it. */
    Map<String, String> files() throws IOException {
        Map<String, String> out = new HashMap<String, String>();
        try (Stream<Path> all = Files.walk(project.toPath())) {
            for (Path p : (Iterable<Path>) all.filter(Files::isRegularFile)::iterator) {
                String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replace("\r\n", "\n");
                out.put(project.toPath().relativize(p).toString().replace('\\', '/'), text);
            }
        }
        return out;
    }

    /** The annotations above a field, a line each, without the ones that only document it. */
    List<String> annotations(String className, String field) throws IOException {
        List<String> found = new ArrayList<String>();
        for (String line : file(className).split("\n", -1)) {
            String l = line.trim();
            if (l.startsWith("@")) {
                if (!l.startsWith("@Schema(")) found.add(l);
            } else if (l.matches("(private .* |var )" + field + "( = .*)?[;:].*")
                    || l.matches("(open )?var " + field + ":.*")) {
                return found;
            } else if (!l.startsWith("/*") && !l.startsWith("*")) {
                found.clear();
            }
        }
        throw new AssertionError(className + " has no field " + field + "\n" + file(className));
    }

    @Override
    public void close() throws IOException {
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> all = Files.walk(project.toPath())) {
            all.forEach(paths::add);
        }
        for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
    }

    private static void write(File file, String text) throws IOException {
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }
}
