package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.lang.model.SourceVersion;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An enumeration of Java against what its own class has: every name in the generated file - its nested types,
 * methods, properties, parameters and what they use - and every member of an Enum, each as a constant, as a field and as
 * the field its code is read from, in a class of its own. It compiles, or the build refuses it and it does not. The names
 * are read off the output, so one the rules add is asked too.
 */
class EnumerationMembersTest {

    /** What the generated classes import, each with the members they call. */
    private static final String[] IMPORTED = {
        "com.fasterxml.jackson.core|public abstract class JsonGenerator { public abstract void writeString(String s) throws java.io.IOException; }",
        "com.fasterxml.jackson.core|public abstract class JsonParser { public abstract String getText() throws java.io.IOException; }",
        "com.fasterxml.jackson.core|public class JsonProcessingException extends java.io.IOException { }",
        "com.fasterxml.jackson.databind|public abstract class DeserializationContext { }",
        "com.fasterxml.jackson.databind|public abstract class SerializerProvider { }",
        "com.fasterxml.jackson.databind|public abstract class JsonSerializer<T> { public abstract void serialize(T value, com.fasterxml.jackson.core.JsonGenerator gen, SerializerProvider serializers) throws java.io.IOException; }",
        "com.fasterxml.jackson.databind|public abstract class JsonDeserializer<T> { public abstract T deserialize(com.fasterxml.jackson.core.JsonParser p, DeserializationContext c) throws java.io.IOException; }",
        "com.fasterxml.jackson.databind.annotation|public @interface JsonSerialize { Class<? extends com.fasterxml.jackson.databind.JsonSerializer> using(); }",
        "com.fasterxml.jackson.databind.annotation|public @interface JsonDeserialize { Class<? extends com.fasterxml.jackson.databind.JsonDeserializer> using(); }",
        "com.fasterxml.jackson.annotation|public @interface JsonCreator { Mode mode(); enum Mode { DELEGATING } }",
        "com.fasterxml.jackson.annotation|public @interface JsonValue { }",
        "jakarta.persistence|public interface AttributeConverter<X, Y> { Y convertToDatabaseColumn(X x); X convertToEntityAttribute(Y y); }",
        "jakarta.persistence|public @interface Converter { boolean autoApply(); }",
    };

    private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");

    private enum Role {
        CONSTANT,
        /** One of an enumeration that is stored and sent by its name: fewer members, and fewer names in the way. */
        CONSTANT_ALONE,
        /** One of an enumeration that is stored by one field and sent by another. */
        CONSTANT_OF_TWO,
        FIELD,
        CODE;

        /** An enumeration with the name in this role. */
        String model(String type, String name) {
            String fields = "      name: string\n      code: string @code\n      count: int\n";
            String meta = " @db(code) @json(" + (this == CONSTANT_OF_TWO ? "name" : "code") + ")";
            String values = "Text, T, 1";
            boolean constant = false;
            if (this == FIELD) {
                fields += "      " + name + ": string\n";
                values += ", More";
            } else if (this == CODE) {
                fields = "      " + name + ": string @code\n      count: int\n";
                meta = " @db(" + name + ") @json(" + name + ")";
                values = "T, 1";
            } else {
                constant = true;
                if (this == CONSTANT_ALONE) {
                    meta = "";
                    fields = fields.replace(" @code", "");
                }
            }
            return "  " + type + ":\n    meta: enum" + meta + "\n    fields:\n" + fields + "    enum:\n      "
                    + (constant ? name : "FIRST") + ": " + values + "\n";
        }

        /** A name the enumeration has in another role already. */
        boolean twice(String name) {
            return this == FIELD && Arrays.asList("name", "code", "count").contains(name)
                    || this == CODE && "count".equals(name);
        }
    }

    @TempDir
    Path dir;

    private String classes;
    private int compiled;

    private static GeneratedProject generated(String store, String boot, String enumerations) throws Exception {
        return GeneratedProject.of(
                "layered", "java", store, boot, "    enumInputByName: true\n", "enumeration:\n" + enumerations);
    }

