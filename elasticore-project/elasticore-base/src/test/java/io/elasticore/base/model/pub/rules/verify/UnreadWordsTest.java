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
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A word nothing reads where it stands is said, once for a declaration and a cause, with its file and line: the table of
 * AnnotationWords, held against models (SilentWords holds it against what is generated).
 */
public class UnreadWordsTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.v3",
        "elasticore.rules.v2",
        "elasticore.merge",
        RulesConfig.PROP_RULES_ADD
    };

    private final String[] saved = new String[KEYS.length];

    @TempDir
    Path dir;

    private String store = "jpa";
    private String config = "";

    @BeforeEach
    void settings() {
        for (int i = 0; i < KEYS.length; i++) {
            saved[i] = System.getProperty(KEYS[i]);
            System.clearProperty(KEYS[i]);
        }
        System.setProperty("elasticore.base.path", dir.toString());
        System.setProperty("elasticore.architecture", "layered");
        System.setProperty("elasticore.language", "java");
        System.setProperty("elasticore.rules.v3", "true");
        System.setProperty("elasticore.merge", "false");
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
    public void eachCauseIsSaidOnceForADeclaration() throws Exception {
        assertEquals(
                lines(
                        ":3: [shop] Parcel: @id is read on a field of an entity and a field of a DTO, not on the meta line of an"
                                + " entity",
                        ":6: [shop] Parcel.a, b: @expose is read on the meta line of an entity and the meta line of a DTO and"
                                + " the meta line of a search DTO, not on a value of an entity",
                        ":8: [shop] Parcel.c: @min needs a value, as in @min(1)",
                        ":9: [shop] Parcel.d: @length does not take minimum=; it takes min, max",
                        ":10: [shop] Parcel.e: @kind is not read by the 3.0 code",
                        ":11: [shop] Parcel.f: @notnull takes no value; (true) is not read"),
                said(
                        "entity:",
                        "  Parcel:",
                        "    meta: entity @expose(20) @id",
                        "    fields:",
                        "      parcelId: long @id @sequence",
                        "      a: string(9) @expose",
                        "      b: string(9) @expose",
                        "      c: int @min",
                        "      d: string @length(minimum=3)",
                        "      e: string(9) @kind(x)",
                        "      f: string(9) @notnull(true)"));
    }

    /** The loader keeps the first of a word; @Index, @invariant and @searchFlag are read each time, @label by language. */
    @Test
    public void aWordWrittenAgainIsSaid() throws Exception {
        String again = " is written more than once, and only the first is read";
        String[] model = {
            "entity:",
            "  Parcel:",
            "    meta: entity @expose(20) @expose(30) @expose(40) @Index(columnList=\"a\") @Index(columnList=\"b\")",
            "    fields:",
            "      parcelId: long @id @sequence",
            "      a: string(9) @searchFlag(noA, isNull) @searchFlag(hasA, isNotNull) @label(One) @label(en=Two)",
            "      b: string(9) @default(x) @default(y)",
            "      c: string(9) @default(x) @default(y)",
            "      d: string(9) @expose @expose"
        };
        assertEquals(
                lines(
                        ":3: [shop] Parcel: @expose" + again,
                        ":7: [shop] Parcel.b, c: @default" + again,
                        ":9: [shop] Parcel.d: @expose is read on the meta line of an entity and the meta line of a DTO and"
                                + " the meta line of a search DTO, not on a value of an entity"),
                said(model));
        // A document has both indexes as well.
        store = "mongo";
        assertEquals(3, said(model).split("\n").length, said(model));
    }

    /** What a word does where its main use is missing: neither is said not to be read. */
    @Test
    public void whatChangesSomethingIsNotSaidToDoNothing() throws Exception {
        String[] model = {
            "entity:",
            "  Parcel:",
            "    meta: entity @expose(20) @searchResult",
            "    fields:",
            "      parcelId: long @id @sequence",
            "      kind: string(9) @discriminator"
        };
        assertEquals("", said(model));
        store = "mongo";
        assertEquals(":6: [shop] Parcel.kind: @discriminator is not read over MongoDB", said(model));
        System.setProperty("elasticore.architecture", "ddd");
        assertEquals(
                ":6: [shop] Parcel.kind: @discriminator makes no hierarchy over MongoDB; in ddd and hexagonal it leaves the"
                        + " entity without its behaviour class",
                said(model));
    }

    /** Many copy an entity's lines into a DTO: the entity's field does what the word asks, so nothing is lost. */
    @Test
    public void aDtoIsSaidInOneLineWithoutWhatItsEntityHas() throws Exception {
        assertEquals(
                lines(
                        ":12: [shop] ParcelView: @unique (extra, other), @column (other) are read on a field of an entity, not on"
                                + " a field of a DTO"),
                said(
                        "entity:",
                        "  Parcel:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      parcelId: long @id @sequence",
                        "      code: string(9) @unique @column(p_code)",
                        "dto:",
                        "  ParcelView:",
                        "    meta: dto @template(Parcel)",
                        "    fields:",
                        "      code: string(9) @unique @column(p_code)",
                        "      extra: string(9) @unique",
                        "      other: string(9) @unique @column(x)"));
    }

    @Test
    public void anAnnotationOfEnvYmlIsNamedAsItIsDeclared() throws Exception {
        config = "    annotations: { shout: \"@dto:Email\" }\n";
        assertEquals(
                lines(
                        ":7: [shop] Parcel.b: @env:shoot names no annotation of env.yml (annotations:) - did you mean"
                                + " @env:shout?; nothing is written for it",
                        ":8: [shop] Parcel.c: @shout is an annotation of env.yml, which a line takes as @env:shout",
                        ":9: [shop] Parcel.d: @acme:Marked is written nowhere - @jpa:Marked writes it on the entity, @dto:Marked on"
                                + " its DTOs"),
                said(
                        "entity:",
                        "  Parcel:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      parcelId: long @id @sequence",
                        "      a: string(9) @env:shout",
                        "      b: string(9) @env:shoot",
                        "      c: string(9) @shout",
                        "      d: string(9) @acme:Marked"));
    }

    /** @jpa: and @entity: are the entity's, @dto: a field's of its DTOs; an @env: name is what it stands for. */
    @Test
    public void aNativeAnnotationIsSaidWhereNothingWritesIt() throws Exception {
        config = "    annotations: { shout: \"@dto:Email\", keep: \"@entity:com.acme.Keep\", bare: com.acme.Note }\n";
        String field = " is written on a field of a DTO, not on the meta line of ";
        String entity = " is written on an entity and its fields, not on ";
        assertEquals(
                lines(
                        ":3: [shop] Parcel: @dto:com.acme.Marked" + field + "an entity",
                        ":3: [shop] Parcel: @env:shout" + field + "an entity",
                        ":7: [shop] Parcel.b: @env:bare is written nowhere: env.yml declares it without @entity: or @dto:",
                        ":11: [shop] ShortDTO: @jpa:com.acme.Marked" + entity + "the meta line of a DTO",
                        ":11: [shop] ShortDTO: @dto:com.acme.Marked" + field + "a DTO",
                        ":13: [shop] ShortDTO.c: @env:keep" + entity + "a field of a DTO",
                        ":16: [shop] Way: @entity:com.acme.Marked" + entity + "the meta line of an enumeration"),
                said(
                        "entity:",
                        "  Parcel:",
                        "    meta: entity @expose(20) @jpa:com.acme.Kept @dto:com.acme.Marked @env:keep @env:shout",
                        "    fields:",
                        "      parcelId: long @id @sequence",
                        "      a: string(9) @jpa:com.acme.Kept @dto:com.acme.Marked @env:keep @env:shout",
                        "      b: string(9) @env:bare",
                        "      way: Way",
                        "dto:",
                        "  ShortDTO:",
                        "    meta: dto @template(Parcel[parcelId]) @jpa:com.acme.Marked @dto:com.acme.Marked",
                        "    fields:",
                        "      c: string(9) @dto:com.acme.Marked @env:shout @env:keep",
                        "enumeration:",
                        "  Way:",
                        "    meta: enum @entity:com.acme.Marked",
                        "    fields: { code: string(20) }",
                        "    enum: { AIR: Air, SEA: Sea }"));
        // The loader took "@dto:" for "@dto", and made none: the build did not compile.
        assertTrue(Files.exists(dir.resolve("src/main/java/io/acme/shop/application/dto/ParcelDTO.java")));
    }

    /** Every store makes an index of each line. */
    @Test
    public void anIndexIsReadEachTime() throws Exception {
        String[] model = {
            "entity:",
            "  Parcel:",
            "    meta: entity @expose(20) @Index(name=\"a\", columnList=\"code\") @Index(name=\"b\", columnList=\"name\")",
            "    fields: { parcelId: long @id @sequence, code: string(9), name: string(9) }"
        };
        for (String each : new String[] {"jpa", "mybatis", "mongo"}) {
            store = each;
            assertEquals("", said(model), each);
        }
    }

    /** The service of what extends a class checks its fields; one that nothing serves is said. */
    @Test
    public void whoChecksAnAdministratorsField() throws Exception {
        String machine =
                "  Machine:\n    meta: entity\n    fields: { mid: long @id @sequence, cost: long @access(admin) }";
        String tractor =
                "  Tractor:\n    meta: entity @extend(Machine) @expose(20) @access(*=public)\n    fields: { pull: int }";
        assertTrue(said("entity:", machine).contains("Machine has none"), "alone");
        assertEquals("", said("entity:", machine, tractor));
    }

    /** Over MyBatis and MongoDB there is no JPA to import: the Kotlin entity did not compile. */
    @Test
    public void withoutJpaNothingOfItIsImported() throws Exception {
        String[] model = {
            "entity:",
            "  Parcel:",
            "    meta: entity @expose(20) @jpa:com.acme.Kept",
            "    fields: { parcelId: long @id @sequence }"
        };
        System.setProperty("elasticore.language", "kotlin");
        for (String each : new String[] {"mybatis", "mongo", "jpa"}) {
            store = each;
            assertEquals("jpa".equals(each) ? 0 : 1, said(model).split("alone, not over").length - 1);
            String entity = new String(
                    Files.readAllBytes(dir.resolve("src/main/kotlin/io/acme/shop/domain/model/Parcel.kt")),
                    StandardCharsets.UTF_8);
            assertEquals("jpa".equals(each), entity.contains("persistence"), entity);
        }
    }

    /** An object is the body of a request but of a GET, and a simple value never is. The guide wrote @body there. */
    @Test
    public void bodyIsSaidWhereTheParameterGoesIntoTheAddress() throws Exception {
        assertEquals(
                ":13: [shop] MailApi.find(by), sendText(text): @body changes nothing: this parameter goes into the address -"
                        + " only an object is sent as the body, and none by a GET",
                said(
                        "dto:",
                        "  MailDTO: { meta: dto, fields: { to: string } }",
                        "port:",
                        "  MailApi:",
                        "    meta: http @url(\"http://a\")",
                        "    methods:",
                        "      send:",
                        "        meta: method @post(\"/a\")",
                        "        params: { mail: MailDTO @body }",
                        "      find:",
                        "        meta: method @get(\"/a\")",
                        "        params:",
                        "          by: MailDTO @body",
                        "      sendText:",
                        "        meta: method @post(\"/b\")",
                        "        params:",
                        "          text: string @body"));
    }

    @Test
    public void whatAStoreDoesNotReadIsSaidThere() throws Exception {
        String[] model = {
            "entity:",
            "  Parcel:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      parcelId: long @id @sequence",
            "      a: string(99) @columnDef('jsonb')",
            "      b: string(9) @jpa:com.acme.Marked",
            "      at: datetime @jpa:org.springframework.data.annotation.CreatedDate"
        };
        assertEquals("", said(model));
        store = "mybatis";
        assertEquals(
                lines(
                        ":6: [shop] Parcel.a: @columnDef is not read over MyBatis",
                        ":7: [shop] Parcel.b: @jpa:com.acme.Marked is written on a JPA entity alone, not over MyBatis"),
                said(model));
    }

    @Test
    public void whatLayeredDoesNotReadIsSaidInALine() throws Exception {
        String[] model = {
            "entity:",
            "  Parcel:",
            "    meta: entity @root @expose(20) @event(Paid) @invariant(qty > 0)",
            "    fields:",
            "      parcelId: long @id @sequence",
            "      qty: int",
            "      status: string(9) @behavior"
        };
        assertEquals(
                lines(":3: [shop] Parcel: @invariant, @event, @behavior (status) are read by architecture = 'ddd' and"
                        + " 'hexagonal' only"),
                said(model));
        System.setProperty("elasticore.architecture", "ddd");
        assertEquals("", said(model));
    }

    /** A domain that selects the rules of ddd by itself is no layered one, whatever the project's setting is. */
    @Test
    public void theRulesOfTheDomainSayWhatItReads() throws Exception {
        String[] model = {
            "entity:",
            "  Parcel:",
            "    meta: entity @root @expose(20) @invariant(weight > 0)",
            "    fields:",
            "      parcelId: long @id @sequence",
            "      weight: int",
            "      parts: List<Part> @OneToMany(mappedBy=\"parcel\") @fetch(EAGER)",
            "  Part:",
            "    meta: entity",
            "    fields: { partId: long @id @sequence, parcel: Parcel }"
        };
        assertEquals(":3: [shop] Parcel: @invariant is read by architecture = 'ddd' and 'hexagonal' only", said(model));
        config = "    publisher: { rules: ddd-springboot }\n";
        assertEquals(
                ":7: [shop] Parcel.parts: @fetch is not read on the members of a root, which are loaded when they are asked"
                        + " for",
                said(model));
    }

    /** The search DTO an entity gets has no relation; one the model declares takes those with @search. */
    @Test
    public void theSearchOfARelationIsReadWhereTheSearchDtoIsDeclared() throws Exception {
        String[] model = {
            "entity:",
            "  Desk:",
            "    meta: entity @expose(20)",
            "    fields: { deskId: long @id @sequence }",
            "  Parcel:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      parcelId: long @id @sequence",
            "      desk: Desk @search(eq)"
        };
        assertEquals(
                ":9: [shop] Parcel: @search (desk) is read by architecture = 'ddd' and 'hexagonal' only", said(model));
        List<String> declared = new ArrayList<String>(java.util.Arrays.asList(model));
        declared.add("dto:");
        declared.add("  ParcelQuery:");
        declared.add("    meta: dto @searchable(entity=Parcel, pageSize=20)");
        declared.add("    fields: { q: string @searchBypass }");
        assertEquals("", said(declared.toArray(new String[0])));
        String query = new String(
                Files.readAllBytes(dir.resolve("src/main/java/io/acme/shop/application/dto/ParcelQuery.java")),
                StandardCharsets.UTF_8);
        assertTrue(query.contains("private Desk desk;"), query);
    }

    /** A relation held by its id takes the ! over: @nn beside it asks for nothing, but where the relation stays one. */
    @Test
    public void whatTheIdOfARelationDoesNotTakeOverIsSaid() throws Exception {
        String[] model = {
            "entity:",
            "  Desk:",
            "    meta: entity @root @expose(20)",
            "    fields: { deskId: long @id @sequence }",
            "  Parcel:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      parcelId: long @id @sequence",
            "      desk: Desk @nn",
            "      from: Desk! @nn",
            "      shown: Desk @required @dtype(DeskDTO)",
            "      parts: List<Part> @OneToMany(mappedBy=\"parcel\") @cascade(ALL)",
            "  Part:",
            "    meta: entity @dto",
            "    fields: { partId: long @id @sequence, parcel: Parcel @nn }"
        };
        System.setProperty("elasticore.architecture", "ddd");
        assertEquals("", said(model));
        store = "mybatis";
        assertEquals(
                ":9: [shop] Parcel.desk: @nn is not read on a relation held by its id (deskId); write a ! after the type",
                said(model));
        store = "mongo";
        assertTrue(said(model).contains("Parcel.desk: @nn is not read"), said(model));
        assertEquals(1, said(model).split("\n").length, said(model));
    }

    /** A DTO made from the entity copies a relation with its words: what is read on a DTO's field is read there. */
    @Test
    public void theWordsOfARelationADtoCarriesAreRead() throws Exception {
        List<String> model = new ArrayList<String>(java.util.Arrays.asList(
                "entity:",
                "  Desk:",
                "    meta: entity @expose(20)",
                "    fields: { deskId: long @id @sequence }",
                "  Parcel:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      parcelId: long @id @sequence",
                "      desk: Desk @dtype(DeskDTO) @json(at_desk)",
                "      from: Desk @json(from_desk)"));
        String said = said(model.toArray(new String[0]));
        assertTrue(said.contains("Parcel.desk, from: @json is read on"), said);
        model.addAll(java.util.Arrays.asList("dto:", "  ParcelDTO:", "    meta: dto @template(Parcel)"));
        said = said(model.toArray(new String[0]));
        assertTrue(said.startsWith(":10: [shop] Parcel.from: @json is read on"), said);
        String dto = new String(
                Files.readAllBytes(dir.resolve("src/main/java/io/acme/shop/application/dto/ParcelDTO.java")),
                StandardCharsets.UTF_8);
        assertTrue(dto.contains("at_desk"), dto);
        assertTrue(!dto.contains("from_desk"), dto);
    }

    @Test
    public void ownerAloneIsSaidAndOnAParentToo() throws Exception {
        assertEquals(
                lines(
                        ":6: [Shop] Kid has no @access, and its parent Kept's @owner is not inherited: its service checks nobody"
                                + " who reads or changes a Kid. Write @access on Kid too (@access(*=public) where that is meant).",
                        ":11: [Shop] Note @owner names whose the row is; without @access nothing is checked: write @access(...)"),
                said(
                        "entity:",
                        "  Kept:",
                        "    meta: entity @abstract @owner(writer)",
                        "    fields:",
                        "      writer: string(20)",
                        "  Kid:",
                        "    meta: entity @expose(20) @extend(Kept)",
                        "    fields:",
                        "      kidId: long @id @sequence",
                        "  Note:",
                        "    meta: entity @expose(20) @owner(writer)",
                        "    fields:",
                        "      noteId: long @id @sequence",
                        "      writer: string(20)"));
    }

    @Test
    public void theSettingsOf2xAreSaidWhenTheyAskForSomething() throws Exception {
        String[] model = {
            "entity:", "  Parcel:", "    meta: entity @expose(20)", "    fields: { parcelId: long @id @sequence }"
        };
        config = "    testCode: \"false\"\n    defaultGeneration: { api: true }\n";
        assertEquals("", said(model));
        config =
                "    testCode: \"true\"\n    defaultGeneration: { api: false }\n    template: { entity: custom/entity.tmpl }\n";
        assertEquals(3, said(model).split("\n").length, said(model));
    }

    /** What reads other words is not held against this table: rule sets of the project's own, and the code 2.x generates. */
    @Test
    public void otherReadersAreLeftAlone() throws Exception {
        String[] model = {
            "entity:",
            "  Parcel:",
            "    meta: entity @expose(20) @tbl(pcl)",
            "    fields:",
            "      parcelId: long @id @sequence",
            "      a: string(9) @expose"
        };
        assertEquals(2, said(model).split("\n").length, said(model));
        System.setProperty(RulesConfig.PROP_RULES_ADD, "com.acme.probe.UiMarkerRules");
        assertEquals("", said(model));
        System.clearProperty(RulesConfig.PROP_RULES_ADD);
        System.clearProperty("elasticore.rules.v3");
        System.setProperty("elasticore.rules.v2", "true");
        assertEquals("", said(model));
    }

    // ---- the run ----------------------------------------------------------------------------

    private static String lines(String... lines) {
        return String.join("\n", lines);
    }

    /** The DSL warnings of a run over one model, each from its line on, in the order of the lines. */
    private String said(String... model) throws Exception {
        Path at = dir.resolve("src/main/resources/blueprint/shop");
        Files.createDirectories(at.resolve("model"));
        String env =
                "elasticore:\n  enable: true\n  config:\n    domainName: shop\n    framework: springboot\n    mode: "
                        + store + "\n    j2ee: jakarta\n" + config + "  namespace:\n    base: io.acme.shop\n";
        Files.write(at.resolve("env.yml"), env.getBytes(StandardCharsets.UTF_8));
        Files.write(at.resolve("model/model.yml"), (String.join("\n", model) + "\n").getBytes(StandardCharsets.UTF_8));
        PrintStream out = System.out;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(log, true, "UTF-8"));
            assertEquals(0, CheckedRun.run(), log.toString("UTF-8"));
        } finally {
            System.setOut(out);
        }
        List<String> said = new ArrayList<String>();
        for (String line : new String(log.toByteArray(), StandardCharsets.UTF_8).split("\r?\n")) {
            String text = line.replaceAll("\\u001B\\[\\d*m", "").trim();
            if (text.matches("(?i).*\\[shop\\] .*") && !said.contains(text)) said.add(text);
        }
        return said.stream()
                .map(line -> line.replaceAll("^.*?model\\.yml", ""))
                .sorted(java.util.Comparator.comparingInt(
                        line -> Integer.parseInt("0" + line.replaceAll("^:?(\\d*).*", "$1"))))
                .collect(Collectors.joining("\n"));
    }
}
