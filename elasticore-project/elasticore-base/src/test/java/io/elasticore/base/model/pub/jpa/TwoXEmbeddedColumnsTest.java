package io.elasticore.base.model.pub.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.extract.FileBasedSourceFileAccessFactory;
import io.elasticore.base.extract.ModelExtractor;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.verify.CheckedRun;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The columns of {@code @Embedded(prefix=...)} in the 2.x output (issue 603). An {@code @AttributeOverride} replaces the
 * whole {@code @Column}: 2.x names the column alone, and with {@code table.fullEmbeddedColumns: true} it repeats the rest.
 * The 2.x generator and the 2.x-compatible output of the rule engine write the same.
 */
public class TwoXEmbeddedColumnsTest {

    private static final String MODEL = String.join(
            "\n",
            "enumeration:",
            "  Grade:",
            "    meta: enum @db(code)",
            "    fields: { code: string(3), name: string(20) }",
            "    enum:",
            "      GOOD: G, Good",
            "entity:",
            "  Spot:",
            "    meta: entity @embeddable",
            "    fields: { lat: decimal(9.6) }",
            "  Party:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      name: string(100)!",
            "      detail: text",
            "      fee: decimal(12.5)",
            "      memo: string(500) @column(party_memo) @updatable(false)",
            "      code: string(7) @unique",
            "      grade: Grade",
            "      count: int",
            "      zipCode: string",
            "      upper: string @formula(upper(name))",
            "  Invoice:",
            "    meta: entity",
            "    fields:",
            "      invoiceId: string(15) @id",
            "      seller: Party @Embedded(prefix=slr)",
            "      plain: Spot @Embedded",
            "");

    private static final String[] KEYS = {
        "elasticore.base.path", "elasticore.architecture", "elasticore.language",
        "elasticore.rules.v3", "elasticore.rules.v2", "elasticore.rules.force"
    };
    private static final String[] CONTEXT = {"STATIC_DOMAIN_MAP", "context", "tmpCtx"};

    private final String[] saved = new String[KEYS.length];
    private final Object[] context = new Object[CONTEXT.length];

    @TempDir
    Path dir;

    private int runs;

    @BeforeEach
    void save() throws Exception {
        for (int i = 0; i < KEYS.length; i++) {
            saved[i] = System.getProperty(KEYS[i]);
            System.clearProperty(KEYS[i]);
        }
        for (int i = 0; i < CONTEXT.length; i++) {
            Object value = of(CONTEXT[i]).get(null);
            context[i] = value instanceof Map ? new HashMap<Object, Object>((Map<?, ?>) value) : value;
        }
    }

    @AfterEach
    @SuppressWarnings({"unchecked", "rawtypes"})
    void restore() throws Exception {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (int i = 0; i < CONTEXT.length; i++) {
            if (context[i] instanceof Map) {
                Map map = (Map) of(CONTEXT[i]).get(null);
                map.clear();
                map.putAll((Map) context[i]);
            } else {
                of(CONTEXT[i]).set(null, context[i]);
            }
        }
        ModelCheck.reset();
    }

    private static java.lang.reflect.Field of(String name) throws Exception {
        java.lang.reflect.Field f = BaseECoreModelContext.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @Test
    public void withTheSettingTheOverrideSaysTheWholeColumn() throws Exception {
        String twoX = invoice("fullEmbeddedColumns: true", false);
        for (String column : new String[] {
            "\"name\", column = @Column(name = \"slr_name\", length = 100)",
            "\"fee\", column = @Column(name = \"slr_fee\", precision = 12, scale = 5)",
            "\"memo\", column = @Column(name = \"slr_memo\", updatable = false, length = 500)",
            "\"code\", column = @Column(name = \"slr_code\", length = 7, unique = true)",
            "\"grade\", column = @Column(name = \"slr_grade\", length = 3)",
            "\"count\", column = @Column(name = \"slr_count\")",
            // The length 2.x gives a text by its name, as the field's own @Column has it.
            "\"zipCode\", column = @Column(name = \"slr_zip_code\", length = 32)",
            "\"upper\", column = @Column(name = \"slr_upper\")"
        }) assertTrue(twoX.contains("@AttributeOverride(name = " + column + ")"), column + " in " + twoX);
        assertTrue(twoX.contains("column = @Column(name = \"slr_detail\", columnDefinition = \"TEXT\""), twoX);
        assertEquals(twoX, invoice("fullEmbeddedColumns: true", true));
    }

    @Test
    public void withoutItTheOutputIsAsItWas() throws Exception {
        String twoX = invoice("prefix: ''", false);
        for (String name : new String[] {"name", "detail", "fee", "memo", "code", "grade", "count", "upper"}) {
            String column =
                    "@AttributeOverride(name = \"" + name + "\", column = @Column(name = \"slr_" + name + "\"))";
            assertTrue(twoX.contains(column), column + " in " + twoX);
        }
        assertEquals(twoX, invoice("prefix: ''", true));
        assertEquals(twoX, invoice("fullEmbeddedColumns: false", false));
        assertEquals(twoX, invoice("fullEmbeddedColumns: false", true));
    }

    /** What is written of Invoice.seller and its overrides, by the 2.x generator or by the rule engine. */
    private String invoice(String table, boolean ruleEngine) throws Exception {
        Path project = dir.resolve("p" + runs++);
        Path blueprint = project.resolve("src/main/resources/blueprint");
        Path domain = blueprint.resolve("bill");
        Files.createDirectories(domain.resolve("model"));
        write(
                domain.resolve("env.yml"),
                "elasticore:\n  enable: true\n  config:\n    domainName: bill\n    framework: springboot\n    mode: jpa\n"
                        + "    j2ee: jakarta\n    table:\n      " + table
                        + "\n  namespace:\n    entity: io.acme.entity\n"
                        + "    dto: io.acme.dto\n    enumeration: io.acme.enums\n");
        write(domain.resolve("model/bill.yml"), MODEL);
        System.setProperty("elasticore.base.path", project.toString());
        if (ruleEngine) {
            System.setProperty("elasticore.architecture", "layered");
            System.setProperty("elasticore.language", "java");
            System.setProperty("elasticore.rules.v2", "true");
            System.setProperty("elasticore.rules.force", "true");
            CheckedRun.main(new String[0]);
        } else {
            System.clearProperty("elasticore.rules.v2");
            new ModelExtractor(blueprint.toString())
                    .extract(new FileBasedSourceFileAccessFactory(
                            project.resolve("src/main/java").toString()));
        }
        List<Path> found;
        try (Stream<Path> all = Files.walk(project)) {
            found = all.filter(f -> f.getFileName().toString().equals("Invoice.java"))
                    .collect(Collectors.toList());
        }
        assertEquals(1, found.size(), found.toString());
        String code = new String(Files.readAllBytes(found.get(0)), StandardCharsets.UTF_8).replace("\r\n", "\n");
        return code.substring(code.indexOf("@AttributeOverrides"), code.indexOf("private Party seller"));
    }

    private static void write(Path file, String text) throws Exception {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }
}
