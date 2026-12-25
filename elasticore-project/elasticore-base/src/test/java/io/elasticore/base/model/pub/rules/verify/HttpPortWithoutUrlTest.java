package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.extract.ModelExtractor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An HTTP port whose address is only in configuration (issue 516): the model
 * gives no url, and {domain}.{Port}.url gives it in each environment. The
 * runtime registers a port by its ExternalService annotation, which 2.x - and
 * the 3.0 code after it - wrote only for a port with a url, so such a port had
 * no bean and lost its authorization key and timeouts with the annotation.
 * The 3.0 code now writes it for every HTTP port, with an empty url; the
 * 2.x-compatible output stays what 2.x writes. Generated here from the model of
 * the issue by the 2.x generator and by the rule engine.
 */
public class HttpPortWithoutUrlTest {

    private static final String PING =
            String.join("\n", "    methods:", "      ping:", "        meta: method @get(\"/ping\")", "");

    private static final String MODEL = String.join(
            "\n",
            "port:",
            "  NoUrlPort:",
            "    meta: http",
            PING,
            "  TimeoutOnlyPort:",
            "    meta: http @timeout(connect=300, read=500)",
            PING,
            "  AuthOnlyPort:",
            "    meta: http @auth(\"Bearer k\")",
            PING,
            "  PlaceholderPort:",
            "    meta: http @url(\"${probe.base-url}\")",
            PING,
            // What the 2.x-compatible output needs for an address only in configuration.
            "  EmptyUrlPort:",
            "    meta: http @url(\"\") @timeout(connect=300)",
            PING,
            // A form post, which a Spring client does not send as the runtime does.
            "  FormPort:",
            "    meta: http",
            "    methods:",
            "      token:",
            "        meta: method @HttpEndpoint(url=\"/token\", method=\"POST\","
                    + " contentType=\"application/x-www-form-urlencoded\")",
            "        params:",
            "          form: TokenForm",
            "",
            "dto:",
            "  TokenForm:",
            "    meta: dto",
            "    fields:",
            "      code: string",
            "");

