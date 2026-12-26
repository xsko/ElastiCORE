package io.elasticore.base.model.loader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A name in front of a colon that nothing reads was dropped without a word, with all that stood under it. */
class DslKeysTest {

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    @TempDir
    Path dir;

    // ---- a model file -----------------------------------------------------------------

    @Test
    @DisplayName("a section nothing reads is said with its line and the section it is close to")
    void aSectionNothingReads() throws IOException {
        assertEquals(
                Arrays.asList(
                        ":1: [shop] entitys: is no section of a model file - did you mean entity:?;"
                                + " nothing under it is read",
                        ":4: [shop] enum: is no section of a model file - did you mean enumeration:?;"
                                + " nothing under it is read",
                        ":6: [shop] entities: is no section of a model file - did you mean entity:?;"
                                + " nothing under it is read",
                        ":7: [shop] frobnicate: is no section of a model file; nothing under it is read"),
                ofModel(
                        "entitys:",
                        "  Order:",
                        "    meta: entity",
                        "enum:",
                        "  Kind: a",
                        "entities: {}",
                        "frobnicate: 1"));
    }

    @Test
    @DisplayName("a key of a declaration nothing reads is said with the declaration, its line and the close key")
    void aKeyOfADeclarationNothingReads() throws IOException {
        assertEquals(
                Arrays.asList(
                        ":4: [shop] Order: field: is no key of a declaration of entity: - did you mean fields:?;"
                                + " it is ignored",
                        ":6: [shop] Order: \"@\": is no key of a declaration of entity:; it is ignored"
                                .replace("\"", ""),
                        ":12: [shop] Kind: values: is no key of a declaration of enumeration:; it is ignored"),
                ofModel(
                        "entity:",
                        "  Order:",
                        "    meta: entity",
                        "    field:",
                        "      id: long",
                        "    \"@\": \"@expose\"",
                        "enumeration:",
                        "  Kind:",
                        "    meta: enum",
                        "    fields:",
                        "      code: string(2)",
                        "    values:",
                        "      ONE: 1"));
    }

    @Test
    @DisplayName("a method's keys: of a port by its name, of a repository, an entity and a DTO by its id")
    void aKeyOfAMethodNothingReads() throws IOException {
        assertEquals(
                Arrays.asList(
                        ":6: [shop] Mail.send: parms: is no key of a method - did you mean params:?; it is ignored",
                        ":11: [shop] Order.findByName: page: is no key of a method - did you mean pageable:?;"
                                + " it is ignored",
                        ":15: [shop] Note.findAll: native: is no key of a method - did you mean nativeQuery:?;"
                                + " it is ignored"),
                ofModel(
                        "port:",
                        "  Mail:",
                        "    meta: http",
                        "    methods:",
                        "      send:",
                        "        parms: { to: string }",
                        "repository:",
                        "  Order:",
                        "    methods:",
                        "      - id: findByName",
                        "        page: true",
                        "entity:",
                        "  Note:",
                        "    methods:",
                        "      - native: true",
                        "        id: findAll"));
    }

    @Test
    @DisplayName("the names of the developer's own are not looked at, nor what the anchors of a file name")
    void whatADeveloperNamesIsNotSaid() throws IOException {
        assertEquals(
                Collections.emptyList(),
                ofModel(
                        "x-common: &stamps",
                        "  madeAt: datetime",
                        ".shared: 1",
                        "entity:",
                        "  Order:",
                        "    meta: entity",
                        "    desc: an order",
                        "    fields: { anything: string, field: string }",
                        "    commands: { ship: { place: string } }",
                        "    states: { status: { initial: NEW, ship: NEW -> SENT } }",
                        "    staticValues: { a: 1 }",
                        "    methods: [ { id: findAll, return: long } ]",
                        "dto:",
                        "  OrderDTO: { meta: dto, fields: { a: string } }",
                        "metrics: { revenue: sum(Order.total) }",
                        "domainService: { Pricing: { uses: [Order] } }",
                        "processManager: { Billing: { on: [Paid] } }",
                        "port:",
                        "  Db:",
                        "    meta: dbms",
                        "    methods:",
                        "      count: { return: int, query: SELECT 1, nativeQuery: true, pageable: false, ref: x }"));
        // A repository in the keyed form of 2.x is its loader's to say, once; a key of another kind is not.
        assertEquals(
                Arrays.asList(
                        ":4: [shop] Order: metods: is no key of a declaration of repository: - did you mean methods:?;"
                                + " it is ignored"),
                ofModel(
                        "repository:",
                        "  Order:",
                        "    findByName: { query: SELECT 1, return: long }",
                        "    metods: [ { id: findAll } ]"));
        // What is no map is another reader's to say.
        assertEquals(Collections.emptyList(), ofModel("entity: [ a ]", "port: { Db: text }"));
    }