    /** The classes the enumerations import, compiled once. */
    private void imported() throws Exception {
        List<Path> files = new ArrayList<Path>();
        for (String source : IMPORTED) {
            String[] parts = source.split("\\|", 2);
            Matcher name = Pattern.compile("(?:class|interface) (\\w+)").matcher(parts[1]);
            assertTrue(name.find(), source);
            files.add(file("imported", name.group(1) + ".java", "package " + parts[0] + ";\n" + parts[1] + "\n"));
        }
        Path out = Files.createDirectories(dir.resolve("classes"));
        classes = "";
        assertEquals("", java(out, files));
        classes = out.toString();
    }

    private Path file(String folder, String name, String text) throws Exception {
        return Files.write(
                Files.createDirectories(dir.resolve(folder)).resolve(name), text.getBytes(StandardCharsets.UTF_8));
    }

    private String java(Path out, Collection<Path> files) {
        List<String> args = new ArrayList<String>(Arrays.asList(
                "-nowarn", "-proc:none", "-encoding", "UTF-8", "-Xmaxerrs", "9999", "-d", out.toString()));
        if (!classes.isEmpty()) args.addAll(Arrays.asList("-cp", classes));
        for (Path file : files) args.add(file.toString());
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        int code = ToolProvider.getSystemJavaCompiler().run(null, said, said, args.toArray(new String[0]));
        return code == 0 ? "" : new String(said.toByteArray(), StandardCharsets.UTF_8);
    }

    /** The getters lombok writes: none where the class has a method of that name. */
    private static String getters(String java) {
        StringBuilder getters = new StringBuilder();
        Matcher field = Pattern.compile("private final (\\S+) (\\w+);").matcher(java);
        while (field.find()) {
            String getter = "get" + capital(field.group(2));
            if (Pattern.compile("public .* " + getter + "\\(").matcher(java).find()) continue;
            getters.append("    public ")
                    .append(field.group(1) + " " + getter + "() { return this." + field.group(2) + "; }\n");
        }
        String text = java.replace("import lombok.Getter;", "").replace("@Getter\n", "");
        int end = text.lastIndexOf('}');
        return text.substring(0, end) + getters + "}\n";
    }