    private static final String[] PORTS = {
        "NoUrlPort", "TimeoutOnlyPort", "AuthOnlyPort", "PlaceholderPort", "EmptyUrlPort"
    };

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.rules.ts",
        "elasticore.springBoot"
    };

    private final List<File> projects = new ArrayList<File>();

    /** The 3.0 code: every HTTP port carries the annotation, and what the model said beside the url. */
    @Test
    public void the30CodeWritesExternalServiceForAPortWithoutAUrl() throws Exception {
        File v3 = project(null);
        assertEquals(0, run(v3, "java", "elasticore.rules.v3", null));

        assertAnnotated(v3, "NoUrlPort.java", "url=\"\")", "public interface NoUrlPort");
        assertAnnotated(
                v3,
                "TimeoutOnlyPort.java",
                "url=\"\", connectTimeout=300, readTimeout=500)",
                "public interface TimeoutOnlyPort");
        assertAnnotated(v3, "AuthOnlyPort.java", "url=\"\", authKey=\"Bearer k\")", "public interface AuthOnlyPort");
        // A port with a url is as it was, an empty one too.
        assertAnnotated(v3, "PlaceholderPort.java", "url=\"${probe.base-url}\")", "public interface PlaceholderPort");
        assertAnnotated(v3, "EmptyUrlPort.java", "url=\"\", connectTimeout=300)", "public interface EmptyUrlPort");
    }

    /** Kotlin, from the same rule. */
    @Test
    public void kotlinWritesIt() throws Exception {
        File kotlin = project(null);
        assertEquals(0, run(kotlin, "kotlin", null, null));

        assertAnnotated(kotlin, "NoUrlPort.kt", "url=\"\")", "interface NoUrlPort");
        assertAnnotated(
                kotlin,
                "TimeoutOnlyPort.kt",
                "url=\"\", connectTimeout=300, readTimeout=500)",
                "interface TimeoutOnlyPort");
        assertAnnotated(kotlin, "AuthOnlyPort.kt", "url=\"\", authKey=\"Bearer k\")", "interface AuthOnlyPort");
        assertAnnotated(kotlin, "PlaceholderPort.kt", "url=\"\\${probe.base-url}\")", "interface PlaceholderPort");
    }

    /**
     * The 2.x-compatible output (output = 'v2' through elcore3) is 2.x's
     * interface, line for line under the stamp: no annotation without a url,
     * and the annotation with an empty one - the form the port guide gives a
     * 2.x-compatible project for an address only in configuration.
     */
    @Test
    public void theCompatibleInterfaceIs2xs() throws Exception {
        File legacy = project(null);
        extract(legacy);
        File compatible = project(null);
        assertEquals(0, run(compatible, "java", "elasticore.rules.v2", null));

        for (String port : PORTS) {
            String twoX = found(legacy, port + ".java");
            assertEquals(withoutStamp(twoX), withoutStamp(found(compatible, port + ".java")), port);
            boolean hasUrl = "PlaceholderPort".equals(port) || "EmptyUrlPort".equals(port);
            assertEquals(hasUrl, twoX.contains("@ExternalService"), twoX);
        }
        assertAnnotated(legacy, "EmptyUrlPort.java", "url=\"\", connectTimeout=300)", "public interface EmptyUrlPort");
    }

    /**
     * Under httpPort: spring a port without a url is the Spring client it
     * was, its address the group's base-url. One that stays on the port
     * runtime - a form post - is a runtime port like any other: annotated.
     */
    @Test
    public void aSpringClientIsWhatItWas() throws Exception {
        File spring = project("spring");
        assertEquals(0, run(spring, "java", "elasticore.rules.v3", "4"));

        String noUrl = found(spring, "NoUrlPort.java");
        assertTrue(noUrl.contains("@HttpExchange\npublic interface NoUrlPort"), noUrl);
        assertFalse(noUrl.contains("@ExternalService"), noUrl);
        String properties = found(spring, "shop-http-services.properties");
        assertTrue(
                properties.contains("spring.http.serviceclient.shop--no-url-port.base-url=${shop.NoUrlPort.url:}"),
                properties);

        assertAnnotated(spring, "FormPort.java", "url=\"\")", "public interface FormPort");
    }

    /** The port's file declares the interface under @ExternalService(protocol="http", id="shop.X" ,<rest>. */
    private void assertAnnotated(File project, String fileName, String rest, String declaration) throws IOException {
        String port = fileName.substring(0, fileName.indexOf('.'));
        String text = found(project, fileName);
        String expected =
                "@ExternalService(protocol=\"http\", id=\"shop." + port + "\" ," + rest + "\n" + declaration + " ";
        assertTrue(text.contains(expected), text);
    }

    private static String withoutStamp(String source) {
        assertTrue(source.startsWith("//ecd:"), source);
        return source.substring(source.indexOf('\n') + 1);
    }

    private File project(String httpPort) throws IOException {
        File project = Files.createTempDirectory("elcore-port-no-url").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/shop");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: shop",
                                "    framework: springboot",
                                "    mode: jpa",
                                "    j2ee: jakarta",
                                httpPort == null ? "    # HTTP ports on the port runtime" : "    httpPort: " + httpPort,
                                "  namespace:",
                                "    dto: com.example.shop.dto",
                                "    port: com.example.shop.port",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/port.yml").toPath(), MODEL.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    private static int run(File project, String language, String output, String springBoot) {
        String[] saved = new String[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
        try {
            for (String k : KEYS) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", "layered");
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            if (output != null) System.setProperty(output, "true");
            if (springBoot != null) System.setProperty("elasticore.springBoot", springBoot);
            return CheckedRun.run();
        } finally {
            for (int i = 0; i < KEYS.length; i++) {
                if (saved[i] == null) System.clearProperty(KEYS[i]);
                else System.setProperty(KEYS[i], saved[i]);
            }
        }
    }

    /** The 2.x generator, in this JVM. */
    private static void extract(File project) throws Exception {
        String basePath = System.getProperty("elasticore.base.path");
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        Object[] context = saveContext();
        try {
            new ModelExtractor(new File(project, "src/main/resources/blueprint").getAbsolutePath())
                    .extract(new io.elasticore.base.extract.FileBasedSourceFileAccessFactory(
                            new File(project, "src/main/java").getAbsolutePath()));
        } finally {
            restoreContext(context);
            if (basePath == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", basePath);
        }
    }

    private static final String[] CONTEXT = {"STATIC_DOMAIN_MAP", "context", "tmpCtx"};

    private static Object[] saveContext() throws Exception {
        Object[] saved = new Object[CONTEXT.length];
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            Object value = f.get(null);
            saved[i] = value instanceof java.util.Map
                    ? new java.util.HashMap<Object, Object>((java.util.Map<?, ?>) value)
                    : value;
        }
        return saved;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void restoreContext(Object[] saved) throws Exception {
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            if (saved[i] instanceof java.util.Map) {
                java.util.Map map = (java.util.Map) f.get(null);
                map.clear();
                map.putAll((java.util.Map) saved[i]);
            } else {
                f.set(null, saved[i]);
            }
        }
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void collect(File dir, String fileName, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, fileName, hits);
            else if (f.getName().equals(fileName)) hits.add(f);
        }
    }

    @AfterEach
    void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        for (File project : projects) delete(project);
    }

    private static void delete(File root) throws IOException {
        if (!root.exists()) return;
        Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