    // ---- env.yml ----------------------------------------------------------------------

    @Test
    @DisplayName("a setting nothing reads is said by its path, a domain's with its name")
    void aSettingNothingReads() throws IOException {
        String[] env = {
            "elasticore:",
            "  enable: true",
            "  config:",
            "    domainName: shop",
            "    maxPagesize: 50",
            "    table:",
            "      prefx: a_",
            "    datasource:",
            "      name: other",
            "  namespace:",
            "    base: io.acme",
            "    controller: io.acme.web",
            "  configs: { a: 1 }"
        };
        List<String> expected = Arrays.asList(
                ":5: config.maxPagesize is no setting ElastiCORE reads - did you mean maxPageSize:?; it is ignored",
                ":7: config.table.prefx is no setting ElastiCORE reads - did you mean prefix:?; it is ignored",
                ":8: config.datasource is no setting ElastiCORE reads; it is ignored",
                ":12: namespace.controller is no setting ElastiCORE reads - did you mean control:?; it is ignored",
                ":13: configs is no setting ElastiCORE reads - did you mean config:?; it is ignored");
        assertEquals(expected, ofEnv(null, env));
        assertEquals(
                expected.get(0).replace(": config", ": [shop] config"),
                ofEnv("shop", env).get(0));
    }

    @Test
    @DisplayName("the names below annotations:, template: and publisher.rules: are the project's own")
    void whatAProjectNamesInItsSettingsIsNotSaid() throws IOException {
        assertEquals(
                Collections.emptyList(),
                ofEnv(
                        "shop",
                        "elasticore:",
                        "  config:",
                        "    annotations: { shout: \"@dto:Email\", mask: x }",
                        "    publisher: { rules: { kt: [a], ts: [b] }, suppress: [c] }",
                        "    ddl: false",
                        "    context:",
                        "      uses: [a]",
                        "    resource: [ \"http://a\" ]",
                        "  namespace:",
                        "    entity:"));
    }

