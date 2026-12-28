package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.loader.module.DslWords;
import io.elasticore.base.model.pub.rules.verify.WordProbes.Found;
import io.elasticore.base.model.pub.rules.verify.WordProbes.Mode;
import io.elasticore.base.model.pub.rules.verify.WordProbes.Probe;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * No word of the DSL is dropped without a word (issues 158, 160, 170, 449, 568): what a developer writes changes what is
 * generated, or the build says that it does not. Each was fixed alone, until the next was found.
 *
 * The words, the places and what is meant to have no effect are in dsl-words.txt; the test of a store generates them in
 * the modes of that store that differ most: of all stores six, four with -PwordModes=4, and all eighteen with
 * -PwordModes=all, as the nightly run does.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class SilentWords {

    /** Four modes that have each store, architecture and language, in the pairs that share the fewest rules. */
    static final List<String> FOUR =
            Arrays.asList("jpa/java/layered", "jpa/kotlin/hexagonal", "mybatis/java/hexagonal", "mongo/java/ddd");

    /** The six of a pull request: where the words differ most, by what was found in all eighteen. */
    static final List<String> SIX = Arrays.asList(
            "jpa/java/layered",
            "jpa/java/hexagonal",
            "jpa/kotlin/ddd",
            "mybatis/java/layered",
            "mybatis/kotlin/hexagonal",
            "mongo/java/ddd");

    private final String store;

    SilentWords(String store) {
        this.store = store;
    }

    List<Mode> modes() {
        String asked = System.getProperty("elasticore.test.wordModes", "6");
        List<String> these = "4".equals(asked) ? FOUR : "6".equals(asked) ? SIX : Arrays.<String>asList();
        // A number nobody knows runs them all rather than none.
        boolean all = these.isEmpty();
        List<Mode> run = new ArrayList<Mode>();
        List<Mode> left = new ArrayList<Mode>();
        for (Mode mode : all()) {
            if (!mode.store.equals(store)) continue;
            (all || these.contains(mode.toString()) ? run : left).add(mode);
        }
        System.out.println("[words of the DSL] generated in " + run
                + (left.isEmpty() ? ", all modes of " + store : "; not in " + left + ", which -PwordModes=all adds"));
        return run;
    }

    static List<Mode> all() {
        List<Mode> out = new ArrayList<Mode>();
        for (String store : new String[] {"jpa", "mybatis", "mongo"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
                    out.add(new Mode(store, language, architecture));
                }
            }
        }
        return out;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("modes")
    @DisplayName("every word changes what is generated, or the build says that it does not")
    void everyWordDoesSomethingOrTheBuildSaysSo(Mode mode) throws Exception {
        WordProbes.Result result = WordProbes.run(mode, WordForms.read());
        List<String> silent = new ArrayList<String>();
        List<String> stale = new ArrayList<String>();
        List<String> untrue = new ArrayList<String>();
        for (Map.Entry<Probe, Found> e : result.found.entrySet()) {
            Probe p = e.getKey();
            boolean nothing = e.getValue() == Found.SILENT || e.getValue() == Found.DESCRIBED;
            boolean meant = reason(p.silent, mode) != null;
            if (e.getValue() == Found.WRITTEN
                    && SAID_TO_DO_NOTHING.matcher(result.why.get(p)).find()) {
                untrue.add(at(p) + " - " + result.why.get(p));
            }
            if (nothing && !meant) {
                silent.add(at(p) + (e.getValue() == Found.DESCRIBED ? " - in " + result.why.get(p) + " alone" : ""));
            } else if (!nothing && meant) {
                stale.add(at(p) + " - " + result.why.get(p));
            }
        }
        assertEquals(
                "",
                String.join("\n", silent),
                mode + ": these change no code, and the log does not name them. Make them work, say it with a DSL"
                        + " warning, or - when it is meant - write the reason into dsl-words.txt");
        assertEquals(
                "",
                String.join("\n", stale),
                mode + ": dsl-words.txt says that these change nothing here, and they do, or the build says so now");
        assertEquals(
                "",
                String.join("\n", untrue),
                mode + ": these change what is generated, and the build says that they are not read");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("modes")
    @DisplayName("a word changes nothing at a place where the table does not have it")
    void noWordIsReadWhereTheTableLeavesItOut(Mode mode) throws Exception {
        List<Probe> lines = WordForms.elsewhere(DslWords.places());
        assertTrue(lines.size() > 100, "the lines were made: " + lines.size());
        WordProbes.Result result = WordProbes.run(mode, lines);
        List<String> read = new ArrayList<String>();
        for (Map.Entry<Probe, Found> e : result.found.entrySet()) {
            String why = String.valueOf(result.why.get(e.getKey()));
            // Of a line that stops the build nothing is known.
            if (e.getValue() != Found.SAID || why.contains("REFUSED"))
                read.add(e.getKey().place + ": " + e.getKey().form + " - " + e.getValue() + " " + why);
        }
        assertEquals(
                "",
                String.join("\n", read),
                mode
                        + ": one of the words changes what is generated, and the build says that it is not read there. Give it the"
                        + " place in AnnotationWords");
    }

    /** The sentences that tell the developer to take the word away, or to write it elsewhere. */
    static final java.util.regex.Pattern SAID_TO_DO_NOTHING = java.util.regex.Pattern.compile(
            " SAID .*(?:is not read|are not read|says nothing|changes nothing|is written nowhere|nothing is written"
                    + "|(?:is|are) read (?:on|by|beside|where) |is written on )");

    private static String at(Probe p) {
        return "dsl-words.txt:" + p.at + " " + p.place + ": " + p.form;
    }

    /** Why a line changes nothing in a mode, of "mybatis mongo: ... | kotlin: ..."; null when it says none for it. */
    static String reason(String silent, Mode mode) {
        if (silent == null) return null;
        for (String each : silent.split(" \\| ")) {
            int at = each.indexOf(':');
            if (isIn(mode, each.substring(0, at))) return each.substring(at + 1).trim();
        }
        return null;
    }

    /** Whether a mode is one of those named: all, or some of "mybatis", "kotlin", "jpa/layered" ... */
    static boolean isIn(Mode mode, String named) {
        for (String each : named.trim().split("[ ,]+")) {
            boolean all = true;
            for (String part : each.split("/")) {
                all &= part.equals("all")
                        || part.equals(mode.store)
                        || part.equals(mode.language)
                        || part.equals(mode.architecture);
            }
            if (all) return true;
        }
        return false;
    }
}
