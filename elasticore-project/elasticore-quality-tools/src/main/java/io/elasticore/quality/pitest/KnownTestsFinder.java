package io.elasticore.quality.pitest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.support.descriptor.AbstractTestDescriptor;
import org.junit.platform.launcher.TestIdentifier;
import org.pitest.junit5.JUnit5TestUnit;
import org.pitest.testapi.TestUnit;
import org.pitest.testapi.TestUnitExecutionListener;
import org.pitest.testapi.TestUnitFinder;

/**
 * Finds the tests of a class without running them, where PIT has run them
 * already.
 *
 * PIT's JUnit 5 plugin learns which tests a class has by running all of them.
 * The coverage run needs that; each JVM that tries mutations did it again, for
 * every class with a test of its mutations, before it tried the first - half an
 * hour of a large change, and none of it within a time limit. The coverage run
 * leaves the names here, and those JVMs read them.
 */
class KnownTestsFinder implements TestUnitFinder {

    private final TestUnitFinder running;
    private final Path folder;
    private final boolean mutating;

    /**
     * @param running  finds the tests of a class by running them
     * @param folder   where the names are kept
     * @param mutating whether this JVM tries mutations; the coverage run always
     *                 runs the tests, whatever an earlier one left
     */
    KnownTestsFinder(TestUnitFinder running, Path folder, boolean mutating) {
        this.running = running;
        this.folder = folder;
        this.mutating = mutating;
    }

    @Override
    public List<TestUnit> findTestUnits(Class<?> tests, TestUnitExecutionListener listener) {
        Path names = folder.resolve(tests.getName() + ".txt");
        try {
            if (mutating && Files.isRegularFile(names)) {
                return Files.readAllLines(names, StandardCharsets.UTF_8).stream()
                        .map(id -> new JUnit5TestUnit(tests, TestIdentifier.from(new Known(id))))
                        .collect(Collectors.toList());
            }
            List<TestUnit> found = running.findTestUnits(tests, listener);
            if (!mutating) {
                Files.createDirectories(folder);
                Files.write(
                        names,
                        found.stream()
                                .map(unit -> unit.getDescription().getName())
                                .collect(Collectors.toList()),
                        StandardCharsets.UTF_8);
            }
            return found;
        } catch (IOException e) {
            throw new UncheckedIOException("The tests of " + tests.getName() + " in " + folder, e);
        }
    }

    /** A test known by its id alone, which is all that running it takes. */
    private static final class Known extends AbstractTestDescriptor {
        Known(String id) {
            super(UniqueId.parse(id), id);
        }

        @Override
        public TestDescriptor.Type getType() {
            return TestDescriptor.Type.TEST;
        }
    }
}
