package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.loader.module.AbstractModelLoader;
import io.elasticore.base.model.pub.rules.base.EnumBaseRules;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The enumeration artifact, compared against the committed shop enums.
 *
 * CustomerType names the same field for @db and @json, so it carries both the
 * Jackson pair and the JPA converter off a single lookup - the case that
 * exercises every branch of the port.
 */
public class EnumArtifactTest {

    private static class TestLoader extends AbstractModelLoader {
        Field parse(String name, String fieldLine) {
            return super.parseFieldLine(name, fieldLine, null);
        }
    }

    private final TestLoader loader = new TestLoader();

    private String render(EnumSpec e) {
        String out = new RuleEngine().register(new EnumBaseRules()).run(e, "enum").render();
        return out.endsWith("\n") ? out.substring(0, out.length() - 1) : out;
    }

    /** blueprint/shop/model/enum.yml CustomerType. */
    private EnumSpec customerType() {
        return new EnumSpec("CustomerType")
                .pkg("enumeration", "io.elasticore.blueprint.domain.shop.enums")
                .addField(loader.parse("code", "string(1) @code"))
                .addField(loader.parse("description", "string(20)"))
                .constant("INDIVIDUAL", "I", "Individual")
                .constant("BUSINESS", "B", "Business")
                .constant("WHOLESALE", "W", "Wholesale")
                .jsonField("code")
                .dbField("code");
    }

    @Test
    public void customerType_matchesGolden() throws IOException {
        List<String> expected = readLines(golden("CustomerType.java"));
        expected = expected.subList(1, expected.size());   // skip the //ecd: line

        assertEquals(join(expected), render(customerType()));
    }

    // ---- the individual decisions, so a failure names itself ---------------

    /** A value declared for a string field is quoted. */
    @Test
    public void stringValues_areQuoted() {
        assertTrue(render(customerType()).contains("INDIVIDUAL(\"I\",\"Individual\")"),
                render(customerType()));
    }

    /** A numeric field takes its value unquoted. */
    @Test
    public void numericValues_areNotQuoted() {
        EnumSpec e = new EnumSpec("Level")
                .pkg("enumeration", "p.enums")
                .addField(loader.parse("rank", "int"))
                .constant("LOW", "1")
                .constant("HIGH", "9");

        String out = render(e);
        assertTrue(out.contains("LOW(1)"), out);
        assertTrue(out.contains("HIGH(9)"), out);
    }

    /** @json brings the serializer pair and the annotations that name it. */
    @Test
    public void jsonField_bringsTheSerializerPair() {
        EnumSpec e = new EnumSpec("Status")
                .pkg("enumeration", "p.enums")
                .addField(loader.parse("code", "string(1)"))
                .constant("OPEN", "O")
                .jsonField("code");

        String out = render(e);
        assertTrue(out.contains("@JsonSerialize(using = Status.CustomSerializer.class)"), out);
        assertTrue(out.contains("public static class CustomDeserializer extends JsonDeserializer<Status>"), out);
        assertTrue(out.contains("public static Status fromCode(String code)"), out);
        // no @db, so no converter
        assertFalse(out.contains("AttributeConverter"), out);
    }

    /** @db brings the JPA converter and no Jackson members. */
    @Test
    public void dbField_bringsTheJpaConverter() {
        EnumSpec e = new EnumSpec("Status")
                .pkg("enumeration", "p.enums")
                .addField(loader.parse("code", "string(1)"))
                .constant("OPEN", "O")
                .dbField("code");

        String out = render(e);
        assertTrue(out.contains("@Converter(autoApply = true)"), out);
        assertTrue(out.contains("implements AttributeConverter<Status, String>"), out);
        assertFalse(out.contains("JsonSerialize"), out);
    }

    /** Naming different fields produces a lookup for each. */
    @Test
    public void separateJsonAndDbFields_produceALookupEach() {
        EnumSpec e = new EnumSpec("Status")
                .pkg("enumeration", "p.enums")
                .addField(loader.parse("code", "string(1)"))
                .addField(loader.parse("label", "string(20)"))
                .constant("OPEN", "O", "Open")
                .jsonField("label")
                .dbField("code");

        String out = render(e);
        assertTrue(out.contains("public static Status fromLabel(String label)"), out);
        assertTrue(out.contains("public static Status fromCode(String code)"), out);
    }

