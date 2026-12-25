package io.elasticore.base.model.pub.rules.lang.kotlin;

import io.elasticore.base.model.pub.rules.base.MapperSpecRules;
import io.elasticore.base.model.pub.rules.base.MapperSpecShellRules;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.Rule;
import io.elasticore.base.model.pub.rules.Syntax;
import io.elasticore.base.model.pub.rules.SourceCode;
import java.util.List;
import java.util.regex.Pattern;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/**
 * The Kotlin shell of the mapper's toSpec pair.
 *
 * The conditions inside are the shared ones - which field searches by what is
 * decided from the model, and MapperSpecRules writes them through the seam.
 * What differs is the frame, and by more than spelling: the Java overload
 * reassigns its Specification parameter as it accumulates conditions, and a
 * Kotlin parameter cannot be reassigned. So the parameter is taken under
 * another name and the accumulator is a local the conditions can write to.
 */
public class KotlinMapperSpecShellRules implements CodeRules {

    private static final String BLOCK = MapperSpecRules.SPEC_BLOCK;

    @Rule(value = "kt-mapper-spec-open", target = "mapper", order = 100)
    void open(EntitySpec e) {
        String en = e.getName();
        String dto = e.searchDtoClassName();
        String spec = String.format("Specification<%s>", en);
        SourceCode c = ctx(e);
        c.requireSyntax(Syntax.KOTLIN, "kt-mapper-spec-open");

        c.line(BLOCK, "    @JvmStatic")
         .line(BLOCK, "    fun toSpec(searchDTO: %s): %s {", dto, spec)
         .line(BLOCK, "        val b = %s { r, q, c -> c.conjunction() }", spec)
         .line(BLOCK, "        return toSpec(searchDTO, b)")
         .line(BLOCK, "    }")
         .line(BLOCK, "    ")
         .line(BLOCK, "    ")
         .line(BLOCK, "    @JvmStatic")
         .line(BLOCK, "    fun toSpec(searchDTO: %s, spec: %s): %s {", dto, spec, spec)
         .line(BLOCK, "        var sp = spec");
    }

    @Rule(value = "kt-mapper-spec-close", target = "mapper", order = 120, phase = Rule.Phase.TAIL)
    void close(EntitySpec e) {
        String kept = MapperSpecRules.softDeleteCondition(ctx(e), e);
        if (kept != null) ctx(e).line(BLOCK, "        %s", kept);
        ctx(e).line(BLOCK, "        return sp")
              .line(BLOCK, "    }");
    }

    /**
     * How many lambdas the mapper itself may hold: kotlinc writes the way back of them into one method, as javac does
     * (MapperSpecShellRules), in some 120 bytes each. One that keeps two values - a between - takes 128, and 500 of
     * those are the 64 KB a method may have.
     */
    private static final int CONDITIONS = 500;

    private static final Pattern LAMBDA = Pattern.compile("Specification<\\w+> \\{ ");

    private static final Pattern TO_SPEC = Pattern.compile("(?s)(.*fun toSpec\\(searchDTO: (\\w+), "
            + "spec: (Specification<\\w+>)\\): Specification<\\w+> \\{\\n)(.*\\n)    \\}(\\s*)");

    /** The searches of a domain as its mapper holds them: each in an object of its own where they are too many for one. */
    public static List<String> assembled(List<String> searches) {
        return MapperSpecShellRules.assembled(
                searches,
                LAMBDA,
                CONDITIONS,
                TO_SPEC,
                m -> m.group(1)
                        + "        return " + m.group(2) + "ToSpec.of(searchDTO, spec)\n    }\n    \n"
                        + "    /** An object of its own: the conditions of this domain are more than one class can hold. */\n"
                        + "    private object " + m.group(2) + "ToSpec {\n"
                        + "        fun of(searchDTO: " + m.group(2) + ", spec: " + m.group(3) + "): " + m.group(3)
                        + " {\n"
                        + m.group(4).replaceAll("(?m)^(?=.)", "    ")
                        + "        }\n    }" + m.group(5));
    }
}
