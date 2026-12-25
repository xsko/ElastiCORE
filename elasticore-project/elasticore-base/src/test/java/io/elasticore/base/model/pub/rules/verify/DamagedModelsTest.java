package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * A model with one thing wrong in it, as a slip of the hand leaves it: a value of another kind, a key gone, given twice
 * or misspelt, a list for a map. It is built, or refused with the file and the line of a place in it - never with a
 * stack trace, nor with an exit code alone. The damage is at random; Seeds has the line for one seed again.
 */
@Nightly
class DamagedModelsTest {

    /** Damaged models to a seed, each a project of its own: one that is refused stops the build for all of it. */
    private static final int MODELS = 12;

    /** A full model, a line for each key: what is damaged is one of them, with what stands under it. */
    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  St:",
            "    meta: enum @db(code)",
            "    fields:",
            "      code: string(3)",
            "      label: string(20)",
            "    enum:",
            "      OPEN: OP,Open",
            "      DONE: DN,Done",
            "  Lvl:",
            "    meta: enum",
            "    fields:",
            "      label: string(20)",
            "    enum:",
            "      LOW: low",
            "      HIGH: high",
            "entity:",
            "  Club:",
            "    meta: entity @dto @expose(20)",
            "    desc: A club",
            "    fields:",
            "      clubId: long @id @sequence",
            "      name: string(30)! @search(like) -- Name",
            "      level: Lvl",
            "  Member:",
            "    meta: entity @root @behavior @dto @expose(20)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      name: string(30)",
            "      st: St",
            "      club: Club @ManyToOne",
            "      joined: date @search(between)",
            "    commands:",
            "      rename:",
            "        to: string(30)",
            "        why: string(9)",
            "      leave:",
            "    states:",
            "      st:",
            "        initial: OPEN",
            "        close: OPEN -> DONE",
            "        reopen: DONE -> OPEN",
            "dto:",
            "  MemberCardDTO:",
            "    meta: dto @template(Member)",
            "    fields:",
            "      joined: --",
            "      more: string(5)",
            "  LooseDTO:",
            "    meta: dto",
            "    desc: loose",
            "    fields:",
            "      a: int",
            "      b: List<string>",
            "port:",
            "  Mail:",
            "    meta: http @url(\"http://x\")",
            "    methods:",
            "      send:",
            "        meta: method @post(\"/mail\")",
            "        params:",
            "          to: string",
            "          body: LooseDTO @body",
            "        return: LooseDTO",
            "metrics:",
            "  members: count(Member) -- Members",
            "  perClub: members / count(Club)",
            "");

    private static final String[] VALUES = {
        "7",
        "1.5",
        "010",
        "true",
        "no",
        "2024-01-01",
        "''",
        "' '",
        "'x'",
        "null",
        "~",
        "[]",
        "{}",
        "[a, b]",
        "{a: b}",
        "- a",
        "",
        "&x string(9)",
        "!!str 5",
        "x: y",
        "0x1F",
        "1_000",
        ".5",
        "'string(20) '",
        "\"string(20)",
        "string(",
        "string(20",
        "string)",
        "@id",
        "@",
        "@@id",
        "-- only a comment",
        "string(20) @",
        "string(20) @unknownword(1)",
        "*x",
        "%x",
        "|",
        ">"
    };

    private static final String[] KEYS = {"on", "no", "1", "'a b'", "2024-01-01", "null", "한글", "a.b", "a-b", "class"};

    @TestFactory
    @DisplayName("a damaged model is built, or refused with its file and line - never with a stack trace")
    Stream<DynamicTest> saidWhereItIs() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        for (long seed : Seeds.of(20)) {
            Random random = new Random(seed * 43);
            Map<String, String> damaged = new LinkedHashMap<String, String>();
            while (damaged.size() < MODELS) damage(random, damaged);
            for (Map.Entry<String, String> d : damaged.entrySet())
                tests.add(dynamicTest("seed " + seed + ", " + d.getKey(), () -> check(seed, d.getKey(), d.getValue())));
        }
        return tests.stream();
    }

    /** One thing in the model changed: what, and the model. */
    private static void damage(Random r, Map<String, String> into) {
        List<String> lines = new ArrayList<String>(Arrays.asList(MODEL.split("\n")));
        int at = r.nextInt(lines.size());
        String line = lines.get(at);
        String indent = line.replaceAll("\\S.*", "");
        String key = line.trim().replaceAll(":.*", "");
        int end = at + 1;
        while (end < lines.size() && lines.get(end).startsWith(indent + " ")) end++;
        List<String> block = new ArrayList<String>(lines.subList(at, end));
        String what;
        int how = r.nextInt(8);
        if (how < 3) {
            String value = VALUES[r.nextInt(VALUES.length)];
            lines.set(at, indent + key + ": " + value);
            // What stood under it goes with the value of before.
            lines.subList(at + 1, end).clear();
            what = "= " + value;
        } else if (how == 3) {
            lines.set(at, indent + key + ":");
            what = "without its value";
        } else if (how == 4) {
            lines.subList(at, end).clear();
            what = "gone";
        } else if (how == 5) {
            String other = KEYS[r.nextInt(KEYS.length)];
            lines.set(at, line.replaceFirst(Pattern.quote(key), java.util.regex.Matcher.quoteReplacement(other)));
            what = "called " + other;
        } else if (how == 6) {
            lines.addAll(at, block);
            what = "given twice";
        } else {
            lines.set(at, " " + line);
            what = "one space further in";
        }
        into.put("line " + (at + 1) + " (" + key + ") " + what, String.join("\n", lines) + "\n");
    }

    private static final Pattern PLACE = Pattern.compile("model/model\\.yml:\\d+");

    private static void check(long seed, String what, String model) throws Exception {
        String wrong = wrong(model);
        if (wrong == null) return;
        String least = Shrunk.of(model, DamagedModelsTest::smaller, m -> wrong.equals(wrong(m)));
        throw new AssertionError("A model damaged at " + what + " " + wrong + ". Again: "
                + Seeds.again(seed, DamagedModelsTest.class) + "\nThe smallest model that shows it:\n" + least);
    }

    /** Null where the model is built, or refused with a place. */
    private static String wrong(String model) throws Exception {
        try (BuiltProject project = new BuiltProject("hexagonal", "java", "jpa")) {
            project.set("elasticore.ddl.databases", "h2").domain("d", "", model);
            int code;
            try {
                code = project.run(CheckedRun::run);
            } catch (AssertionError e) {
                return e.getMessage().contains("stack trace")
                        ? "ends in a stack trace"
                        : "breaks a rule of every run: " + e.getMessage().split("\n")[0];
            } catch (Exception e) {
                return "ends in " + e.getClass().getSimpleName();
            }
            if (code == 0 || PLACE.matcher(project.log.replace('\\', '/')).find()) return null;
            return "is refused without a place in it";
        }
    }

    /** The model without one of its lines and what stands under it. */
    private static List<String> smaller(String model) {
        List<String> lines = Arrays.asList(model.split("\n", -1));
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).trim().isEmpty()) continue;
            String indent = lines.get(i).replaceAll("\\S.*", "");
            int end = i + 1;
            while (end < lines.size() && lines.get(end).startsWith(indent + " ")) end++;
            List<String> less = new ArrayList<String>(lines);
            less.subList(i, end).clear();
            out.add(String.join("\n", less));
        }
        // The largest parts first.
        Collections.sort(out, (a, b) -> Integer.compare(a.length(), b.length()));
        return out;
    }
}
