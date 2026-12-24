package io.elasticore.springboot3.validation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The language an answer is in, for what clients send in Accept-Language: chosen among the languages the
 * application has a file for.
 */
public class AcceptLanguageTest {

    /** An application's class path: a bundle's files, each saying which file it is. */
    private static final String[] FILES = {
        "i18n/shop-messages",
        "i18n/shop-messages_ko",
        "i18n/shop-messages_zh_TW",
        "i18n/shop-messages_pt_BR",
        "i18n/shop-messages_no",
        "i18n/shop-messages_iw",
        "i18n/shop-messages_ca_ES_valencia",
        "i18n/shop-messages_tlh",
        "messages_de",
        "ValidationMessages_fr",
    };

    @TempDir
    Path classPath;

    private ClassLoader before;
    private Application application;

    /** The application's class loader, counting what is looked for in it. */
    private static class Application extends URLClassLoader {

        int lookUps;

        Application(URL classPath, ClassLoader parent) {
            super(new URL[] {classPath}, parent);
        }

        @Override
        public URL getResource(String name) {
            lookUps++;
            return super.getResource(name);
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            lookUps++;
            return super.getResources(name);
        }
    }

    @BeforeEach
    void anApplication() throws IOException {
        for (String file : FILES) write(file, StandardCharsets.UTF_8, content(file));
        before = Thread.currentThread().getContextClassLoader();
        run(new Application(classPath.toUri().toURL(), before));
    }

    private static String content(String file) {
        return "which.file=" + file + "\nwith.value={0} in " + file + "\n";
    }

    private void write(String file, Charset charset, String content) throws IOException {
        Path path = classPath.resolve(file + ".properties");
        Files.createDirectories(path.getParent());
        Files.write(path, content.getBytes(charset));
    }

    private void run(Application started) throws IOException {
        if (application != null) application.close();
        application = started;
        Thread.currentThread().setContextClassLoader(application);
    }

    @AfterEach
    void reset() throws IOException {
        Thread.currentThread().setContextClassLoader(before);
        application.close();
        LocaleContextHolder.resetLocaleContext();
        RequestContextHolder.resetRequestAttributes();
    }

    private static void request(String acceptLanguage, Locale springWebLocale) {
        AcceptHeaderLocaleResolver resolver = new AcceptHeaderLocaleResolver();
        resolver.setDefaultLocale(springWebLocale);
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (acceptLanguage != null) request.addHeader("Accept-Language", acceptLanguage);
        request.setAttribute(DispatcherServlet.LOCALE_RESOLVER_ATTRIBUTE, resolver);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        LocaleContextHolder.setLocale(resolver.resolveLocale(request));
    }

    /** Written against 3.0.261221, before the languages were looked up another way: nothing here may change. */
    private static final String[][] TABLE = {
        // Accept-Language, the language chosen, the file a message is said by
        {null, "", "i18n/shop-messages"},
        {"ko-KR,ko;q=0.9,en;q=0.8", "ko_KR", "i18n/shop-messages_ko"},
        {"ko", "ko", "i18n/shop-messages_ko"},
        {"en-US,en;q=0.9,ko;q=0.8", "", "i18n/shop-messages"},
        {"en", "", "i18n/shop-messages"},
        {"en;q=0.5,ko;q=0.9", "ko", "i18n/shop-messages_ko"},
        {"sv-SE,sv;q=0.9,ko;q=0.8", "ko", "i18n/shop-messages_ko"},
        {"sv-SE,sv;q=0.9", "", "i18n/shop-messages"},
        {"zh-Hant-TW", "zh_TW_#Hant", "i18n/shop-messages_zh_TW"},
        {"zh-TW", "zh_TW", "i18n/shop-messages_zh_TW"},
        {"zh-Hant", "zh__#Hant", "i18n/shop-messages_zh_TW"},
        {"zh-CN,zh;q=0.9", "", "i18n/shop-messages"},
        {"zh-Hant-HK,ko;q=0.5", "ko", "i18n/shop-messages_ko"},
        {"zh-Hant-US,ko;q=0.5", "ko", "i18n/shop-messages_ko"},
        {"pt-BR", "pt_BR", "i18n/shop-messages_pt_BR"},
        {"pt-PT,ko;q=0.5", "ko", "i18n/shop-messages_ko"},
        {"pt", "", "i18n/shop-messages"},
        {"no", "no", "i18n/shop-messages_no"},
        {"nb-NO,ko;q=0.5", "ko", "i18n/shop-messages_ko"},
        {"he-IL", "he_IL", "i18n/shop-messages_iw"},
        {"ca-ES-valencia", "ca_ES_valencia", "i18n/shop-messages_ca_ES_valencia"},
        {"ca,ko;q=0.5", "ko", "i18n/shop-messages_ko"},
        {"tlh", "tlh", "i18n/shop-messages_tlh"},
        {"de-CH", "de_CH", "messages_de"},
        {"fr-FR", "fr_FR", "i18n/shop-messages"},
        {"*", "", "i18n/shop-messages"},
        {"ko;q=x,,;", "", "i18n/shop-messages"},
        {"!!", "", "i18n/shop-messages"},
        {" ", "", "i18n/shop-messages"},
    };