    /** An enum declaring neither gets the listing only. */
    @Test
    public void plainEnum_getsTheListingOnly() {
        EnumSpec e = new EnumSpec("Status")
                .pkg("enumeration", "p.enums")
                .addField(loader.parse("code", "string(1)"))
                .constant("OPEN", "O");

        String out = render(e);
        assertTrue(out.contains("public static List<Map> getAllEnumInfo()"), out);
        assertFalse(out.contains("fromCode"), out);
        assertFalse(out.contains("JsonSerialize"), out);
        assertFalse(out.contains("AttributeConverter"), out);
    }

    /** The listing exposes every declared field by its getter. */
    @Test
    public void listing_exposesEveryField() {
        String out = render(customerType());
        assertTrue(out.contains("map.put(\"code\", i.getCode());"), out);
        assertTrue(out.contains("map.put(\"description\", i.getDescription());"), out);
    }

    // ---- env.yml enumInputByName (issue 482) -------------------------------

    /** blueprint shop ApprovalStatus: the code is what crosses JSON and the column alike. */
    private EnumSpec approval(boolean byName) {
        return new EnumSpec("ApprovalStatus")
                .pkg("enumeration", "p.enums")
                .addField(loader.parse("code", "string(2) @code"))
                .addField(loader.parse("label", "string(20)"))
                .constant("PENDING", "01", "pending")
                .constant("APPROVED", "02", "approved")
                .jsonField("code")
                .dbField("code")
                .inputByName(byName);
    }

    private String render(EnumSpec e, SourceCode.TemplateSet set) {
        return new RuleEngine()
                .register(new EnumBaseRules())
                .templateSet(set)
                .run(e, "enum")
                .render()
                .replace("\r\n", "\n");
    }

    @Test
    public void inputByName_offLeavesTheEnumAsItWas() {
        for (SourceCode.TemplateSet set :
                new SourceCode.TemplateSet[] {SourceCode.TemplateSet.V3, SourceCode.TemplateSet.COMPATIBLE}) {
            String out = render(approval(false), set);
            assertFalse(out.contains("fromJson"), out);
            assertTrue(out.contains("return ApprovalStatus.fromCode(p.getText());"), out);
            assertTrue(out.contains("setValue(ApprovalStatus.fromCode(txt));"), out);
        }
    }

    /** The 2.x-compatible output is 2.x's: the switch does not reach it. */
    @Test
    public void inputByName_leavesTheCompatibleOutputAlone() throws IOException {
        assertEquals(
                render(approval(false), SourceCode.TemplateSet.COMPATIBLE),
                render(approval(true), SourceCode.TemplateSet.COMPATIBLE));
        List<String> expected = readLines(golden("CustomerType.java"));
        assertEquals(
                join(expected.subList(1, expected.size())),
                render(customerType().inputByName(true)));
    }

    /**
     * Jackson 2: the deserializer reads the code, then the name, and so does the generated PropertyEditor (for code
     * that uses it); the column reads the code.
     */
    @Test
    public void inputByName_jackson2DeserializerAndPropertyEditorReadThroughFromJson() {
        String out = render(approval(true), SourceCode.TemplateSet.V3);
        assertTrue(
                out.contains("    public static ApprovalStatus fromJson(String value){\n"
                        + "        if(value ==null) return null;\n"
                        + "        if(value.isEmpty()) return null;\n"
                        + "        for (ApprovalStatus type : ApprovalStatus.values()){\n"
                        + "            if (type.code.equals(value)) return type;\n"
                        + "        }\n"
                        + "        for (ApprovalStatus type : ApprovalStatus.values()){\n"
                        + "            if (type.name().equals(value)) return type;\n"
                        + "        }\n"
                        + "        throw new IllegalArgumentException(\"Unknown ApprovalStatus code or name: \" + value);\n"
                        + "    }"),
                out);
        assertTrue(out.contains("return ApprovalStatus.fromJson(p.getText());"), out);
        assertTrue(out.contains("setValue(ApprovalStatus.fromJson(txt));"), out);
        assertTrue(out.contains("return ApprovalStatus.fromCode(val);"), out);
        assertTrue(out.contains("public static ApprovalStatus fromCode(String code)"), out);
        assertTrue(out.contains("gen.writeString(value.getCode());"), out);
    }

