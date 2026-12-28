package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.loader.module.DslWords;
import io.elasticore.base.model.pub.rules.verify.WordProbes.Mode;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The spellings of a word are one word: a model written with {@code @s} generates what it generates with {@code @search}.
 * A rule that asks for one spelling alone drops the others without a word. The model of elasticore-behavior and
 * spellings/spelled.yml are generated once for each spelling, and the files are compared as text.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class OneWordManySpellingsTest {

    /** The words with more than one spelling, as the guides and the readers have them. */
    static final String[][] SPELLINGS = {
        {"search", "s", "srch", "filter", "searchable"},
        {"id", "pk"},
        {"length", "len", "size"},
        {"column", "col", "db"},
        {"fk", "foreignKey"},
        {"min", "minval", "minvalue"},
        {"max", "maxval", "maxvalue"},
        {"notnull", "nn", "required"},
        {"json", "jsonProperty"},
        {"primitive", "prim"},
        {"dtype", "dtoType", "dto"},
        {"joinBy", "joinField"},
        {"readonly", "noinput"},
        {"writeonly", "nooutput"},
        {"jsonignore", "ignore"},
        {"desc", "description"},
        {"proto", "grpc", "protobug"},
        {"auth", "authorization"},
        {"get", "getMapping"},
        {"post", "postMapping"},
        {"put", "putMapping"},
        {"delete", "deleteMapping"}
    };

    private static final Path BEHAVIOR = Paths.get("../elasticore-behavior/blueprint");

    private static final Pattern WORD = Pattern.compile("@(\\w+)(?![\\w:])");

    private final Map<String, String> places = DslWords.places();

    static List<Mode> modes() {
        return SilentWords.all().stream().filter(m -> "java".equals(m.language)).collect(Collectors.toList());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("modes")
    @DisplayName("each spelling of a word generates the same files")
    void eachSpellingGeneratesTheSame(Mode mode) throws Exception {
        assertEquals("", String.join("\n", differences(mode)), mode + ": a rule asks for one spelling of a word");
    }

    /** What the files of the second and every further spelling have, and those of the first do not. */
    List<String> differences(Mode mode) throws Exception {
        List<String> out = new ArrayList<String>();
        int most = 0;
        for (String[] each : SPELLINGS) most = Math.max(most, each.length);
        TreeSet<String> written = new TreeSet<String>();
        Map<String, String> first = generated(mode, 0, true, written);
        assertTrue(first.size() > 200, "the model was generated: " + first.size() + " files");
        for (int i = 1; i < most; i++) {
            // Two spellings are all that most words have: the third and further ones in the small model alone.
            if (i == 2) first = generated(mode, 0, false, written);
            Map<String, String> other = generated(mode, i, i == 1, written);
            TreeSet<String> files = new TreeSet<String>(first.keySet());
            files.addAll(other.keySet());
            for (String file : files) {
                String one = first.get(file);
                String two = other.get(file);
                if (one == null || two == null)
                    out.add("spelling " + i + " " + file + (one == null ? " new" : " gone"));
                else if (!one.equals(two)) out.add("spelling " + i + " " + file + first(one, two));
            }
        }
        for (String[] each : SPELLINGS) {
            for (String word : each) {
                // A document does not read the @db of 2.x's tables, which the build says.
                if ("mongo".equals(mode.store) && "db".equals(word)) continue;
                assertTrue(written.contains(word), "the model has a @" + word);
            }
        }
        return out;
    }

    private static String first(String one, String two) {
        List<String> a = Arrays.asList(one.split("\n"));
        List<String> b = Arrays.asList(two.split("\n"));
        List<String> out = new ArrayList<String>();
        for (String line : a) if (!b.contains(line)) out.add("- " + line.trim());
        for (String line : b) if (!a.contains(line)) out.add("+ " + line.trim());
        return " " + (out.isEmpty() ? "(another order)" : String.join(" | ", out.subList(0, Math.min(4, out.size()))));
    }

    private Map<String, String> generated(Mode mode, int spelling, boolean whole, TreeSet<String> written)
            throws Exception {
        File project = Files.createTempDirectory("elcore-spelled").toFile();
        try {
            Path to = project.toPath().resolve("src/main/resources/blueprint");
            List<Path> models = new ArrayList<Path>();
            if (whole)
                try (Stream<Path> all = Files.walk(BEHAVIOR)) {
                    models = all.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
                }
            for (Path from : models) {
                write(
                        to.resolve(BEHAVIOR.relativize(from).toString()),
                        text(from).replace("@mode@", mode.store),
                        mode,
                        spelling,
                        written);
            }
            String env = text(BEHAVIOR.resolve("account/env.yml")).replace("@mode@", mode.store);
            write(to.resolve("spelled/env.yml"), env.replace("account", "spelled"), mode, spelling, written);
            String own = text(Paths.get("src/test/resources/spellings/spelled.yml"));
            // What is JPA's: MyBatis and MongoDB refuse the two words, and a search through a reference.
            if (!"jpa".equals(mode.store)) {
                own = own.replaceAll(" @onDelete\\(\\w+\\)", "")
                        .replaceAll("(?m)^.*@count\\(.*\n", "")
                        .replaceAll("(?m)^(.*@ManyToOne) @search(\\(eq\\))?", "$1");
            }
            // MongoDB refuses a reference held by another field on an entity that generates its own search.
            if ("mongo".equals(mode.store)) own = own.replace(" @joinBy(guestNo)", "");
            write(to.resolve("spelled/model/spelled.yml"), own, mode, spelling, written);
            ByteArrayOutputStream log = new ByteArrayOutputStream();
            List<String> failures = new ArrayList<String>();
            int code = WordProbes.generate(project, mode, null, log, failures);
            assertEquals(0, code, mode + ", spelling " + spelling + ": " + failures);
            Map<String, String> out = new TreeMap<String, String>();
            for (Map.Entry<String, String> e : WordProbes.files(project).entrySet()) {
                // The mark of a file holds the time and a hash of its own text.
                out.put(e.getKey(), e.getValue().replace("\r\n", "\n").replaceAll("(?m)^.*//ecd:.*$", ""));
            }
            return out;
        } finally {
            WordProbes.delete(project);
        }
    }

    private static String text(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private void write(Path file, String text, Mode mode, int spelling, TreeSet<String> written) throws IOException {
        StringBuilder out = new StringBuilder();
        boolean search = false;
        String section = "";
        for (String line : text.split("\n", -1)) {
            if (line.matches("\\w+:.*")) section = line.substring(0, line.indexOf(':'));
            boolean meta = line.trim().startsWith("meta:");
            if (meta) search = line.contains("@searchable(");
            int end = line.indexOf(" -- ");
            String words = end < 0 ? line : line.substring(0, end);
            boolean read = !file.endsWith("env.yml") && !line.trim().startsWith("#");
            out.append(read ? spelled(words, place(section, meta, search, line), mode, spelling, written) : words)
                    .append(end < 0 ? "" : line.substring(end))
                    .append('\n');
        }
        Files.createDirectories(file.getParent());
        Files.write(file, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** The letter of the place a line is at, as AnnotationWords has them. */
    private static String place(String section, boolean meta, boolean search, String line) {
        if ("dto".equals(section)) return meta ? (search ? "S" : "D") : search ? "Q" : "T";
        if ("enumeration".equals(section)) return meta ? "N" : "C";
        if ("port".equals(section)) return !meta ? "A" : line.contains("method ") ? "M" : "P";
        if (meta) return "E";
        return line.contains("List<") ? "L" : line.contains("@ManyToOne") ? "O" : "F";
    }

    private String spelled(String line, String place, Mode mode, int spelling, TreeSet<String> written) {
        Matcher m = WORD.matcher(line);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, "@" + spelling(m.group(1), place, mode, spelling, written));
        return m.appendTail(out).toString();
    }

    private String spelling(String word, String place, Mode mode, int spelling, TreeSet<String> written) {
        for (String[] each : SPELLINGS) {
            if (Arrays.stream(each).noneMatch(word::equalsIgnoreCase)) continue;
            // At the meta line of a search DTO @searchable is a word of its own, as @dto is on an entity.
            if ("EDSN".contains(place) && !Arrays.asList("desc", "proto").contains(each[0])) return word;
            List<String> read = new ArrayList<String>();
            for (String s : each) if (isRead(s, place, mode)) read.add(s);
            if (read.isEmpty()) return word;
            String now = read.get(spelling % read.size());
            written.add(now);
            return now;
        }
        return word;
    }

    private boolean isRead(String word, String place, Mode mode) {
        // A document does not read the @db of 2.x's tables, which the build says.
        if ("mongo".equals(mode.store) && "db".equals(word)) return false;
        String at = places.get(word.toLowerCase(Locale.ROOT));
        return at == null || at.contains(place);
    }
}
