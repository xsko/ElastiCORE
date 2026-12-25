package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.model.pub.rules.Syntax;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The Java shell of the mapper's toSpec pair: the two overloads that open and
 * the return that closes, around the conditions {@link MapperSpecRules} emits.
 *
 * Separated for the same reason the mapper's own skeleton was: the conditions
 * are decided from the model and written through the seam, while this is a
 * fixed pair of methods. The second one reassigns its Specification parameter,
 * which Java allows and Kotlin does not - so a language that cannot supplies
 * its own shell rather than this one branching.
 */
public class MapperSpecShellRules implements CodeRules {

    private static final String BLOCK = MapperSpecRules.SPEC_BLOCK;

    @Rule(value = "mapper-spec-open", target = "mapper", order = 100)
    void open(EntitySpec e) {
        String en = e.getName();
        String dto = e.searchDtoClassName();
        SourceCode c = ctx(e);

        Syntax syntax = c.syntax();
        String spec = String.format("Specification<%s>", en);

        c.line(BLOCK, "    %s{", syntax.methodSignature("public static", spec, "toSpec",
                        syntax.parameter(dto, "searchDTO")))
         .line(BLOCK, "        %s", syntax.localVar(spec, "b",
                        syntax.sam(spec, "r, q, c", "c.conjunction()")))
         .line(BLOCK, "        %s", syntax.statement("return toSpec(searchDTO, b)"))
         .line(BLOCK, "    }")
         .line(BLOCK, "    ")
         .line(BLOCK, "    ")
         .line(BLOCK, "    %s{", syntax.methodSignature("public static", spec, "toSpec",
                        String.format("%s, %s", syntax.parameter(dto, "searchDTO"),
                                syntax.parameter(spec, "sp"))));
    }

    @Rule(value = "mapper-spec-close", target = "mapper", order = 120, phase = Rule.Phase.TAIL)
    void close(EntitySpec e) {
        String kept = MapperSpecRules.softDeleteCondition(ctx(e), e);
        if (kept != null) ctx(e).line(BLOCK, "        %s", kept);
        ctx(e).line(BLOCK, "        %s", ctx(e).syntax().statement("return sp"))
              .line(BLOCK, "    }");
    }

    /**
     * How many conditions the mapper itself may hold, in Java and in Kotlin. A Specification is Serializable, and the
     * compiler writes the way back of every such lambda of a class into one method, which may have 64 KB: with javac the
     * mapper does not compile from some 400 of them on (code too large), with kotlinc from some 540. The number stays
     * well below both: what a lambda takes there is the compiler's, and the project chooses its version.
     */
    private static final int CONDITIONS = 300;

    private static final Pattern LAMBDA = Pattern.compile("\\) -> ");

    private static final Pattern TO_SPEC =
            Pattern.compile("(?s)(.*toSpec\\(\\w+ searchDTO, (Specification<(\\w+)>) sp\\)\\{\\n)(.*\\n)    \\}(\\s*)");

    /**
     * The searches of a domain as its mapper holds them: as they are, and each in a class of its own where they are too
     * many for one. What calls toSpec does not change.
     */
    public static List<String> assembled(List<String> searches) {
        return assembled(searches, LAMBDA, TO_SPEC, m -> {
            String dto = m.group(1)
                    .substring(m.group(1).lastIndexOf('(') + 1, m.group(1).lastIndexOf(" searchDTO"));
            return m.group(1)
                    // Called after the search DTO: an entity may have several.
                    + "        return " + dto + "ToSpec.of(searchDTO, sp);\n    }\n    \n"
                    + "    /** A class of its own: the conditions of this domain are more than Java can keep in one. */\n"
                    + "    private static final class " + dto + "ToSpec {\n"
                    + "        static " + m.group(2) + " of(" + dto + " searchDTO, " + m.group(2) + " sp){\n"
                    + m.group(4).replaceAll("(?m)^(?=.)", "    ")
                    + "        }\n    }" + m.group(5);
        });
    }

    /**
     * The same for a language: how its lambda and its toSpec are written, and what stands in place of a search where
     * they are too many.
     */
    public static List<String> assembled(
            List<String> searches, Pattern lambda, Pattern toSpec, Function<Matcher, String> apart) {
        int conditions = 0;
        for (String search : searches) {
            Matcher m = lambda.matcher(search);
            while (m.find()) conditions++;
        }
        if (conditions <= CONDITIONS) return searches;
        List<String> out = new ArrayList<String>();
        for (String search : searches) {
            Matcher m = toSpec.matcher(search);
            out.add(m.matches() ? apart.apply(m) : search);
        }
        return out;
    }
}