    /** Jackson 3: @JsonCreator moves from fromCode to fromJson. */
    @Test
    public void inputByName_jackson3CreatesThroughFromJson() {
        System.setProperty(RulesConfig.PROP_SPRING_BOOT, "4");
        try {
            String out = render(approval(true), SourceCode.TemplateSet.V3);
            assertTrue(
                    out.contains("@JsonCreator(mode = JsonCreator.Mode.DELEGATING)\n"
                            + "    public static ApprovalStatus fromJson(String value)"),
                    out);
            assertFalse(
                    out.contains("@JsonCreator(mode = JsonCreator.Mode.DELEGATING)\n"
                            + "    public static ApprovalStatus fromCode"),
                    out);
            assertTrue(out.contains("setValue(ApprovalStatus.fromJson(txt));"), out);
            assertTrue(out.contains("return ApprovalStatus.fromCode(val);"), out);
            assertTrue(out.contains("return this.code;"), out);

            String off = render(approval(false), SourceCode.TemplateSet.V3);
            assertTrue(
                    off.contains("@JsonCreator(mode = JsonCreator.Mode.DELEGATING)\n"
                            + "    public static ApprovalStatus fromCode(String code)"),
                    off);
        } finally {
            System.clearProperty(RulesConfig.PROP_SPRING_BOOT);
        }
    }

    /** A @json field apart from the @db one: the JSON lookup reads names too, the column's stays by code. */
    @Test
    public void inputByName_aSeparateJsonFieldReadsNamesAndTheColumnDoesNot() {
        EnumSpec e = new EnumSpec("Status")
                .pkg("enumeration", "p.enums")
                .addField(loader.parse("code", "string(1)"))
                .addField(loader.parse("label", "string(20)"))
                .constant("OPEN", "O", "Open")
                .jsonField("label")
                .dbField("code")
                .inputByName(true);
        String out = render(e, SourceCode.TemplateSet.V3);
        assertTrue(out.contains("if (type.label.equals(value)) return type;"), out);
        assertTrue(out.contains("return Status.fromJson(p.getText());"), out);
        assertTrue(out.contains("return Status.fromCode(val);"), out);
    }

    /** A numeric @json field, or none, has nothing to read by name. */
    @Test
    public void inputByName_needsATextJsonField() {
        EnumSpec numeric = new EnumSpec("Level")
                .pkg("enumeration", "p.enums")
                .addField(loader.parse("rank", "int"))
                .constant("LOW", "1")
                .jsonField("rank")
                .dbField("rank")
                .inputByName(true);
        assertFalse(render(numeric, SourceCode.TemplateSet.V3).contains("fromJson"));
        assertFalse(numeric.readsInputByName());
    }

    /** A lookup field called json already has its fromJson: the enum keeps the one lookup, Java and Kotlin alike. */
    @Test
    public void inputByName_aLookupFieldCalledJsonIsLeftAlone() {
        for (String[] lookups : new String[][] {{"code", "json"}, {"json", "code"}, {"Json", "code"}}) {
            String jsonNamed = "Json".equals(lookups[0]) ? "Json" : "json";
            EnumSpec e = new EnumSpec("Status")
                    .pkg("enumeration", "p.enums")
                    .addField(loader.parse("code", "string(1)"))
                    .addField(loader.parse(jsonNamed, "string(10)"))
                    .constant("OPEN", "O", "open")
                    .jsonField(lookups[0])
                    .dbField(lookups[1])
                    .inputByName(true);
            assertFalse(e.readsInputByName(), lookups[0] + "/" + lookups[1]);
            String java = render(e, SourceCode.TemplateSet.V3);
            assertEquals(java.indexOf("fromJson(String"), java.lastIndexOf("fromJson(String"), java);
            String kt = kotlin(e);
            assertEquals(kt.indexOf("fun fromJson("), kt.lastIndexOf("fun fromJson("), kt);
        }
    }

