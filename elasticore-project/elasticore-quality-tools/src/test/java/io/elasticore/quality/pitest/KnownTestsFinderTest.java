package io.elasticore.quality.pitest;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.pitest.junit5.JUnit5TestUnitFinder;
import org.pitest.testapi.Description;
import org.pitest.testapi.NullExecutionListener;
import org.pitest.testapi.ResultCollector;
import org.pitest.testapi.TestGroupConfig;
import org.pitest.testapi.TestUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnownTestsFinderTest {

    static final List<String> RAN = new ArrayList<>();

    /** Run by the finder here; the build's own test run finds it too, where it passes. */
    static class SampleTest {
        @Test
        void plain() {
            RAN.add("plain");
        }

        @ParameterizedTest
        @ValueSource(strings = {"a", "b"})
        void each(String value) {
            RAN.add(value);
            if (System.getProperty("KnownTestsFinderTest.fails") != null && value.equals("b")) {
                throw new AssertionError("b");
            }
        }
    }

    @TempDir
    Path folder;

    private KnownTestsFinder finder(boolean mutating) {
        return new KnownTestsFinder(
                (tests, listener) -> new JUnit5TestUnitFinder(new TestGroupConfig(), Collections.emptyList())
                        .findTestUnits(TopSampleTest.class, listener),
                folder,
                mutating);
    }

    private static List<String> names(List<TestUnit> units) {
        return units.stream().map(u -> u.getDescription().getQualifiedName()).collect(Collectors.toList());
    }

    @Test
    void theTestsAreFoundByRunningThemOnceAndReadAfterThat() {
        RAN.clear();
        List<TestUnit> ran = finder(false).findTestUnits(TopSampleTest.class, new NullExecutionListener());
        assertEquals(3, ran.size());
        assertEquals(3, RAN.size());

        RAN.clear();
        List<TestUnit> read = finder(true).findTestUnits(TopSampleTest.class, new NullExecutionListener());
        assertEquals(names(ran), names(read));
        assertEquals(Collections.emptyList(), RAN);

        for (TestUnit unit : read) {
            unit.execute(new Results());
        }
        assertEquals(3, RAN.size(), "each runs alone, a parameter's too: " + RAN);
    }

    @Test
    void aFailureOfATestReadIsToldToPit() {
        finder(false).findTestUnits(TopSampleTest.class, new NullExecutionListener());
        List<TestUnit> read = finder(true).findTestUnits(TopSampleTest.class, new NullExecutionListener());
        Results results = new Results();
        System.setProperty("KnownTestsFinderTest.fails", "yes");
        try {
            read.forEach(unit -> unit.execute(results));
        } finally {
            System.clearProperty("KnownTestsFinderTest.fails");
        }
        assertEquals(1, results.failed.size());
        assertTrue(results.failed.get(0).contains("invocation:#2"), results.failed.toString());
    }

    @Test
    void theCoverageRunRunsTheTestsWhateverIsThere() {
        finder(false).findTestUnits(TopSampleTest.class, new NullExecutionListener());
        RAN.clear();
        finder(false).findTestUnits(TopSampleTest.class, new NullExecutionListener());
        assertEquals(3, RAN.size());
    }

    @Test
    void aClassWithoutNamesIsRunAsBefore() {
        RAN.clear();
        assertEquals(
                3,
                finder(true)
                        .findTestUnits(TopSampleTest.class, new NullExecutionListener())
                        .size());
        assertEquals(3, RAN.size());
    }

    private static class Results implements ResultCollector {
        final List<String> failed = new ArrayList<>();

        @Override
        public void notifyEnd(Description description, Throwable t) {
            if (t != null) {
                failed.add(description.getName());
            }
        }

        @Override
        public void notifyEnd(Description description) {}

        @Override
        public void notifyStart(Description description) {}

        @Override
        public void notifySkipped(Description description) {}

        @Override
        public boolean shouldExit() {
            return false;
        }
    }
}

/** PIT's finder passes over a nested class, so the sample is one of its own. */
class TopSampleTest extends KnownTestsFinderTest.SampleTest {}