    @Test
    public void theLanguageOfOrdinaryHeaders() {
        ErrorMessages messages = new ErrorMessages(null, "i18n/shop-messages");
        List<String> expected = new ArrayList<>();
        List<String> found = new ArrayList<>();
        for (String[] row : TABLE) {
            request(row[0], null);
            expected.add(row[0] + " -> " + row[1] + " " + row[2]);
            found.add(row[0] + " -> " + messages.language() + " " + messages.text("which.file", "none"));
        }
        assertEquals(String.join("\n", expected), String.join("\n", found));
    }

    private static String said(ErrorMessages messages, String acceptLanguage) {
        request(acceptLanguage, null);
        return messages.language() + " " + messages.text("which.file", "none");
    }

    /** What nobody knows of a language tag is left out; the file it leads to is the same. */
    @Test
    public void aRegionOrVariantNobodyKnowsIsLeftOut() throws IOException {
        write("i18n/shop-messages_sr_Latn", StandardCharsets.UTF_8, content("i18n/shop-messages_sr_Latn"));
        ErrorMessages messages = new ErrorMessages(null, "i18n/shop-messages");
        assertEquals("ko i18n/shop-messages_ko", said(messages, "ko-ZZ"));
        assertEquals("ko_KR i18n/shop-messages_ko", said(messages, "ko-KR-abcde"));
        assertEquals("ko_KR i18n/shop-messages_ko", said(messages, "ko-KR-u-nu-thai"));
        assertEquals("ko i18n/shop-messages_ko", said(messages, "ko-Zzzz-KR"));
        // As ResourceBundle goes on: without the region, then without the script.
        assertEquals("sr__#Latn i18n/shop-messages_sr_Latn", said(messages, "sr-Latn-ZZ"));
        assertEquals("pt_BR i18n/shop-messages_pt_BR", said(messages, "pt-Zzzz-BR"));
    }

    /** The session, a cookie or a fixed resolver chose it: kept, as far as somebody knows it. */
    @Test
    public void aLanguageChosenAnotherWayIsKept() {
        ErrorMessages messages = new ErrorMessages(null, "i18n/shop-messages");
        LocaleContextHolder.setLocale(Locale.CANADA_FRENCH);
        assertEquals(Locale.CANADA_FRENCH, messages.language());
        LocaleContextHolder.setLocale(new Locale("tlh"));
        assertEquals("i18n/shop-messages_tlh", messages.text("which.file", "none"));
        LocaleContextHolder.setLocale(new Locale("qqq"));
        assertEquals(Locale.ROOT, messages.language());
        assertEquals("i18n/shop-messages", messages.text("which.file", "none"));
    }

    /**
     * A header of a thousand languages, sent again and again: nothing is looked for on the class path and
     * nothing is kept, whether the language is made up or only its region.
     */
    @Test
    public void whatAClientNamesIsNeitherLookedForNorKept() throws Exception {
        ErrorMessages messages = new ErrorMessages(null, "i18n/shop-messages");
        // Every file has been read once.
        for (String[] row : TABLE) sayAll(messages, row[0]);
        int lookUps = application.lookUps;
        int kept = kept(messages, ErrorMessages.class, BundleFiles.class);

        for (int request = 0; request < 20; request++) {
            StringBuilder header = new StringBuilder("sv");
            for (int i = 0; i < 1000; i++) {
                header.append(',').append(letters(request * 1000 + i));
            }
            assertEquals("none", sayAll(messages, header.toString()));
        }
        for (int i = 0; i < 500; i++) {
            assertEquals("Korean", sayAll(messages, "ko-" + letters(i).substring(2)));
            assertEquals("Korean", sayAll(messages, "ko-KR-" + letters(i) + "x"));
            assertEquals("Korean", sayAll(messages, "ko-KR-u-ca-" + letters(i)));
        }
        for (Locale each : Locale.getAvailableLocales()) sayAll(messages, each.toLanguageTag());

        assertEquals(lookUps, application.lookUps, "looked for on the class path");
        int after = kept(messages, ErrorMessages.class, BundleFiles.class);
        assertTrue(after <= kept, "kept " + kept + " before, " + after + " after");
    }

    private static String letters(int n) {
        return "" + (char) ('a' + n / 17576 % 26) + (char) ('a' + n / 676 % 26) + (char) ('a' + n / 26 % 26)
                + (char) ('a' + n % 26);
    }

    /** Everything an answer says: a code, one with a value, a label, a default. */
    private static String sayAll(ErrorMessages messages, String acceptLanguage) {
        request(acceptLanguage, null);
        messages.text("which.file", "none");
        messages.text("with.value", "none", 1200);
        messages.text("no.such.code", "none");
        messages.labelOrDefault("Order");
        messages.label(Label.of("Order"));
        return "ko".equals(messages.language().getLanguage()) ? "Korean" : "none";
    }

