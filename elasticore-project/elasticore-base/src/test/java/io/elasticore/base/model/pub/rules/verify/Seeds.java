package io.elasticore.base.model.pub.rules.verify;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

/**
 * The seeds of the tests that make their models at random. A build has the same ones each time; the nightly run says
 * others with ELCORE_SEED, the first one, and ELCORE_ROUNDS, how many. One seed again, on any machine:
 *
 * <pre>ELCORE_SEED=20261225 ELCORE_ROUNDS=1 ./gradlew :elasticore-project:elasticore-base:test --tests '*RandomColumnsTest'</pre>
 */
final class Seeds {

    private Seeds() {}

    /**
     * The seeds of this run.
     *
     * @param rounds how many a build has, where the environment does not say
     */
    static List<Long> of(int rounds) {
        long first = number("ELCORE_SEED", 1);
        return LongStream.range(first, first + number("ELCORE_ROUNDS", rounds))
                .boxed()
                .collect(Collectors.toList());
    }

    /** How to run one seed again. */
    static String again(long seed, Class<?> test) {
        return "ELCORE_SEED=" + seed
                + " ELCORE_ROUNDS=1 ./gradlew :elasticore-project:elasticore-base:test --tests '*"
                + test.getSimpleName() + "'";
    }

    private static long number(String variable, long otherwise) {
        String value = System.getenv(variable);
        return value == null || value.trim().isEmpty() ? otherwise : Long.parseLong(value.trim());
    }
}
