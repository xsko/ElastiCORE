package io.elasticore.base.model.pub.rules.verify;

import java.util.List;
import java.util.function.Function;

/** The smallest model that still fails, for the message of a test that makes its models at random. */
final class Shrunk {

    interface Fails<T> {
        boolean test(T model) throws Exception;
    }

    /** A test that fails says so in the time a reader waits for it: the smallest one until there. At night nobody waits. */
    private static final long MILLIS = "true".equals(System.getenv("ELCORE_NIGHTLY")) ? 600_000 : 120_000;

    private Shrunk() {}

    /**
     * Takes one thing after the other out, as long as the rest still fails.
     *
     * @param smaller the models with one thing less than the given one
     */
    static <T> T of(T model, Function<T, List<T>> smaller, Fails<T> fails) throws Exception {
        long until = System.currentTimeMillis() + MILLIS;
        T least = model;
        boolean less = true;
        while (less) {
            less = false;
            for (T candidate : smaller.apply(least)) {
                if (System.currentTimeMillis() > until) return least;
                if (fails.test(candidate)) {
                    least = candidate;
                    less = true;
                    break;
                }
            }
        }
        return least;
    }
}