    /** The Kotlin enum, each line trimmed: the layout is the formatter's, not the rule's. */
    private static String kotlin(EnumSpec e) {
        String out = new RuleEngine()
                .register(new io.elasticore.base.model.pub.rules.lang.kotlin.KotlinEnumRules())
                .templateSet(SourceCode.TemplateSet.KOTLIN)
                .run(e, "enum")
                .render()
                .replace("\r\n", "\n");
        StringBuilder sb = new StringBuilder();
        for (String line : out.split("\n")) sb.append(line.trim()).append('\n');
        return sb.toString();
    }

    @Test
    public void inputByName_kotlinReadsThroughFromJson() {
        String out = kotlin(approval(true));
        assertTrue(
                out.contains("@JvmStatic\n"
                        + "fun fromJson(value: String?): ApprovalStatus?{\n"
                        + "if (value == null) return null\n"
                        + "if (value.isEmpty()) return null\n"
                        + "for (type in values()){\n"
                        + "if (type.code == value) return type\n"
                        + "}\n"
                        + "for (type in values()){\n"
                        + "if (type.name == value) return type\n"
                        + "}\n"
                        + "throw IllegalArgumentException(\"Unknown ApprovalStatus code or name: $value\")\n"
                        + "}"),
                out);
        assertTrue(out.contains("return fromJson(p.text)"), out);
        assertTrue(out.contains("return fromCode(dbData)"), out);
        assertFalse(kotlin(approval(false)).contains("fromJson"));

        System.setProperty(RulesConfig.PROP_SPRING_BOOT, "4");
        try {
            String boot4 = kotlin(approval(true));
            assertTrue(
                    boot4.contains("@JsonCreator(mode = JsonCreator.Mode.DELEGATING)\n"
                            + "@JvmStatic\n"
                            + "fun fromJson(value: String?)"),
                    boot4);
            assertFalse(
                    boot4.contains(
                            "@JsonCreator(mode = JsonCreator.Mode.DELEGATING)\n" + "@JvmStatic\n" + "fun fromCode"),
                    boot4);
        } finally {
            System.clearProperty(RulesConfig.PROP_SPRING_BOOT);
        }
    }

    @Test
    public void inputByName_theTypeScriptLookupTakesTheNameToo() {
        String on = new RuleEngine()
                .register(new io.elasticore.base.model.pub.rules.lang.typescript.TypeScriptEnumRules())
                .templateSet(SourceCode.TemplateSet.TYPESCRIPT)
                .run(approval(true), "enum")
                .render();
        assertTrue(
                on.contains("return Object.prototype.hasOwnProperty.call(ApprovalStatus, value)"
                        + " ? ApprovalStatus[value as keyof typeof ApprovalStatus] : undefined;"),
                on);
        String off = new RuleEngine()
                .register(new io.elasticore.base.model.pub.rules.lang.typescript.TypeScriptEnumRules())
                .templateSet(SourceCode.TemplateSet.TYPESCRIPT)
                .run(approval(false), "enum")
                .render();
        assertFalse(off.contains("hasOwnProperty"), off);
    }

    /** One constant's name as another's code: both constants named. */
    @Test
    public void inputByName_aNameThatIsAnotherCodeIsFound() {
        EnumSpec e = new EnumSpec("Grade")
                .pkg("enumeration", "p.enums")
                .addField(loader.parse("code", "string(4)"))
                .constant("A", "B")
                .constant("B", "C")
                .constant("SAME", "SAME")
                .jsonField("code");
        List<String[]> found = e.nameCodeCollisions();
        assertEquals(1, found.size());
        assertEquals("B", found.get(0)[0]);
        assertEquals("A", found.get(0)[1]);
    }

    // ---- golden access ----------------------------------------------------

    private File golden(String fileName) {
        String rel = "elasticore-template/src/main/java/io/elasticore/blueprint/"
                + "domain/shop/enums/" + fileName;
        String[] candidates = {"../" + rel, "elasticore-project/" + rel};
        for (String c : candidates) {
            File f = new File(c);
            if (f.isFile()) return f;
        }
        throw new IllegalStateException("Golden file not found: " + rel
                + " from cwd " + new File(".").getAbsolutePath());
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    private List<String> readLines(File f) throws IOException {
        List<String> lines = new ArrayList<String>();
        BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
        try {
            String line;
            while ((line = r.readLine()) != null) lines.add(line);
        } finally {
            r.close();
        }
        return lines;
    }
}
