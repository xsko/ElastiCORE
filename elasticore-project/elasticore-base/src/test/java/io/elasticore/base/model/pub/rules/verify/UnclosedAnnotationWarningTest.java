package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue 449: "@length(min=2 -- name" lost its minimum without a word - the brackets of an annotation are
 * optional, so with no ')' the bare @length was read. elcore3 says it now, naming the field, and
 * elcoreValidate -Pstrict fails on it; a '(' or ')' inside a quoted value (issue 267) is not said.
 */
public class UnclosedAnnotationWarningTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.rules.force",
        RulesGenRunner.PROP_VALIDATE,
        RulesGenRunner.PROP_VALIDATE_STRICT
    };

    private static final String FIELD = "[dgshop] Product.name: @length( is not closed - its arguments are not read";
    private static final String META = "[dgshop] Product meta: @expose( is not closed - its arguments are not read";
    private static final String DTO = "[dgshop] ProductView.code: @search( is not closed - its arguments are not read";

    private final List<File> projects = new ArrayList<File>();
    private final String[] saved = save();

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    @Test
    public void anUnclosedAnnotationIsSaidOnceWhereItIs() throws Exception {
        String log = run(project(model(true)), 0);
        for (String said : new String[] {FIELD, META, DTO}) {
            assertTrue(log.contains(said), said + "\n" + log);
            assertEquals(log.indexOf(said), log.lastIndexOf(said), said + "\n" + log);
        }
        // Only those: the quoted brackets of the other lines are read as written.
        assertEquals(3, count(log, "is not closed"), log);
    }

    @Test
    public void validateStrictFailsOnItAndPassesWithoutIt() throws Exception {
        File open = project(model(true));
        run(open, 0);
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, "true");
        String log = run(open, 1);
        assertTrue(log.contains("DSL warning(s) (-Pstrict)"), log);
        assertTrue(log.contains(FIELD), log);

        System.clearProperty(RulesGenRunner.PROP_VALIDATE);
        System.clearProperty(RulesGenRunner.PROP_VALIDATE_STRICT);
        File closed = project(model(false));
        run(closed, 0);
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, "true");
        log = run(closed, 0);
        assertFalse(log.contains("is not closed"), log);
    }

    // ---- a type that does not read as written (issue 480) -----------------------------------

    private static final String BANG = "[dgshop] Product.memo: string(!00) - a ! inside the type is read as"
            + " \"required\" and taken out; write it last, as in string(30)!";
    private static final String LENGTH =
            "[dgshop] Product.code: string(1O0) - a length is a whole number above 0, as in string(30)";
    private static final String PRECISION = "[dgshop] Product.price: decimal(10.x) is not a type - its precision"
            + " and scale are p.s or p,s, as in decimal(10.2)";
    // string(100 becomes @length(100, said as an annotation left open.
    private static final String OPEN_TYPE =
            "[dgshop] ProductView.note: @length( is not closed - its arguments are not read";
    private static final String SPACED = "[dgshop] Product.rate: money(14, 2)! - a type is written without spaces,"
            + " as in money(14,2)!; the ! after the space is not read";

    /**
     * string(!00) was a required string of length 0 without a word; string(1O0) failed the entity with a
     * NumberFormatException; decimal(10.x) was an unknown type nobody named; money(14, 2)! was the unknown
     * type money(14, and not required.
     */
    @Test
    public void aTypeThatDoesNotReadAsWrittenIsSaidOnceWhereItIs() throws Exception {
        String log = run(project(types(true)), 0);
        for (String said : new String[] {BANG, LENGTH, PRECISION, OPEN_TYPE, SPACED}) {
            assertTrue(log.contains(said), said + "\n" + log);
            assertEquals(log.indexOf(said), log.lastIndexOf(said), said + "\n" + log);
        }
        // Said once: not again as an unresolved type, which the run still says for a name it does not explain.
        assertFalse(log.contains("unresolved type 'money(14,'"), log);
        assertTrue(log.contains("[dgshop] Product.count: unresolved type 'biginteger(20)'"), log);
        // An annotation against a length is read as written: nothing said.
        assertFalse(log.contains("Product.sku"), log);
    }

    @Test
    public void validateStrictFailsOnATypeAndPassesWithoutIt() throws Exception {
        File wrong = project(types(true));
        run(wrong, 0);
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, "true");
        String log = run(wrong, 1);
        assertTrue(log.contains("DSL warning(s) (-Pstrict)"), log);
        assertTrue(log.contains(BANG), log);

        System.clearProperty(RulesGenRunner.PROP_VALIDATE);
        System.clearProperty(RulesGenRunner.PROP_VALIDATE_STRICT);
        File right = project(types(false));
        run(right, 0);
        System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
        System.setProperty(RulesGenRunner.PROP_VALIDATE_STRICT, "true");
        log = run(right, 0);
        assertFalse(
                log.contains("is not a type")
                        || log.contains("a length is")
                        || log.contains("inside the type")
                        || log.contains("without spaces"),
                log);
    }

    // ---- helpers ----------------------------------------------------------------------

    private static String types(boolean wrong) {
        return String.join(
                "\n",
                "entity:",
                "  Product:",
                "    meta: entity",
                "    fields:",
                "      productId: long @id @sequence",
                "      memo: " + (wrong ? "string(!00)" : "string(100)!") + " -- memo",
                "      code: " + (wrong ? "string(1O0)" : "string(100)"),
                "      price: " + (wrong ? "decimal(10.x)" : "decimal(10.2)"),
                "      rate: " + (wrong ? "money(14, 2)!" : "money(14,2)!"),
                "      count: " + (wrong ? "biginteger(20)" : "biginteger"),
                "      sku: string(30)!@unique",
                "      amount: money(14.2)!",
                "",
                "dto:",
                "  ProductView:",
                "    meta: dto",
                "    fields:",
                "      note: " + (wrong ? "string(100" : "string(100)") + " -- note",
                "");
    }

    private static String model(boolean open) {
        return String.join(
                "\n",
                "entity:",
                "  Product:",
                "    meta: entity " + (open ? "@expose(20" : "@expose(20)"),
                "    fields:",
                "      productId: long @id @sequence",
                "      name: string(50)! " + (open ? "@length(min=2" : "@length(min=2)") + " -- name",
                // Brackets inside a quoted value (issue 267): read as written, nothing said.
                "      code: string(20) @pattern(\"^(A|B)[0-9]+$\") -- code (A or B)",
                "      memo: string(200) @pattern(\"^[^)]*$\") -- no closing bracket",
                "      note: string(200) @pattern(\"^[^(]*$\") -- no opening bracket",
                "",
                "dto:",
                "  ProductView:",
                "    meta: dto",
                "    fields:",
                "      code: string " + (open ? "@search(like" : "@search(like)"),
                "");
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    private String run(File project, int expected) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        System.setOut(new PrintStream(bytes, true, "UTF-8"));
        int code;
        try {
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.rules.force", "true");
            code = RulesGenRunner.run(new String[0]);
        } finally {
            System.setOut(out);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        if (expected >= 0) assertEquals(expected, code, log);
        return log;
    }

    private File project(String model) throws IOException {
        File dir = Files.createTempDirectory("elcore-open").toFile();
        projects.add(dir);
        File blueprint = new File(dir, "src/main/resources/blueprint/dgshop");
        assertTrue(new File(blueprint, "model").mkdirs());
        String env = String.join(
                "\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: dgshop",
                "    framework: springboot",
                "    mode: jpa",
                "    j2ee: jakarta",
                "  namespace:",
                "    base: io.acme.dgshop",
                "");
        Files.write(new File(blueprint, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private static String[] save() {
        String[] s = new String[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) s[i] = System.getProperty(KEYS[i]);
        return s;
    }

    private static void delete(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> all = Files.walk(root)) {
            List<Path> paths = new ArrayList<Path>();
            all.forEach(paths::add);
            for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
        }
    }
}
