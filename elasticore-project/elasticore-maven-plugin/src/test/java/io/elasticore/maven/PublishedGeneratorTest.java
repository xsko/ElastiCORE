package io.elasticore.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * elasticore-base as it is published, in the repository folder the build lays out for {@link MavenBuildTest}: what a
 * project that names it gets on its class path.
 */
class PublishedGeneratorTest {

    private static final String VERSION = System.getProperty("elasticore.it.version");

    private static Path published(String extension) {
        return Path.of(System.getProperty("elasticore.it.repository"), "io/elasticore/elasticore-base", VERSION)
                .resolve("elasticore-base-" + VERSION + "." + extension);
    }

    @Test
    @DisplayName(
            "JSqlParser is in the jar under a package of ours, where an application's Spring Data does not find it")
    void theParserIsNotTheApplications() throws IOException {
        List<String> notOurs = new ArrayList<>();
        List<String> notJava8 = new ArrayList<>();
        try (ZipFile jar = new ZipFile(published("jar").toFile())) {
            for (ZipEntry entry :
                    jar.stream().filter(e -> e.getName().endsWith(".class")).toList()) {
                byte[] bytes = jar.getInputStream(entry).readAllBytes();
                String name = entry.getName();
                if (!name.startsWith("io/elasticore/")
                        || new String(bytes, StandardCharsets.ISO_8859_1).contains("net/sf/jsqlparser"))
                    notOurs.add(name);
                // The version of the class file: 52 is Java 8.
                if (bytes[7] > 52) notJava8.add(name);
            }
            assertEquals(List.of(), notOurs);
            assertEquals(List.of(), notJava8);
            assertTrue(jar.getEntry("io/elasticore/shaded/jsqlparser/parser/CCJSqlParserUtil.class") != null);
            assertTrue(jar.getEntry("META-INF/LICENSE") != null);
            String notice = new String(
                    jar.getInputStream(jar.getEntry("META-INF/NOTICE")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(notice.contains("JSqlParser"), notice);
        }
        assertFalse(Files.readString(published("pom")).contains("jsqlparser"));
    }
}
