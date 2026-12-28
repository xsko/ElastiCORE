package io.elasticore.quality.pitest;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.pitest.classpath.CodeSource;
import org.pitest.coverage.CoverageDatabase;
import org.pitest.coverage.TestInfo;
import org.pitest.mutationtest.build.DefaultTestPrioritiser;
import org.pitest.mutationtest.build.TestPrioritiser;
import org.pitest.mutationtest.build.TestPrioritiserFactory;

/**
 * The tests of a mutation in PIT's order, the quickest first, up to a number of
 * seconds of them (the plugin setting elasticoreTestSeconds; 0 or absent: all).
 *
 * A mutation no test detects runs every test of its line, the ones that take a
 * minute too: a few of them kept a large change waiting for two hours. One that
 * the tests within the time do not detect counts as survived, so the limit can
 * fail the gate and never pass it. The first test always runs.
 */
public class TestsWithinATimeFactory implements TestPrioritiserFactory {

    static final String SECONDS = "elasticoreTestSeconds";

    @Override
    public TestPrioritiser makeTestPrioritiser(Properties properties, CodeSource code, CoverageDatabase coverage) {
        TestPrioritiser all = new DefaultTestPrioritiser(coverage);
        long millis =
                1000L * Integer.parseInt(properties.getProperty(SECONDS, "0").trim());
        return mutation -> within(all.assignTests(mutation), millis);
    }

    @Override
    public String description() {
        return "The quickest tests of a mutation, up to a number of seconds of them";
    }

    static List<TestInfo> within(List<TestInfo> tests, long millis) {
        if (millis <= 0) {
            return tests;
        }
        List<TestInfo> kept = new ArrayList<>();
        long sum = 0;
        for (TestInfo test : tests) {
            sum += test.getTime();
            if (sum > millis && !kept.isEmpty()) {
                break;
            }
            kept.add(test);
        }
        return kept;
    }
}
