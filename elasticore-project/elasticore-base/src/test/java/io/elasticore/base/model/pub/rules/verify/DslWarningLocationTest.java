package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.Version;
import io.elasticore.base.extract.FileBasedSourceFileAccessFactory;
import io.elasticore.base.extract.ModelExtractor;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.loader.DslLocations;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.util.ConsoleLog;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Issue 527: a DSL warning named the domain, the entity and the field, and the blueprint was searched by hand. Each says
 * its file and line now - in the 3.0 code's runs for each database, and in the 2.x generator's.
 */
public class DslWarningLocationTest {

    private static final String FILE = "src/main/resources/blueprint/crm/model/model.yml";

    /** Each mistake on a line of its own, found again by its text. */
    private static final String MODEL = String.join(
            "\n",
            "# the customers",
            "",
            "entity:",
            "  Customer:",
            "    meta: entity @expose(size=1) @pagable @sort(nickname)",
            "    desc: |",
            "      Who buys.",
            "      city: is no key here",
            "    fields:",
            "      customerId: long @id @sequence",
            "",
            "      # typos",
            "      name: string(20) @serch(like)",
            "      \"city\": string(20) @search(likee)",
            "      grade: Grad",
            "      phone: string(20) @length(min=2",
            "      size: string(!00)",
            "      status: CustomerStatus @default(NEW)",
            "    states:",
            "      status:",
            "        initial: NEW",
            "        block: NEW",
            "enumeration:",
            "  CustomerStatus:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(1)",
            "    enum:",
            "      NEW: N",
            "      BLOCKED: B",
            "metrics:",
            "  customers: count(Customer)",
            "  spent: sum(Customer.amount) -- no such field",
            "");

    @Test
    public void everyWarningOfARunSaysItsLine() throws Exception {
        String added = System.getProperty(RulesConfig.PROP_RULES_ADD);
        System.setProperty(RulesConfig.PROP_RULES_ADD, "ossie-export");
        try {
            for (String[] run : new String[][] {
                {"layered", "java", "jpa"},
                {"hexagonal", "kotlin", "jpa"},
                {"layered", "java", "mybatis"},
                {"ddd", "java", "mongo"}
            }) everyWarningOf(run);
        } finally {
            if (added == null) System.clearProperty(RulesConfig.PROP_RULES_ADD);
            else System.setProperty(RulesConfig.PROP_RULES_ADD, added);
        }
    }

    private static void everyWarningOf(String[] run) throws Exception {
        // A type nothing declares stops MyBatis and MongoDB, which then write nothing of the entity.
        boolean jpa = "jpa".equals(run[2]);
        String model = jpa ? MODEL : MODEL.replace("grade: Grad", "grade: string(1)");
        try (GeneratedProject p = GeneratedProject.of(run[0], run[1], run[2], "3", "", model)) {
            said(p.log, "meta: entity", "[crm] Customer meta: @pagable is not an annotation");
            said(p.log, "meta: entity", "[Customer] @expose(size=...): @expose takes");
            said(p.log, "meta: entity", "[Customer] @sort(nickname): nickname is not a field");
            said(p.log, "name: string", "[crm] Customer.name: @serch is not an annotation");
            if (jpa) {
                // The mapper of the JPA code says it; the other two write no such mapper.
                said(p.log, "\"city\"", "[Crm] Customer.city @search(likee) is not a search condition");
                said(p.log, "grade: Grad", "[crm] Customer.grade: unresolved type 'Grad'");
            }
            said(p.log, "phone: string", "[crm] Customer.phone: @length( is not closed");
            said(p.log, "size: string", "[crm] Customer.size: string(!00) - a ! inside the type");
            said(p.log, "block: NEW", "[Customer] states.status.block: 'NEW' is not FROM -> TO");
            said(p.log, "status: CustomerStatus", "[Crm] Customer.status has @default and states.status.initial");
            said(p.log, "spent: sum", "[ossie] [crm] metric spent: ");
            // None of them without its line.
            for (String line : p.log.split("\r?\n")) {
                String text = line.replaceAll("\u001B\\[\\d+m", "").trim();
                assertFalse(
                        text.startsWith("[crm] Customer")
                                || text.startsWith("[Customer] ")
                                || text.startsWith("[Crm] Customer"),
                        Arrays.toString(run) + ": " + text);
            }
        }
    }

