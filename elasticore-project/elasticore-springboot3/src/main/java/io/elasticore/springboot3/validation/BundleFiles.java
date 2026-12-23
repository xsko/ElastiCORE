package io.elasticore.springboot3.validation;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The files a message bundle has on the class path beside its base file:
 * shop-messages_ko, shop-messages_zh_TW.
 *
 * They are looked for once, and every question after that is answered from
 * what was found. What a request names - a header holds thousands of
 * languages, and an error is answered before any sign-in - is never kept
 * here and causes no look-up on the class path.
 */
final class BundleFiles {

    /** ResourceBundle's own rules: which files a locale leads to, and how they are named. */
    private static final ResourceBundle.Control RULES =
            ResourceBundle.Control.getControl(ResourceBundle.Control.FORMAT_DEFAULT);

    /** By class loader - DevTools restarts an application in a new one - and by bundle. */
    private static final Map<ClassLoader, Map<String, BundleFiles>> FOUND =
            Collections.synchronizedMap(new WeakHashMap<ClassLoader, Map<String, BundleFiles>>());

    /** By class loader and directory: what {@link #list} found there. */
    private static final Map<ClassLoader, Map<String, Optional<Set<String>>>> LISTED =
            Collections.synchronizedMap(new WeakHashMap<ClassLoader, Map<String, Optional<Set<String>>>>());

    private final String basename;

    /** The files by what follows the bundle's name: ko, zh_TW. */
    private final Set<String> names = new HashSet<String>();

    private final Set<String> languages = new HashSet<String>();

    private BundleFiles(ClassLoader loader, String basename) {
        this.basename = basename;
        for (String name : find(loader, basename.replace('.', '/'))) {
            int end = name.indexOf('_');
            String written = end < 0 ? name : name.substring(0, end);
            // _iw is the file of he, as ResourceBundle reads it too.
            String language = new Locale(written).getLanguage();
            languages.add(language);
            names.add(language + name.substring(written.length()));
        }
    }

    static BundleFiles of(ClassLoader loader, String basename) {
        ClassLoader from = loader != null ? loader : BundleFiles.class.getClassLoader();
        return FOUND.computeIfAbsent(from, l -> new ConcurrentHashMap<String, BundleFiles>())
                .computeIfAbsent(basename, b -> new BundleFiles(from, b));
    }

    /** Whether there is a file in the language, for whatever region. */
    boolean speaks(String language) {
        return languages.contains(language);
    }

    /** Whether there is a file of exactly this locale. */
    boolean has(Locale locale) {
        // toBundleName writes the name's separator first: _ko.
        return !locale.getLanguage().isEmpty()
                && names.contains(RULES.toBundleName("", locale).substring(1));
    }

    /**
     * The files ResourceBundle reads for a locale, the closest first; the base file is not one of them.
     * The JDK remembers the locales it is asked about, so none is given here as a client wrote it.
     */
    List<Locale> leadingFrom(Locale locale) {
        List<Locale> files = new ArrayList<Locale>();
        for (Locale each : RULES.getCandidateLocales(basename, locale)) {
            if (has(each)) files.add(each);
        }
        return files;
    }

    /** The names of a bundle's files, without the bundle's own: ko, zh_TW. */
    private static Set<String> find(ClassLoader loader, String path) {
        String directory = path.substring(0, path.lastIndexOf('/') + 1);
        String file = path.substring(directory.length());
        Set<String> found = new HashSet<String>();
        Optional<Set<String>> listed = LISTED.computeIfAbsent(
                        loader, l -> new ConcurrentHashMap<String, Optional<Set<String>>>())
                .computeIfAbsent(directory, d -> list(loader, d));
        Set<String> all = listed.orElse(Collections.<String>emptySet());
        for (String name : all) {
            if (name.startsWith(file + "_")) found.add(name.substring(file.length() + 1));
        }
        // A jar written without entries for its directories cannot be listed: its files are asked for by
        // name, for every locale the JVM knows - a fixed number, once.
        if (listed.isEmpty() || (!all.contains(file) && loader.getResource(path + ".properties") != null)) {
            for (Locale each : Jvm.LOCALES) {
                String bundle = RULES.toBundleName(path, each);
                if (loader.getResource(bundle + ".properties") != null) {
                    found.add(bundle.substring(path.length() + 1));
                }
            }
        }
        return found;
    }

    /**
     * What a directory holds that can be a bundle's file, by its name: once for all bundles of the
     * directory, since the root's is in every jar. Empty where the class loader lists nothing.
     */
    private static Optional<Set<String>> list(ClassLoader loader, String directory) {
        Set<String> names = new HashSet<String>();
        try {
            for (Resource each :
                    new PathMatchingResourcePatternResolver(loader).getResources("classpath*:" + directory + "*")) {
                String name = each.getFilename();
                if (name != null && (name.endsWith(".properties") || name.endsWith(".class"))) {
                    names.add(name.substring(0, name.lastIndexOf('.')));
                }
            }
        } catch (IOException | RuntimeException cannotList) {
            return Optional.empty();
        }
        return Optional.of(names);
    }

    /** The locales the JVM knows, and every ISO 639 language: a fixed number, whatever is asked for. */
    static final class Jvm {

        static final Set<Locale> LOCALES = new HashSet<Locale>(Arrays.asList(Locale.getAvailableLocales()));

        static final Set<String> LANGUAGES = new HashSet<String>();

        static {
            for (String language : Locale.getISOLanguages()) LOCALES.add(new Locale(language));
            // ResourceBundle reads zh_TW as zh_Hant and the other way round. A JVM without its locale data
            // (a jlink image) lists neither.
            for (String tag : new String[] {"zh-TW", "zh-HK", "zh-MO", "zh-CN", "zh-SG", "zh-Hant", "zh-Hans"}) {
                LOCALES.add(Locale.forLanguageTag(tag));
            }
            LOCALES.remove(Locale.ROOT);
            for (Locale each : LOCALES) LANGUAGES.add(each.getLanguage());
        }

        private Jvm() {}
    }
}
