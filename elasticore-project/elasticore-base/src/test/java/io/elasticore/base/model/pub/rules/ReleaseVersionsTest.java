package io.elasticore.base.model.pub.rules;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The release the upgrade tests start from, elasticoreUpgradeFromVersion in gradle.properties, is one that can be on Maven
 * Central: elasticoreReleasedVersion or an older one. It is set by hand once Central has a release (RELEASING.md), and a
 * version that was never released would fail those tests on CI with no word about why.
 */
class ReleaseVersionsTest {

    /** As RELEASING.md has it: {@code 3.0.261127}, {@code 3.1.0}, {@code 3.1.0-rc1}. */
    private static final Pattern RELEASE = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)(?:-(alpha|beta|rc)(\\d+))?");

    private static final List<String> STAGES = Arrays.asList("alpha", "beta", "rc");

    @Test
    @DisplayName("the upgrade tests start from the last release on Maven Central, or from one before it")
    void theUpgradeTestsStartFromARelease() throws Exception {
        Properties properties = new Properties();
        try (InputStream in = new FileInputStream(new File(repositoryRoot(), "gradle.properties"))) {
            properties.load(in);
        }
        assertNull(problem(
                properties.getProperty("elasticoreUpgradeFromVersion"),
                properties.getProperty("elasticoreReleasedVersion")));
    }

    @Test
    @DisplayName("a version that is newer, a snapshot, mistyped or not there is found")
    void aWrongOneIsFound() {
        for (String older : new String[] {"3.1.0-rc5", "3.1.0-rc4", "3.1.0-beta9", "3.0.261221", "3.0.261119-alpha1"}) {
            assertNull(problem(older, "3.1.0-rc5"));
        }
        assertNull(problem("3.1.0-rc10", "3.1.0"));
        assertNull(problem("3.1.9", "3.1.10"));
        for (String wrong : new String[] {
            "3.1.0-rc55",
            "3.1.0-rc6",
            "3.1.0",
            "3.2.0-rc1",
            "4.0.0",
            "3.1.0-SNAPSHOT",
            "3.1.0.rc5",
            "3.1.0-r5",
            "",
            null
        }) {
            assertNotNull(problem(wrong, "3.1.0-rc5"), wrong);
        }
    }

    /** What is wrong with the version the upgrade tests start from; null where nothing is. */
    private static String problem(String from, String released) {
        long[] last = parts(released);
        assertNotNull(last, "elasticoreReleasedVersion in gradle.properties is no release: " + released);
        String said = "elasticoreUpgradeFromVersion in gradle.properties is " + from
                + ": it names a release that is on Maven Central, " + released + " or an older one (RELEASING.md)";
        long[] first = parts(from);
        if (first == null) return said;
        for (int i = 0; i < last.length; i++) {
            if (first[i] != last[i]) return first[i] < last[i] ? null : said;
        }
        return null;
    }

    /** The numbers of a version in the order they count, a pre-release before the release it leads to; null for another text. */
    private static long[] parts(String version) {
        Matcher m = RELEASE.matcher(version == null ? "" : version);
        if (!m.matches()) return null;
        boolean early = m.group(4) != null;
        return new long[] {
            Long.parseLong(m.group(1)),
            Long.parseLong(m.group(2)),
            Long.parseLong(m.group(3)),
            early ? STAGES.indexOf(m.group(4)) : STAGES.size(),
            early ? Long.parseLong(m.group(5)) : 0
        };
    }

    private static File repositoryRoot() throws Exception {
        File dir = new File(ReleaseVersionsTest.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        while (dir != null && !new File(dir, "settings.gradle").isFile()) dir = dir.getParentFile();
        assertTrue(dir != null, "no checkout root above the test's own classes");
        return dir;
    }
}
