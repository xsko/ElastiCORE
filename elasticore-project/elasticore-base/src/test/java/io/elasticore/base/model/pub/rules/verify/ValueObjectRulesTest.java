package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * What a value object says of its parts in a request and an answer: a DTO of ddd, hexagonal, MyBatis and MongoDB holds
 * the value itself, so the rules a DTO's field would have are on the value's class. On each part alike, whether the
 * value declares it or takes it over.
 */
public class ValueObjectRulesTest {

    /** A field with each word a DTO writes a rule for, and what the rule is. */
    private static final Map<String, String> WORDS = words();

    private static Map<String, String> words() {
        Map<String, String> w = new LinkedHashMap<String, String>();
        w.put("need: string(30)!", "@NotNull");
        w.put("len: string(10) @length(min=3)", "@Size(min=3 , max=10)");
        w.put("pat: string(10) @pattern(\"[a-z]+\")", "@Pattern(regexp = \"[a-z]+\"");
        w.put("mail: string(50) @email", "@Email(");
        w.put("low: int @min(3) @max(9)", "@Min(3)");
        w.put("sum: decimal(10.3) @min(0.5)", "@DecimalMin(\"0.5\")");
        w.put("shown: string(20) @readonly", "READ_ONLY");
        w.put("given: string(20) @noinput", "READ_ONLY");
        w.put("named: string(20) @json(nick)", "@JsonProperty(\"nick\")");
        w.put("made: string(20) @view(cu)", "WRITE_ONLY");
        w.put("whenAt: datetime", "@JsonFormat(pattern = \"yyyy-MM-dd HH:mm:ss\")");
        w.put("inMonth: date @format(yyyyMMdd)", "@JsonFormat(pattern = \"yyyyMMdd\")");
        w.put("past: date @past", "@Past(");
        w.put("geo: Geo @Embedded", "@Valid");
        return w;
    }

    /** Place with the fields of its own, or with those of an @abstract class two above it. */
    private static String model(boolean own, boolean nested) {
        StringBuilder fields = new StringBuilder();
        for (String field : WORDS.keySet()) {
            if (nested || !field.startsWith("geo"))
                fields.append("      ").append(field).append('\n');
        }
        String none = "      other: string(5)\n";
        return "entity:\n  Geo:\n    meta: entity @embeddable\n    fields:\n      lat: decimal(9.6)!\n"
                + "  Top:\n    meta: entity @abstract\n    fields:\n" + (own ? none : fields)
                + "  Frame:\n    meta: entity @abstract @extend(Top)\n    fields:\n      kind: string(5)\n"
                + "  Place:\n    meta: entity @embeddable @extend(Frame)\n    fields:\n      city: string(50)!\n"
                + (own ? fields : "")
                + "  Store:\n    meta: entity @root @editable @expose(20)\n    fields:\n      storeId: long @id @sequence\n"
                + "      home: Place @Embedded\n"
                + "  Room:\n    meta: entity @root @editable @expose(20) @extend(Frame)\n    fields:\n"
                + "      roomId: long @id @sequence\n";
    }

    /** What the class says of a part it takes over, on the property it overrides, as it would be on a field. */
    private static List<String> overridden(String source, String field, boolean kotlin) {
        String declared = kotlin
                ? "override var " + field + ":"
                : " get" + Character.toUpperCase(field.charAt(0)) + field.substring(1) + "() {";
        List<String> found = new ArrayList<String>();
        for (String line : source.split("\n", -1)) {
            String l = line.trim();
            if (l.startsWith("@")) found.add(l.replace("@get:", "@"));
            else if (l.contains(declared)) {
                found.remove("@Override");
                return found;
            } else found.clear();
        }
        throw new AssertionError("nothing is said of " + field + "\n" + source);
    }

    /** The annotations without those of the store's own mapping, which the @abstract class has. */
    private static List<String> rules(List<String> annotations) {
        List<String> out = new ArrayList<String>();
        for (String a : annotations) {
            if (!a.matches("@(Column|Embedded|Convert|Field|ValueConverter|AttributeOverride).*")) out.add(a);
        }
        return out;
    }