    /** How much the messages and their classes hold, in whatever maps and lists they hold it. */
    private static int kept(ErrorMessages messages, Class<?>... classes) throws Exception {
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        int size = sizeOf(messages, seen);
        for (Class<?> type : classes) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) size += sizeOf(read(field, null), seen);
            }
        }
        return size;
    }

    private static int sizeOf(Object value, Set<Object> seen) throws Exception {
        if (value == null || !seen.add(value)) return 0;
        int size = 0;
        if (value instanceof Map<?, ?> map) {
            size += map.size();
            for (Object each : new ArrayList<>(map.values())) size += sizeOf(each, seen);
        } else if (value instanceof Collection<?> collection) {
            size += collection.size();
        } else if (!(value instanceof ClassLoader)
                && (value.getClass().getName().startsWith("io.elasticore.")
                        || value.getClass().getName().startsWith("org.springframework."))) {
            for (Class<?> type = value.getClass(); type != Object.class; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers())
                            && !field.getType().isPrimitive()) {
                        size += sizeOf(read(field, value), seen);
                    }
                }
            }
        }
        return size;
    }

    private static Object read(Field field, Object of) throws Exception {
        field.setAccessible(true);
        return field.get(of);
    }

    /** A jar some packaging tools write, without entries for its directories, cannot be listed: its files are found by name. */
    @Test
    public void aJarThatCannotBeListedKeepsItsTranslations() throws IOException {
        Path jar = classPath.resolve("shop.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (String file : new String[] {"i18n/jar-messages", "i18n/jar-messages_ko", "i18n/jar-messages_zh_TW"}) {
                out.putNextEntry(new JarEntry(file + ".properties"));
                out.write(content(file).getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        // The JDK keeps a jar open that it read through a URL, and Windows deletes no open file.
        boolean caches = URLConnection.getDefaultUseCaches("jar");
        URLConnection.setDefaultUseCaches("jar", false);
        try {
            run(new Application(jar.toUri().toURL(), before));
            ErrorMessages messages = new ErrorMessages(null, "i18n/jar-messages");
            assertEquals("ko_KR i18n/jar-messages_ko", said(messages, "ko-KR,en;q=0.5"));
            assertEquals("zh_TW i18n/jar-messages_zh_TW", said(messages, "zh-TW"));
            assertEquals(" i18n/jar-messages", said(messages, "sv"));
        } finally {
            URLConnection.setDefaultUseCaches("jar", caches);
        }
    }

    /** Nor can a class loader that lists nothing at all. */
    @Test
    public void aClassLoaderThatListsNothingKeepsItsTranslations() throws IOException {
        run(new Application(classPath.toUri().toURL(), before) {
            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                throw new IOException("not here");
            }
        });
        ErrorMessages messages = new ErrorMessages(null, "i18n/shop-messages");
        assertEquals("ko i18n/shop-messages_ko", said(messages, "ko"));
        assertEquals("de_CH messages_de", said(messages, "de-CH"));
        assertEquals(" i18n/shop-messages", said(messages, "sv"));
    }

    /** Another bundle whose name begins the same is another bundle, and a text file is none. */
    @Test
    public void onlyTheBundlesOwnFilesCount() throws IOException {
        write("i18n/shop-messages2_sv", StandardCharsets.UTF_8, content("other"));
        write("i18n/shop-messages-old_sv", StandardCharsets.UTF_8, content("other"));
        Files.write(classPath.resolve("i18n/shop-messages_sv.txt"), new byte[0]);
        ErrorMessages messages = new ErrorMessages(null, "i18n/shop-messages");
        assertEquals("ko i18n/shop-messages_ko", said(messages, "sv,ko;q=0.5"));
    }

    /** A translation is read as it was: UTF-8, or ISO-8859-1 where the file is that. */
    @Test
    public void aFileInLatin1IsReadAsBefore() throws IOException {
        write("i18n/shop-messages_es", StandardCharsets.ISO_8859_1, "which.file=se\u00F1or\n");
        write("i18n/shop-messages_da", StandardCharsets.UTF_8, "which.file=n\u00F8gle\n");
        ErrorMessages messages = new ErrorMessages(null, "i18n/shop-messages");
        assertEquals("es se\u00F1or", said(messages, "es"));
        assertEquals("da n\u00F8gle", said(messages, "da"));
    }

    /** The files are those of the class loader the messages were made in, whatever thread asks. */
    @Test
    public void aThreadOfAnotherClassLoaderReadsTheSameFiles() {
        ErrorMessages messages = new ErrorMessages(null, "i18n/shop-messages");
        Thread.currentThread().setContextClassLoader(before);
        LocaleContextHolder.setLocale(Locale.KOREAN);
        assertEquals("i18n/shop-messages_ko", messages.text("which.file", "none"));
        assertEquals("ko i18n/shop-messages_ko", said(messages, "sv,ko;q=0.5"));
    }
}
