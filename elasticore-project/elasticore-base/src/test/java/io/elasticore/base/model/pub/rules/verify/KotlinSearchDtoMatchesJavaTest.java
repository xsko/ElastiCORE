package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One model gives one search API in Java and Kotlin: the 3.0 JPA code of both languages declares the same search
 * DTO properties with the same types, in the layered, DDD and hexagonal architectures - the fields of an entity's own
 * with a @dtype the mapper's toSpec compares (the model's type), a bare @search and an emptiness check (as declared),
 * and a search DTO written in the DSL.
 */
public class KotlinSearchDtoMatchesJavaTest {

    private static final String REF = String.join(
            "\n",
            "enumeration:",
            "  RefKind:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(2) @code",
            "      name: string(30)",
            "    enum:",
            "      SMALL: S,Small",
            "      LARGE: L,Large",
            "");

    private static final String SHOP = String.join(
            "\n",
            "enumeration:",
            "  OrderStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(2) @code",
            "      name: string(30)",
            "    enum:",
            "      OPEN: O,Open",
            "      DONE: D,Done",
            "",
            "entity:",
            "  Address:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      street: string(100)",
            "      city: string(50)",
            "  Order:",
            "    meta: entity @expose",
            "    fields:",
            "      orderId: long @id @sequence",
            "      status: OrderStatus @dtype(String) @search(eq)",
            "      derived: OrderStatus @dtype(String)",
            "      anyOf: OrderStatus @dtype(String) @search(in)",
            "      openedOn: date @dtype(String) @search(between)",
            "      kind: RefKind @dtype(String) @search(eq)",
            "      shipTo: Address @Embedded @dtype(AddressDTO) @search(eq)",
            "      token: java.util.UUID @dtype(String) @search(eq)",
            "      tags: List<OrderStatus> @dtype(List<String>) @search(in)",
            "      bare: OrderStatus @dtype(String) @search",
            "      closed: OrderStatus @dtype(String) @search(isnull)",
            "",
            "dto:",
            "  OrderQuery:",
            "    meta: dto @searchable(entity=Order)",
            "    fields:",
            "      status: OrderStatus @dtype(String) @search(eq)",
            "      note: string(50) @search(like)",
            "");

    private static final String[] SEARCH_DTOS = {"OrderSrchDTO", "OrderQuery"};

    private static final List<File> projects = new ArrayList<File>();

    /** The generator's model context is static: the domains of these runs are not left there for later tests. */
    private static final String[] CONTEXT = {"STATIC_DOMAIN_MAP", "context", "tmpCtx"};

    private static Object[] savedContext;

    private static final Map<String, File[]> RUNS = new TreeMap<String, File[]>();

    @BeforeAll
    static void generate() throws Exception {
        savedContext = saveContext();
        for (String architecture : new String[] {"layered", "ddd", "hexagonal"}) {
            RUNS.put(architecture, new File[] {
                run("elcore-ktsearch-java", architecture, "java"), run("elcore-ktsearch-kt", architecture, "kotlin")
            });
        }
    }

    @AfterAll
    static void clean() throws Exception {
        restoreContext(savedContext);
        SpecFactory.valueObjectsInDto(false);
        for (File project : projects) delete(project);
    }

    @Test
    public void kotlinDeclaresWhatJavaDeclares() throws Exception {
        for (Map.Entry<String, File[]> run : RUNS.entrySet()) {
            for (String name : SEARCH_DTOS) {
                Map<String, String> java = javaProperties(found(run.getValue()[0], name + ".java"));
                Map<String, String> kotlin = kotlinProperties(found(run.getValue()[1], name + ".kt"));
                assertEquals(java, kotlin, run.getKey() + " " + name);
            }
        }
    }

    /** What the Java search DTO declares for the model: the types the mapper's toSpec reads, the rest as declared. */
    @Test
    public void theSearchDtoTypes() throws Exception {
        Map<String, String> java = javaProperties(found(RUNS.get("layered")[0], "OrderSrchDTO.java"));
        assertEquals("OrderStatus", java.get("status"), java.toString());
        assertEquals("OrderStatus", java.get("derived"), java.toString());
        assertEquals("OrderStatus", java.get("anyOf"), java.toString());
        assertEquals("LocalDate", java.get("openedOnFrom"), java.toString());
        assertEquals("LocalDate", java.get("openedOnTo"), java.toString());
        assertEquals("RefKind", java.get("kind"), java.toString());
        assertEquals("UUID", java.get("token"), java.toString());
        assertEquals("List<String>", java.get("tags"), java.toString());
        assertEquals("String", java.get("bare"), java.toString());
        assertEquals("Boolean", java.get("closedEmpty"), java.toString());
        Map<String, String> query = javaProperties(found(RUNS.get("layered")[0], "OrderQuery.java"));
        assertEquals("String", query.get("status"), query.toString());
        assertEquals("String", query.get("note"), query.toString());
    }