    @ParameterizedTest
    @CsvSource({
        "ddd, java, jpa",
        "hexagonal, java, jpa",
        "hexagonal, kotlin, jpa",
        "layered, java, mybatis",
        "hexagonal, kotlin, mybatis",
        "layered, java, mongo",
        "hexagonal, kotlin, mongo"
    })
    @DisplayName("a value says the same of a part it takes over from an @abstract class as of one of its own")
    public void thePartsOfAnAbstractClass(String architecture, String language, String mode) throws Exception {
        boolean kotlin = "kotlin".equals(language);
        // MyBatis keeps no value inside a value.
        boolean nested = !"mybatis".equals(mode);
        Map<String, List<String>> own = new LinkedHashMap<String, List<String>>();
        String views = "    jsonview: true\n";
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, views, model(true, nested))) {
            for (Map.Entry<String, String> word : WORDS.entrySet()) {
                String field = word.getKey().substring(0, word.getKey().indexOf(':'));
                if (!nested && "geo".equals(field)) continue;
                List<String> said = rules(p.annotations("Place", field));
                // Kotlin writes the names in full.
                String plain = said.toString()
                        .replace("jakarta.validation.constraints.", "")
                        .replace("com.fasterxml.jackson.annotation.", "");
                assertTrue(plain.contains(word.getValue()), field + said);
                own.put(field, said);
            }
        }
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, views, model(false, nested))) {
            String place = p.file("Place");
            for (Map.Entry<String, List<String>> en : own.entrySet()) {
                assertEquals(en.getValue(), overridden(place, en.getKey(), kotlin), en.getKey() + "\n" + place);
            }
            // The class above is the entities' too, which their DTOs check: it says none of it.
            for (String rule : new String[] {"NotNull", "@Size", "Json", "@Valid"}) {
                assertFalse(p.file("Top").contains(rule), rule + "\n" + p.file("Top"));
            }
            if (kotlin) {
                assertTrue(p.file("Top").contains("    open var need: String? = null\n"), p.file("Top"));
                assertTrue(
                        place.contains("    override var need: String?\n        get() = super.need\n"
                                + "        set(value) {\n            super.need = value\n        }\n"),
                        place);
            } else {
                assertTrue(place.contains("public String getNeed() {\n\t    return super.getNeed();\n\t}\n"), place);
            }
        }
    }

    /** The parts the value overrides, compiled with the annotations of Jackson the generated class has and no other. */
    private Class<?> compiled(String place, String... parts) throws Exception {
        StringBuilder above = new StringBuilder("public abstract class Frame {\n");
        for (String part : parts) {
            String name = Character.toUpperCase(part.charAt(0)) + part.substring(1);
            above.append("  private String ")
                    .append(part)
                    .append(";\n  public String get")
                    .append(name)
                    .append("() { return ")
                    .append(part)
                    .append("; }\n  public void set")
                    .append(name)
                    .append("(String v) { ")
                    .append(part)
                    .append(" = v; }\n");
        }
        StringBuilder value =
                new StringBuilder("import com.fasterxml.jackson.annotation.*;\npublic class Place extends Frame {\n");
        boolean override = false;
        for (String line : place.split("\n", -1)) {
            override |= line.trim().equals("@Override");
            if (override && (!line.trim().startsWith("@") || line.contains("Json") || line.contains("@Override")))
                value.append(line).append('\n');
            override &= !line.trim().equals("}");
        }
        Files.write(dir.resolve("Frame.java"), (above + "}\n").getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("Place.java"), (value + "}\n").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        int code = ToolProvider.getSystemJavaCompiler()
                .run(
                        null,
                        said,
                        said,
                        "-cp",
                        JsonProperty.class
                                .getProtectionDomain()
                                .getCodeSource()
                                .getLocation()
                                .getPath()
                                .replaceFirst("^/(\\w:)", "$1"),
                        "-d",
                        dir.toString(),
                        dir.resolve("Frame.java").toString(),
                        dir.resolve("Place.java").toString());
        assertEquals(0, code, said + "\n" + value);
        return new URLClassLoader(new URL[] {dir.toUri().toURL()}, getClass().getClassLoader()).loadClass("Place");
    }

    @TempDir
    Path dir;

    /** What the annotations come to: each part written and read by Jackson, by the name it has in the JSON. */
    @Test
    @DisplayName("a part taken over is read and written by its own name, whatever hides it or keeps a request out")
    public void inJson() throws Exception {
        Map<String, String> marks = new LinkedHashMap<String, String>();
        marks.put("plain", "in out");
        marks.put("named @json(n1)", "in out");
        marks.put("ro @readonly", "out");
        marks.put("namedRo @readonly @json(n2)", "out");
        marks.put("seenBy @view(cu)", "in");
        marks.put("namedVw @view(cu) @json(n3)", "in");
        marks.put("none @view(cu) @readonly", "");
        marks.put("namedNone @readonly @view(cu) @json(n4)", "");
        marks.put("ig @jsonignore", "");
        StringBuilder fields = new StringBuilder();
        List<String> parts = new ArrayList<String>();
        for (String mark : marks.keySet()) {
            String part = mark.split(" ")[0];
            parts.add(part);
            fields.append("      ")
                    .append(part)
                    .append(": string(20)")
                    .append(mark.substring(part.length()))
                    .append('\n');
        }
        String model = "entity:\n  Frame:\n    meta: entity @abstract\n    fields:\n" + fields
                + "  Place:\n    meta: entity @embeddable @extend(Frame)\n    fields:\n      city: string(5)\n"
                + "  Store:\n    meta: entity @root @editable @expose(20)\n    fields:\n      storeId: long @id @sequence\n"
                + "      home: Place @Embedded\n";
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "    jsonview: true\n", model)) {
            Class<?> place = compiled(p.file("Place"), parts.toArray(new String[0]));
            ObjectMapper json = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
            Object filled = place.getDeclaredConstructor().newInstance();
            for (String part : parts) setter(place, part).invoke(filled, "stored " + part);
            JsonNode written = json.valueToTree(filled);
            for (Map.Entry<String, String> mark : marks.entrySet()) {
                String part = mark.getKey().split(" ")[0];
                String name = mark.getKey()
                        .replaceFirst("^(\\w+)(?!.*@json\\().*$", "$1")
                        .replaceFirst("^.*@json\\((\\w+)\\).*$", "$1");
                assertEquals(mark.getValue().contains("out"), written.has(name), mark.getKey() + "\n" + written);
                Object read = json.readValue("{\"" + name + "\": \"sent\", \"" + part + "\": \"sent\"}", place);
                Object got = getter(place, part).invoke(read);
                assertEquals(mark.getValue().contains("in") ? "sent" : null, got, mark.getKey());
                // By its own name alone.
                if (name.equals(part)) continue;
                read = json.readValue("{\"" + part + "\": \"sent\"}", place);
                assertEquals(null, getter(place, part).invoke(read), mark.getKey() + " by the field's name");
            }
        }
    }

    private static Method setter(Class<?> type, String part) throws Exception {
        return type.getMethod("set" + Character.toUpperCase(part.charAt(0)) + part.substring(1), String.class);
    }

    private static Method getter(Class<?> type, String part) throws Exception {
        return type.getMethod("get" + Character.toUpperCase(part.charAt(0)) + part.substring(1));
    }

    @Test
    @DisplayName("the value next to the @abstract class says them; the one that extends that value does not again")
    public void onceInAChain() throws Exception {
        String model = "entity:\n  Frame:\n    meta: entity @abstract\n    fields:\n      memo: string(30)!\n"
                + "  Base:\n    meta: entity @embeddable @extend(Frame)\n    fields:\n      code: string(5)!\n"
                + "  Place:\n    meta: entity @embeddable @extend(Base)\n    fields:\n      memo2: string(5)\n"
                + "  Store:\n    meta: entity @root @editable @expose(20)\n    fields:\n      storeId: long @id @sequence\n"
                + "      home: Place @Embedded\n";
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model)) {
            assertEquals(Arrays.asList("@NotNull", "@Size(max=30)"), overridden(p.file("Base"), "memo", false));
            assertFalse(p.file("Place").contains("super.getMemo()"), p.file("Place"));
        }
    }

    @Test
    @DisplayName("a datetime of a value has the form of the row's, and a date Java's own needs none")
    public void theFormOfADatetime() throws Exception {
        String model = "entity:\n  Slot:\n    meta: entity @embeddable\n    fields:\n      startsAt: datetime\n"
                + "      onDay: date\n      stamped: timestamp\n"
                + "  Store:\n    meta: entity @root @editable @expose(20)\n    fields:\n      storeId: long @id @sequence\n"
                + "      startsAt: datetime\n      slot: Slot @Embedded\n";
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", mode, "", model)) {
                List<String> row = p.annotations("StoreDTO", "startsAt");
                List<String> part = p.annotations("Slot", "startsAt");
                String format = "@JsonFormat(pattern = \"yyyy-MM-dd HH:mm:ss\")";
                assertTrue(row.contains(format), row.toString());
                assertTrue(part.contains(format), part.toString());
                assertFalse(p.annotations("Slot", "onDay").toString().contains("JsonFormat"), p.file("Slot"));
                assertFalse(p.annotations("Slot", "stamped").toString().contains("JsonFormat"), p.file("Slot"));
                // Spring's own annotation has no place in the domain, and JSON does not read it.
                assertFalse(p.file("Slot").contains("DateTimeFormat"), p.file("Slot"));
            }
        }
    }
}
