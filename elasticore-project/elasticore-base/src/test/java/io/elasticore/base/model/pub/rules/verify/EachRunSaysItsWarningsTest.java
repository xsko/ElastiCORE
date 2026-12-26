package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.elasticore.base.model.pub.rules.ModelCheck;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A warning a rule says once is said once by each run. Eight rules kept what they had said in a set of their own, for as
 * long as the JVM lived: a second run in it - of a watched project, of another module - said nothing.
 */
public class EachRunSaysItsWarningsTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.v3",
        "elasticore.merge"
    };

    private final String[] saved = new String[KEYS.length];

    @TempDir
    Path dir;

    @BeforeEach
    void settings() {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
        String[] values = {dir.toString(), "hexagonal", "java", "true", "false"};
        for (int i = 0; i < KEYS.length; i++) System.setProperty(KEYS[i], values[i]);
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
    public void theSecondRunSaysWhatTheFirstDid() throws Exception {
        domain(
                "shop",
                "    httpPort: spring\n",
                "entity:",
                "  Club:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      clubId: long @id @sequence",
                "      name: string(30)",
                "    commands:",
                "      close: {}",
                "  Member:",
                "    meta: entity @root @expose(20) @event(Joined(nickname))",
                "    fields:",
                "      memberId: long @id @sequence",
                "      card: Card @OneToOne(mappedBy=\"holder\")",
                "      shelf: Shelf",
                "  Card:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      cardId: long @id @sequence",
                "repository:",
                "  Member:",
                "    methods:",
                "      - id: findAll",
                "        return: List<Member>",
                "port:",
                "  MailApi:",
                "    meta: http @url(\"http://a\")",
                "    methods:",
                "      ping: { meta: method @get(\"/ping\"), return: string }");
        domain(
                "store",
                "",
                "entity:",
                "  Shelf:",
                "    meta: entity @root @expose(20)",
                "    fields:",
                "      shelfId: long @id @sequence");
        List<String> first = said();
        List<String> missing = new ArrayList<String>(Arrays.asList(
                "Club declares commands",
                "nickname",
                "Member.card: @OneToOne(mappedBy",
                "Member.shelf",
                "findAll",
                "httpPort"));
        missing.removeIf(about -> first.stream().anyMatch(line -> line.contains(about)));
        assertEquals("[]", missing.toString(), String.join("\n", first));
        assertEquals(String.join("\n", first), String.join("\n", said()));
    }

    /** What a rule has said is SourceCode's to remember (firstInRun, dslWarnOnce), which each run starts anew. */
    @Test
    public void noRuleKeepsWhatItSaidForItself() throws IOException {
        List<String> own = new ArrayList<String>();
        List<String> cleared = Arrays.asList("SourceCode.java", "ModelCheck.java", "DeclarationText.java");
        try (Stream<Path> files = Files.walk(new File("src/main/java").toPath())) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).collect(Collectors.toList())) {
                String source = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                boolean set =
                        source.matches("(?s).*static final [\\w.]*Set<String> \\w+\\s*=\\s*[\\w.]*synchronizedSet.*");
                if (set && !cleared.contains(p.getFileName().toString()))
                    own.add(p.getFileName().toString());
            }
        }
        assertEquals("[]", own.toString());
    }

    /** The lines of a run about the model, without colours. */
    private List<String> said() throws Exception {
        PrintStream out = System.out;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(log, true, "UTF-8"));
            CheckedRun.run();
        } finally {
            System.setOut(out);
        }
        return Arrays.stream(new String(log.toByteArray(), StandardCharsets.UTF_8).split("\n"))
                .map(line -> line.replaceAll("\\u001B\\[\\d*m", "").trim())
                .filter(line -> line.matches("(?i).*\\[(shop|ddd)\\] .*"))
                .sorted()
                .collect(Collectors.toList());
    }

    private void domain(String name, String config, String... model) throws IOException {
        Path at = dir.resolve("src/main/resources/blueprint/" + name);
        Files.createDirectories(at.resolve("model"));
        String env = "elasticore:\n  enable: true\n  config:\n    domainName: " + name
                + "\n    framework: springboot\n    mode: jpa\n    j2ee: jakarta\n" + config
                + "  namespace:\n    base: io.acme."
                + name + "\n";
        Files.write(at.resolve("env.yml"), env.getBytes(StandardCharsets.UTF_8));
        Files.write(at.resolve("model/model.yml"), (String.join("\n", model) + "\n").getBytes(StandardCharsets.UTF_8));
    }
}