    /** Every setting and every namespace the sources ask for by a literal is in the list, so none is said by mistake. */
    @Test
    void everySettingTheSourcesReadIsKnown() throws IOException {
        Pattern read = Pattern.compile(
                "\\b(getConfig|getConfigList|config|isOn|domainList|getNamespace|configOf)\\(\\s*(?:[a-z]\\w*,\\s*)?\"([\\w.]+)\"");
        Set<String> unknown = new TreeSet<String>();
        Set<String> found = new TreeSet<String>();
        try (Stream<Path> files = Files.walk(new File("src/main/java").toPath())) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String source = new String(Files.readAllBytes(p), StandardCharsets.UTF_8)
                        .replaceAll("(?s)/\\*.*?\\*/", "")
                        .replaceAll("//[^\\n]*", "");
                Matcher m = read.matcher(source);
                while (m.find()) {
                    String setting = ("getNamespace".equals(m.group(1)) ? "namespace." : "config.") + m.group(2);
                    if (setting.endsWith(".")) continue;
                    found.add(setting);
                    if (!isKnown(setting)) unknown.add(setting + " (" + p.getFileName() + ")");
                }
            }
        }
        assertTrue(found.size() > 30, "the settings were found: " + found);
        assertEquals(Collections.emptySet(), unknown);
    }

    private static boolean isKnown(String setting) {
        for (String known : DslKeys.settings()) {
            if (known.equals(setting) || known.startsWith(setting + ".")) return true;
            if (known.endsWith(".*") && setting.startsWith(known.substring(0, known.length() - 1))) return true;
        }
        return false;
    }

    // ---- what is there ------------------------------------------------------------------

    /** The blueprints of the samples and the templates have no name nothing reads. */
    @Test
    void theSamplesHaveNone() throws IOException {
        List<String> said = new ArrayList<String>();
        int files = 0;
        File[] modules = new File("..").listFiles();
        assertTrue(modules != null && modules.length > 5, "the modules beside elasticore-base");
        for (File module : modules) {
            File[] domains = new File(module, "src/main/resources/blueprint").listFiles();
            for (File domain : domains == null ? new File[0] : domains) {
                if (!domain.isDirectory()) continue;
                try (Stream<Path> all = Files.walk(domain.toPath())) {
                    for (Path p : (Iterable<Path>) all.filter(x -> x.toString().endsWith(".yml"))::iterator) {
                        Object read = p.toFile().length() == 0 ? null : YAML.readValue(p.toFile(), Object.class);
                        if (!(read instanceof Map)) continue;
                        files++;
                        Map<?, ?> content = (Map<?, ?>) read;
                        said.addAll(
                                content.get("elasticore") instanceof Map
                                        ? DslKeys.ofEnv(
                                                "d", p.toFile(), "elasticore", (Map<?, ?>) content.get("elasticore"))
                                        : DslKeys.ofModel("d", p.toFile(), content));
                    }
                }
            }
        }
        assertTrue(files > 60, "the blueprints were found: " + files);
        assertEquals(Collections.emptyList(), said);
    }

    /** What a guide shows is read: a copied example must not be ignored, nor stop the build as YAML. */
    @Test
    void theExamplesOfTheGuidesHaveNone() throws IOException {
        List<String> said = new ArrayList<String>();
        int examples = 0;
        Pattern yaml = Pattern.compile("(?ms)^( *)```yaml\\n(.*?)^ *```");
        for (String folder : new String[] {"", "ko/"}) {
            File[] guides = new File("src/main/resources/elasticore-guide/" + folder)
                    .listFiles((d, n) -> n.endsWith(".md") && !n.equals("elasticore-history.md"));
            assertTrue(guides != null && guides.length > 7, "the guides are there");
            for (File guide : guides) {
                String text =
                        new String(Files.readAllBytes(guide.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
                Matcher m = yaml.matcher(text);
                while (m.find()) {
                    String example = m.group(2).replaceAll("(?m)^" + m.group(1), "");
                    // One that leaves a part out, with a line of dots, is no YAML.
                    if (Pattern.compile("(?m)^ *\\.\\.\\.$").matcher(example).find()) continue;
                    String at = folder + guide.getName() + ":"
                            + text.substring(0, m.start()).split("\n", -1).length;
                    Object read;
                    try {
                        read = YAML.readValue(example, Object.class);
                    } catch (IOException e) {
                        said.add(at + " is no YAML: " + e.getMessage().split("\n")[0]);
                        continue;
                    }
                    if (!(read instanceof Map)) continue;
                    Map<?, ?> content = (Map<?, ?>) read;
                    List<String> of = new ArrayList<String>();
                    if (content.get("elasticore") instanceof Map) {
                        Map<?, ?> env = (Map<?, ?>) content.get("elasticore");
                        // application.yml has an elasticore: of its own.
                        if (env.containsKey("config") || env.containsKey("namespace")) {
                            of.addAll(DslKeys.ofEnv("d", guide, "elasticore", env));
                        }
                    } else if (content.containsKey("config") && !content.containsKey("entity")) {
                        of.addAll(DslKeys.ofEnv("d", guide, "elasticore", content));
                    } else if (content.containsKey("entity")
                            || content.containsKey("dto")
                            || content.containsKey("enumeration")
                            || content.containsKey("port")
                            || content.containsKey("repository")) {
                        content.remove("config");
                        of.addAll(DslKeys.ofModel("d", guide, content));
                    } else {
                        continue;
                    }
                    examples++;
                    for (String s : of) said.add(at + s.substring(s.indexOf(": [d]")));
                }
            }
        }
        assertEquals("", String.join("\n", said));
        assertTrue(examples > 100, "the examples were found: " + examples);
    }

    @Test
    @DisplayName("the close name: a letter or two apart, else the one that starts alike; never one of two")
    void theCloseName() {
        List<String> names = Arrays.asList("entity", "enumeration", "metrics", "meta");
        assertEquals("entity", DslKeys.closest("entitis", names));
        assertEquals("entity", DslKeys.closest("Entity", names));
        assertEquals("enumeration", DslKeys.closest("enum", names));
        assertEquals("metrics", DslKeys.closest("metric", names));
        assertEquals("meta", DslKeys.closest("mta", names));
        assertNull(DslKeys.closest("met", Arrays.asList("mea", "mer")));
        assertNull(DslKeys.closest("xyz", names));
        assertNull(DslKeys.closest("enti", Arrays.asList("entity", "entire")));
    }

    // ---- the files --------------------------------------------------------------------

    private List<String> ofModel(String... lines) throws IOException {
        File file = written(lines);
        return withoutTheFile(file, DslKeys.ofModel("shop", file, YAML.readValue(file, Map.class)));
    }

    private List<String> ofEnv(String domain, String... lines) throws IOException {
        File file = written(lines);
        Map<?, ?> env = (Map<?, ?>) YAML.readValue(file, Map.class).get("elasticore");
        return withoutTheFile(file, DslKeys.ofEnv(domain, file, "elasticore", env));
    }

    private File written(String... lines) throws IOException {
        File file = dir.resolve("f" + System.nanoTime() + ".yml").toFile();
        Files.write(file.toPath(), String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static List<String> withoutTheFile(File file, List<String> said) {
        String path = file.getAbsolutePath().replace('\\', '/');
        List<String> out = new ArrayList<String>();
        for (String s : said) {
            assertTrue(s.startsWith(path + ":"), s);
            out.add(s.substring(path.length()));
        }
        return out;
    }
}
