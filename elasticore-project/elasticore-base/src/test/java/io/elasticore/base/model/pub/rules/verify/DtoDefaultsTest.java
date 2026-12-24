package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Who gives a DTO field its @default (DtoDefaults), in every mode: the entity, the mapper where the default is the
 * DTO's own, and the DTO itself only where no update can store it by accident. What that does to a request is shown by
 * running it, in the samples (DefaultsApiTest of the two DDD ones, ShopApi over MyBatis, ShopApiContractTest in Kotlin).
 */
public class DtoDefaultsTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.rules.kt",
        "elasticore.rules.ts"
    };

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Item:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      itemId: long @id @sequence",
            "      name:   string(50)!",
            "      stock:  int! @default(5)",
            "      code:   string(20) @notblank @pattern(\"[a-z ]+\") @default(\"n\")",
            "      hits:   int @primitive @default(7)",
            "      note:   string(20)",
            "      tag:    string(20) @default(\"entity\")",
            "      forced: string(20) @default(\"f\") @forceupdate",
            "      madeOn: date! @default(now)",
            "      shown:  string(20)",
            "      secret: string(200) @password @default(\"change-me\")",
            "      parts:  List<Part> @OneToMany(mappedBy=\"item\") @dtype(List<PartDTO>)",
            "",
            "  Part:",
            "    meta: entity @aggregate(Item) @dto",
            "    fields:",
            "      partId: long @id @sequence",
            "      item:   Item @ManyToOne",
            "      qty:    int! @default(1)",
            "      label:  string(20)",
            "",
            "dto:",
            "  ItemDTO:",
            "    meta: dto @template(Item)",
            "    fields:",
            "      note:  string(20) @default(\"dto-note\")",
            "      tag:   string(20) @default(\"dto-tag\")",
            "      shown: string(20) @readonly @default(\"none\")",
            "      extra: string(20) @default(\"dto-extra\")",
            "",
            "  PartDTO:",
            "    meta: dto @template(Part)",
            "    fields:",
            "      label: string(20) @default(\"part\")",
            "",
            "  PlainDTO:",
            "    meta: dto",
            "    fields:",
            "      page: int! @default(1)",
            "");

    private final String[] saved = new String[KEYS.length];
    private final List<File> projects = new ArrayList<File>();

    {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
    }

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "hexagonal,java,jpa",
        "layered,java,mybatis",
        "hexagonal,java,mybatis",
        "layered,java,mongo",
        "hexagonal,java,mongo"
    })
    public void theJavaDtoOfAnEntityStartsWithoutItsDefaults(String architecture, String language, String mode)
            throws Exception {
        File project = project(MODEL, mode);
        run(project, architecture, language, false);
        String dto = read(project, "ItemDTO.java");

        // The entity's: a create may leave them out, so they are not demanded either.
        assertEquals("private Integer stock;", declared(dto, "stock"));
        assertFalse(block(dto, "stock").contains("@NotNull"), dto);
        assertFalse(block(dto, "madeOn").contains("@NotNull"), dto);
        assertTrue(block(dto, "name").contains("@NotNull"), dto);
        // And the API's schema does not say they are.
        for (String left : new String[] {"stock", "madeOn", "code"}) {
            assertFalse(block(dto, left).contains("RequiredMode.REQUIRED"), dto);
        }
        assertTrue(block(dto, "name").contains("RequiredMode.REQUIRED"), dto);
        // A primitive cannot be missing: it would store 0 where the default is 7.
        assertEquals("private Integer hits;", declared(dto, "hits"));
        // Not blank when sent, beside the field's own pattern.
        assertEquals("private String code;", declared(dto, "code"));
        assertFalse(block(dto, "code").contains("@NotBlank"), dto);
        assertTrue(block(dto, "code").contains("@Pattern(regexp = \"[a-z ]+\""), dto);
        assertTrue(block(dto, "code").contains("@Pattern(regexp = \"(?s).*\\\\S.*\""), dto);
        // The DTO's own: the mapper gives them.
        assertEquals("private String note;", declared(dto, "note"));
        assertEquals("private String tag;", declared(dto, "tag"));

        // Kept where no update stores it by accident, or the DSL says to write what is not sent.
        assertEquals("private String extra = \"dto-extra\";", declared(dto, "extra"));
        assertEquals("private String shown = \"none\";", declared(dto, "shown"));
        assertEquals("private String forced = \"f\";", declared(dto, "forced"));
        assertEquals("private Integer page = 1;", declared(read(project, "PlainDTO.java"), "page"));
        assertTrue(block(read(project, "PlainDTO.java"), "page").contains("@NotNull"));

        String mapper = read(project, "ShopMapper.java").replace("\r\n", "\n");
        String given = "    private static void createDefaults(ItemDTO from){\n"
                + "        if(from.getNote() == null) from.setNote(\"dto-note\");\n"
                + "        if(from.getTag() == null) from.setTag(\"dto-tag\");\n"
                + "    }\n";
        assertTrue(mapper.contains(given), mapper);
        // Where a row is made, and never in mapping(), which an update runs.
        assertTrue(mapper.contains("        createDefaults(from);\n        Item to = new Item();\n"), mapper);
        assertEquals(
                count(mapper, "Item to = new Item();"),
                count(mapper, "createDefaults(from);\n        Item to"),
                mapper);
        if (!"jpa".equals(mode) || !"layered".equals(architecture)) {
            // Of a member list, only an entry that is a new member (MembersByKey).
            assertTrue(
                    mapper.contains("        Part to = new Part();\n        if(from != null) createDefaults(from);\n"),
                    mapper);
        }

        // The entity's default password is hashed like one a request sends.
        String service = read(project, "ItemCoreService.java").replace("\r\n", "\n");
        assertTrue(
                service.contains("        if (dto.getSecret() == null) dto.setSecret(new Item().getSecret());\n"
                        + "        hashPasswords(dto);\n"),
                service);
    }

    @ParameterizedTest
    @CsvSource({
        "layered,kotlin,jpa",
        "hexagonal,kotlin,jpa",
        "layered,kotlin,mybatis",
        "hexagonal,kotlin,mybatis",
        "layered,kotlin,mongo",
        "hexagonal,kotlin,mongo"
    })
    public void theKotlinDtoToo(String architecture, String language, String mode) throws Exception {
        File project = project(MODEL, mode);
        run(project, architecture, language, false);
        String dto = read(project, "ItemDTO.kt");
        assertEquals("var stock: Int? = null", declared(dto, "stock"));
        assertFalse(block(dto, "stock").contains("@NotNull"), dto);
        assertEquals("var note: String? = null", declared(dto, "note"));
        assertEquals("var extra: String? = \"dto-extra\"", declared(dto, "extra"));
        assertEquals("var page: Int = 1", declared(read(project, "PlainDTO.kt"), "page"));

        String mapper = read(project, "ShopMapper.kt").replace("\r\n", "\n");
        assertTrue(mapper.contains("        if(from.note == null) from.note = \"dto-note\"\n"), mapper);
        assertTrue(mapper.contains("        createDefaults(from)\n        val to = Item()\n"), mapper);
        if (!"jpa".equals(mode) || !"layered".equals(architecture)) {
            assertTrue(
                    mapper.contains("        val to = Part()\n        if (from != null) createDefaults(from)\n"),
                    mapper);
        }
        String service = read(project, "ItemCoreService.kt");
        assertTrue(service.contains("dto.secret = dto.secret ?: Item().secret"), service);
    }

    /** A mapper that has nothing of its own to give is the one it was. */
    @Test
    public void onlyADefaultOfTheDtosOwnNeedsTheMapper() throws Exception {
        File project = project(MODEL.substring(0, MODEL.indexOf("dto:")), "jpa");
        run(project, "hexagonal", "java", false);
        assertFalse(read(project, "ShopMapper.java").contains("createDefaults"));
    }

    /** The code 2.x generates, unchanged: its DTO carries every default. */
    @Test
    public void theTwoXCompatibleDtoIsAsItWas() throws Exception {
        File project = project(MODEL.replace(" @password", ""), "jpa");
        run(project, "layered", "java", true);
        String dto = read(project, "ItemDTO.java");
        assertEquals("private Integer stock = 5;", declared(dto, "stock"));
        assertTrue(block(dto, "stock").contains("@NotNull"), dto);
        assertTrue(block(dto, "stock").contains("RequiredMode.REQUIRED"), dto);
        assertTrue(block(dto, "code").contains("@NotBlank"), dto);
        assertEquals("private int hits = 7;", declared(dto, "hits"));
        assertEquals("private String note = \"dto-note\";", declared(dto, "note"));
        assertFalse(read(project, "ShopMapper.java").contains("createDefaults"));
    }

    /** A key names the row: taken off the DTO, a request without it would find none, or make another. */
    @Test
    public void aKeyKeepsItsDefault() throws Exception {
        File project = project(
                String.join(
                        "\n",
                        "entity:",
                        "  Word:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      wordId: long @id",
                        "      lang:   string(2) @id @default(\"ko\")",
                        "      text:   string(50)",
                        ""),
                "jpa");
        run(project, "layered", "java", false);
        assertEquals("private String lang = \"ko\";", declared(read(project, "WordDTO.java"), "lang"));
    }

    @Test
    public void aDefaultNobodyMayGiveIsSaid() throws Exception {
        File project = project(
                String.join(
                        "\n",
                        "entity:",
                        "  Team:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      teamId: long @id @sequence",
                        "      name:   string(50)!",
                        "  Person:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      personId: long @id @sequence",
                        "      secret:   string(200)! @password",
                        "      team:     Team @ManyToOne",
                        "dto:",
                        "  PersonDTO:",
                        "    meta: dto @template(Person)",
                        "    fields:",
                        "      secret:   string(200)! @password @default(\"dto-secret\")",
                        "      teamNo:   long @ref(team.teamId) @default(1)",
                        "      teamName: string @ref(team.name) @default(\"none\")",
                        ""),
                "jpa");
        String log = run(project, "layered", "java", false);
        String dto = read(project, "PersonDTO.java");
        assertTrue(log.contains("PersonDTO.secret @default is not used: a password is hashed before"), log);
        assertEquals("private String secret;", declared(dto, "secret"));
        assertTrue(block(dto, "secret").contains("@NotNull"), dto);
        assertTrue(
                log.contains("PersonDTO.teamName @default is not used: @ref(team.name) is a value of another row"),
                log);
        assertEquals("private String teamName;", declared(dto, "teamName"));

        // Which row it is, though, is this one's to say.
        String mapper = read(project, "ShopMapper.java").replace("\r\n", "\n");
        assertTrue(
                mapper.contains("createDefaults(PersonDTO from){\n"
                        + "        if(from.getTeamNo() == null) from.setTeamNo(1L);\n    }\n"),
                mapper);
    }

    // ------------------------------------------------------------------

    /** The declaration of a field, trimmed. */
    private static String declared(String source, String field) {
        for (String line : source.split("\r?\n")) {
            String t = line.trim();
            if (t.matches("(private \\S+|var) " + field + "\\b.*")) return t;
        }
        return "no " + field + " in\n" + source;
    }

    /** What a DTO says of a field: the lines from the blank one before it to its declaration. */
    private static String block(String source, String field) {
        StringBuilder block = new StringBuilder();
        for (String line : source.split("\r?\n")) {
            String t = line.trim();
            if (t.isEmpty()) block.setLength(0);
            block.append(t).append('\n');
            if (t.matches("(private \\S+|var) " + field + "\\b.*")) return block.toString();
        }
        return "no " + field + " in\n" + source;
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) n++;
        return n;
    }

    private static String read(File project, String name) throws IOException {
        try (Stream<Path> all = Files.walk(project.toPath())) {
            Path hit = all.filter(p -> p.getFileName().toString().equals(name))
                    .findFirst()
                    .orElse(null);
            assertNotNull(hit, name);
            return new String(Files.readAllBytes(hit), StandardCharsets.UTF_8);
        }
    }

    private File project(String model, String mode) throws IOException {
        File project = Files.createTempDirectory("elcore-dto-defaults").toFile();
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
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.shop",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    private static String run(File project, String architecture, String language, boolean twoX) throws Exception {
        for (String k : KEYS) System.clearProperty(k);
        System.setProperty("elasticore.base.path", project.getAbsolutePath());
        System.setProperty("elasticore.architecture", architecture);
        System.setProperty("elasticore.language", language);
        System.setProperty("elasticore.rules.force", "true");
        System.setProperty(twoX ? "elasticore.rules.v2" : "elasticore.rules.v3", "true");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        int code;
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        assertEquals(0, code, log);
        return log;
    }

    /** Layered JPA writes a value object into the row's own; one it makes is new, and starts with its DTO's defaults. */
    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    public void aValueObjectTheMapperMakesGetsItsDtosDefaults(String language) throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Meter:",
                "    meta: entity @embeddable",
                "    fields:",
                "      unit:  string(10)",
                "      scale: string(10)",
                "  Pump:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      pumpId: long @id @sequence",
                "      meter:  Meter @Embedded",
                "dto:",
                "  MeterDTO:",
                "    meta: dto @template(Meter)",
                "    fields:",
                "      scale: string(10) @default(\"si\")",
                "");
        boolean java = language.equals("java");
        String made = java
                ? "if(to.getMeter() == null){ createDefaults(from.getMeter()); to.setMeter(new Meter()); }"
                : "if(to.meter == null){ createDefaults(from.meter!!) to.meter = Meter() }";
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", model)) {
            String mapper = p.file("CrmMapper").replaceAll("\\s+", " ");
            assertTrue(mapper.contains(made), mapper);
            assertFalse(mapper.contains("private " + (java ? "static void" : "fun") + " createDefaults"), mapper);
        }
        // One whose DTO gives nothing is made as it was.
        try (GeneratedProject p =
                GeneratedProject.ok("layered", language, "jpa", "", model.replace(" @default(\"si\")", ""))) {
            String mapper = p.file("CrmMapper");
            assertFalse(mapper.contains("createDefaults"), mapper);
            assertTrue(
                    mapper.contains(
                            java
                                    ? "if(to.getMeter() == null) to.setMeter(new Meter());"
                                    : "if(to.meter == null) to.meter = Meter()"),
                    mapper);
        }
    }

    private static void delete(Path root) throws IOException {
        List<Path> paths = new ArrayList<Path>();
        try (Stream<Path> all = Files.walk(root)) {
            all.forEach(paths::add);
        }
        for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
    }
}
