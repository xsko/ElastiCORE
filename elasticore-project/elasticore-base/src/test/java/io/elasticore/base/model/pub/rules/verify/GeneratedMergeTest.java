package io.elasticore.base.model.pub.rules.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.elasticore.base.util.HashUtils;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * elasticore.merge: a generated mapper the developer edited follows the DSL
 * and keeps the edits, whatever they were, against .elasticore/generated-base.zip - what
 * was generated last. Each case of a generated file: written, regenerated,
 * edited, edited where the DSL changes it too, deleted, no longer produced,
 * in the way of one, written before the project merged, cloned.
 */
public class GeneratedMergeTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.rules.force",
        "elasticore.merge",
        "elasticore.ddl.databases",
        "elasticore.ddl.migration",
        "elasticore.rules.v2",
        "elasticore.rules.v3",
        "elasticore.rules.ts",
        "elasticore.rules.tsWithBuild",
        "elasticore.domain",
        "elasticore.ddl.only",
        "elasticore.publisher.rules.add",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.kotlin.allOpen",
        "elasticore.validate",
        "elasticore.validate.strict"
    };

    private static final String ORDER = String.join("\n",
            "  PurchaseOrder:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      orderId: long @id @sequence",
            "      orderNo: string(20)! @search(eq)",
            "      amount: long! @search(between)",
            "      customer: Customer! @ManyToOne @search(eq)",
            "");

    private static final String CUSTOMER = String.join("\n",
            "entity:",
            "  Customer:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      customerId: long @id @sequence",
            "      name: string(50)! @search(like)",
            "");

    private static String coupon(String name) {
        return String.join("\n",
                "  " + name + ":",
                "    meta: entity @expose(20)",
                "    fields:",
                "      " + Character.toLowerCase(name.charAt(0)) + name.substring(1) + "Id: long @id @sequence",
                "      code: string(20)!",
                "");
    }

    private static final String XML = "PurchaseOrderRepository.xml";

    private final List<File> projects = new ArrayList<File>();
    private final String[] saved = save();
    private boolean force;
    /** Runs without elasticore.merge, as a build that says nothing of it. */
    private boolean unsaid;

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    @Test
    public void aMapperIsWrittenWithoutAStampAndKeptInTheCache() throws Exception {
        File project = project(CUSTOMER + ORDER);
        String log = run(project, 0);
        assertTrue(log.contains(XML + "  WROTE"), log);
        String xml = xml(project);
        assertTrue(xml.startsWith("<!DOCTYPE mapper"), xml);
        assertFalse(xml.contains("//ecd:"), xml);
        Path schema = resource(project, "dgshop-schema.sql");
        assertNotNull(schema);
        assertFalse(read(schema).contains("//ecd:"), read(schema));

        File cache = new File(project, ".elasticore/generated-base.zip");
        assertTrue(cache.isFile());
        assertEquals(
                "generated-base.zip binary -filter\n",
                new String(
                        Files.readAllBytes(new File(project, ".elasticore/.gitattributes").toPath()),
                        StandardCharsets.UTF_8));
        Map<String, String> entries = GeneratedCache.read(Files.readAllBytes(cache.toPath()));
        String key = key(project);
        assertEquals(xml.replace("\r\n", "\n"), entries.get(key));
        // A plain zip any tool reads, stored - the Java sources in it too, without their stamp.
        boolean java = false;
        try (ZipFile zip = new ZipFile(cache)) {
            Enumeration<? extends ZipEntry> all = zip.entries();
            while (all.hasMoreElements()) {
                ZipEntry e = all.nextElement();
                assertEquals(ZipEntry.STORED, e.getMethod());
                if (e.getName().endsWith(".java")) java = true;
            }
        }
        assertTrue(java);

        // Nothing changed: the mapper and the cache are the same bytes.
        byte[] before = Files.readAllBytes(cache.toPath());
        byte[] xmlBefore = Files.readAllBytes(xmlPath(project));
        long modified = cache.lastModified();
        log = run(project, 0);
        assertTrue(log.contains("UNCHANGED"), log);
        assertArrayEquals(before, Files.readAllBytes(cache.toPath()));
        assertArrayEquals(xmlBefore, Files.readAllBytes(xmlPath(project)));
        assertEquals(modified, cache.lastModified(), "an unchanged cache is not rewritten");
    }

    /** A request that still sends a property the search DTO lost is not refused, so the build says it - once. */
    @Test
    public void aBuildThatTakesASearchPropertyAwaySaysSoOnce() throws Exception {
        String dated = CUSTOMER + "      joined: date\n";
        File project = project(dated + ORDER);
        String lost = "CustomerSrchDTO.java no longer has `joinedFrom`, `joinedTo`.";
        assertFalse(run(project, 0).contains("no longer has"));
        model(
                project,
                dated + ORDER
                        + "dto:\n  CustomerDTO:\n    meta: dto @template(Customer)\n    fields:\n      joined: --\n");
        String log = run(project, 0);
        assertTrue(log.contains(lost), log);
        assertFalse(run(project, 0).contains("no longer has"), "the next build has nothing to say");
    }

    @Test
    public void anyEditIsKeptWhileTheDslChangesTheFile() throws Exception {
        File project = project(CUSTOMER + ORDER);
        run(project, 0);
        String generated = xml(project);

        // A comment, a statement of the developer's own, an edited line.
        String edited = generated
                .replaceFirst("(<mapper namespace=\"[^\"]*\">)", "$1\n    <!-- reviewed by the DBA -->")
                .replace("</mapper>", "    <select id=\"countBig\" resultType=\"long\">\n"
                        + "        SELECT COUNT(*) FROM purchase_order WHERE amount &gt; 1000\n"
                        + "    </select>\n\n</mapper>")
                .replace("WHERE t.order_id = #{id,jdbcType=BIGINT}", "WHERE t.order_id = #{id,jdbcType=BIGINT} /* by key */");
        assertFalse(edited.equals(generated));
        Files.write(xmlPath(project), edited.getBytes(StandardCharsets.UTF_8));

        // The DSL unchanged: the file is not touched.
        String log = run(project, 0);
        assertTrue(log.contains("UNCHANGED(your edits kept)"), log);
        assertEquals(edited, xml(project));

        // A new field: its column comes in, every edit stays.
        model(project, CUSTOMER + ORDER + "      memo: string(200)\n");
        log = run(project, 0);
        assertTrue(log.contains("MERGED(your edits kept)"), log);
        String merged = xml(project);
        assertTrue(merged.contains("t.memo"), merged);
        assertTrue(merged.contains("<!-- reviewed by the DBA -->"), merged);
        assertTrue(merged.contains("<select id=\"countBig\""), merged);
        assertTrue(merged.contains("/* by key */"), merged);
        assertFalse(merged.contains("<<<<<<<"), merged);

        // The cache holds what was generated, not the merge.
        String inCache = GeneratedCache.read(
                        Files.readAllBytes(new File(project, ".elasticore/generated-base.zip").toPath()))
                .get(key(project));
        assertTrue(inCache.contains("t.memo"), inCache);
        assertFalse(inCache.contains("reviewed by the DBA"), inCache);

        // The field taken out again: its column goes, the edits stay.
        model(project, CUSTOMER + ORDER);
        log = run(project, 0);
        merged = xml(project);
        assertFalse(merged.contains("t.memo"), merged);
        assertTrue(merged.contains("<!-- reviewed by the DBA -->") && merged.contains("/* by key */"), merged);
    }

    @Test
    public void theSameLinesChangedOnBothSidesStopTheBuildUntilResolved() throws Exception {
        File project = project(CUSTOMER + ORDER);
        run(project, 0);
        String generated = xml(project);
        String line = "<result property=\"orderNo\" column=\"order_no\"/>";
        assertTrue(generated.contains(line), generated);
        Files.write(xmlPath(project), generated.replace(line, line + " <!-- the business key -->")
                .getBytes(StandardCharsets.UTF_8));

        // The DSL renames the field: the line the developer edited changes too.
        model(project, CUSTOMER + ORDER.replace("orderNo:", "orderCode:"));
        String log = run(project, 1);
        assertTrue(log.contains("CONFLICT"), log);
        String marked = xml(project);
        assertTrue(marked.contains("<<<<<<< yours") && marked.contains(">>>>>>> elasticore"), marked);
        assertTrue(marked.contains("the business key") && marked.contains("column=\"order_code\""), marked);

        // Run again without resolving: still stopped, the file untouched.
        log = run(project, 1);
        assertTrue(log.contains("CONFLICT(unresolved)"), log);
        assertEquals(marked, xml(project));

        // Resolved - the new column, the developer's comment: their file from now on.
        String resolved = resolve(marked);
        assertTrue(resolved.contains("column=\"order_code\"/> <!-- the business key -->"), resolved);
        Files.write(xmlPath(project), resolved.getBytes(StandardCharsets.UTF_8));
        log = run(project, 0);
        assertTrue(log.contains("UNCHANGED(your edits kept)"), log);
        assertEquals(resolved, xml(project));
    }

    @Test
    public void onByDefaultForTheThreeZeroCodeAndOffForTwoX() throws Exception {
        File project = project(CUSTOMER + ORDER);
        unsaid = true;
        run(project, 0);
        assertFalse(xml(project).contains("//ecd:"));
        assertTrue(new File(project, ".elasticore/generated-base.zip").isFile());
        assertFalse(read(java(project, "PurchaseOrder.java")).contains("//ecd:"));

        // The code 2.x generates: stamped as 2.x stamps it, no cache.
        File twoX = project(CUSTOMER + ORDER, "jpa", "");
        System.setProperty("elasticore.rules.v2", "true");
        run(twoX, 0);
        assertFalse(new File(twoX, ".elasticore").exists());
        assertTrue(read(java(twoX, "PurchaseOrder.java")).startsWith("//ecd:"));

        // Said off, the 3.0 code is stamped as before.
        File off = project(CUSTOMER + ORDER);
        System.clearProperty("elasticore.rules.v2");
        unsaid = false;
        System.setProperty("elasticore.merge", "false");
        run(off, 0);
        assertTrue(xml(off).startsWith("<!-- //ecd:"), xml(off));
        assertFalse(new File(off, ".elasticore").exists());
    }

    @Test
    public void aJavaSourceKeepsItsEditsAndImportsBesideTheDsls() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        Path dto = java(project, "PurchaseOrderDTO.java");
        String generated = read(dto);
        // An import after the last one, a method before the closing brace.
        int lastImport = generated.lastIndexOf("\nimport ");
        int eol = generated.indexOf('\n', lastImport + 1);
        int close = generated.lastIndexOf('}');
        String edited = generated.substring(0, eol + 1) + "import java.util.Objects;\n"
                + generated.substring(eol + 1, close)
                + "    public boolean sameNo(String no) { return Objects.equals(no, getOrderNo()); }\n"
                + generated.substring(close);
        Files.write(dto, edited.getBytes(StandardCharsets.UTF_8));

        // A date field: an import the DSL adds beside the developer's, a field where they added a method.
        model(project, CUSTOMER + ORDER + "      madeOn: date\n");
        String log = run(project, 0);
        assertTrue(log.contains("PurchaseOrderDTO.java  MERGED(your edits kept)"), log);
        String merged = read(dto);
        assertTrue(merged.contains("import java.util.Objects;") && merged.contains("import java.time.LocalDate;"), merged);
        assertTrue(merged.contains("madeOn") && merged.contains("public boolean sameNo("), merged);
        assertFalse(merged.contains("<<<<<<<") || merged.contains("//ecd:"), merged);
    }

    @Test
    public void aSkeletonTakesTheDslsChangesWhereTheyMergeAndIsLeftWhereTheyDoNot() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        Path control = java(project, "CustomerController.java");
        String skeleton = read(control);
        assertTrue(skeleton.contains("// Initially generated by ElastiCORE;") && !skeleton.contains("//ecd:"), skeleton);
        assertTrue(skeleton.contains("@DeleteMapping"), skeleton);

        // Never edited: it follows the DSL - @readonly takes the writes away.
        model(project, CUSTOMER.replace("@expose(20)", "@expose(20) @readonly") + ORDER);
        String log = run(project, 0);
        assertFalse(read(control).contains("@DeleteMapping"), log + read(control));

        // Edited away from what the DSL changes: the change comes in, the edit stays.
        model(project, CUSTOMER + ORDER);
        run(project, 0);
        String writable = read(control);
        int open = writable.indexOf('\n', writable.indexOf("class CustomerController"));
        Files.write(control, (writable.substring(0, open + 1) + "    // the team's own endpoints\n" + writable.substring(open + 1))
                .getBytes(StandardCharsets.UTF_8));
        model(project, CUSTOMER.replace("@expose(20)", "@expose(20) @readonly") + ORDER);
        log = run(project, 0);
        assertTrue(log.contains("CustomerController.java  MERGED(your edits kept)"), log);
        assertFalse(read(control).contains("@DeleteMapping"), read(control));
        assertTrue(read(control).contains("// the team's own endpoints"), read(control));

        // Edited where the DSL changes it: the developer's file is left as it is, and said - no marks.
        model(project, CUSTOMER + ORDER);
        run(project, 0);
        String again = read(control);
        String mine = again.replaceFirst("(@DeleteMapping[^\\r\\n]*)", "$1 // deletes softly in our build");
        assertFalse(mine.equals(again), again);
        Files.write(control, mine.getBytes(StandardCharsets.UTF_8));
        model(project, CUSTOMER.replace("@expose(20)", "@expose(20) @readonly") + ORDER);
        log = run(project, 0);
        assertTrue(log.contains("CustomerController.java  KEPT(yours"), log);
        assertEquals(mine, read(control));
        assertFalse(read(control).contains("<<<<<<<"));
        assertTrue(log.contains("CustomerController.java: the DSL changes this file of yours"), log);
    }

    /**
     * @expose(methods) narrowed after the controller was written: a controller
     * nobody edited loses the endpoints, and so does one edited elsewhere; one
     * edited in an endpoint that goes is kept, and the build names what it
     * still serves - not the endpoint the developer added of their own.
     */
    @Test
    public void narrowingTheMethodsTakesTheEndpointsOutOrNamesWhatIsLeft() throws Exception {
        String narrow = CUSTOMER.replace("@expose(20)", "@expose(20, methods=\"read,search\")");
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        Path control = java(project, "CustomerController.java");
        assertTrue(read(control).contains("@DeleteMapping") && read(control).contains("@PutMapping"), read(control));

        // Never edited: the endpoints go.
        model(project, narrow + ORDER);
        run(project, 0);
        String narrowed = read(control);
        assertFalse(narrowed.contains("@DeleteMapping") || narrowed.contains("@PutMapping"), narrowed);
        assertTrue(narrowed.contains("@PostMapping(\"/search\")"), narrowed);

        // Edited away from them: they go, the edit stays.
        model(project, CUSTOMER + ORDER);
        run(project, 0);
        String writable = read(control);
        int open = writable.indexOf('\n', writable.indexOf("class CustomerController"));
        Files.write(
                control,
                (writable.substring(0, open + 1) + "    // the team's own endpoints\n" + writable.substring(open + 1))
                        .getBytes(StandardCharsets.UTF_8));
        model(project, narrow + ORDER);
        String log = run(project, 0);
        assertTrue(log.contains("CustomerController.java  MERGED(your edits kept)"), log);
        assertFalse(read(control).contains("@DeleteMapping") || read(control).contains("@PutMapping"), read(control));
        assertTrue(read(control).contains("// the team's own endpoints"), read(control));

        // Edited in one that goes, beside an endpoint of the developer's own: kept, and the
        // build names the generated endpoints it still serves - not /export.
        model(project, CUSTOMER + ORDER);
        run(project, 0);
        String again = read(control);
        String mine = again.replaceFirst("(@DeleteMapping[^\\r\\n]*)", "$1 // deletes softly in our build");
        int end = mine.lastIndexOf('}');
        mine = mine.substring(0, end)
                + "    @GetMapping(\"/export\")\n    public String export() { return \"\"; }\n}\n";
        Files.write(control, mine.getBytes(StandardCharsets.UTF_8));
        model(project, narrow + ORDER);
        log = runCapturingErr(project, 0);
        assertTrue(log.contains("CustomerController.java  KEPT(yours"), log);
        assertEquals(mine, read(control));
        String warning = null;
        for (String line : log.split("\r?\n")) {
            if (line.contains("is yours and still serves")) warning = line;
        }
        assertNotNull(warning, log);
        assertTrue(
                warning.contains("CustomerController.java is yours and still serves ")
                        && warning.contains("DELETE /{customerId}")
                        && warning.contains("PUT /batch")
                        && warning.contains("POST /delete")
                        && warning.contains("POST (base path)"),
                warning);
        assertFalse(warning.contains("/export") || warning.contains("/search"), warning);
    }

    @Test
    public void aRuleAddedLaterReachesAnEditedSkeleton() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        Path control = java(project, "CustomerController.java");
        String written = read(control);
        int open = written.indexOf('\n', written.indexOf("class CustomerController"));
        String mine = written.substring(0, open + 1) + "    // the team's own endpoints\n" + written.substring(open + 1);
        Files.write(control, mine.getBytes(StandardCharsets.UTF_8));

        // The rule comes after the edit: it lands in the developer's controller, the edit stays.
        System.setProperty("elasticore.publisher.rules.add", "com.acme.probe.AddedLaterRules");
        String log = run(project, 0);
        assertTrue(log.contains("CustomerController.java  MERGED(your edits kept)"), log);
        String merged = read(control).replace("\r\n", "\n");
        assertTrue(merged.contains("@WebAdapter\npublic class CustomerController {")
                && merged.contains("import com.acme.arch.WebAdapter;"), merged);
        assertTrue(merged.contains("// the team's own endpoints"), merged);

        // Taken out again, it leaves the controller as the developer had it.
        System.clearProperty("elasticore.publisher.rules.add");
        log = run(project, 0);
        assertTrue(log.contains("CustomerController.java  MERGED(your edits kept)"), log);
        assertEquals(mine.replace("\r\n", "\n"), read(control).replace("\r\n", "\n"));
    }

    /**
     * supportAI was removed. A service an earlier version wrote with Spring AI
     * tools - the cache holds it so - loses them at the next run, and the
     * developer's own edit stays; the domain that still sets it is told.
     */
    @Test
    public void toolsAnEarlierVersionWroteLeaveAnEditedService() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "    supportAI: true");
        String first = run(project, 0);
        assertTrue(first.contains("[ElastiCORE] domain 'dgshop': supportAI was removed and is ignored"), first);
        Path service = java(project, "CustomerService.java");
        String written = read(service);
        assertFalse(written.contains("@Tool") || written.contains("springframework.ai"), written);

        // What an earlier version wrote: the same service with a tool.
        String tool = "    @Tool(name = \"findAllCustomer\", description = \"Retrieves all Customer records\")\n"
                + "    public java.util.List<CustomerDTO> findAll() {\n"
                + "        return super.findAll();\n"
                + "    }\n";
        String key = keyOf(project, service);
        GeneratedCache cache = GeneratedCache.load(project);
        String base = cache.get(key);
        assertNotNull(base, key);
        int close = base.lastIndexOf('}');
        String earlier = base.substring(0, close) + tool + base.substring(close);
        cache.put(key, earlier);
        cache.save();
        // ... which the developer then edited at the top of the class.
        int open = earlier.indexOf('\n', earlier.indexOf("class CustomerService"));
        String mine = earlier.substring(0, open + 1) + "    public int vipCount() { return 0; }\n"
                + earlier.substring(open + 1);
        Files.write(service, mine.getBytes(StandardCharsets.UTF_8));

        String log = run(project, 0);
        assertTrue(log.contains("CustomerService.java  MERGED(your edits kept)"), log);
        String merged = read(service);
        assertFalse(merged.contains("@Tool"), merged);
        assertTrue(merged.contains("public int vipCount()"), merged);
    }

    @Test
    public void aFactoryWithItsBodyWrittenFollowsTheSignatureOrSaysSo() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        String customer = CUSTOMER.replace("@expose(20)", "@expose(20) @factory(register)");
        File project = project(customer + ORDER, "jpa", "");
        run(project, 0);
        Path factory = java(project, "CustomerFactory.java");
        String withEmail = customer.replace("      name: string(50)! @search(like)\n",
                "      name: string(50)! @search(like)\n      email: string(80)!\n") + ORDER;

        // Never edited: the signature follows the root's required fields.
        model(project, withEmail);
        run(project, 0);
        assertTrue(read(factory).contains("register(String name, String email)"), read(factory));

        // The body written: a new required field changes the line above it, so the file is kept and said.
        model(project, customer + ORDER);
        run(project, 0);
        String written = read(factory);
        java.util.regex.Matcher stub = java.util.regex.Pattern
                .compile("(?s)throw new UnsupportedOperationException\\(.*?\"\\);").matcher(written);
        assertTrue(stub.find(), written);
        String mine = written.substring(0, stub.start()) + "return new Customer();" + written.substring(stub.end());
        Files.write(factory, mine.getBytes(StandardCharsets.UTF_8));
        model(project, withEmail);
        String log = run(project, 0);
        assertTrue(log.contains("CustomerFactory.java  KEPT(yours"), log);
        assertTrue(log.contains("CustomerFactory.java: the DSL changes this file of yours where you changed it too"), log);
        assertEquals(mine, read(factory));
        // A kept file has no marks to look for: the note says where in it the place is.
        java.util.regex.Matcher at = java.util.regex.Pattern.compile("1 place\\(s\\), at line\\(s\\) (\\d+)\\)")
                .matcher(log);
        assertTrue(at.find(), log);
        String line = mine.split("\n", -1)[Integer.parseInt(at.group(1)) - 1];
        assertTrue(line.contains("register(") || line.contains("return new Customer();"), line);
    }

    @Test
    public void aRuleAddedLaterReachesTheEditedClassOfASplitRoot() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        Path entity = java(project, "Customer.java");
        String written = read(entity);
        assertTrue(written.contains("// Initially generated by ElastiCORE;") && written.contains("extends CustomerBase"),
                written);
        int close = written.lastIndexOf('}');
        String mine = written.substring(0, close) + "    public boolean vip() { return false; }\n" + written.substring(close);
        Files.write(entity, mine.getBytes(StandardCharsets.UTF_8));

        System.setProperty("elasticore.publisher.rules.add", "com.acme.probe.AddedLaterRules");
        String log = run(project, 0);
        assertTrue(log.contains("Customer.java  MERGED(your edits kept)"), log);
        String merged = read(entity).replace("\r\n", "\n");
        assertTrue(merged.contains("@AggregateRoot\n") && merged.contains("import org.jmolecules.ddd.annotation.AggregateRoot;"),
                merged);
        assertTrue(merged.contains("public boolean vip()"), merged);
        assertFalse(log.contains("add them by hand"), log);
        assertTrue(read(java(project, "CustomerBase.java")).contains("@AggregateRoot"), log);
    }

    /** A Kotlin entity as an earlier version wrote it: open was the all-open plugin's to say, a reference's getter final. */
    private static String closed(String text) {
        return text.replace("\r\n", "\n")
                .replaceAll("(?m)^open class", "class")
                .replaceAll("(?m)^    open (var|fun) ", "    $1 ")
                .replaceAll(
                        "    var (customer|giver): Customer\\? = null\n        protected set",
                        "    final var $1: Customer? = null\n        private set");
    }

    /** The files of these entities as an earlier version wrote them; each file's text by the class in it. */
    private Map<String, String> earlier(File project, String... entities) throws Exception {
        File sources = new File(project, "src/main/kotlin");
        Map<String, String> out = new java.util.HashMap<>();
        for (String entity : entities) {
            for (String name : new String[] {entity, entity + "Base"}) {
                Path file = under(sources, name + ".kt");
                if (file == null) continue;
                String text = closed(read(file));
                assertFalse(text.contains("open "), text);
                out.put(name, text);
            }
        }
        asWritten(project, out);
        return out;
    }

    /** Puts these files into the project as the ones an earlier version wrote last. */
    private void asWritten(File project, Map<String, String> texts) throws Exception {
        GeneratedCache cache = GeneratedCache.load(project);
        cache.closed(java.util.Collections.<String>emptySet());
        for (Map.Entry<String, String> each : texts.entrySet()) {
            write(project, each.getKey(), each.getValue());
            Path file = under(new File(project, "src/main/kotlin"), each.getKey() + ".kt");
            cache.put(keyOf(project, file), each.getValue());
        }
        cache.save();
    }

    private static final String LEFT =
            "[elcore3] Kotlin entities with code of yours in them, or in a class they extend,"
                    + " are left as they were, without open: ";

    private static final String NOW = "[elcore3] Kotlin entities that are open and now hold code of yours: ";

    private void assertKotlin(File project, String name, String text) throws Exception {
        assertEquals(
                text,
                read(under(new File(project, "src/main/kotlin"), name + ".kt")).replace("\r\n", "\n"),
                name);
    }

    private void write(File project, String name, String text) throws Exception {
        Files.write(under(new File(project, "src/main/kotlin"), name + ".kt"), text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Of a project of an earlier version a class with code of the developer's stays as it was, base and references too,
     * whatever the code does and whoever opens classes in the build. One warning names them. They are opened by the
     * developer's word, written after that.
     */
    @ParameterizedTest
    @ValueSource(strings = {"none", "jakarta.persistence.Entity", ""})
    public void aKotlinEntityWithCodeOfTheDevelopersStaysAsItWas(String allOpen) throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        System.setProperty("elasticore.language", "kotlin");
        if (!allOpen.isEmpty()) System.setProperty("elasticore.kotlin.allOpen", allOpen);
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        File sources = new File(project, "src/main/kotlin");
        String open = read(under(sources, "PurchaseOrderBase.kt")).replace("\r\n", "\n");
        String customer = read(under(sources, "Customer.kt")).replace("\r\n", "\n");
        assertTrue(customer.contains("\nopen class Customer : CustomerBase() {"), customer);
        Map<String, String> before = earlier(project, "Customer", "PurchaseOrder");
        String half = before.get("PurchaseOrderBase");
        assertTrue(half.contains("    final var customer: Customer? = null\n        private set\n"), half);
        String mine = add(before.get("PurchaseOrder"), "    fun label() = \"<$orderNo>\"\n");
        write(project, "PurchaseOrder", mine);
        // In another layout there is still nothing of theirs in it.
        write(
                project,
                "Customer",
                before.get("Customer")
                        .replace("class Customer : CustomerBase() {", "class Customer :\n    CustomerBase() {"));
        for (int build = 0; build < 2; build++) {
            String log = run(project, 0);
            assertTrue(log.contains(LEFT + "PurchaseOrder. A reference to one is loaded at once"), log);
            assertTrue(
                    log.contains("elasticore-rule-guide.md says how to open one, and what to look for before."), log);
            assertFalse(log.contains("take the word off") || log.contains(NOW), log);
            assertKotlin(project, "PurchaseOrder", mine);
            assertKotlin(project, "PurchaseOrderBase", half);
            assertTrue(read(under(sources, "Customer.kt")).contains("open class Customer :"));
            assertEquals(build == 1, log.contains("0 written"), log);
        }

        // Asked for, by their word.
        String word = mine.replace("\nclass PurchaseOrder", "\nopen class PurchaseOrder");
        for (String text : new String[] {word, add(word, "    var note: String? = null\n")}) {
            write(project, "PurchaseOrder", text);
            String log = run(project, 0);
            assertFalse(log.contains(LEFT) || log.contains(NOW), log);
            assertKotlin(project, "PurchaseOrder", text);
            assertKotlin(project, "PurchaseOrderBase", open);
        }
        // And taken back.
        write(project, "PurchaseOrder", mine);
        assertTrue(run(project, 0).contains(LEFT + "PurchaseOrder. "));
        assertKotlin(project, "PurchaseOrder", mine);
        assertKotlin(project, "PurchaseOrderBase", half);

        // Its code gone, it is the build's to open.
        write(project, "PurchaseOrder", before.get("PurchaseOrder"));
        assertFalse(run(project, 0).contains(LEFT));
        assertKotlin(project, "PurchaseOrderBase", open);
        assertTrue(read(under(sources, "PurchaseOrder.kt"))
                .contains("\nopen class PurchaseOrder : PurchaseOrderBase() {"));
        // Written into a class that says open, code changes nothing of it: it is the word that counts. That is said.
        write(project, "PurchaseOrder", word);
        String said = run(project, 0);
        assertTrue(!said.contains(LEFT) && said.contains(NOW + "PurchaseOrder. "), said);
        assertKotlin(project, "PurchaseOrderBase", open);
        // With the merge base lost, the other half still says that the build has opened it.
        Files.delete(new File(project, ".elasticore/generated-base.zip").toPath());
        assertFalse(run(project, 0).contains(LEFT));
        assertKotlin(project, "PurchaseOrder", word);
        assertKotlin(project, "PurchaseOrderBase", open);
    }

    private static final String CARD = String.join(
            "\n",
            "entity:",
            "  Card:",
            "    meta: entity @root @repository",
            "    fields:",
            "      cardId: long @id @sequence",
            "      title: string(20)",
            "");

    /** Two domains that each have a Card, dgshop's and billing's. */
    private File cards(String more) throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        System.setProperty("elasticore.language", "kotlin");
        System.setProperty("elasticore.kotlin.allOpen", "none");
        File project = project(CARD, "jpa", "");
        billing(project, "jpa", "");
        Files.write(
                new File(project, "src/main/resources/blueprint/billing/model/model.yml").toPath(),
                (CARD + more).getBytes(StandardCharsets.UTF_8));
        run(project, 0);
        return project;
    }

    private static Path card(File project, String domain, String type) {
        return new File(project, "src/main/kotlin/io/acme/" + domain + "/entity/" + type + ".kt").toPath();
    }

    /** Two domains with an entity of one name, whichever holds the code: that one is left, and the other is opened. */
    @ParameterizedTest
    @ValueSource(strings = {"dgshop", "billing"})
    public void whichOfTwoEntitiesOfOneNameHoldsTheCode(String theirs) throws Exception {
        String other = theirs.equals("dgshop") ? "billing" : "dgshop";
        File project = cards("");
        GeneratedCache cache = GeneratedCache.load(project);
        for (String domain : new String[] {theirs, other}) {
            for (String type : new String[] {"Card", "CardBase"}) {
                Path file = card(project, domain, type);
                String text = closed(read(file));
                Files.write(file, text.getBytes(StandardCharsets.UTF_8));
                cache.put(keyOf(project, file), text);
            }
        }
        cache.closed(java.util.Collections.<String>emptySet());
        cache.save();
        String half = read(card(project, theirs, "CardBase"));
        String mine = add(read(card(project, theirs, "Card")), "    fun label() = \"<$title>\"\n");
        Files.write(card(project, theirs, "Card"), mine.getBytes(StandardCharsets.UTF_8));

        String full = "io.acme." + theirs + ".entity.Card";
        for (int build = 0; build < 2; build++) {
            String log = run(project, 0);
            assertTrue(log.contains(LEFT + full + ". A reference to one"), log);
            assertEquals(mine, read(card(project, theirs, "Card")).replace("\r\n", "\n"));
            assertEquals(half, read(card(project, theirs, "CardBase")).replace("\r\n", "\n"));
            String opened = read(card(project, other, "Card"));
            assertTrue(opened.contains("\nopen class Card "), opened);
            opened = read(card(project, other, "CardBase"));
            assertTrue(opened.contains("    open var title"), opened);
            assertEquals(build == 1, log.contains("0 written"), log);
        }
        assertEquals(
                java.util.Collections.singleton(full),
                GeneratedCache.load(project).closed());
    }

    /** One that another extends has no proxy; one of the same name elsewhere, which nothing extends, has. */
    @Test
    public void whichOfTwoEntitiesOfOneNameIsExtended() throws Exception {
        File project = cards("  Fine:\n    meta: entity @repository @extend(Card)\n    fields:\n      sum: long\n");
        String shop = read(card(project, "dgshop", "CardBase"));
        assertTrue(shop.contains("    open var title"), shop);
        String billing = read(card(project, "billing", "CardBase"));
        assertTrue(billing.contains("    var title"), billing);
    }

    /** What passed the validation with -Pstrict passes it with such a class: the note is printed, and is no warning. */
    @Test
    public void theNoteIsNotCountedByStrict() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        System.setProperty("elasticore.language", "kotlin");
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        Map<String, String> before = earlier(project, "Customer", "PurchaseOrder");
        write(project, "PurchaseOrder", add(before.get("PurchaseOrder"), "    fun label() = \"<$orderNo>\"\n"));
        run(project, 0);
        System.setProperty("elasticore.validate", "true");
        System.setProperty("elasticore.validate.strict", "true");
        String log = run(project, 0);
        assertTrue(log.contains("\n  " + LEFT + "PurchaseOrder. "), log);
        assertEquals(1, log.split(java.util.regex.Pattern.quote(LEFT), -1).length - 1, "once a build: " + log);
        assertFalse(log.contains("DSL validation warnings"), log);
        String report = read(new File(project, "build/elasticore/validate.md").toPath());
        assertTrue(report.contains("**Passed.**") && report.contains("DSL warnings: 0"), report);
        assertTrue(report.contains("- " + LEFT + "PurchaseOrder. "), report);
    }

    /** The developer's open of an earlier version, when it made no proxy, asks for none now: only one written after a build. */
    @Test
    public void anOpenOfBeforeIsNotTheAnswer() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        System.setProperty("elasticore.language", "kotlin");
        System.setProperty("elasticore.kotlin.allOpen", "none");
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        Map<String, String> before = earlier(project, "Customer", "PurchaseOrder");
        String mine = add(before.get("PurchaseOrder"), "    fun label() = \"<$orderNo>\"\n");
        String word = mine.replace("\nclass PurchaseOrder", "\nopen class PurchaseOrder");
        String already = "PurchaseOrder says open from before the build did: to have that count, take the word off,"
                + " build once and write it again.";
        write(project, "PurchaseOrder", word);
        for (int build = 0; build < 2; build++) {
            String log = run(project, 0);
            assertTrue(log.contains(LEFT + "PurchaseOrder. ") && log.contains(already), log);
            assertKotlin(project, "PurchaseOrder", word);
            assertKotlin(project, "PurchaseOrderBase", before.get("PurchaseOrderBase"));
        }
        // Without the merge base the build cannot tell either.
        Files.delete(new File(project, ".elasticore/generated-base.zip").toPath());
        assertTrue(run(project, 0).contains(already));
        assertKotlin(project, "PurchaseOrderBase", before.get("PurchaseOrderBase"));

        write(project, "PurchaseOrder", mine);
        assertFalse(run(project, 0).contains(already));
        write(project, "PurchaseOrder", word);
        assertFalse(run(project, 0).contains(LEFT));
        String half = read(under(new File(project, "src/main/kotlin"), "PurchaseOrderBase.kt"));
        assertTrue(half.contains("    open var orderNo"), half);
    }

    /**
     * Where the all-open plugin opens a class whole and nothing generated in it is final, Hibernate made its proxy
     * before and makes it now: there is nothing to write, and it is not named.
     */
    @ParameterizedTest
    @ValueSource(strings = {"layered", "ddd"})
    public void aClassThatThePluginOpensWholeIsNotNamed(String architecture) throws Exception {
        System.setProperty("elasticore.architecture", architecture);
        System.setProperty("elasticore.language", "kotlin");
        System.setProperty("elasticore.kotlin.allOpen", "none");
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        Map<String, String> before = earlier(project, "Customer", "PurchaseOrder");
        String half = "ddd".equals(architecture) ? "Base" : "";
        for (String name : new String[] {"Customer", "PurchaseOrder"}) {
            write(project, name, add(before.get(name), CODE));
        }
        assertTrue(run(project, 0).contains(LEFT + "Customer, PurchaseOrder. "));
        System.setProperty("elasticore.kotlin.allOpen", "jakarta.persistence.Entity");
        assertEquals(!half.isEmpty(), run(project, 0).contains(LEFT + "Customer, PurchaseOrder. "));
        System.setProperty(
                "elasticore.kotlin.allOpen", "jakarta.persistence.Entity,jakarta.persistence.MappedSuperclass");
        String log = run(project, 0);
        // The reference of the split one is final.
        assertEquals(!half.isEmpty(), log.contains(LEFT + "PurchaseOrder. "), log);
        assertEquals(!half.isEmpty(), log.contains(LEFT), log);
        for (String name : new String[] {"Customer", "PurchaseOrder"}) {
            assertKotlin(project, name, add(before.get(name), CODE));
            if (!half.isEmpty()) assertKotlin(project, name + half, before.get(name + half));
        }
        if (!half.isEmpty()) return;
        // Nor is one below a class of the developer's that is called as a generated half would be.
        String theirs = before.get("Customer").replace("class Customer :", "class Customer : CustomerBase(),")
                + "\nopen class CustomerBase\n";
        assertTrue(theirs.contains("CustomerBase(),"), theirs);
        write(project, "Customer", theirs);
        assertFalse(run(project, 0).contains(LEFT));
        assertKotlin(project, "Customer", theirs);
        System.setProperty("elasticore.kotlin.allOpen", "none");
        assertTrue(run(project, 0).contains(LEFT + "Customer, PurchaseOrder. "));
        assertKotlin(project, "Customer", theirs);
    }

    /** A class that the model names in full above an entity is the developer's: what it extends has code of theirs. */
    @ParameterizedTest
    @ValueSource(strings = {"layered", "ddd"})
    public void whatExtendsAClassOfTheDevelopersIsLeft(String architecture) throws Exception {
        System.setProperty("elasticore.architecture", architecture);
        System.setProperty("elasticore.language", "kotlin");
        System.setProperty("elasticore.kotlin.allOpen", "none");
        String card = CUSTOMER.replace("@expose(20)", "@expose(20) @extend(com.acme.kit.Kept)");
        assertTrue(card.contains("@extend(com.acme.kit.Kept)"), card);
        File project = project(card + ORDER, "jpa", "");
        String half = "ddd".equals(architecture) ? "Base" : "";
        for (int build = 0; build < 2; build++) {
            String log = run(project, 0);
            assertTrue(log.contains(LEFT + "Customer. "), log);
            String written = read(under(new File(project, "src/main/kotlin"), "Customer" + half + ".kt"));
            assertTrue(written.contains("Kept()") && !written.contains("open "), written);
        }
        Path file = under(new File(project, "src/main/kotlin"), "Customer.kt");
        write(
                project,
                "Customer",
                read(file).replace("\r\n", "\n").replace("\nclass Customer", "\nopen class Customer"));
        assertFalse(run(project, 0).contains(LEFT));
        String opened = read(under(new File(project, "src/main/kotlin"), "Customer" + half + ".kt"));
        assertTrue(opened.contains("    open var "), opened);
    }

    /** Without the merge there is no telling whose the word is: a class with code of the developer's stays as it was. */
    @Test
    public void withoutTheMergeTheWordIsNotRead() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        System.setProperty("elasticore.language", "kotlin");
        System.setProperty("elasticore.kotlin.allOpen", "none");
        System.setProperty("elasticore.merge", "false");
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        File sources = new File(project, "src/main/kotlin");
        Map<String, String> before = new java.util.HashMap<>();
        for (String name : new String[] {"Customer", "CustomerBase", "PurchaseOrder", "PurchaseOrderBase"}) {
            String text = read(under(sources, name + ".kt")).replace("\r\n", "\n");
            boolean stamped = text.startsWith("//ecd:");
            text = closed(stamped ? text.substring(text.indexOf('\n') + 1) : text);
            before.put(name, stamped ? HashUtils.makeEcdCode(text) + text : text);
            write(project, name, before.get(name));
        }
        String mine = add(before.get("PurchaseOrder"), "    fun label() = \"<$orderNo>\"\n");
        for (String text : new String[] {mine, mine.replace("\nclass PurchaseOrder", "\nopen class PurchaseOrder")}) {
            write(project, "PurchaseOrder", text);
            String log = run(project, 0);
            assertTrue(log.contains(LEFT + "PurchaseOrder. "), log);
            assertFalse(log.contains("take the word off"), "the build would not read it: " + log);
            assertKotlin(project, "PurchaseOrder", text);
            assertKotlin(project, "PurchaseOrderBase", before.get("PurchaseOrderBase"));
            assertTrue(read(under(sources, "CustomerBase.kt")).contains("    open var "));
        }
    }

    private static final String FAMILY = String.join(
            "\n",
            "entity:",
            "  Audited:",
            "    meta: entity @abstract",
            "    fields:",
            "      keeper: Pay @ManyToOne",
            "      memo: string(20)",
            "  Pay:",
            "    meta: entity @root @expose(20) @jpa:Inheritance(strategy = InheritanceType.JOINED)",
            "    fields:",
            "      payId: long @id @sequence",
            "  CardPay:",
            "    meta: entity @extend(Pay)",
            "    fields:",
            "      approval: string(20)",
            "  Card:",
            "    meta: entity @root @expose(20) @extend(Audited)",
            "    fields:",
            "      cardId: long @id @sequence",
            "      name: string(20)",
            "  Tag:",
            "    meta: entity @root @expose(20) @extend(Audited)",
            "    fields:",
            "      tagId: long @id @sequence",
            "      word: string(20)",
            "");

    private static final String CODE = "    private var hits = 0\n    fun hit() = ++hits\n";

    /**
     * What the developer's class extends keeps the proxy from it where the build opens the class: the abstract entity
     * above it stays as it was then. Without the all-open plugin the class itself is final.
     */
    @ParameterizedTest
    @ValueSource(strings = {"layered", "ddd"})
    public void anAbstractEntityFollowsThoseBelowIt(String architecture) throws Exception {
        System.setProperty("elasticore.architecture", architecture);
        System.setProperty("elasticore.language", "kotlin");
        File project = project(FAMILY, "jpa", "");
        run(project, 0);
        File sources = new File(project, "src/main/kotlin");
        String half = "ddd".equals(architecture) ? "Base" : "";
        String open = read(under(sources, "Audited.kt")).replace("\r\n", "\n");
        assertTrue(open.contains("    open var memo: String? = null\n"), open);
        String tag = read(under(sources, "Tag" + half + ".kt")).replace("\r\n", "\n");
        String card = read(under(sources, "Card.kt")).replace("\r\n", "\n");
        assertTrue(card.contains("\nopen class Card "), card);
        String cardHalf = read(under(sources, "Card" + half + ".kt")).replace("\r\n", "\n");
        Map<String, String> before = earlier(project, "Audited", "Card", "Tag");
        for (String allOpen : new String[] {"none", "jakarta.persistence.Entity", null}) {
            asWritten(project, before);
            if (allOpen == null) System.clearProperty("elasticore.kotlin.allOpen");
            else System.setProperty("elasticore.kotlin.allOpen", allOpen);
            write(project, "Card", add(before.get("Card"), CODE));
            String log = run(project, 0);
            assertTrue(log.contains(LEFT + "Card. "), log);
            assertKotlin(project, "Card", add(before.get("Card"), CODE));
            assertKotlin(
                    project, "Card" + half, half.isEmpty() ? add(before.get("Card"), CODE) : before.get("CardBase"));
            assertKotlin(project, "Tag" + half, tag);
            assertKotlin(project, "Audited", "none".equals(allOpen) ? open : before.get("Audited"));

            // The word of one opens it as well.
            write(project, "Card", add(before.get("Card"), CODE).replace("\nclass Card", "\nopen class Card"));
            assertFalse(run(project, 0).contains(LEFT));
            assertKotlin(project, "Audited", open);

            // Code in the abstract entity is in all of them.
            asWritten(project, before);
            write(project, "Audited", add(before.get("Audited"), CODE));
            log = run(project, 0);
            assertTrue(log.contains(LEFT + "Card, Tag. "), log);
            for (String name : new String[] {"Card", "Tag", "Card" + half, "Tag" + half}) {
                assertKotlin(project, name, before.get(name));
            }
            assertKotlin(project, "Audited", add(before.get("Audited"), CODE));
            write(project, "Card", before.get("Card").replace("\nclass Card", "\nopen class Card"));
            assertTrue(run(project, 0).contains(LEFT + "Tag. "));
            assertTrue(cardHalf.contains("    open var name"), cardHalf);
            assertKotlin(project, "Card" + half, cardHalf);
            assertKotlin(project, "Audited", add("none".equals(allOpen) ? open : before.get("Audited"), CODE));
            write(project, "Audited", before.get("Audited"));
            write(project, "Card", before.get("Card"));
            assertFalse(run(project, 0).contains(LEFT));
        }
    }

    /**
     * An entity that others extend, in the model or by hand, is open for them and its properties are as they were: of a
     * proxy "is CardPay" is false. It is nothing the developer can open, so it is not named.
     */
    @ParameterizedTest
    @ValueSource(strings = {"layered", "ddd"})
    public void whatOthersExtendHasNoProxy(String architecture) throws Exception {
        System.setProperty("elasticore.architecture", architecture);
        System.setProperty("elasticore.language", "kotlin");
        System.setProperty("elasticore.kotlin.allOpen", "jakarta.persistence.Entity");
        File project = project(FAMILY, "jpa", "");
        run(project, 0);
        File sources = new File(project, "src/main/kotlin");
        String half = "ddd".equals(architecture) ? "Base" : "";
        String pay = read(under(sources, "Pay.kt")).replace("\r\n", "\n");
        assertTrue(pay.contains("\nopen class Pay "), pay);
        assertTrue(read(under(sources, "Pay" + half + ".kt")).contains("\n    var payId: Long? = null"));

        // With code of theirs in it, which the class below inherits.
        Map<String, String> before = earlier(project, "Pay", "CardPay");
        write(project, "Pay", add(before.get("Pay"), CODE));
        String log = run(project, 0);
        assertFalse(log.contains(LEFT), log);
        assertKotlin(project, "Pay", add(before.get("Pay"), CODE));
        assertKotlin(project, "CardPay" + half, before.get("CardPay" + half));
        // Where the build does not open it, it has to say so to be extended.
        System.setProperty("elasticore.kotlin.allOpen", "none");
        run(project, 0);
        String written = read(under(sources, "Pay.kt")).replace("\r\n", "\n");
        assertTrue(written.contains("\nopen class Pay "), written);
        assertTrue(read(under(sources, "Pay" + half + ".kt")).contains("\n    var payId: Long? = null"));

        // By a class of the developer's, in Kotlin and in Java.
        Path tag = under(sources, "Tag.kt");
        String pkg = declaredPackage(read(tag));
        assertTrue(read(under(sources, "Tag" + half + ".kt")).contains("    open var word"));
        String[] below = {
            "Gold.kt|package a.b\n\nimport " + pkg + ".Tag\n\nclass Gold(\n    val since: Int = 0,\n) :\n    Tag()\n",
            "Gold.java|package a.b;\n\nimport " + pkg + ".*;\n\npublic class Gold\n        extends Tag {}\n",
        };
        for (String each : below) {
            int bar = each.indexOf('|');
            Path file = tag.resolveSibling(each.substring(0, bar));
            Files.write(file, each.substring(bar + 1).getBytes(StandardCharsets.UTF_8));
            log = run(project, 0);
            assertFalse(log.contains(LEFT), log);
            assertTrue(read(tag).replace("\r\n", "\n").contains("\nopen class Tag "), read(tag));
            assertTrue(read(under(sources, "Tag" + half + ".kt")).contains("    var word"), each);
            Files.delete(file);
            run(project, 0);
            assertTrue(read(under(sources, "Tag" + half + ".kt")).contains("    open var word"), each);
        }
    }

    private static String declaredPackage(String text) {
        return RulesGenRunner.declaredPackage(text);
    }

    private static String add(String text, String member) {
        String t = text.replace("\r\n", "\n");
        int close = t.lastIndexOf('}');
        return t.substring(0, close) + member + t.substring(close);
    }

    @Test
    public void aStampedJavaSourceIsTakenOverWhenItsBaseIsConfirmed() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "");
        System.setProperty("elasticore.merge", "false");
        run(project, 0);
        Path dto = java(project, "PurchaseOrderDTO.java");
        Path srch = java(project, "PurchaseOrderSrchDTO.java");
        String stamped = read(dto);
        assertTrue(stamped.startsWith("//ecd:"), stamped);
        String edited = stamped.substring(0, stamped.lastIndexOf('}')) + "    // mine\n}\n";
        Files.write(dto, edited.getBytes(StandardCharsets.UTF_8));
        // The other is edited and then the model changes before merging is on: its base is not this run's.
        Files.write(srch, (read(srch).substring(0, read(srch).lastIndexOf('}')) + "    // mine too\n}\n")
                .getBytes(StandardCharsets.UTF_8));

        System.setProperty("elasticore.merge", "true");
        String log = run(project, 0);
        // The model as it was: what this run generates is what the stamp's hash names - the base.
        assertTrue(log.contains("PurchaseOrderDTO.java  UNCHANGED(your edits kept)"), log);
        assertFalse(read(dto).contains("//ecd:"), read(dto));
        assertTrue(read(dto).contains("// mine"), read(dto));
        model(project, CUSTOMER + ORDER + "      madeOn: date\n");
        log = run(project, 0);
        assertTrue(log.contains("PurchaseOrderDTO.java  MERGED(your edits kept)"), log);
        assertTrue(read(dto).contains("madeOn") && read(dto).contains("// mine"), read(dto));

        // A base no run can produce again: left to the stamp's rules, as before.
        File other = project(CUSTOMER + ORDER, "jpa", "");
        System.setProperty("elasticore.merge", "false");
        run(other, 0);
        Path otherDto = java(other, "PurchaseOrderDTO.java");
        String otherText = read(otherDto);
        String mineStamped = otherText.substring(0, otherText.lastIndexOf('}')) + "    // mine\n}\n";
        Files.write(otherDto, mineStamped.getBytes(StandardCharsets.UTF_8));
        model(other, CUSTOMER + ORDER + "      madeOn: date\n");
        System.setProperty("elasticore.merge", "true");
        log = run(other, 0);
        assertTrue(log.contains("PurchaseOrderDTO.java  SKIP(user-modified"), log);
        assertEquals(mineStamped, read(otherDto));
        // And the summary says where it stands.
        assertTrue(log.contains("/ 1 still stamped (edited, base not confirmed) ==="), log);
        assertTrue(log.contains("still stamped: src/main/java/io/acme/dgshop/application/dto/PurchaseOrderDTO.java"), log);
    }

    @Test
    public void aTwoXProjectMovingToThreeZeroMergesItsEditsIntoTheNewCode() throws Exception {
        movesWithItsEdits(true);
    }

    /** output = 'v2' of a 3.x release writes the same code, stamped by its own version. */
    @Test
    public void soDoesAProjectWhoseTwoXCodeAThreeXReleaseWrote() throws Exception {
        movesWithItsEdits(false);
    }

    private void movesWithItsEdits(boolean stampedByTwoX) throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "");
        System.setProperty("elasticore.rules.v2", "true");
        System.setProperty("elasticore.merge", "false");
        run(project, 0);
        // As 2.x stamped them.
        try (Stream<Path> all = Files.walk(new File(project, "src/main/java").toPath())) {
            for (Path p : (Iterable<Path>) all::iterator) {
                if (!stampedByTwoX || !p.toString().endsWith(".java")) continue;
                String s = read(p);
                if (s.startsWith("//ecd:")) Files.write(p, twoXStamp(s).getBytes(StandardCharsets.UTF_8));
            }
        }
        Path dto = java(project, "PurchaseOrderDTO.java");
        String twoX = read(dto);
        Files.write(dto, (twoX.substring(0, twoX.lastIndexOf('}')) + "    // kept through the upgrade\n}\n")
                .getBytes(StandardCharsets.UTF_8));

        System.clearProperty("elasticore.rules.v2");
        System.setProperty("elasticore.rules.v3", "true");
        System.clearProperty("elasticore.merge");
        unsaid = true;
        // Over one domain, the other domains' edited files would never find their bases.
        System.setProperty("elasticore.domain", "dgshop");
        String refused = runCapturingErr(project, 1);
        assertTrue(refused.contains("run it without -Pdomain once"), refused);
        assertTrue(read(dto).startsWith("//ecd:"), "nothing was written");
        assertFalse(new File(project, ".elasticore/generated-base.zip").exists());
        System.clearProperty("elasticore.domain");

        String log = run(project, 0);
        assertTrue(log.contains("[elcore3] upgrade   : the code 2.x generates"), log);
        String moved = read(dto);
        assertFalse(moved.contains("//ecd:"), moved);
        assertTrue(moved.contains("// kept through the upgrade"), moved);
        assertTrue(log.contains("PurchaseOrderDTO.java  MERGED(your edits kept)")
                || log.contains("PurchaseOrderDTO.java  UNCHANGED(your edits kept)"), log);
        assertTrue(new File(project, ".elasticore/generated-base.zip").isFile());

        // The upgrade run generated what a run without it does: the next one changes nothing.
        byte[] cache = Files.readAllBytes(new File(project, ".elasticore/generated-base.zip").toPath());
        String again = run(project, 0);
        assertFalse(again.contains("[elcore3] upgrade"), again);
        assertFalse(java.util.regex.Pattern.compile("\\.java  (WROTE|MERGED)").matcher(again).find(), again);
        assertArrayEquals(cache, Files.readAllBytes(new File(project, ".elasticore/generated-base.zip").toPath()));
    }

    /** The file with its hash line's version - this generator's major.minor - as 2.2 stamps it. */
    private static String twoXStamp(String s) {
        return s.replaceFirst(java.util.regex.Pattern.quote("_V" + io.elasticore.base.Version.MAJOR), "_V2.2");
    }

    /**
     * A project with the 2.x code, stamped as 2.x stamps it, whose PurchaseOrderDTO carries the
     * given custom blocks: {@code header} under the package line, {@code body} after the first field.
     */
    private Path twoXDtoWithBlocks(File project, String header, String body) throws Exception {
        System.setProperty("elasticore.rules.v2", "true");
        System.setProperty("elasticore.merge", "false");
        run(project, 0);
        try (Stream<Path> all = Files.walk(new File(project, "src/main/java").toPath())) {
            for (Path p : (Iterable<Path>) all::iterator) {
                if (!p.toString().endsWith(".java")) continue;
                String s = read(p);
                if (s.startsWith("//ecd:")) Files.write(p, twoXStamp(s).getBytes(StandardCharsets.UTF_8));
            }
        }
        Path dto = java(project, "PurchaseOrderDTO.java");
        String[] lines = read(dto).split("\n", -1);
        StringBuilder withBlocks = new StringBuilder();
        boolean placed = false;
        for (int i = 0; i < lines.length; i++) {
            withBlocks.append(lines[i]);
            if (i < lines.length - 1) withBlocks.append('\n');
            if (i == 2) withBlocks.append(header);
            if (!placed && lines[i].trim().startsWith("private ")) {
                // after the first field, as a developer would put it
                withBlocks.append(body);
                placed = true;
            }
        }
        assertTrue(placed);
        Files.write(dto, withBlocks.toString().getBytes(StandardCharsets.UTF_8));
        String status = "";
        try (java.io.Reader r = Files.newBufferedReader(dto, StandardCharsets.UTF_8)) {
            status = String.valueOf(
                    io.elasticore.base.util.HashUtils.checkContentModified(r).getStatus());
        }
        assertEquals(
                String.valueOf(io.elasticore.base.util.HashUtils.NO_MODIFIED),
                status,
                "the blocks are out of the hash");
        System.clearProperty("elasticore.rules.v2");
        System.setProperty("elasticore.rules.v3", "true");
        System.clearProperty("elasticore.merge");
        unsaid = true;
        return dto;
    }

    @Test
    public void blocksThatWouldNotComeBackWholeAreMergedAsEdits() {
        String code = "    // !---------- mine\n    public String mine() { return \"mine\"; }\n    // ------------!\n";
        String imports = "// !---------- a\nimport java.util.UUID;\n// ------------!\n";
        assertTrue(RulesGenRunner.blocksPutBackWhole("package a;\n" + imports + "class A {\n" + code + "}\n"));
        assertTrue(RulesGenRunner.blocksPutBackWhole("package a;\nclass A {\n" + code + code + "}\n"));
        // Two blocks of imports: HashUtils keeps the last one only.
        assertFalse(RulesGenRunner.blocksPutBackWhole(
                "package a;\n" + imports + imports.replace("UUID", "Locale") + "class A {\n}\n"));
        // Code above a block of imports: HashUtils takes it into the import area.
        assertFalse(RulesGenRunner.blocksPutBackWhole("package a;\nclass A {\n" + code + "}\n" + imports));
        // A block whose closing line is one dash short: for HashUtils it runs to the end, closing brace and all.
        assertFalse(RulesGenRunner.blocksPutBackWhole(
                "package a;\nclass A {\n    // !---------- mine\n    void mine() {}\n    // -----------!\n}\n"));
    }

    @Test
    public void twoBlocksOfImportsOfATwoXFileAreBothKeptOnTheMoveTo30() throws Exception {
        // HashUtils keeps only the second of two blocks of imports: put back from it, the first would
        // be gone without a word. Such a file merges its blocks as edits, where they stand - as before
        // the blocks were put back - so it may conflict, and loses nothing.
        File project = project(CUSTOMER + ORDER, "jpa", "");
        Path dto = twoXDtoWithBlocks(
                project,
                "// !---------- a\nimport java.util.UUID;\n// ------------!\n"
                        + "// !---------- b\nimport java.util.Locale;\n// ------------!\n",
                "    // !---------- mine\n    public String mine() { return \"mine\"; }\n    // ------------!\n");
        String log = run(project, -1);
        String moved = read(dto);
        assertFalse(moved.contains("//ecd:"), moved);
        assertFalse(log.contains("PurchaseOrderDTO.java  WROTE"), "written over without a word:\n" + log);
        assertTrue(
                moved.contains("import java.util.UUID;")
                        && moved.contains("import java.util.Locale;")
                        && moved.contains("public String mine()"),
                log + moved);
    }

    @Test
    public void theCustomBlocksOfATwoXFileComeIntoTheThreeZeroCodeWithoutAConflict() throws Exception {
        // 2.x leaves a custom block out of the hash: a file with one where its developer put it - here
        // in the middle of the class - is still what 2.x generated. The move to 3.0 changes the lines
        // around it. The blocks are not merged as edits but put back where 2.x puts them on a rewrite:
        // a block of imports under the package line, any other before the closing brace.
        File project = project(CUSTOMER + ORDER, "jpa", "");
        Path dto = twoXDtoWithBlocks(
                project,
                "// !---------- imports\nimport java.util.UUID;\n// ------------!\n",
                "    // !---------- mine\n    public String mine() { return \"mine\"; }\n    // ------------!\n");
        String log = run(project, 0);
        String moved = read(dto);
        assertFalse(log.contains("PurchaseOrderDTO.java  CONFLICT"), log + moved);
        assertFalse(moved.contains("<<<<<<<"), moved);
        assertFalse(moved.contains("//ecd:"), moved);
        assertTrue(moved.contains("public String mine()") && moved.contains("import java.util.UUID;"), moved);
        assertTrue(moved.indexOf("import java.util.UUID;") < moved.indexOf("class PurchaseOrderDTO"), moved);

        // From now on the blocks are the developer's lines like any other: a model change merges around them.
        model(project, CUSTOMER + ORDER + "      madeOn: date\n");
        log = run(project, 0);
        String next = read(dto);
        assertFalse(log.contains("PurchaseOrderDTO.java  CONFLICT"), log + next);
        assertTrue(
                next.contains("madeOn")
                        && next.contains("public String mine()")
                        && next.contains("import java.util.UUID;"),
                log + next);
    }

    @Test
    public void everyKindOfGeneratedTextIsMerged() throws Exception {
        // The project DDL and the messages, edited, then the model changed.
        System.setProperty("elasticore.ddl.databases", "h2,postgresql");
        File project = project(CUSTOMER + ORDER, "mybatis", "");
        run(project, 0);
        Path ddl = new File(project, "src/main/resources/db/schema-postgresql.sql").toPath();
        Path messages = resource(project, "dgshop-messages.properties");
        assertNotNull(messages);
        assertFalse(read(ddl).contains("//ecd:"), read(ddl));
        assertFalse(read(messages).contains("//ecd:"), read(messages));
        Files.write(ddl, ("-- reviewed\n" + read(ddl)).getBytes(StandardCharsets.UTF_8));
        Files.write(messages, (read(messages) + "custom.greeting=hello\n").getBytes(StandardCharsets.UTF_8));

        model(project, CUSTOMER + ORDER + "      memo: string(200)\n");
        String log = run(project, 0);
        assertTrue(read(ddl).contains("-- reviewed") && read(ddl).contains("memo"), read(ddl));
        assertTrue(read(messages).contains("custom.greeting=hello"), read(messages));
        assertTrue(log.contains("schema-postgresql.sql  MERGED(your edits kept)"), log);
    }

    @Test
    public void editsOfAFileThatWasAlwaysOverwrittenSurviveALostCache() throws Exception {
        File project = project(CUSTOMER + ORDER);
        run(project, 0);
        Path messages = resource(project, "dgshop-messages.properties");
        assertNotNull(messages);
        String edited = read(messages) + "custom.greeting=hello\n";
        Files.write(messages, edited.getBytes(StandardCharsets.UTF_8));

        // The cache deleted - or replaced by the other side of a git conflict - with its folder left.
        Files.delete(new File(project, ".elasticore/generated-base.zip").toPath());
        String log = run(project, 0);
        assertEquals(edited, read(messages), log);
        assertTrue(log.contains("dgshop-messages.properties: not in .elasticore/generated-base.zip"), log);

        // The folder gone as well: the project's first merging run, which writes it as it always did.
        delete(new File(project, ".elasticore").toPath());
        run(project, 0);
        assertFalse(read(messages).contains("custom.greeting"), read(messages));
    }

    @Test
    public void aRunOverOneDomainRemovesNothing() throws Exception {
        File project = project(CUSTOMER + ORDER + coupon("Coupon"));
        run(project, 0);
        Path coupon = resource(project, "CouponRepository.xml");
        model(project, CUSTOMER + ORDER);
        System.setProperty("elasticore.domain", "dgshop");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.domain");
        }
        assertTrue(Files.exists(coupon), "a run over one domain cannot tell another's file from a stale one");
        run(project, 0);
        assertFalse(Files.exists(coupon));
    }

    @Test
    public void aCacheCutShortOrNamingPathsOutsideIsRefused() throws Exception {
        java.util.TreeMap<String, String> entries = new java.util.TreeMap<String, String>();
        entries.put("src/main/resources/a.xml", "<a/>\n");
        entries.put("src/main/resources/b.xml", "<b/>\n");
        byte[] whole = GeneratedCache.zip(entries);
        assertEquals(entries, GeneratedCache.read(whole));
        assertRefused(java.util.Arrays.copyOf(whole, whole.length - 30));
        assertRefused(java.util.Arrays.copyOf(whole, 40));
        for (String outside : new String[]{"../evil.xml", "src/../../evil.xml", "/etc/evil", "C:/evil.xml"}) {
            java.util.TreeMap<String, String> bad = new java.util.TreeMap<String, String>();
            bad.put(outside, "x");
            assertRefused(GeneratedCache.zip(bad));
        }
    }

    private static void assertRefused(byte[] cache) {
        try {
            GeneratedCache.read(cache);
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("read a cache it should have refused");
    }

    @Test
    public void aConflictInTheDdlAloneFailsTheBuild() throws Exception {
        // A project that keeps 2.x's code and merges its DDL: the code comes from
        // a run that writes no DDL and merges nothing (in a build, the 2.x
        // generator), the DDL from elcoreDdl alone, after it.
        System.setProperty("elasticore.rules.v2", "true");
        File project = project(CUSTOMER + ORDER, "jpa", "");
        System.setProperty("elasticore.merge", "false");
        run(project, 0);
        System.setProperty("elasticore.merge", "true");
        System.setProperty("elasticore.ddl.databases", "h2");
        System.setProperty("elasticore.ddl.only", "true");
        try {
            run(project, 0);
            Path ddl = new File(project, "src/main/resources/db/schema-h2.sql").toPath();
            String generated = read(ddl);
            assertFalse(generated.contains("//ecd:"), generated);
            String line = null;
            for (String l : generated.split("\r?\n")) if (l.contains("order_no")) line = l;
            assertNotNull(line, generated);
            Files.write(ddl, generated.replace(line, line + " -- the business key").getBytes(StandardCharsets.UTF_8));

            System.clearProperty("elasticore.ddl.only");
            System.clearProperty("elasticore.ddl.databases");
            model(project, CUSTOMER + ORDER.replace("orderNo:", "orderCode:"));
            System.setProperty("elasticore.merge", "false");
            run(project, 0);
            System.setProperty("elasticore.merge", "true");
            System.setProperty("elasticore.ddl.databases", "h2");
            System.setProperty("elasticore.ddl.only", "true");
            String log = run(project, 1);
            assertTrue(log.contains("schema-h2.sql: 1 place(s)"), log);
            assertTrue(read(ddl).contains("<<<<<<< yours"), read(ddl));
        } finally {
            System.clearProperty("elasticore.ddl.only");
        }
    }

    /**
     * elcoreDdl reads the tables off the generated entity sources. Run before them, it wrote tables
     * with no column and said WROTE (#107); now it stops, naming what it could not read.
     */
    @Test
    public void theDdlAloneBeforeTheCodeIsRefused() throws Exception {
        System.setProperty("elasticore.architecture", "hexagonal");
        File project = project(CUSTOMER + ORDER, "jpa", "");
        System.setProperty("elasticore.ddl.databases", "h2");
        System.setProperty("elasticore.ddl.only", "true");
        String log = run(project, 1);
        assertTrue(
                log.contains("[elcore3] ddl: the tables are read off the generated entity sources, and no source for"
                        + " dgshop.Customer, dgshop.PurchaseOrder - run elcore3 first; nothing was written for the"
                        + " project"),
                log);
        assertNull(resource(project, "schema-h2.sql"), log);

        // The class written once is there, its generated base is not: a table with no column.
        System.clearProperty("elasticore.ddl.only");
        run(project, 0);
        Path schema = resource(project, "schema-h2.sql");
        assertNotNull(schema);
        String full = read(schema);
        Files.delete(schema);
        Files.delete(java(project, "PurchaseOrderBase.java"));
        assertNotNull(java(project, "PurchaseOrder.java"));
        System.setProperty("elasticore.ddl.only", "true");
        log = run(project, 1);
        assertTrue(
                log.contains("[elcore3] ddl: the tables are read off the generated entity sources, and no column read"
                        + " for purchase_order (io.acme.dgshop.entity.PurchaseOrder) - run elcore3 first; nothing was"
                        + " written for the project"),
                log);
        assertNull(resource(project, "schema-h2.sql"), log);

        // Generated again, the DDL alone writes what elcore3 wrote.
        System.clearProperty("elasticore.ddl.only");
        run(project, 0);
        Files.delete(resource(project, "schema-h2.sql"));
        System.setProperty("elasticore.ddl.only", "true");
        run(project, 0);
        assertEquals(full, read(resource(project, "schema-h2.sql")));
    }

    @Test
    public void theOrmXmlIsMerged() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "    mapping: xml");
        run(project, 0);
        Path orm = new File(project, "src/main/resources/META-INF/orm.xml").toPath();
        String generated = read(orm);
        assertTrue(generated.contains("Generated by ElastiCORE (mapping: xml)"), generated);
        Files.write(orm, generated.replace("</entity-mappings>", "    <!-- mine -->\n</entity-mappings>")
                .getBytes(StandardCharsets.UTF_8));

        model(project, CUSTOMER + ORDER + "      memo: string(200)\n");
        String log = run(project, 0);
        String merged = read(orm);
        assertTrue(merged.contains("<!-- mine -->") && merged.contains("memo"), log + merged);
    }

    @Test
    public void aRunOverOneDomainKeepsTheOtherDomainsMappingsInTheOrmXml() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "    mapping: xml");
        billing(project, "jpa", "    mapping: xml");
        run(project, 0);
        Path orm = new File(project, "src/main/resources/META-INF/orm.xml").toPath();
        String whole = read(orm);
        assertTrue(whole.contains("io.acme.billing.entity.Invoice") && whole.contains("io.acme.dgshop.entity.Customer"), whole);

        model(project, CUSTOMER + ORDER + "      memo: string(200)\n");
        System.setProperty("elasticore.domain", "dgshop");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.domain");
        }
        String one = read(orm);
        assertTrue(one.contains("io.acme.billing.entity.Invoice"), "the other domain's mapping went: " + one);
        assertTrue(one.contains("name=\"memo\""), one);

        // A whole run writes what the run over one domain left.
        String log = run(project, 0);
        assertEquals(one, read(orm), log);
        assertTrue(log.contains("orm.xml  UNCHANGED"), log);
    }

    @Test
    public void aRunOverOneDomainKeepsTheOtherDomainsMappingsBesideTheDevelopersOwnOrmXml() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "    mapping: xml");
        billing(project, "jpa", "    mapping: xml");
        Path own = new File(project, "src/main/resources/META-INF/orm.xml").toPath();
        Files.createDirectories(own.getParent());
        String mine = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<entity-mappings/>\n";
        Files.write(own, mine.getBytes(StandardCharsets.UTF_8));
        run(project, 0);
        Path beside = new File(project, "src/main/resources/META-INF/elasticore-orm.xml").toPath();
        assertTrue(read(beside).contains("io.acme.billing.entity.Invoice"), read(beside));

        model(project, CUSTOMER + ORDER + "      memo: string(200)\n");
        System.setProperty("elasticore.domain", "dgshop");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.domain");
        }
        String one = read(beside);
        assertTrue(one.contains("io.acme.billing.entity.Invoice") && one.contains("name=\"memo\""), one);
        assertEquals(mine, read(own));
    }

    @Test
    public void aRunOverOneDomainDropsWhatThatDomainNoLongerMapsAndKeepsEditsToTheOthers() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "    mapping: xml");
        billing(project, "jpa", "    mapping: xml");
        run(project, 0);
        Path orm = new File(project, "src/main/resources/META-INF/orm.xml").toPath();
        String invoice = "<entity class=\"io.acme.billing.entity.Invoice\" access=\"FIELD\">";
        String whole = read(orm).replace("\r\n", "\n");
        assertTrue(whole.contains(invoice + "\n"), whole);
        Files.write(orm, whole.replace(invoice + "\n", invoice + "\n        <!-- billing's note -->\n")
                .getBytes(StandardCharsets.UTF_8));

        // dgshop loses PurchaseOrder and moves its classes to another package.
        model(project, CUSTOMER);
        Path env = new File(project, "src/main/resources/blueprint/dgshop/env.yml").toPath();
        Files.write(env, read(env).replace("entity: io.acme.dgshop.entity", "entity: io.acme.dgshop.model")
                .getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.domain", "dgshop");
        String log;
        try {
            log = run(project, 0);
        } finally {
            System.clearProperty("elasticore.domain");
        }
        String one = read(orm);
        assertTrue(one.contains("<!-- billing's note -->") && one.contains("io.acme.billing.entity.Invoice"), log + one);
        assertTrue(one.contains("io.acme.dgshop.model.Customer"), one);
        assertFalse(one.contains("io.acme.dgshop.entity."), "the moved classes' old mapping went: " + one);
        assertFalse(one.contains("PurchaseOrder"), "the removed entity's mapping went: " + one);
    }

    @Test
    public void aRunOverOneDomainKeepsTheOtherDomainsMappingsWithoutTheCache() throws Exception {
        System.setProperty("elasticore.merge", "false");
        File project = project(CUSTOMER + ORDER, "jpa", "    mapping: xml");
        billing(project, "jpa", "    mapping: xml");
        run(project, 0);
        Path orm = new File(project, "src/main/resources/META-INF/orm.xml").toPath();
        model(project, CUSTOMER + ORDER + "      memo: string(200)\n");
        System.setProperty("elasticore.domain", "dgshop");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.domain");
        }
        String one = read(orm);
        assertTrue(one.contains("io.acme.billing.entity.Invoice") && one.contains("name=\"memo\""), one);
        run(project, 0);
        assertEquals(one, read(orm));
    }

    @Test
    public void theClientAndTheServerShareTheCache() throws Exception {
        File project = project(CUSTOMER + ORDER, "jpa", "");
        run(project, 0);
        System.setProperty("elasticore.rules.ts", "true");
        run(project, 0);
        Path ts = typescript(project, "PurchaseOrderDTO.ts");
        assertNotNull(ts, "the client was not written");
        assertFalse(read(ts).contains("//ecd:"), read(ts));
        Files.write(ts, (read(ts) + "// mine\n").getBytes(StandardCharsets.UTF_8));

        // The server's run: the client's files are not its stale ones.
        System.clearProperty("elasticore.rules.ts");
        String log = run(project, 0);
        assertTrue(Files.exists(ts), log);
        assertFalse(log.contains("PurchaseOrderDTO.ts was generated"), log);
        Map<String, String> entries =
                GeneratedCache.read(Files.readAllBytes(new File(project, ".elasticore/generated-base.zip").toPath()));
        assertNotNull(entries.get(keyOf(project, ts)));

        // The model changes: the server's run, which does not write the client,
        // knows the client - stampless - from the cache, and says it is stale.
        model(project, CUSTOMER + ORDER + "      memo: string(200)\n");
        log = runCapturingErr(project, 0);
        assertTrue(log.contains("made from an older model"), log);

        // And the client's run keeps the server's.
        System.setProperty("elasticore.rules.ts", "true");
        log = run(project, 0);
        assertTrue(read(ts).contains("// mine") && read(ts).contains("memo"), log + read(ts));
        entries = GeneratedCache.read(Files.readAllBytes(new File(project, ".elasticore/generated-base.zip").toPath()));
        boolean server = false;
        for (String k : entries.keySet()) if (!k.endsWith(".ts")) server = true;
        assertTrue(server, entries.keySet().toString());
    }

    /** A DTO of the client that imports nothing starts with an empty line, which is no stamp to be read. */
    @Test
    public void aClientFromARepositoryWithoutTheBaseIsBuiltAgain() throws Exception {
        File project = project(CUSTOMER, "jpa", "");
        System.setProperty("elasticore.rules.ts", "true");
        run(project, 0);
        Path ts = typescript(project, "CustomerKeyDTO.ts");
        String was = read(ts);
        assertEquals("", was.split("\r?\n", 2)[0], was);

        Files.delete(new File(project, ".elasticore/generated-base.zip").toPath());
        String log = run(project, 0);
        assertEquals(was, read(ts), log);

        // With the base there again, a change of the DSL reaches the client.
        model(project, CUSTOMER + "      memo: string(200)\n");
        log = run(project, 0);
        assertTrue(read(typescript(project, "CustomerDTO.ts")).contains("memo"), log);
    }

    @Test
    public void customBlocksOfAStampedFileAreKept() throws Exception {
        File project = project(CUSTOMER + ORDER);
        System.setProperty("elasticore.merge", "false");
        run(project, 0);
        String stamped = xml(project);
        // A custom block, which 2.x left out of the hash.
        String withBlock = stamped.replace("</mapper>",
                "    <!-- // !---------- -->\n    <select id=\"mine\" resultType=\"long\">SELECT 1</select>\n"
                        + "    <!-- // ------------! -->\n</mapper>");
        Files.write(xmlPath(project), withBlock.getBytes(StandardCharsets.UTF_8));

        System.setProperty("elasticore.merge", "true");
        model(project, CUSTOMER + ORDER + "      memo: string(200)\n");
        String log = run(project, 0);
        String merged = xml(project);
        assertFalse(merged.contains("//ecd:"), merged);
        assertTrue(merged.contains("<select id=\"mine\"") && merged.contains("t.memo"), log + merged);
    }

    @Test
    public void customBlocksOfAStampedFileTheDslDoesNotChangeStayWhereTheyStand() throws Exception {
        // Blocks in the middle of a stamped source and a stamped mapper, the model as it was: the first
        // merging run takes the stamp off and moves nothing - 2.x's places are for a file written anew.
        File project = project(CUSTOMER + ORDER, "jpa", "");
        System.setProperty("elasticore.merge", "false");
        run(project, 0);
        Path dto = java(project, "PurchaseOrderDTO.java");
        String source = read(dto).replace("\r\n", "\n");
        int open = source.indexOf("{\n", source.indexOf("class PurchaseOrderDTO")) + 2;
        String sourceWithBlock = source.substring(0, open)
                + "    // !---------- mine\n    public String mine() { return \"mine\"; }\n    // ------------!\n"
                + source.substring(open);
        Files.write(dto, sourceWithBlock.getBytes(StandardCharsets.UTF_8));
        File mybatis = project(CUSTOMER + ORDER);
        run(mybatis, 0);
        String mapper = xml(mybatis).replace("\r\n", "\n");
        assertTrue(mapper.contains("</resultMap>\n"), mapper);
        String mapperWithBlock = mapper.replaceFirst(
                "</resultMap>\n",
                "</resultMap>\n    <!-- // !---------- -->\n    <select id=\"mine\" resultType=\"long\">SELECT 1</select>\n"
                        + "    <!-- // ------------! -->\n");
        Files.write(xmlPath(mybatis), mapperWithBlock.getBytes(StandardCharsets.UTF_8));

        System.setProperty("elasticore.merge", "true");
        String log = run(project, 0);
        assertEquals(
                sourceWithBlock.substring(sourceWithBlock.indexOf('\n') + 1),
                read(dto).replace("\r\n", "\n"),
                log);
        log = run(mybatis, 0);
        assertEquals(
                mapperWithBlock.substring(mapperWithBlock.indexOf('\n') + 1),
                xml(mybatis).replace("\r\n", "\n"),
                log);
    }

    @Test
    public void forceDoesNotThrowEditsAway() throws Exception {
        // The samples' builds set elasticore.rules.force on every run.
        force = true;
        File project = project(CUSTOMER + ORDER);
        run(project, 0);
        String edited = xml(project).replaceFirst("(</resultMap>\\r?\\n)", "$1\n    <!-- test-->\n");
        Files.write(xmlPath(project), edited.getBytes(StandardCharsets.UTF_8));

        String log = run(project, 0);
        assertTrue(log.contains("UNCHANGED(your edits kept)"), log);
        assertEquals(edited, xml(project));

        model(project, CUSTOMER + ORDER + "      memo: string(200)\n");
        log = run(project, 0);
        assertTrue(log.contains("MERGED(your edits kept)"), log);
        String merged = xml(project);
        assertTrue(merged.contains("<!-- test-->") && merged.contains("t.memo"), merged);
    }

    @Test
    public void aDeletedFileIsWrittenAgain() throws Exception {
        File project = project(CUSTOMER + ORDER);
        run(project, 0);
        String generated = xml(project);
        Files.delete(xmlPath(project));
        String log = run(project, 0);
        assertTrue(log.contains("WROTE"), log);
        assertEquals(generated, xml(project));
    }

    @Test
    public void aFileNoLongerProducedGoesUnlessItWasEdited() throws Exception {
        File project = project(CUSTOMER + ORDER + coupon("Coupon") + coupon("Gift"));
        run(project, 0);
        Path coupon = resource(project, "CouponRepository.xml");
        Path gift = resource(project, "GiftRepository.xml");
        assertNotNull(coupon);
        assertNotNull(gift);
        String giftKey = keyOf(project, gift);
        Files.write(gift, (read(gift) + "<!-- still used by the batch -->\n").getBytes(StandardCharsets.UTF_8));

        model(project, CUSTOMER + ORDER);
        String log = run(project, 0);
        assertFalse(Files.exists(coupon), log);
        assertTrue(log.contains("CouponRepository.xml  REMOVED"), log);
        assertTrue(Files.exists(gift), log);
        assertTrue(log.contains("GiftRepository.xml was generated, the DSL no longer produces it"), log);
        Map<String, String> entries =
                GeneratedCache.read(Files.readAllBytes(new File(project, ".elasticore/generated-base.zip").toPath()));
        assertNull(entries.get(giftKey), "an edited file the DSL dropped is the developer's");
        assertNull(entries.get(keyOf(project, coupon)));
        assertNotNull(entries.get(key(project)));

        // The next run leaves it alone and says nothing more of it.
        log = run(project, 0);
        assertTrue(Files.exists(gift));
        assertFalse(log.contains("GiftRepository.xml was generated"), log);
    }

    @Test
    public void aClassNoLongerProducedStaysWhileACodeOfTheDevelopersUsesIt() throws Exception {
        File project = project(CUSTOMER + ORDER + coupon("Coupon"));
        run(project, 0);
        Path dto = java(project, "CouponDTO.java");
        Path xml = resource(project, "CouponRepository.xml");
        assertNotNull(xml);
        java.util.regex.Matcher pkg = java.util.regex.Pattern.compile("(?m)^package ([\\w.]+);").matcher(read(dto));
        assertTrue(pkg.find());
        // The developer's report, in a package of its own, reads the DTO.
        Path report = new File(project, "src/main/java/io/acme/dgshop/report/CouponReport.java").toPath();
        Files.createDirectories(report.getParent());
        Files.write(report, ("package io.acme.dgshop.report;\n\nimport " + pkg.group(1) + ".CouponDTO;\n\n"
                + "public class CouponReport {\n    CouponDTO last;\n}\n").getBytes(StandardCharsets.UTF_8));

        model(project, CUSTOMER + ORDER);
        String log = run(project, 0);
        assertTrue(Files.exists(dto), log);
        assertTrue(log.contains("CouponDTO.java is no longer generated, but src/main/java/io/acme/dgshop/report/"
                + "CouponReport.java still uses it - kept"), log);
        assertFalse(Files.exists(xml), "what nothing uses goes as before");
        assertTrue(Files.exists(report));

        // Once the report no longer needs it, it goes.
        Files.write(report, "package io.acme.dgshop.report;\n\npublic class CouponReport {\n}\n"
                .getBytes(StandardCharsets.UTF_8));
        log = run(project, 0);
        assertFalse(Files.exists(dto), log);
        assertTrue(log.contains("CouponDTO.java  REMOVED"), log);
        Map<String, String> entries =
                GeneratedCache.read(Files.readAllBytes(new File(project, ".elasticore/generated-base.zip").toPath()));
        assertNull(entries.get(keyOf(project, dto)));
    }

    @Test
    public void theCodeThatKeepsAClassIsNamedInTheProjectAlsoThroughALink() throws Exception {
        // The project reached through a link - as /var is /private/var on macOS,
        // or an 8.3 short name on Windows: the sources are read by their canonical
        // file, and the line still names the developer's file in the project.
        File project = project(CUSTOMER + ORDER + coupon("Coupon"));
        File link = new File(Files.createTempDirectory("elcore-merge-link").toFile(), "project");
        projects.add(link.getParentFile());
        try {
            Files.createSymbolicLink(link.toPath(), project.toPath());
        } catch (IOException | UnsupportedOperationException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "no symbolic link here: " + e);
        }
        run(link, 0);
        Path dto = java(project, "CouponDTO.java");
        java.util.regex.Matcher pkg =
                java.util.regex.Pattern.compile("(?m)^package ([\\w.]+);").matcher(read(dto));
        assertTrue(pkg.find());
        Path report = new File(project, "src/main/java/io/acme/dgshop/report/CouponReport.java").toPath();
        Files.createDirectories(report.getParent());
        Files.write(
                report,
                ("package io.acme.dgshop.report;\n\nimport " + pkg.group(1) + ".CouponDTO;\n\n"
                                + "public class CouponReport {\n    CouponDTO last;\n}\n")
                        .getBytes(StandardCharsets.UTF_8));

        model(project, CUSTOMER + ORDER);
        String log = run(link, 0);
        assertTrue(
                log.contains("CouponDTO.java is no longer generated, but src/main/java/io/acme/dgshop/report/"
                        + "CouponReport.java still uses it - kept"),
                log);
    }

    @Test
    public void aKeptMapperKeepsItsXmlAndWhatItUses() throws Exception {
        File project = project(CUSTOMER + ORDER + coupon("Coupon"));
        run(project, 0);
        Path repo = java(project, "CouponRepository.java");
        Path xml = resource(project, "CouponRepository.xml");
        Path core = java(project, "CouponCoreService.java");
        assertNotNull(xml);
        report(project, "import " + packageOf(repo) + ".CouponRepository;", "CouponRepository repo;");

        model(project, CUSTOMER + ORDER);
        String log = run(project, 0);
        assertTrue(Files.exists(repo), log);
        assertTrue(Files.exists(xml), "the mapper's statements stay with it");
        assertTrue(log.contains("CouponRepository.xml is no longer generated, but"), log);
        assertFalse(Files.exists(core), "the service nothing kept uses goes");
    }

    @Test
    public void theCodeTwoXGeneratesTidiesUpAsItAlwaysHas() throws Exception {
        File project = project(CUSTOMER + ORDER + coupon("Coupon"), "jpa", "");
        System.setProperty("elasticore.rules.v2", "true");
        System.setProperty("elasticore.merge", "false");
        run(project, 0);
        Path repo = java(project, "CouponRepository.java");
        report(project, "import " + packageOf(repo) + ".CouponRepository;", "CouponRepository repo;");

        model(project, CUSTOMER + ORDER);
        String log = run(project, 0);
        assertFalse(Files.exists(repo), log);
        assertFalse(log.contains("still uses it"), log);
    }

    @Test
    public void aFileInTheWayIsNotOverwritten() throws Exception {
        File project = project(CUSTOMER + ORDER);
        run(project, 0);
        // The developer's own mapper where a new entity's will go.
        Path dir = xmlPath(project).getParent();
        Path mine = dir.resolve("CouponRepository.xml");
        Files.write(mine, "<mapper namespace=\"mine\"/>\n".getBytes(StandardCharsets.UTF_8));
        model(project, CUSTOMER + ORDER + coupon("Coupon"));
        String log = run(project, 0);
        assertTrue(log.contains("SKIP(not in the cache)"), log);
        assertEquals("<mapper namespace=\"mine\"/>\n", read(mine));
    }

    @Test
    public void aStampedFileIsTakenOverAndAnEditedOneLeft() throws Exception {
        File project = project(CUSTOMER + ORDER + coupon("Coupon"));
        System.setProperty("elasticore.merge", "false");
        run(project, 0);
        String stamped = xml(project);
        assertTrue(stamped.startsWith("<!-- //ecd:"), stamped);
        Path coupon = resource(project, "CouponRepository.xml");
        String couponEdited = read(coupon).replace("</mapper>", "<!-- mine -->\n</mapper>");
        Files.write(coupon, couponEdited.getBytes(StandardCharsets.UTF_8));

        System.setProperty("elasticore.merge", "true");
        String log = run(project, 0);
        String taken = xml(project);
        assertFalse(taken.contains("//ecd:"), taken);
        assertEquals(stamped.substring(stamped.indexOf('\n') + 1).replace("\r\n", "\n"), taken.replace("\r\n", "\n"));
        assertTrue(log.contains("CouponRepository.xml: not in .elasticore/generated-base.zip"), log);
        assertEquals(couponEdited, read(coupon));
    }

    @Test
    public void aCloneMergesAgainstTheCacheItWasGiven() throws Exception {
        File project = project(CUSTOMER + ORDER);
        run(project, 0);
        // What a clone has: the sources and the committed cache, nothing else.
        File clone = Files.createTempDirectory("elcore-merge-clone").toFile();
        projects.add(clone);
        copy(new File(project, "src").toPath(), new File(clone, "src").toPath());
        copy(new File(project, ".elasticore").toPath(), new File(clone, ".elasticore").toPath());

        String edited = xml(clone).replace("</mapper>", "    <!-- added in the clone -->\n</mapper>");
        Files.write(xmlPath(clone), edited.getBytes(StandardCharsets.UTF_8));
        model(clone, CUSTOMER + ORDER + "      memo: string(200)\n");
        String log = run(clone, 0);
        assertTrue(log.contains("MERGED(your edits kept)"), log);
        String merged = xml(clone);
        assertTrue(merged.contains("t.memo") && merged.contains("added in the clone"), merged);
    }

    @Test
    public void anUnreadableCacheStopsTheRun() throws Exception {
        File project = project(CUSTOMER + ORDER);
        run(project, 0);
        Files.write(
                new File(project, ".elasticore/generated-base.zip").toPath(),
                "<<<<<<< HEAD\n".getBytes(StandardCharsets.UTF_8));
        String edited = xml(project) + "<!-- mine -->\n";
        Files.write(xmlPath(project), edited.getBytes(StandardCharsets.UTF_8));
        String log = runCapturingErr(project, 1);
        assertTrue(log.contains(".elasticore/generated-base.zip cannot be read"), log);
        assertEquals(edited, xml(project));
    }

    /** Takes both sides of each conflict, the developer's line with the generated column. */
    private static String resolve(String marked) {
        StringBuilder sb = new StringBuilder();
        String[] lines = marked.split("\n", -1);
        List<String> yours = new ArrayList<String>();
        List<String> theirs = new ArrayList<String>();
        int state = 0;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].replace("\r", "");
            if (l.startsWith("<<<<<<<")) { state = 1; continue; }
            if (l.equals("=======") && state == 1) { state = 2; continue; }
            if (l.startsWith(">>>>>>>")) {
                for (String t : theirs) {
                    String comment = null;
                    for (String y : yours) if (y.contains("<!-- the business key -->")) comment = " <!-- the business key -->";
                    sb.append(t).append(comment != null && t.contains("order_code") ? comment : "").append('\n');
                }
                yours.clear();
                theirs.clear();
                state = 0;
                continue;
            }
            if (state == 1) yours.add(l);
            else if (state == 2) theirs.add(l);
            else {
                sb.append(l);
                if (i < lines.length - 1) sb.append('\n');
            }
        }
        return sb.toString();
    }

    /** The developer's class in a package of its own, using what the lines say. */
    private static Path report(File project, String imports, String field) throws IOException {
        Path report = new File(project, "src/main/java/io/acme/dgshop/report/CouponReport.java").toPath();
        Files.createDirectories(report.getParent());
        Files.write(report, ("package io.acme.dgshop.report;\n\n" + imports + "\n\npublic class CouponReport {\n    "
                + field + "\n}\n").getBytes(StandardCharsets.UTF_8));
        return report;
    }

    private static String packageOf(Path source) throws IOException {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^package ([\\w.]+);").matcher(read(source));
        assertTrue(m.find(), source.toString());
        return m.group(1);
    }

    private String key(File project) throws IOException {
        return keyOf(project, xmlPath(project));
    }

    private static String keyOf(File project, Path file) {
        return project.toPath().relativize(file).toString().replace('\\', '/');
    }

    private static String xml(File project) throws IOException {
        return read(xmlPath(project));
    }

    private static Path xmlPath(File project) throws IOException {
        Path p = resource(project, XML);
        assertNotNull(p, XML + " was not written");
        return p;
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static Path java(File project, String name) throws IOException {
        Path p = under(new File(project, "src/main/java"), name);
        assertNotNull(p, name + " was not written");
        return p;
    }

    private static Path typescript(File project, String name) throws IOException {
        return under(new File(project, "src/main/ts"), name);
    }

    private static Path resource(File project, String name) throws IOException {
        return under(new File(project, "src/main/resources"), name);
    }

    private static Path under(File root, String name) throws IOException {
        if (!root.isDirectory()) return null;
        try (Stream<Path> all = Files.walk(root.toPath())) {
            return all.filter(p -> p.getFileName().toString().equals(name)).findFirst().orElse(null);
        }
    }

    private String run(File project, int expected) throws Exception {
        return run(project, expected, false);
    }

    private String runCapturingErr(File project, int expected) throws Exception {
        return run(project, expected, true);
    }

    private String run(File project, int expected, boolean err) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        PrintStream errOut = System.err;
        PrintStream capture = new PrintStream(bytes, true, "UTF-8");
        System.setOut(capture);
        if (err) System.setErr(capture);
        int code;
        try {
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            if (force) System.setProperty("elasticore.rules.force", "true");
            else System.clearProperty("elasticore.rules.force");
            if (unsaid) System.clearProperty("elasticore.merge");
            else if (System.getProperty("elasticore.merge") == null) System.setProperty("elasticore.merge", "true");
            code = CheckedRun.run();
        } finally {
            System.setOut(out);
            System.setErr(errOut);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        if (expected >= 0) assertEquals(expected, code, log);
        return log;
    }

    private File project(String model) throws IOException {
        return project(model, "mybatis", "");
    }

    private File project(String model, String mode, String config) throws IOException {
        File dir = Files.createTempDirectory("elcore-merge").toFile();
        projects.add(dir);
        File blueprint = new File(dir, "src/main/resources/blueprint/dgshop");
        assertTrue(new File(blueprint, "model").mkdirs());
        String env = String.join("\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: dgshop",
                "    framework: springboot",
                "    mode: " + mode,
                "    j2ee: jakarta",
                config,
                "  namespace:",
                "    base: io.acme.dgshop",
                "    entity: io.acme.dgshop.entity",
                "    repository: io.acme.dgshop.repository",
                "");
        Files.write(new File(blueprint, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
        model(dir, model);
        return dir;
    }

    /** A second domain, billing, beside dgshop in the same module. */
    private static void billing(File project, String mode, String config) throws IOException {
        File blueprint = new File(project, "src/main/resources/blueprint/billing");
        assertTrue(new File(blueprint, "model").mkdirs());
        String env = String.join("\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: billing",
                "    framework: springboot",
                "    mode: " + mode,
                "    j2ee: jakarta",
                config,
                "  namespace:",
                "    base: io.acme.billing",
                "    entity: io.acme.billing.entity",
                "    repository: io.acme.billing.repository",
                "");
        Files.write(new File(blueprint, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
        String model = String.join("\n",
                "entity:",
                "  Invoice:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      invoiceId: long @id @sequence",
                "      total: long!",
                "");
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
    }

    private static void model(File project, String model) throws IOException {
        Files.write(new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                model.getBytes(StandardCharsets.UTF_8));
    }

    private static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> all = Files.walk(from)) {
            for (Path p : (Iterable<Path>) all::iterator) {
                Path target = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(target);
                else Files.copy(p, target);
            }
        }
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
