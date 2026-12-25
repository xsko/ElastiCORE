package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The names a constant of a Kotlin enumeration can have, asked of the compilers of Spring Boot 3 and 4 (build.gradle):
 * each word their lexers read by its place and each member of an Enum is a constant that compiles, or is refused and does
 * not. A word a newer Kotlin adds is asked too, once the version there is raised.
 */
class KotlinConstantNamesTest {

    @TempDir
    Path dir;

    /** A compiler, in a class loader that sees the JDK alone. */
    private static final class Kotlin implements AutoCloseable {
        private final URLClassLoader loader;
        private final String library;

        Kotlin(String boot) throws Exception {
            List<URL> jars = new ArrayList<URL>();
            String stdlib = null;
            for (String path :
                    System.getProperty("elcore.kotlin.boot" + boot, "").split(File.pathSeparator)) {
                File jar = new File(path);
                if (!jar.isFile()) continue;
                jars.add(jar.toURI().toURL());
                if (jar.getName().matches("kotlin-stdlib-\\d.*")) stdlib = path;
            }
            if (stdlib == null) {
                String missing = "The Kotlin compiler of Spring Boot " + boot
                        + " (kotlinOfBoot" + boot + " in build.gradle) was not resolved, so no name is asked of it."
                        + " Build once with a network.";
                if (System.getenv("CI") != null) throw new AssertionError(missing);
                Assumptions.abort(missing);
            }
            library = stdlib;
            loader = new URLClassLoader(
                    jars.toArray(new URL[0]), ClassLoader.getSystemClassLoader().getParent());
        }

        /** The words of one of the lexer's sets. */
        Set<String> words(String set) throws Exception {
            Object tokens = loader.loadClass("org.jetbrains.kotlin.lexer.KtTokens")
                    .getField(set)
                    .get(null);
            Object types = tokens.getClass().getMethod("getTypes").invoke(tokens);
            Set<String> words = new TreeSet<String>();
            for (int i = 0; i < Array.getLength(types); i++) {
                Object type = Array.get(types, i);
                words.add((String) type.getClass().getMethod("getValue").invoke(type));
            }
            // "as?" - AS_SAFE - and "!in" are operators.
            words.removeIf(word -> !word.matches("[a-z]+"));
            return words;
        }

        /** What the compiler says of the file, or "" where it compiles. */
        String compile(Path file) throws Exception {
            Object compiler = loader.loadClass("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler")
                    .getDeclaredConstructor()
                    .newInstance();
            Method exec = compiler.getClass().getMethod("exec", PrintStream.class, String[].class);
            ByteArrayOutputStream said = new ByteArrayOutputStream();
            Thread thread = Thread.currentThread();
            ClassLoader before = thread.getContextClassLoader();
            Object code;
            try {
                thread.setContextClassLoader(loader);
                code = exec.invoke(compiler, new PrintStream(said, true, "UTF-8"), new String[] {
                    "-no-stdlib", "-no-reflect", "-nowarn", "-cp", library, "-d", file + ".out", file.toString()
                });
            } finally {
                thread.setContextClassLoader(before);
            }
            String text = new String(said.toByteArray(), StandardCharsets.UTF_8);
            assertEquals("OK".equals(code.toString()), !text.contains("error:"), code + "\n" + text);
            return "OK".equals(code.toString()) ? "" : text;
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }
    }

    private static String word(Iterable<String> constants) {
        StringBuilder model = new StringBuilder(
                "enumeration:\n  Word:\n    meta: enum\n    fields:\n      said: string\n    enum:\n");
        for (String constant : constants)
            model.append("      ")
                    .append(constant)
                    .append(": ")
                    .append(constant)
                    .append('\n');
        return model.toString();
    }

    private Path file(String name, String text) throws Exception {
        return Files.write(dir.resolve(name), text.getBytes(StandardCharsets.UTF_8));
    }

    private void askedOf(String boot, String... refused) throws Exception {
        try (Kotlin kotlin = new Kotlin(boot)) {
            Set<String> hard = kotlin.words("KEYWORDS");
            Set<String> names = kotlin.words("SOFT_KEYWORDS");
            names.addAll(kotlin.words("MODIFIER_KEYWORDS"));
            assertTrue(names.containsAll(Arrays.asList("open", "value", "constructor", "init")), names.toString());
            for (Method member : Enum.class.getMethods()) names.add(member.getName());
            names.addAll(Arrays.asList("name", "ordinal", "entries", "values", "valueOf", "declaringClass"));
            names.removeAll(hard);
            names.removeAll(Arrays.asList(refused));

            String written;
            try (GeneratedProject p = GeneratedProject.of("layered", "kotlin", "jpa", boot, "", word(names))) {
                assertEquals(0, p.code, p.log);
                written = p.file("Word");
            }
            assertEquals("", kotlin.compile(file("Word" + boot + ".kt", written)), written);

            // What is refused does not compile either, each of them.
            hard.addAll(Arrays.asList(refused));
            StringBuilder others = new StringBuilder();
            for (String name : refused) {
                others.append(written.replace("enum class Word(", "enum class Word" + name + "(")
                        .replaceFirst("(?m)^    `abstract`\\(", "    " + name + "(")
                        .replaceAll("(?m)^package .*$", others.length() == 0 ? "$0" : ""));
            }
            String errors = kotlin.compile(file("Refused" + boot + ".kt", others.toString()));
            for (String name : refused) assertTrue(errors.contains(name), name + "\n" + errors);
            try (GeneratedProject p = GeneratedProject.of("layered", "kotlin", "jpa", boot, "", word(hard))) {
                assertEquals(1, p.code, p.log);
                assertEquals(hard.size(), p.failures.size(), p.failures.toString());
            }
        }
    }

    @Test
    @DisplayName("Kotlin of Spring Boot 3: each word it reads by its place is a constant that compiles")
    void ofSpringBoot3() throws Exception {
        askedOf("3", "name", "ordinal");
    }

    @Test
    @DisplayName("Kotlin of Spring Boot 4: the same, without a constant called entries")
    void ofSpringBoot4() throws Exception {
        askedOf("4", "name", "ordinal", "entries");
    }
}
