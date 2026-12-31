package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.SourceCode;
import io.elasticore.base.util.ConsoleLog;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Two domains with a port of one name (issue 631): Spring calls a bean by its class without the package, so what is
 * generated for the two ports has its full name - and what is generated for any other port is written as before.
 */
public class SharedPortNamesTest {

    private static final String[] KEYS = {
        "elasticore.base.path", "elasticore.architecture", "elasticore.language",
        "elasticore.rules.v3", "elasticore.rules.v2", "elasticore.merge"
    };

    private static final String PORT = "port:\n  %s:\n    meta: dbms\n    methods:\n      names:\n"
            + "        params: { code: string }\n        return: List<string>\n"
            + "        query: SELECT name FROM things WHERE code = :code\n";
    private static final String DTO = "dto:\n  %s:\n    meta: dto\n    fields: { name: string }\n";

    private final String[] saved = new String[KEYS.length];

    @TempDir
    Path dir;

    private int runs;

    @BeforeEach
    void settings() {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
        for (String key : KEYS) System.clearProperty(key);
    }

    @AfterEach
    void clean() throws Exception {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        reset();
    }

    private static void reset() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        ModelCheck.reset();
        SourceCode.resetWarnings();
        ConsoleLog.clear();
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"java,layered", "java,ddd", "java,hexagonal", "kotlin,layered", "kotlin,ddd", "kotlin,hexagonal"})
    public void thePortsOfOneNameHaveBeansOfTheirFullNames(String language, String architecture) throws Exception {
        String port = String.format(PORT, "ListPort");
        Map<String, String> both = generate(language, architecture, "shop", "mybatis", port, "store", "mybatis", port);
        for (String domain : new String[] {"shop", "store"}) {
            String adapter = one(both, domain, "ListPortAdapter");
            assertTrue(adapter.contains("\n@Repository(\"" + packageOf(adapter) + ".ListPortAdapter\")\n"), adapter);
            String mapper = one(both, domain, "ListPortMapper");
            assertTrue(
                    mapper.contains("\n@Mapper\n@org.springframework.stereotype.Component(\"" + packageOf(mapper)
                            + ".ListPortMapper\")\n"),
                    mapper);
        }

        // Alone, beside a port of another name, and beside one that no adapter is generated for: Spring's own names.
        Map<String, String> alone = generate(language, architecture, "shop", "mybatis", port);
        assertTrue(one(alone, "shop", "ListPortAdapter").contains("\n@Repository\n"));
        assertTrue(one(alone, "shop", "ListPortMapper").contains("\n@Mapper\n"));
        assertFalse(one(alone, "shop", "ListPortMapper").contains("@org.springframework"));
        assertEquals(
                alone,
                shopOf(generate(
                        language,
                        architecture,
                        "shop",
                        "mybatis",
                        port,
                        "store",
                        "mybatis",
                        String.format(PORT, "OtherPort"))));
        assertEquals(alone, shopOf(generate(language, architecture, "shop", "mybatis", port, "store", "jpa", port)));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"java,jpa", "java,mybatis", "java,mongo", "kotlin,jpa", "kotlin,mybatis", "kotlin,mongo"})
    public void theGrpcPortsOfOneNameToo(String language, String mode) throws Exception {
        Map<String, String> both = generate(
                language,
                "layered",
                "shop",
                mode,
                grpc("@server @client", "ShopAsk"),
                "store",
                mode,
                grpc("@server @client", "StoreAsk"));
        for (String domain : new String[] {"shop", "store"}) {
            for (String side : new String[] {"AskServiceClient", "AskServiceProvider"}) {
                String code = one(both, domain, side);
                assertTrue(code.contains("\n@Component(\"" + packageOf(code) + "." + side + "\")\n"), code);
            }
        }
        // One has the server and the other the client: no two beans of one name.
        Map<String, String> apart = generate(
                language,
                "layered",
                "shop",
                mode,
                grpc("@server", "ShopAsk"),
                "store",
                mode,
                grpc("@client", "StoreAsk"));
        assertTrue(one(apart, "shop", "AskServiceProvider").contains("\n@Component\n"));
        assertTrue(one(apart, "store", "AskServiceClient").contains("\n@Component\n"));
    }

    @Test
    public void theTwoXOutputIsAsItWas() throws Exception {
        System.setProperty("elasticore.rules.v2", "true");
        Map<String, String> both = generate(
                "java",
                "layered",
                "shop",
                "jpa",
                grpc("@server @client", "ShopAsk"),
                "store",
                "jpa",
                grpc("@server @client", "StoreAsk"));
        assertTrue(one(both, "shop", "AskServiceClient").contains("\n@Component\n"));
        assertTrue(one(both, "store", "AskServiceProvider").contains("\n@Component\n"));
    }

    private static String grpc(String sides, String dto) {
        return "port:\n  AskService:\n    meta: proto " + sides + "\n    methods:\n      ask:\n"
                + "        params: { input: " + dto + " }\n        return: " + dto + "\n" + String.format(DTO, dto);
    }

    private static String packageOf(String code) {
        String line = code.substring(code.indexOf("package ") + 8);
        return line.substring(0, line.indexOf('\n')).replace(";", "").trim();
    }

    private static String one(Map<String, String> files, String domain, String className) {
        List<String> found = files.keySet().stream()
                .filter(f -> f.contains("/" + domain + "/") && f.matches(".*/" + className + "\\.(java|kt)"))
                .collect(Collectors.toList());
        assertEquals(1, found.size(), className + " of " + domain + " in " + files.keySet());
        return files.get(found.get(0));
    }

    private static Map<String, String> shopOf(Map<String, String> files) {
        Map<String, String> own = new TreeMap<String, String>(files);
        own.keySet().removeIf(f -> !f.contains("/shop/"));
        return own;
    }

    /** The ports' source files of a run over these domains: name, mode and model of each. */
    private Map<String, String> generate(String language, String architecture, String... domains) throws Exception {
        Path project = dir.resolve("p" + runs++);
        for (int i = 0; i < domains.length; i += 3) {
            Path at = project.resolve("src/main/resources/blueprint/" + domains[i]);
            Files.createDirectories(at.resolve("model"));
            write(
                    at.resolve("env.yml"),
                    "elasticore:\n  enable: true\n  config: { domainName: " + domains[i]
                            + ", framework: springboot, mode: "
                            + domains[i + 1] + ", j2ee: jakarta }\n  namespace: { base: io.acme." + domains[i]
                            + ", proto: io.acme." + domains[i] + ".grpc }\n");
            write(at.resolve("model/model.yml"), domains[i + 2]);
        }
        System.setProperty("elasticore.base.path", project.toString());
        System.setProperty("elasticore.language", language);
        System.setProperty("elasticore.architecture", architecture);
        if (System.getProperty("elasticore.rules.v2") == null) System.setProperty("elasticore.rules.v3", "true");
        System.setProperty("elasticore.merge", "false");
        reset();
        assertEquals(0, CheckedRun.run());
        Map<String, String> files = new TreeMap<String, String>();
        try (Stream<Path> all = Files.walk(project.resolve("src/main"))) {
            for (Path file : all.filter(Files::isRegularFile).collect(Collectors.toList())) {
                String path = project.relativize(file).toString().replace('\\', '/');
                if (!path.matches(".*/io/acme/.*\\.(java|kt|xml)")) continue;
                // Without the second it was written in.
                files.put(
                        path,
                        new String(Files.readAllBytes(file), StandardCharsets.UTF_8)
                                .replace("\r\n", "\n")
                                .replaceFirst("(//ecd:-?\\d+H)\\d+_", "$1_"));
            }
        }
        return files;
    }

    private static void write(Path file, String text) throws Exception {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }
}
