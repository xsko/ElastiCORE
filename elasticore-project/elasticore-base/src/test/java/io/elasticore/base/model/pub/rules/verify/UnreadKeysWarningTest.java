package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.RulesConfig;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A run says the sections, the keys and the settings nothing reads (DslKeys), each once, with its file and line: they
 * were dropped without a word, with all that stood under them. elcoreValidate -Pstrict fails on them.
 */
public class UnreadKeysWarningTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.v3",
        "elasticore.merge",
        RulesConfig.PROP_RULES_ADD,
        RulesGenRunner.PROP_VALIDATE,
        RulesGenRunner.PROP_VALIDATE_STRICT
    };

    private static final String BLUEPRINT = "src/main/resources/blueprint/";

    private final String[] saved = new String[KEYS.length];

    @TempDir
    Path dir;

    @BeforeEach
    void settings() {
        for (int i = 0; i < KEYS.length; i++) {
            saved[i] = System.getProperty(KEYS[i]);
            System.clearProperty(KEYS[i]);
        }
        String[] values = {dir.toString(), "layered", "java", "true", "false"};
        for (int i = 0; i < values.length; i++) System.setProperty(KEYS[i], values[i]);
    }

    @AfterEach
    void clean() throws Exception {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        ModelCheck.reset();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
    }

    @Test
    public void eachIsSaidOnceWithItsLine() throws Exception {
        project(true);
        assertEquals(
                Arrays.asList(
                        BLUEPRINT + "env.yml:3: config.maxPagesize is no setting ElastiCORE reads - did you mean"
                                + " maxPageSize:?; it is ignored",
                        BLUEPRINT + "shop/env.yml:8: [shop] config.datasource is no setting ElastiCORE reads;"
                                + " it is ignored",
                        BLUEPRINT + "shop/model/model.yml:7: [shop] Club: field: is no key of a declaration of entity:"
                                + " - did you mean fields:?; it is ignored",
                        BLUEPRINT + "shop/model/model.yml:9: [shop] entitys: is no section of a model file - did you"
                                + " mean entity:?; nothing under it is read"),
                said(run(0)));
        // What stands under the section is not there, and the build says why.
        assertTrue(Files.isRegularFile(dir.resolve("src/main/java/io/acme/shop/domain/model/Club.java")));
        assertTrue(!Files.exists(dir.resolve("src/main/java/io/acme/shop/domain/model/Member.java")));
    }

    @Test
    public void validateStrictFailsOnThemAndPassesWithoutThem() throws Exception {
        project(true);
        run(0);
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, "true");
        String log = run(1);
        assertTrue(log.contains("DSL warning(s) (-Pstrict)"), log);
        System.clearProperty(RulesGenRunner.PROP_VALIDATE);
        project(false);
        assertEquals(Collections.emptyList(), said(run(0)));
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        run(0);
    }

    /** Its rules may read any setting (EntitySpec.config); a section and a key are the loader's alone. */
    @Test
    public void aProjectWithARuleSetOfItsOwnKeepsItsSettings() throws Exception {
        System.setProperty(RulesConfig.PROP_RULES_ADD, "com.acme.probe.UiMarkerRules");
        project(true);
        List<String> said = said(run(0));
        assertEquals(2, said.size(), said.toString());
        assertTrue(said.get(0).contains("Club: field:") && said.get(1).contains("entitys:"), said.toString());
    }

    private static List<String> said(String log) {
        return Arrays.stream(log.split("\r?\n"))
                .map(line -> line.replaceAll("\\u001B\\[\\d*m", "").trim())
                .filter(line -> line.contains(" is no "))
                .sorted()
                .collect(Collectors.toList());
    }

    private void project(boolean unread) throws IOException {
        write("env.yml", "elasticore:", "  config:", unread ? "    maxPagesize: 50" : "    maxPageSize: 50");
        write(
                "shop/env.yml",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: shop",
                "    framework: springboot",
                "    mode: jpa",
                "    j2ee: jakarta",
                unread ? "    datasource: { name: other }" : "    apiPath: /api",
                "  namespace:",
                "    base: io.acme.shop");
        write(
                "shop/model/model.yml",
                "entity:",
                "  Club:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      clubId: long @id @sequence",
                "      name: string(30)",
                unread ? "    field: { open: string }" : "    desc: a club",
                "",
                unread ? "entitys:" : "dto:",
                "  Member:",
                unread ? "    meta: entity @expose(20)" : "    meta: dto",
                "    fields:",
                "      memberId: long" + (unread ? " @id @sequence" : ""));
    }

    private void write(String file, String... lines) throws IOException {
        Path at = dir.resolve(BLUEPRINT + file);
        Files.createDirectories(at.getParent());
        Files.write(at, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private static String run(int expected) throws Exception {
        PrintStream out = System.out;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        int code;
        try {
            System.setOut(new PrintStream(log, true, "UTF-8"));
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
        }
        String text = new String(log.toByteArray(), StandardCharsets.UTF_8);
        assertEquals(expected, code, text);
        return text;
    }
}