    @Test
    public void whatStopsTheBuildSaysItsLineToo() throws Exception {
        String model = MODEL.replace("      BLOCKED: B", "      BLOCKED: BLK");
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", model)) {
            assertEquals(1, p.code, p.log);
            String at = FILE + ":" + line(model, "BLOCKED: BLK") + ": ";
            String text =
                    "[crm] enum CustomerStatus.BLOCKED: field 'code' value 'BLK' (length 3) exceeds max length 1.";
            assertTrue(p.failures.get(0).startsWith(at + text), p.failures.toString());
            assertEquals(1, p.failures.size(), p.failures.toString());
            assertTrue(p.log.contains("  " + at + text), "listed again at the end: " + p.log);
        }
    }

    /** The unknown word: the version that reads it, since a newer release may have the word. */
    @Test
    public void aWordNotReadIsSaidWithTheVersionThatReads() throws Exception {
        try (GeneratedProject p = GeneratedProject.of("layered", "java", "jpa", "3", "", MODEL)) {
            assertTrue(
                    p.log.contains(
                            "[crm] Customer.name: @serch is not an annotation ElastiCORE reads - did you mean @search?"
                                    + " (this is ElastiCORE " + Version.getVersion()
                                    + "; a word of a newer release needs that release)"),
                    p.log);
        }
        assertFalse("unknown".equals(Version.getVersion()));
    }

    /** The 2.x generator prints a domain's warnings under the domain they name, now after their place. */
    @Test
    public void theTwoXGeneratorSaysTheLine(@TempDir Path tmp) throws Exception {
        File dir = tmp.resolve("src/main/resources/blueprint/crm").toFile();
        assertTrue(new File(dir, "model").mkdirs());
        write(
                new File(dir, "env.yml"),
                "elasticore:\n  enable: true\n  config:\n    domainName: crm\n    mode: jpa\n"
                        + "    j2ee: jakarta\n  namespace:\n    base: io.acme.crm\n    entity: io.acme.crm.entity\n");
        String model = MODEL.replace("string(!00)", "string(10) @onetomany!");
        write(new File(dir, "model/model.yml"), model);

        String base = System.getProperty("elasticore.base.path");
        Field held = BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        held.setAccessible(true);
        Object context = held.get(null);
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ConsoleLog.clear();
        try {
            System.setProperty("elasticore.base.path", tmp.toFile().getAbsolutePath());
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            new ModelExtractor(tmp.resolve("src/main/resources/blueprint").toString())
                    .extract(new FileBasedSourceFileAccessFactory(
                            tmp.resolve("src/main/java").toFile().getAbsolutePath()));
            assertEquals("[crm] Customer.grade: x", DslLocations.located("[crm] Customer.grade: x"), "the run is over");
            ConsoleLog.printRemainingAsOrphans("DSL_WARN", "the rest:", "  ", true);
        } finally {
            System.setOut(out);
            held.set(null, context);
            ConsoleLog.clear();
            ModelCheck.reset();
            if (base == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", base);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        said(log, model, "grade: Grad", "[crm] Customer.grade: unresolved type 'Grad'");
        said(log, model, "size: string", "Customer.size: invalid '!' after annotation");
        // Under its domain's heading, not among those of no domain.
        assertTrue(log.contains("[WARN] DSL Validation Warnings:"), log);
        assertTrue(log.indexOf("Customer.grade: unresolved") < log.indexOf("the rest:"), log);
        assertTrue(log.indexOf("Customer.size: invalid") > log.indexOf("the rest:"), log);
    }

    private static void said(String log, String on, String warning) {
        said(log, MODEL, on, warning);
    }

    /** The log has the warning, after the line of the model that holds the text. */
    private static void said(String log, String model, String on, String warning) {
        String expected = FILE + ":" + line(model, on) + ": " + warning;
        assertTrue(log.contains(expected), expected + "\n" + log);
    }

    private static int line(String model, String on) {
        String[] lines = model.split("\n", -1);
        for (int i = 0; i < lines.length; i++) if (lines[i].contains(on)) return i + 1;
        throw new AssertionError(on);
    }

    private static void write(File file, String text) throws Exception {
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }
}
