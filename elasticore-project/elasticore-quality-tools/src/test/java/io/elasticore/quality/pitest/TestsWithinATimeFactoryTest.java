package io.elasticore.quality.pitest;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import org.pitest.coverage.TestInfo;
import org.pitest.mutationtest.build.TestPrioritiserFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TestsWithinATimeFactoryTest {

    private static TestInfo test(String name, int millis) {
        return new TestInfo("io.a.ATest", name, millis, Optional.empty(), 1);
    }

    private final List<TestInfo> tests = Arrays.asList(test("a", 400), test("b", 600), test("c", 1), test("d", 90000));

    @Test
    void theTestsWithinTheTimeAreKeptInTheirOrder() {
        assertEquals(tests.subList(0, 2), TestsWithinATimeFactory.within(tests, 1000));
        assertEquals(tests.subList(0, 3), TestsWithinATimeFactory.within(tests, 1001));
        assertEquals(tests, TestsWithinATimeFactory.within(tests, 91001));
    }

    @Test
    void aMutationHasATestHoweverLongItTakes() {
        assertEquals(tests.subList(3, 4), TestsWithinATimeFactory.within(tests.subList(3, 4), 1000));
        assertEquals(tests.subList(0, 0), TestsWithinATimeFactory.within(tests.subList(0, 0), 1000));
    }

    @Test
    void withoutATimeEveryTestIsKept() {
        assertEquals(tests, TestsWithinATimeFactory.within(tests, 0));
    }

    @Test
    void pitFindsTheOneFactory() {
        int found = 0;
        for (TestPrioritiserFactory each : ServiceLoader.load(TestPrioritiserFactory.class)) {
            assertEquals(TestsWithinATimeFactory.class, each.getClass());
            found++;
        }
        assertEquals(1, found, "PIT refuses two of them");
    }
}
