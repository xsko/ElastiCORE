package io.elasticore.quality.pitest;

import java.nio.file.Paths;
import java.util.Collection;
import org.pitest.classinfo.ClassByteArraySource;
import org.pitest.junit5.JUnit5Configuration;
import org.pitest.testapi.Configuration;
import org.pitest.testapi.TestGroupConfig;
import org.pitest.testapi.TestPluginFactory;
import org.pitest.testapi.TestUnitFinder;

/**
 * PIT's JUnit 5 plugin with the tests found by {@link KnownTestsFinder}. PIT
 * asks it before the plugin itself. The build names the folder of the names
 * (elasticore.pit.tests, gradle/quality.gradle); without it nothing changes.
 */
public class KnownTestsPluginFactory implements TestPluginFactory {

    static final String FOLDER = "elasticore.pit.tests";

    @Override
    public Configuration createTestFrameworkConfiguration(
            TestGroupConfig groups,
            ClassByteArraySource source,
            Collection<String> excludedRunners,
            Collection<String> includedTestMethods) {
        return new JUnit5Configuration(groups, includedTestMethods) {
            @Override
            public int priority() {
                return DEFAULT_PRIORITY - 1;
            }

            @Override
            public TestUnitFinder testUnitFinder() {
                String folder = System.getProperty(FOLDER);
                TestUnitFinder running = super.testUnitFinder();
                return folder == null ? running : new KnownTestsFinder(running, Paths.get(folder), triesMutations());
            }
        };
    }

    /** The JVMs PIT starts are told apart by their main class. */
    private static boolean triesMutations() {
        return System.getProperty("sun.java.command", "").contains("MutationTestMinion");
    }

    @Override
    public String name() {
        return "elasticore-junit5";
    }

    @Override
    public String description() {
        return "JUnit 5, the tests of a class found once";
    }
}
