package io.elasticore.base.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which guides a project receives: the language a build asks for, read from
 * {@link GuideDeployer#LANGUAGE_PROPERTY}. And that a copy already there is
 * written again only when it differs.
 */
public class GuideDeployerTest {

    private static final Pattern HANGUL = Pattern.compile("[\\uac00-\\ud7a3]");

    /** A modification time no write of a test can give a file: 2001-01-01. */
    private static final FileTime LONG_AGO = FileTime.fromMillis(978307200000L);

    private String before;
    private String deploy;

    @BeforeEach
    public void remember() {
        before = System.getProperty(GuideDeployer.LANGUAGE_PROPERTY);
        // The build leaves the guides out of the projects of the other tests.
        deploy = System.getProperty(GuideDeployer.DEPLOY_PROPERTY);
        System.clearProperty(GuideDeployer.DEPLOY_PROPERTY);
    }

    @AfterEach
    public void restore() {
        if (deploy != null) System.setProperty(GuideDeployer.DEPLOY_PROPERTY, deploy);
        if (before == null) System.clearProperty(GuideDeployer.LANGUAGE_PROPERTY);
        else System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, before);
    }

    @Test
    @DisplayName("unset or blank is English; a known language however written is that language")
    public void theLanguageAskedFor() {
        System.clearProperty(GuideDeployer.LANGUAGE_PROPERTY);
        assertEquals("en", GuideDeployer.language());

        System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, "  ");
        assertEquals("en", GuideDeployer.language());

        System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, " KO ");
        assertEquals("ko", GuideDeployer.language());

        System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, "en");
        assertEquals("en", GuideDeployer.language());
    }

    @Test
    @DisplayName("a language the guides are not written in is English, with a warning that names it")
    public void anUnknownLanguageIsEnglishAndSaysSo() {
        System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, "fr");
        String printed = printedBy(new Runnable() {
            @Override
            public void run() {
                assertEquals("en", GuideDeployer.language());
            }
        });
        assertTrue(printed.contains("The guides are not written in 'fr' (en, ko); copying the English ones."), printed);
    }

    @Test
    @DisplayName("English guides at the top of elasticore-guide/, every other language in its own directory")
    public void theDirectories() {
        assertEquals("", GuideDeployer.directoryOf("en"));
        assertEquals("ko/", GuideDeployer.directoryOf("ko"));
    }

    @Test
    @DisplayName("a user's project - no checkout - gets the Korean guides from the jar when it asks")
    public void theKoreanGuidesComeFromTheClasspath(@TempDir Path root) throws IOException {
        System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, "ko");
        Path ko = Files.createDirectories(root.resolve("ko"));
        GuideDeployer.deployTo(ko.toString(), null);
        for (String guide : GuideDeployer.GUIDE_FILES) {
            String text = new String(Files.readAllBytes(ko.resolve(guide)), StandardCharsets.UTF_8);
            assertTrue(HANGUL.matcher(text).find(), guide + " is not the Korean guide");
        }
        assertTrue(Files.isRegularFile(ko.resolve(GuideIndex.FILE_NAME)));

        System.clearProperty(GuideDeployer.LANGUAGE_PROPERTY);
        Path en = Files.createDirectories(root.resolve("en"));
        GuideDeployer.deployTo(en.toString(), null);
        String first = Files.readAllLines(en.resolve(GuideDeployer.GUIDE_FILES[0]), StandardCharsets.UTF_8)
                .get(2);
        assertFalse(HANGUL.matcher(first).find(), first);
    }

    /**
     * A project that has the Korean guides - copied up to 3.0.261031-rc7 - and
     * asks for no language keeps them, and is told so; one that asks for English
     * gets English. The English guides already there stay English.
     */
    @Test
    @DisplayName("unset: the Korean guides already in the blueprint stay Korean, and the build says so")
    public void koreanGuidesAlreadyThereStayKorean(@TempDir Path root) throws IOException {
        System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, "ko");
        GuideDeployer.deployTo(root.toString(), null);
        assertTrue(GuideDeployer.isKorean(root));

        System.clearProperty(GuideDeployer.LANGUAGE_PROPERTY);
        final Path blueprint = root;
        String printed = printedBy(new Runnable() {
            @Override
            public void run() {
                GuideDeployer.deployTo(blueprint.toString(), null);
            }
        });
        assertTrue(printed.contains("are Korean and stay Korean"), printed);
        assertTrue(printed.contains("guides = 'en'"), printed);
        for (String guide : GuideDeployer.GUIDE_FILES) {
            String text = new String(Files.readAllBytes(root.resolve(guide)), StandardCharsets.UTF_8);
            assertTrue(HANGUL.matcher(text).find(), guide + " was replaced by the English guide");
        }

        System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, "en");
        GuideDeployer.deployTo(root.toString(), null);
        assertFalse(GuideDeployer.isKorean(root), "guides = 'en' copies the English guides");

        // English guides - a little Hangul in their examples - stay English.
        System.clearProperty(GuideDeployer.LANGUAGE_PROPERTY);
        GuideDeployer.deployTo(root.toString(), null);
        assertFalse(GuideDeployer.isKorean(root));
        assertEquals("en", GuideDeployer.language(root.toString()));
    }

    @Test
    @DisplayName("no guide in the blueprint yet is not Korean")
    public void anEmptyBlueprintIsNotKorean(@TempDir Path root) {
        assertFalse(GuideDeployer.isKorean(root));
    }

    /**
     * Issue 450: a file written again with the bytes it already had still gets
     * a new modification time, which is what a continuous build and an IDE go
     * by - every generation set off one more build that had nothing to do. The
     * times are set far back, so the assertion does not hang on how fine the
     * clock or the file system is.
     */
    @Test
    @DisplayName("the same guides copied again leave every file as it was, the index too")
    public void theSameGuidesAreNotWrittenAgain(@TempDir Path blueprint) throws IOException {
        System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, "en");
        GuideDeployer.deployTo(blueprint.toString(), null);
        List<Path> copied = copiedInto(blueprint);
        setLongAgo(copied);

        GuideDeployer.deployTo(blueprint.toString(), null);

        for (Path file : copied) {
            assertEquals(LONG_AGO, Files.getLastModifiedTime(file), file.getFileName() + " was written again");
        }
    }

    @Test
    @DisplayName("a guide that changed is copied again with the index, and the others are left as they were")
    public void aGuideThatChangedIsCopiedAgain(@TempDir Path root) throws IOException {
        System.setProperty(GuideDeployer.LANGUAGE_PROPERTY, "en");
        Path sources = Files.createDirectories(root.resolve("checkout/src/main/resources/elasticore-guide"));
        for (String guide : GuideDeployer.GUIDE_FILES) {
            try (InputStream in = GuideDeployer.class.getResourceAsStream("/elasticore-guide/" + guide)) {
                Files.copy(in, sources.resolve(guide));
            }
        }
        Path blueprint = Files.createDirectories(root.resolve("blueprint"));
        String checkout = root.resolve("checkout").toString();
        GuideDeployer.deployTo(blueprint.toString(), checkout);
        List<Path> copied = copiedInto(blueprint);
        setLongAgo(copied);

        GuideDeployer.deployTo(blueprint.toString(), checkout);
        for (Path file : copied) {
            assertEquals(LONG_AGO, Files.getLastModifiedTime(file), file.getFileName() + " was written again");
        }

        String guide = GuideDeployer.GUIDE_FILES[1];
        Files.write(
                sources.resolve(guide),
                "\nA line a later version adds.\n".getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.APPEND);
        GuideDeployer.deployTo(blueprint.toString(), checkout);

        assertArrayEquals(Files.readAllBytes(sources.resolve(guide)), Files.readAllBytes(blueprint.resolve(guide)));
        assertNotEquals(LONG_AGO, Files.getLastModifiedTime(blueprint.resolve(guide)), guide);
        // Its line count changed, so the index of it did.
        assertNotEquals(LONG_AGO, Files.getLastModifiedTime(blueprint.resolve(GuideIndex.FILE_NAME)));
        Path other = blueprint.resolve(GuideDeployer.GUIDE_FILES[0]);
        assertEquals(LONG_AGO, Files.getLastModifiedTime(other), other.getFileName() + " was written again");
    }

    /** Every guide and the index in the blueprint, each asserted to be there. */
    private static List<Path> copiedInto(Path blueprint) {
        List<Path> files = new ArrayList<Path>();
        for (String guide : GuideDeployer.GUIDE_FILES) files.add(blueprint.resolve(guide));
        files.add(blueprint.resolve(GuideIndex.FILE_NAME));
        for (Path file : files) assertTrue(Files.isRegularFile(file), file + " was not copied");
        return files;
    }

    private static void setLongAgo(List<Path> files) throws IOException {
        for (Path file : files) Files.setLastModifiedTime(file, LONG_AGO);
    }

    private static String printedBy(Runnable action) {
        PrintStream out = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(captured, true, "UTF-8"));
            action.run();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        } finally {
            System.setOut(out);
        }
        return new String(captured.toByteArray(), StandardCharsets.UTF_8);
    }
}
