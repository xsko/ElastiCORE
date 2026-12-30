package io.elasticore.springboot3.schema;

import io.elasticore.springboot3.export.SearchExport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** DevTools restarts an application in a new class loader, and this library stays: it says the labels of the new one. */
class RestartedApplicationTest {

    public static class Row {
        public String name = "n";
    }

    private final ClassLoader before = Thread.currentThread().getContextClassLoader();

    @BeforeEach
    void korean() {
        LocaleContextHolder.setLocale(Locale.KOREAN);
    }

    @AfterEach
    void reset() {
        Thread.currentThread().setContextClassLoader(before);
        LocaleContextHolder.resetLocaleContext();
    }

    /** The application's classes and files as a build wrote them, in a loader of their own. */
    private URLClassLoader started(Path dir, String label) throws Exception {
        Files.createDirectories(dir.resolve("i18n"));
        Files.createDirectories(dir.resolve("elasticore"));
        Files.writeString(
                dir.resolve("i18n/again-labels_ko.properties"),
                "Item=" + label + "\nItem.name=" + label + " 이름\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                dir.resolve("elasticore/again-schema.json"),
                "{\"metaVersion\":1,\"domain\":\"again\",\"entities\":{\"Item\":{\"class\":\"" + Row.class.getName()
                        + "\",\"entity\":{\"name\":\"Item\",\"label\":\"Item\",\"dto\":\"ItemDTO\"},\"fields\":{}}}}",
                StandardCharsets.UTF_8);
        URLClassLoader loader = new URLClassLoader(new URL[] {dir.toUri().toURL()}, before);
        Thread.currentThread().setContextClassLoader(loader);
        return loader;
    }

    private static Object label() {
        return ((Map<?, ?>) SchemaInfo.of("again", "Item").get("entity")).get("label");
    }

    private static String titles() throws Exception {
        SearchExport.Request<Object> body = new SearchExport.Request<>();
        body.setColumns(List.of("name"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        SearchExport.of("again", "Item", Row.class, null).list(body, new MockHttpServletRequest(), response, List::of);
        return new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    @Test
    void theLabelsAreTheRestartedApplications(@TempDir Path first, @TempDir Path second) throws Exception {
        try (URLClassLoader one = started(first, "상품")) {
            assertThat(label()).isEqualTo("상품");
            assertThat(titles()).contains("상품 이름");
        }
        try (URLClassLoader two = started(second, "물건")) {
            assertThat(label()).isEqualTo("물건");
            assertThat(titles()).contains("물건 이름");
        }
    }
}