    private static final Pattern JAVA_FIELD =
            Pattern.compile("^\\s*private\\s+(?!static\\b)([\\w.<>, ?]+?)\\s+(\\w+)\\s*(=[^;]*)?;", Pattern.MULTILINE);

    private static final Pattern KOTLIN_FIELD =
            Pattern.compile("^\\s*(?:override\\s+)?var\\s+(\\w+)\\s*:\\s*([^=\\n]+?)\\s*(=.*)?$", Pattern.MULTILINE);

    /** name -> type, as Kotlin names it, of the properties a Java search DTO declares. */
    private static Map<String, String> javaProperties(String source) {
        Map<String, String> out = new TreeMap<String, String>();
        Matcher m = JAVA_FIELD.matcher(source);
        while (m.find()) out.put(m.group(2), kotlinName(m.group(1)));
        assertTrue(!out.isEmpty(), source);
        return out;
    }

    private static Map<String, String> kotlinProperties(String source) {
        Map<String, String> out = new TreeMap<String, String>();
        Matcher m = KOTLIN_FIELD.matcher(source);
        while (m.find()) {
            String type = m.group(2).trim();
            if (type.endsWith("?")) type = type.substring(0, type.length() - 1);
            out.put(m.group(1), simple(type));
        }
        assertTrue(!out.isEmpty(), source);
        return out;
    }

    /** A Java type as Kotlin writes it, every name simple: Integer and int are Int, Object is Any. */
    private static String kotlinName(String javaType) {
        String t = simple(javaType.trim());
        Matcher m = Pattern.compile("\\b(int|Integer|long|boolean|double|float|short|byte|char|Character|Object)\\b")
                .matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group(1);
            String k = "int".equals(w) || "Integer".equals(w)
                    ? "Int"
                    : "char".equals(w) || "Character".equals(w)
                            ? "Char"
                            : "Object".equals(w) ? "Any" : Character.toUpperCase(w.charAt(0)) + w.substring(1);
            m.appendReplacement(sb, k);
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Every qualified name in a type made simple: java.util.List<java.lang.String> is List<String>. */
    private static String simple(String type) {
        return type.replaceAll("\\b(?:[a-z_][\\w]*\\.)+([A-Z]\\w*)", "$1").replace(" ", "");
    }

    /** Saves the generator's static model context, maps copied. */
    private static Object[] saveContext() throws Exception {
        Object[] saved = new Object[CONTEXT.length];
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            Object value = f.get(null);
            saved[i] = value instanceof Map ? new java.util.HashMap<Object, Object>((Map<?, ?>) value) : value;
        }
        return saved;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void restoreContext(Object[] saved) throws Exception {
        if (saved == null) return;
        for (int i = 0; i < CONTEXT.length; i++) {
            java.lang.reflect.Field f =
                    io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField(CONTEXT[i]);
            f.setAccessible(true);
            if (saved[i] instanceof Map) {
                Map map = (Map) f.get(null);
                map.clear();
                map.putAll((Map) saved[i]);
            } else {
                f.set(null, saved[i]);
            }
        }
    }

    private static File run(String name, String architecture, String language) throws Exception {
        File project = Files.createTempDirectory(name).toFile();
        projects.add(project);
        domain(project, "ref", REF);
        domain(project, "shop", SHOP);

        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.ts"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        try {
            for (String k : keys) System.clearProperty(k);
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty("elasticore.rules.v3", "true");
            assertEquals(0, RulesGenRunner.run(new String[0]), "the run failed: " + project);
        } finally {
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
        return project;
    }

    private static void domain(File project, String name, String model) throws IOException {
        File dir = new File(project, "src/main/resources/blueprint/" + name);
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: " + name,
                                "    framework: springboot",
                                "    mode: jpa",
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme." + name,
                                "    dto: io.acme." + name + ".dto",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8);
    }

    private static void collect(File dir, String fileName, List<File> hits) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) collect(child, fileName, hits);
            else if (child.getName().equals(fileName)) hits.add(child);
        }
    }

    private static void delete(File project) throws IOException {
        if (project == null || !project.exists()) return;
        Files.walkFileTree(project.toPath(), new SimpleFileVisitor<Path>() {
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
