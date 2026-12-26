package io.elasticore.base.model.loader.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The words the guides name are those the code has. A word that exists on paper alone - the DSL guide's table had
 * {@code @java(fullClass)} and {@code @GeneratedValue} - is copied into a model and does nothing there; a word no guide
 * names is one no reader can use. What is neither is in guide-words.txt, with what it is.
 */
public class GuideWordsTest {

    /** A name after '@' that starts a word, without the ones written in full or with a prefix: @jpa:Version, @a.b.C. */
    private static final Pattern NAME =
            Pattern.compile("(?<![A-Za-z0-9_@./])@([A-Za-z_][A-Za-z0-9_]*)(?![A-Za-z0-9_]|[:.][A-Za-z_])");

    private static final Pattern FENCE = Pattern.compile("^\\s*(?:> *)?```(\\w*)");

    /** The blocks that hold code: a name after '@' there is the language's. */
    private static final List<String> CODE = Arrays.asList(
            "java", "kotlin", "kt", "ts", "typescript", "xml", "sql", "groovy", "gradle", "bash", "json", "properties");

    @Test
    @DisplayName("every name after '@' in the guides is a word of the DSL, or guide-words.txt says what it is")
    void everyWordOfTheGuidesIsOne() throws IOException {
        Map<String, String> listed = listed("guide");
        Set<String> stale = new TreeSet<String>(listed.keySet());
        for (String folder : new String[] {"", "ko/"}) {
            Map<String, String> named = named(folder);
            Map<String, String> unknown = new LinkedHashMap<String, String>(named);
            unknown.keySet().removeIf(name -> isKnown(name) || listed.containsKey(name));
            assertEquals("{}", unknown.toString(), "on paper alone (name=where): correct the guide");
            stale.removeAll(named.keySet());
        }
        // One language may write a placeholder in its own letters.
        assertEquals("[]", stale.toString(), "guide-words.txt lists names no guide writes");
    }

    @Test
    @DisplayName("every word of the DSL is named in a guide, or guide-words.txt says why it is not")
    void everyWordIsInAGuide() throws IOException {
        Map<String, String> listed = listed("code");
        Map<String, String> others = listed("guide");
        for (String folder : new String[] {"", "ko/"}) {
            Set<String> named = new TreeSet<String>();
            for (String name : named(folder).keySet()) {
                // A guide that speaks of Java's @Version has not told a reader of a word of the DSL.
                if (!others.containsKey(name)) named.add(name.toLowerCase(Locale.ROOT));
            }
            Set<String> missing = new TreeSet<String>(AnnotationWords.KNOWN);
            missing.removeAll(named);
            missing.removeAll(listed.keySet());
            assertEquals("[]", missing.toString(), "no guide in " + folder + " names these words of the DSL");
            Set<String> stale = new TreeSet<String>(listed.keySet());
            stale.removeIf(word -> AnnotationWords.KNOWN.contains(word) && !named.contains(word));
            assertEquals("[]", stale.toString(), "guide-words.txt lists words that are named, or are none");
        }
    }

    @Test
    void theNamesThatAreRead() {
        assertEquals(
                "[expose, search, Transactional]",
                names("`@expose` @search(like) a@b.c @jpa:Version @dto:a.B")
                        .toString()
                        .replace(
                                "]",
                                ", "
                                        + names("(@Transactional) @io.acme.Mask x/@y")
                                                .toString()
                                                .substring(1)));
    }

    // ---- reading ------------------------------------------------------------------------

    private static boolean isKnown(String name) {
        return AnnotationWords.KNOWN.contains(name.toLowerCase(Locale.ROOT));
    }

    private static Set<String> names(String line) {
        Set<String> out = new TreeSet<String>();
        Matcher m = NAME.matcher(line);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** The names the guides of a language write outside of code, each with the first place. */
    private static Map<String, String> named(String folder) throws IOException {
        Map<String, String> out = new TreeMap<String, String>();
        File[] guides =
                new File("src/main/resources/elasticore-guide/" + folder).listFiles((d, n) -> n.endsWith("-guide.md"));
        assertTrue(guides != null && guides.length > 7, "the guides are there");
        for (File guide : guides) {
            String kind = null;
            int number = 0;
            for (String line : new String(Files.readAllBytes(guide.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
                number++;
                Matcher fence = FENCE.matcher(line);
                if (fence.find()) {
                    kind = kind == null ? fence.group(1).toLowerCase(Locale.ROOT) : null;
                    continue;
                }
                if (kind != null && CODE.contains(kind)) continue;
                // In a model or a setting, what follows '#' says what is generated.
                String text = kind == null ? line : line.replaceAll("(^|\\s)#.*", "");
                for (String name : names(text)) out.putIfAbsent(name, folder + guide.getName() + ":" + number);
            }
        }
        assertTrue(out.size() > 150, "the names were found: " + out.size());
        return out;
    }

    /** The names of one side of guide-words.txt, each with what it is. */
    private static Map<String, String> listed(String side) throws IOException {
        Map<String, String> out = new TreeMap<String, String>();
        File list = new File("src/test/resources/guide-words.txt");
        for (String line : new String(Files.readAllBytes(list.toPath()), StandardCharsets.UTF_8).split("\r?\n")) {
            String[] parts = line.split("\\s*\\|\\s*");
            if (line.startsWith("#") || !parts[0].equals(side)) continue;
            for (String name : parts[2].trim().split("\\s+")) out.put(name, parts[1]);
        }
        assertTrue(!out.isEmpty(), "the list was read");
        return out;
    }
}
