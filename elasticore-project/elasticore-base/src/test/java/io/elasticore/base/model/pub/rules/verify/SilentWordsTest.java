package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.loader.module.DslWords;
import io.elasticore.base.model.pub.rules.verify.WordProbes.Found;
import io.elasticore.base.model.pub.rules.verify.WordProbes.Mode;
import io.elasticore.base.model.pub.rules.verify.WordProbes.Probe;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The table of the check that no word of the DSL is dropped without a word ({@link SilentWords}), dsl-words.txt: a word
 * added to AnnotationWords.KNOWN, and a parameter the annotation guide shows, has to have a line there.
 */
public class SilentWordsTest {

    // ---- the table is whole ---------------------------------------------------------------

    @Test
    @DisplayName("every known word has a line in dsl-words.txt")
    public void everyKnownWordIsTried() throws IOException {
        Set<String> tried = new TreeSet<String>();
        for (Probe p : WordForms.read())
            tried.add(p.word.toLowerCase(Locale.ROOT).split("\\.")[0]);
        Set<String> missing = new TreeSet<String>(DslWords.known());
        missing.removeAll(tried);
        assertEquals(Collections.emptySet(), missing);
    }

    @Test
    @DisplayName("every parameter the annotation guide shows, @word(name=...), has a line in dsl-words.txt")
    public void everyParameterOfTheGuideIsTried() throws IOException {
        Set<String> tried = new TreeSet<String>();
        for (Probe p : WordForms.read()) parameters(p.with(), tried);
        Set<String> shown = new TreeSet<String>();
        String guide = new String(
                Files.readAllBytes(
                        new File("src/main/resources/elasticore-guide/elasticore-annotation-guide.md").toPath()),
                StandardCharsets.UTF_8);
        Matcher yaml = Pattern.compile("(?s)```yaml\n(.*?)```").matcher(guide.replace("\r\n", "\n"));
        while (yaml.find()) {
            for (String line : yaml.group(1).split("\n")) parameters(line.replaceAll("(^|\\s)#.*", ""), shown);
        }
        int found = shown.size();
        shown.removeAll(tried);
        assertEquals(Collections.emptySet(), shown);
        assertTrue(found > 15, "the parameters were found: " + found);
    }

    /** The parameters of the annotations of a line, "column(length)", in lower case. */
    private static void parameters(String line, Set<String> into) {
        Matcher m = Pattern.compile("@(\\w+)\\(((?:[^()\"']|\"[^\"]*\"|'[^']*'|\\([^()]*\\))*)\\)")
                .matcher(line);
        while (m.find()) {
            String arguments = m.group(2).replaceAll("\"[^\"]*\"|'[^']*'", "''");
            Matcher key = Pattern.compile("(?:^|,)\\s*(\\w+)\\s*=(?!=)").matcher(arguments);
            while (key.find()) into.add((m.group(1) + "(" + key.group(1) + ")").toLowerCase(Locale.ROOT));
        }
    }

    // ---- the check checks -------------------------------------------------------------------

    @Test
    @DisplayName("a word that does nothing is found, one that does is not")
    public void theCheckFindsAWordThatDoesNothing() throws Exception {
        List<Probe> lines = new ArrayList<Probe>();
        lines.add(new Probe(WordForms.FIELD, "string(30) {@jpa:NotRead}"));
        lines.add(new Probe(WordForms.FIELD, "string(30) {@notThere(1)}"));
        lines.add(new Probe(WordForms.FIELD, "string(30) {-- a comment}"));
        lines.add(new Probe(WordForms.FIELD, "string(30){ }"));
        lines.add(new Probe(WordForms.META, "entity @root @expose(20) {@table(ot_#)}"));
        Map<Probe, Found> found = WordProbes.run(new Mode("jpa", "java", "layered"), lines).found;
        assertEquals(Found.WRITTEN, found.get(lines.get(0)));
        assertEquals(Found.SAID, found.get(lines.get(1)));
        assertEquals(Found.WRITTEN, found.get(lines.get(2)));
        assertEquals(Found.SILENT, found.get(lines.get(3)));
        assertEquals(Found.WRITTEN, found.get(lines.get(4)));
    }

    @Test
    public void theModesALineNames() {
        Mode mode = new Mode("mybatis", "kotlin", "ddd");
        assertTrue(SilentWords.isIn(mode, "all"));
        assertTrue(SilentWords.isIn(mode, "jpa mybatis"));
        assertTrue(SilentWords.isIn(mode, "mybatis/ddd"));
        assertFalse(SilentWords.isIn(mode, "jpa mongo"));
        assertFalse(SilentWords.isIn(mode, "mybatis/java, jpa/kotlin"));
        assertEquals("a: b", SilentWords.reason("jpa: x | kotlin/ddd: a: b | all: y", mode));
        assertNull(SilentWords.reason("jpa: x | mongo: y", mode));
        assertNull(SilentWords.reason(null, mode));
    }
}