    private static String capital(String name) {
        return name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1);
    }

    /** What the compiler says of the enumerations, by their class: nothing where one compiles. */
    private Map<String, String> errors(Map<String, String> sources) throws Exception {
        Map<String, String> left = new LinkedHashMap<String, String>(sources);
        Map<String, String> errors = new LinkedHashMap<String, String>();
        // An error of one keeps a compiler from looking further into the others: these are compiled again.
        while (!left.isEmpty()) {
            String folder = "round" + compiled++;
            List<Path> files = new ArrayList<Path>();
            for (Map.Entry<String, String> e : left.entrySet())
                files.add(file(folder, e.getKey() + ".java", e.getValue()));
            Path out = Files.createDirectories(dir.resolve(folder + "-out"));
            String said = java(out, files);
            if (said.isEmpty()) break;
            int before = left.size();
            Matcher error = Pattern.compile("(?m)[\\\\/](\\w+)\\.java:\\d+.*error: .*(?:\\R.*){0,3}$")
                    .matcher(said.replace(dir.toString() + File.separator + folder, ""));
            while (error.find()) {
                if (left.remove(error.group(1)) != null) errors.put(error.group(1), error.group());
            }
            assertTrue(left.size() < before, said);
        }
        return errors;
    }

    private void askedOf(String boot) throws Exception {
        imported();
        Map<String, String> stores = new LinkedHashMap<String, String>();
        for (String store : new String[] {"jpa", "mybatis", "mongo"}) {
            try (GeneratedProject p = generated(store, boot, Role.CONSTANT.model("Own", "FIRST"))) {
                assertEquals(0, p.code, p.log);
                stores.putIfAbsent(p.file("Own"), store);
            }
        }
        for (Map.Entry<String, String> store : stores.entrySet()) {
            Set<String> names = names(store.getKey());
            for (Role role : Role.values()) {
                each(store.getValue(), boot, role, names);
            }
        }
    }

    /** Every name of the file and of an Enum, but the words of the language. */
    private static Set<String> names(String own) throws Exception {
        Set<String> names = new TreeSet<String>();
        Matcher word = NAME.matcher(own.replaceAll("(?s)/\\*.*?\\*/|\"[^\"\n]*\"|(?m)^package [^\n]*", " "));
        while (word.find()) names.add(word.group());
        for (java.lang.reflect.Method member : Enum.class.getMethods()) names.add(member.getName());
        names.addAll(Arrays.asList("name", "ordinal", "entries", "values", "valueOf"));
        for (String name : new ArrayList<String>(names)) {
            if (name.matches("get[A-Z]\\w*")) names.add(name.substring(3, 4).toLowerCase() + name.substring(4));
        }
        names.removeIf(SourceVersion::isKeyword);
        assertTrue(names.containsAll(Arrays.asList("EntityConverter", "getAllEnumInfo", "Own", "type")), "" + names);
        return names;
    }

    private void each(String store, String boot, Role role, Collection<String> names) throws Exception {
        String at = store + " " + boot + " " + role + ": ";
        Map<String, String> byType = new LinkedHashMap<String, String>();
        // One of them is called as its class is.
        for (String name : names) {
            if (!role.twice(name)) byType.put("Own".equals(name) ? "Own" : "E" + byType.size(), name);
        }

        Map<String, String> refused = new LinkedHashMap<String, String>();
        Map<String, String> taken = new LinkedHashMap<String, String>(byType);
        Map<String, String> sources = new LinkedHashMap<String, String>();
        // What is a word of the language is refused before any class is written, the others as theirs is.
        while (sources.isEmpty()) {
            try (GeneratedProject p = generated(store, boot, model(role, taken))) {
                for (String failure : p.failures) {
                    Matcher said = Pattern.compile(
                                    "model.yml:\\d+: \\[crm\\] (?:enum )?(\\w+)\\.(\\w+): .+, and no .+ can be called that - .+")
                            .matcher(failure);
                    assertTrue(said.find(), at + failure);
                    assertEquals(taken.remove(said.group(1)), said.group(2), at + failure);
                    refused.put(said.group(1), said.group(2));
                }
                if (!p.failures.isEmpty()) continue;
                assertEquals(0, p.code, at + p.log);
                assertFalse(taken.isEmpty(), at + refused);
                for (String type : taken.keySet()) sources.put(type, getters(p.file(type)));
            }
        }
        Map<String, String> errors = errors(sources);
        for (Map.Entry<String, String> e : errors.entrySet()) e.setValue(taken.get(e.getKey()) + e.getValue());
        assertEquals("{}", errors.toString(), at + "generated, and does not compile");

        // What is refused, written as the rules write any other name.
        Map<String, String> instead = new LinkedHashMap<String, String>();
        for (String type : refused.keySet()) instead.put(type, "zzName");
        sources.clear();
        if (!instead.isEmpty()) {
            try (GeneratedProject p = generated(store, boot, model(role, instead))) {
                assertEquals(0, p.code, at + p.log);
                for (String type : instead.keySet()) {
                    String name = refused.get(type);
                    String text = p.file(type).replace("zzName", name).replace("ZzName", capital(name));
                    sources.put(type, getters(text));
                }
            }
        }
        Set<String> compiles = new TreeSet<String>(refused.keySet());
        compiles.removeAll(errors(sources).keySet());
        for (String type : compiles) refused.put(type, refused.get(type) + " compiles");
        assertEquals(new TreeSet<String>(), compiles, at + "refused, and compiles: " + refused);
        System.out.println(at + taken.size() + " names compile, refused " + new TreeSet<String>(refused.values()));
    }

    private static String model(Role role, Map<String, String> byType) {
        StringBuilder model = new StringBuilder();
        for (Map.Entry<String, String> e : byType.entrySet()) model.append(role.model(e.getKey(), e.getValue()));
        return model.toString();
    }

    @Test
    @DisplayName("each name of a generated enumeration as a constant and as a field compiles, or is refused")
    void ofJava() throws Exception {
        askedOf("3");
        askedOf("4");
    }
}
