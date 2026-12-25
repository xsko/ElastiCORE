package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.base.ControllerBaseRules;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A search page has an upper bound: getPageable() answers a pageSize above the search's maximum with a 400, as it
 * answers one below 1. The maximum is 1000, or @expose(maxPageSize=N), and never less than the search's own default
 * page size - in the 3.0 code of every mode, language and architecture. Each refusal has a message code (page.*) with
 * its default sentence in the domain's bundle. The 2.x-compatible code stays as it was.
 */
public class PageSizeBoundTest {

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  PbPlain:",
            "    meta: entity @expose",
            "    fields:",
            "      plainId: long @id @sequence",
            "      name: string(30)!",
            "",
            "  PbSmall:",
            "    meta: entity @expose(pageSize=20, maxPageSize=50)",
            "    fields:",
            "      smallId: long @id @sequence",
            "      name: string(30)!",
            "",
            "  PbWide:",
            "    meta: entity @expose(2000)",
            "    fields:",
            "      wideId: long @id @sequence",
            "      name: string(30)!",
            "",
            "  PbBelow:",
            "    meta: entity @expose(pageSize=100, maxPageSize=10)",
            "    fields:",
            "      belowId: long @id @sequence",
            "      name: string(30)!",
            "",
            "  PbExport:",
            "    meta: entity @expose(maxPageSize=100, methods=\"read,search,export\")",
            "    fields:",
            "      exportId: long @id @sequence",
            "      name: string(30)!",
            "",
            "  PbWrong:",
            "    meta: entity @expose(maxPageSize=lots)",
            "    fields:",
            "      wrongId: long @id @sequence",
            "      name: string(30)!",
            "",
            "  PbDump:",
            "    meta: entity @expose(methods=\"read,search,export\")",
            "    fields:",
            "      dumpId: long @id @sequence",
            "      name: string(30)!",
            "");

    private final List<File> projects = new ArrayList<File>();

    @Test
    public void javaLayeredJpa() throws Exception {
        javaAlike("jpa", "layered");
    }

    @Test
    public void javaDddJpa() throws Exception {
        javaAlike("jpa", "ddd");
    }

    @Test
    public void javaHexagonalJpa() throws Exception {
        javaAlike("jpa", "hexagonal");
    }

    @Test
    public void javaLayeredMyBatis() throws Exception {
        javaAlike("mybatis", "layered");
    }

    @Test
    public void javaHexagonalMyBatis() throws Exception {
        javaAlike("mybatis", "hexagonal");
    }

    @Test
    public void javaDddMyBatis() throws Exception {
        javaAlike("mybatis", "ddd");
    }

    @Test
    public void javaLayeredMongo() throws Exception {
        javaAlike("mongo", "layered");
    }

    @Test
    public void javaDddMongo() throws Exception {
        javaAlike("mongo", "ddd");
    }

    @Test
    public void javaHexagonalMongo() throws Exception {
        javaAlike("mongo", "hexagonal");
    }

    @Test
    public void kotlinLayeredMyBatis() throws Exception {
        kotlinAlike("mybatis", "layered");
    }

    @Test
    public void kotlinHexagonalMyBatis() throws Exception {
        kotlinAlike("mybatis", "hexagonal");
    }

    @Test
    public void kotlinDddMyBatis() throws Exception {
        kotlinAlike("mybatis", "ddd");
    }

    @Test
    public void kotlinDddJpa() throws Exception {
        kotlinAlike("jpa", "ddd");
    }

    @Test
    public void kotlinLayeredJpa() throws Exception {
        kotlinAlike("jpa", "layered");
    }

    @Test
    public void kotlinHexagonalJpa() throws Exception {
        kotlinAlike("jpa", "hexagonal");
    }

    @Test
    public void kotlinLayeredMongo() throws Exception {
        kotlinAlike("mongo", "layered");
    }

    @Test
    public void kotlinDddMongo() throws Exception {
        kotlinAlike("mongo", "ddd");
    }

    @Test
    public void kotlinHexagonalMongo() throws Exception {
        kotlinAlike("mongo", "hexagonal");
    }

    private void javaAlike(String mode, String architecture) throws Exception {
        File project = project(mode);
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        assertEquals(0, run(project, "java", architecture, "elasticore.rules.v3", log));

        String pageable = found(project, "PageableObject.java");
        assertTrue(pageable.contains("if (getPageSize() > maxPageSize())"), pageable);
        // Each refusal by its code, the values as text: a number is said as written (1000, not 1,000).
        String oneLine = pageable.replaceAll("\\s+", " ");
        assertTrue(
                oneLine.contains(
                        "new BadRequestException(\"page.number-min\", \"pageNumber must be 0 or more, not {0}\","
                                + " String.valueOf(getPageNumber()))"),
                pageable);
        assertTrue(
                oneLine.contains("new BadRequestException(\"page.size-min\", \"pageSize must be 1 or more, not {0}\","
                        + " String.valueOf(getPageSize()))"),
                pageable);
        assertTrue(
                oneLine.contains("new BadRequestException(\"page.size-max\", \"pageSize must be at most {0}, not {1}\","
                        + " String.valueOf(maxPageSize()), String.valueOf(getPageSize()))"),
                pageable);
        assertTrue(pageable.contains("default int maxPageSize() {\n        return 1000;"), pageable);
        theBundleSaysThePageRefusals(project);

        // 1000 is the interface's own: nothing to say.
        assertFalse(found(project, "PbPlainSrchDTO.java").contains("maxPageSize"));
        assertTrue(found(project, "PbSmallSrchDTO.java")
                .matches("(?s).*@Override\\s+public int maxPageSize\\(\\) \\{\\s+return 50;\\s+}.*"));
        // A default page above 1000 is its own maximum: the search without a page size still answers.
        assertTrue(found(project, "PbWideSrchDTO.java")
                .matches("(?s).*public int maxPageSize\\(\\) \\{\\s+return 2000;.*"));
        assertTrue(found(project, "PbBelowSrchDTO.java")
                .matches("(?s).*public int maxPageSize\\(\\) \\{\\s+return 100;.*"));
        assertFalse(found(project, "PbWrongSrchDTO.java").contains("maxPageSize"));

        String out = new String(log.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(out.contains("[PbWrong] @expose(maxPageSize=lots): maxPageSize is a whole number 1 or more;"), out);
        assertFalse(out.contains("@expose(maxPageSize=...)"), out);
        assertFalse(out.contains("[PbSmall] @expose(maxPageSize"), out);

        // env.yml config: maxPageSize bounds this output's searches too, those of an entity and of none.
        File bounded = project(mode);
        domainConfig(bounded, "    maxPageSize: 80\n");
        searchOfNoEntity(bounded);
        assertEquals(0, run(bounded, "java", architecture, "elasticore.rules.v3", new ByteArrayOutputStream()));
        assertEquals(Integer.valueOf(80), maximumOf(found(bounded, "PbPlainSrchDTO.java")));
        assertEquals(Integer.valueOf(80), maximumOf(found(bounded, "PbFreeSrchDTO.java")));
        assertEquals(Integer.valueOf(50), maximumOf(found(bounded, "PbSmallSrchDTO.java")));
    }

    private void kotlinAlike(String mode, String architecture) throws Exception {
        File project = project(mode);
        assertEquals(0, run(project, "kotlin", architecture, "elasticore.rules.v3", new ByteArrayOutputStream()));

        String pageable = found(project, "PageableObject.kt");
        assertTrue(pageable.contains("if (pageSize > maxPageSize())"), pageable);
        String oneLine = pageable.replaceAll("\\s+", " ");
        assertTrue(
                oneLine.contains("BadRequestException(\"page.number-min\", \"pageNumber must be 0 or more, not {0}\","
                        + " pageNumber.toString())"),
                pageable);
        assertTrue(
                oneLine.contains("BadRequestException(\"page.size-min\", \"pageSize must be 1 or more, not {0}\","
                        + " pageSize.toString())"),
                pageable);
        assertTrue(
                oneLine.contains("BadRequestException(\"page.size-max\", \"pageSize must be at most {0}, not {1}\","
                        + " maxPageSize().toString(), pageSize.toString())"),
                pageable);
        assertTrue(pageable.contains("fun maxPageSize(): Int = 1000"), pageable);
        theBundleSaysThePageRefusals(project);

        assertFalse(found(project, "PbPlainSrchDTO.kt").contains("maxPageSize"));
        assertTrue(found(project, "PbSmallSrchDTO.kt").contains("override fun maxPageSize(): Int = 50"));
        assertTrue(found(project, "PbWideSrchDTO.kt").contains("override fun maxPageSize(): Int = 2000"));
        assertTrue(found(project, "PbBelowSrchDTO.kt").contains("override fun maxPageSize(): Int = 100"));

        File bounded = project(mode);
        domainConfig(bounded, "    maxPageSize: 80\n");
        searchOfNoEntity(bounded);
        assertEquals(0, run(bounded, "kotlin", architecture, "elasticore.rules.v3", new ByteArrayOutputStream()));
        String plain = found(bounded, "PbPlainSrchDTO.kt");
        assertTrue(plain.contains("override fun maxPageSize(): Int = 80"), plain);
        String free = found(bounded, "PbFreeSrchDTO.kt");
        assertTrue(free.contains("override fun maxPageSize(): Int = 80"), free);
        assertTrue(found(bounded, "PbSmallSrchDTO.kt").contains("override fun maxPageSize(): Int = 50"));
    }

    /**
     * The domain's bundle has the three page refusals among the codes every domain shares, in the English the answer
     * had, so a translation beside it (pbdesk-messages_ko.properties) says them in its language.
     */
    private static void theBundleSaysThePageRefusals(File project) throws IOException {
        java.util.Properties bundle = new java.util.Properties();
        bundle.load(new java.io.StringReader(found(project, "pbdesk-messages.properties")));
        assertEquals("pageNumber must be 0 or more, not {0}", bundle.getProperty("page.number-min"));
        assertEquals("pageSize must be 1 or more, not {0}", bundle.getProperty("page.size-min"));
        assertEquals("pageSize must be at most {0}, not {1}", bundle.getProperty("page.size-max"));
    }

    /** The export reads pages of 500; under maxPageSize=100 it asks for pages the search answers. */
    @Test
    public void theExportAsksForPagesTheSearchAnswers() throws Exception {
        File project = project("jpa");
        assertEquals(0, run(project, "java", "layered", "elasticore.rules.v3", new ByteArrayOutputStream()));
        String controller = found(project, "PbExportController.java");
        assertTrue(controller.contains("searchDTO.setPageSize(Math.min(size, 100));"), controller);

        File kt = project("jpa");
        assertEquals(0, run(kt, "kotlin", "layered", "elasticore.rules.v3", new ByteArrayOutputStream()));
        String ktController = found(kt, "PbExportController.kt");
        assertTrue(ktController.contains("searchDTO.pageSize = minOf(size, 100)"), ktController);
    }

    /**
     * On the runtime library's PageableObject (the init wizard's env.yml), which has no bound of its own so that
     * 2.x search DTOs page on it as before, every 3.0 search DTO says its maximum - 1000 too.
     */
    @Test
    public void onTheRuntimesInterfaceEverySearchSaysItsMaximum() throws Exception {
        File project = project("jpa");
        File env = new File(project, "src/main/resources/blueprint/pbdesk/env.yml");
        String text = new String(Files.readAllBytes(env.toPath()), StandardCharsets.UTF_8);
        text = text.replace(
                "    j2ee: jakarta\n",
                "    j2ee: jakarta\n    interface:\n      pageable: " + EntitySpec.RUNTIME_PAGEABLE_INTERFACE + "\n");
        Files.write(env.toPath(), text.getBytes(StandardCharsets.UTF_8));
        assertEquals(0, run(project, "java", "layered", "elasticore.rules.v3", new ByteArrayOutputStream()));

        String plain = found(project, "PbPlainSrchDTO.java");
        assertTrue(plain.contains("import " + EntitySpec.RUNTIME_PAGEABLE_INTERFACE + ";"), plain);
        assertTrue(plain.matches("(?s).*public int maxPageSize\\(\\) \\{\\s+return 1000;.*"), plain);
        assertTrue(found(project, "PbSmallSrchDTO.java")
                .matches("(?s).*public int maxPageSize\\(\\) \\{\\s+return 50;.*"));
    }

    /**
     * env.yml config: maxPageSize is the maximum of the domain's searches whose entity says none: its search DTO says
     * it, and its export asks for pages no larger. An entity's own @expose(maxPageSize=N) wins, smaller or larger, and a
     * search's default page above it is its maximum still.
     */
    @Test
    public void aDomainDefaultBoundsTheSearchesThatSayNone() throws Exception {
        File project = project("jpa");
        domainConfig(project, "    maxPageSize: 80\n");
        searchOfNoEntity(project);
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        assertEquals(0, run(project, "java", "layered", "elasticore.rules.v3", log));

        assertEquals(Integer.valueOf(80), maximumOf(found(project, "PbPlainSrchDTO.java")));
        assertEquals(Integer.valueOf(50), maximumOf(found(project, "PbSmallSrchDTO.java")));
        assertEquals(Integer.valueOf(100), maximumOf(found(project, "PbExportSrchDTO.java")));
        assertEquals(Integer.valueOf(2000), maximumOf(found(project, "PbWideSrchDTO.java")));
        assertEquals(Integer.valueOf(100), maximumOf(found(project, "PbBelowSrchDTO.java")));
        // A search DTO that names no entity is a search of the domain too.
        assertEquals(Integer.valueOf(80), maximumOf(found(project, "PbFreeSrchDTO.java")));
        // An @expose(maxPageSize) that is no number says none: the domain's maximum, and the warning says so.
        assertEquals(Integer.valueOf(80), maximumOf(found(project, "PbWrongSrchDTO.java")));
        String out = new String(log.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(
                out.contains("[PbWrong] @expose(maxPageSize=lots): maxPageSize is a whole number 1 or more; the search"
                        + " answers pages of up to 80."),
                out);
        assertFalse(out.contains("config.maxPageSize"), out);

        String dump = found(project, "PbDumpController.java");
        assertTrue(dump.contains("searchDTO.setPageSize(Math.min(size, 80));"), dump);
        String export = found(project, "PbExportController.java");
        assertTrue(export.contains("searchDTO.setPageSize(Math.min(size, 100));"), export);

        File kt = project("jpa");
        domainConfig(kt, "    maxPageSize: 80\n");
        assertEquals(0, run(kt, "kotlin", "layered", "elasticore.rules.v3", new ByteArrayOutputStream()));
        assertTrue(found(kt, "PbPlainSrchDTO.kt").contains("override fun maxPageSize(): Int = 80"));
        assertTrue(found(kt, "PbSmallSrchDTO.kt").contains("override fun maxPageSize(): Int = 50"));
        String ktDump = found(kt, "PbDumpController.kt");
        assertTrue(ktDump.contains("searchDTO.pageSize = minOf(size, 80)"), ktDump);
    }

    /** A domain maximum below a search's default page size: the default page is the maximum, as under @expose. */
    @Test
    public void aDomainDefaultBelowTheDefaultPageSize() throws Exception {
        File project = project("jpa");
        domainConfig(project, "    maxPageSize: 10\n");
        searchOfNoEntity(project);
        assertEquals(0, run(project, "java", "layered", "elasticore.rules.v3", new ByteArrayOutputStream()));
        assertEquals(Integer.valueOf(20), maximumOf(found(project, "PbPlainSrchDTO.java")));
        assertEquals(Integer.valueOf(30), maximumOf(found(project, "PbFreeSrchDTO.java")));
        assertEquals(Integer.valueOf(2000), maximumOf(found(project, "PbWideSrchDTO.java")));
        assertEquals(Integer.valueOf(50), maximumOf(found(project, "PbSmallSrchDTO.java")));
    }

    /** A domain maximum that is no whole number 1 or more is a DSL warning, said once, and the searches keep 1000. */
    @Test
    public void aDomainDefaultThatIsNotANumberIsSaid() throws Exception {
        File project = project("jpa");
        domainConfig(project, "    maxPageSize: lots\n");
        searchOfNoEntity(project);
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        assertEquals(0, run(project, "java", "layered", "elasticore.rules.v3", log));

        String warning = "[pbdesk] env.yml config.maxPageSize=lots: maxPageSize is a whole number 1 or more; the"
                + " searches answer pages of up to 1000.";
        String out = new String(log.toByteArray(), StandardCharsets.UTF_8);
        assertEquals(out.indexOf(warning), out.lastIndexOf(warning), out);
        assertTrue(out.contains(warning), out);
        assertNull(maximumOf(found(project, "PbPlainSrchDTO.java")));
        assertNull(maximumOf(found(project, "PbFreeSrchDTO.java")));
        assertEquals(Integer.valueOf(50), maximumOf(found(project, "PbSmallSrchDTO.java")));
        assertTrue(found(project, "PbDumpController.java").contains("searchDTO.setPageSize(size);"));
    }

    /** A domain of no entity: its search DTOs read config: maxPageSize all the same, so one that is no number is said. */
    @Test
    public void aDomainOfNoEntityIsWarnedToo() throws Exception {
        String warning = "[pbdesk] env.yml config.maxPageSize=lots: maxPageSize is a whole number 1 or more; the"
                + " searches answer pages of up to 1000.";
        for (String language : new String[] {"kotlin", "java"}) {
            File project = project("jpa");
            Files.delete(new File(project, "src/main/resources/blueprint/pbdesk/model/model.yml").toPath());
            domainConfig(project, "    maxPageSize: lots\n");
            searchOfNoEntity(project);
            ByteArrayOutputStream log = new ByteArrayOutputStream();
            assertEquals(0, run(project, language, "layered", "elasticore.rules.v3", log));

            String out = new String(log.toByteArray(), StandardCharsets.UTF_8);
            assertTrue(out.contains(warning), language + ": " + out);
            assertEquals(out.indexOf(warning), out.lastIndexOf(warning), out);
        }
    }

    /** blueprint/env.yml holds it for every domain of the folder; a domain's own env.yml wins. */
    @Test
    public void theDomainDefaultInTheRootEnvYml() throws Exception {
        File project = project("jpa");
        Files.write(
                new File(project, "src/main/resources/blueprint/env.yml").toPath(),
                "elasticore:\n  config:\n    maxPageSize: 300\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(0, run(project, "java", "layered", "elasticore.rules.v3", new ByteArrayOutputStream()));
        assertEquals(Integer.valueOf(300), maximumOf(found(project, "PbPlainSrchDTO.java")));

        domainConfig(project, "    maxPageSize: 60\n");
        assertEquals(0, run(project, "java", "layered", "elasticore.rules.v3", new ByteArrayOutputStream()));
        assertEquals(Integer.valueOf(60), maximumOf(found(project, "PbPlainSrchDTO.java")));
    }

    /** The 2.x-compatible output has no bound: config: maxPageSize writes nothing there, and is not checked there. */
    @Test
    public void theTwoXOutputHasNoDomainDefault() throws Exception {
        File project = project("jpa");
        domainConfig(project, "    maxPageSize: 80\n");
        assertEquals(0, run(project, "java", "layered", "elasticore.rules.v2", new ByteArrayOutputStream()));
        assertFalse(found(project, "PageableObject.java").contains("maxPageSize"));
        assertFalse(found(project, "PbPlainSrchDTO.java").contains("maxPageSize"));

        File wrong = project("jpa");
        domainConfig(wrong, "    maxPageSize: lots\n");
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        assertEquals(0, run(wrong, "java", "layered", "elasticore.rules.v2", log));
        String out = new String(log.toByteArray(), StandardCharsets.UTF_8);
        assertFalse(out.contains("config.maxPageSize"), out);
    }

    /** A search DTO that names no entity (@searchable without entity=), with a default page of 30. */
    private static void searchOfNoEntity(File project) throws IOException {
        Files.write(
                new File(project, "src/main/resources/blueprint/pbdesk/model/dto.yml").toPath(),
                String.join(
                                "\n",
                                "dto:",
                                "  PbFreeSrchDTO:",
                                "    meta: dto @searchable(pageSize=30)",
                                "    fields:",
                                "      name: string(30)",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
    }

    /** The number a search DTO's maxPageSize() returns, or null when it does not override it. */
    private static Integer maximumOf(String searchDto) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                        "public int maxPageSize\\(\\) \\{\\s+return (\\d+);")
                .matcher(searchDto);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    /** Adds a line under config: in the domain's env.yml. */
    private static void domainConfig(File project, String line) throws IOException {
        File env = new File(project, "src/main/resources/blueprint/pbdesk/env.yml");
        String text = new String(Files.readAllBytes(env.toPath()), StandardCharsets.UTF_8);
        Files.write(
                env.toPath(),
                text.replace("    j2ee: jakarta\n", "    j2ee: jakarta\n" + line)
                        .getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void theTwoXOutputIsAsItWas() throws Exception {
        File project = project("jpa");
        assertEquals(0, run(project, "java", "layered", "elasticore.rules.v2", new ByteArrayOutputStream()));
        assertFalse(found(project, "PageableObject.java").contains("maxPageSize"));
        assertFalse(found(project, "PbSmallSrchDTO.java").contains("maxPageSize"));
        assertFalse(found(project, "PbWideSrchDTO.java").contains("maxPageSize"));
    }

    @Test
    public void theMaximumOfASearch() {
        EntitySpec plain = new EntitySpec("Plain").searchPageSize(20);
        assertEquals(Integer.valueOf(1000), plain.maxPageSize());
        assertFalse(plain.overridesMaxPageSize());

        EntitySpec small = new EntitySpec("Small").searchPageSize(20).declaredMaxPageSize(50);
        assertEquals(Integer.valueOf(50), small.maxPageSize());
        assertTrue(small.overridesMaxPageSize());

        // Never below the default page size, and a search that does not page has none.
        assertEquals(
                Integer.valueOf(100),
                new EntitySpec("Below")
                        .searchPageSize(100)
                        .declaredMaxPageSize(10)
                        .maxPageSize());
        assertEquals(
                Integer.valueOf(1500),
                new EntitySpec("Wide").searchPageSize(1500).maxPageSize());
        assertNull(new EntitySpec("List").maxPageSize());
        assertFalse(new EntitySpec("List").overridesMaxPageSize());

        // The runtime library's interface has the method; one the project wrote itself is left as it is.
        assertTrue(new EntitySpec("Runtime")
                .searchPageSize(20)
                .declaredMaxPageSize(50)
                .pageableInterface(EntitySpec.RUNTIME_PAGEABLE_INTERFACE)
                .overridesMaxPageSize());
        // The runtime's has no bound of its own (2.x search DTOs page on it as before): a 3.0 one says even 1000.
        EntitySpec runtime = new EntitySpec("Runtime1000")
                .searchPageSize(20)
                .pageableInterface(EntitySpec.RUNTIME_PAGEABLE_INTERFACE);
        assertEquals(Integer.valueOf(1000), runtime.maxPageSize());
        assertTrue(runtime.overridesMaxPageSize());
        assertFalse(new EntitySpec("Own")
                .searchPageSize(20)
                .declaredMaxPageSize(50)
                .pageableInterface("com.acme.Paging")
                .overridesMaxPageSize());
    }

    @Test
    public void theOptionAsWritten() {
        assertEquals(
                Integer.valueOf(50), EntitySpec.maxPageSizeOf(java.util.Collections.singletonMap("maxPageSize", "50")));
        assertEquals(
                Integer.valueOf(50),
                EntitySpec.maxPageSizeOf(java.util.Collections.singletonMap("maxpagesize", " \"50\" ")));
        assertEquals(
                Integer.valueOf(1), EntitySpec.maxPageSizeOf(java.util.Collections.singletonMap("maxPageSize", "1")));
        assertNull(EntitySpec.maxPageSizeOf(java.util.Collections.singletonMap("maxPageSize", "0")));
        assertNull(EntitySpec.maxPageSizeOf(java.util.Collections.singletonMap("maxPageSize", "-5")));
        assertNull(EntitySpec.maxPageSizeOf(java.util.Collections.singletonMap("maxPageSize", "lots")));
        assertNull(EntitySpec.maxPageSizeOf(java.util.Collections.singletonMap("pageSize", "50")));
        assertNull(EntitySpec.maxPageSizeOf(java.util.Collections.<String, String>emptyMap()));

        // Read off the entity's own @expose, for the controller.
        EntitySpec e = new EntitySpec("Order").meta("expose", null).metaProperty("expose", "maxPageSize", "300");
        assertEquals(Integer.valueOf(300), e.declaredMaxPageSize());
        assertTrue(
                ControllerBaseRules.exposeProblems(e).isEmpty(),
                ControllerBaseRules.exposeProblems(e).toString());
        EntitySpec wrong = new EntitySpec("Order").meta("expose", null).metaProperty("expose", "maxPageSize", "0");
        assertNull(wrong.declaredMaxPageSize());
        assertEquals(
                java.util.Collections.singletonList("[Order] @expose(maxPageSize=0): maxPageSize is a whole number 1 or"
                        + " more; the search answers pages of up to 1000."),
                ControllerBaseRules.exposeProblems(wrong));
    }

    // ------------------------------------------------------------------

    private File project(String mode) throws IOException {
        File project = Files.createTempDirectory("elcore-pgsz").toFile();
        projects.add(project);
        File dir = new File(project, "src/main/resources/blueprint/pbdesk");
        assertTrue(new File(dir, "model").mkdirs());
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: pbdesk",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.pbdesk",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), MODEL.getBytes(StandardCharsets.UTF_8));
        return project;
    }

    private static int run(
            File project, String language, String architecture, String output, ByteArrayOutputStream bytes) {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2",
            "elasticore.rules.ts"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        try {
            for (String k : keys) System.clearProperty(k);
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            System.setProperty(output, "true");
            return CheckedRun.run();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        } finally {
            System.setOut(out);
            out.print(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void collect(File dir, String name, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, name, hits);
            else if (f.getName().equals(name)) hits.add(f);
        }
    }

    @AfterEach
    void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        ModelCheck.reset();
        for (File project : projects) delete(project);
    }

    private static void delete(File root) throws IOException {
        if (!root.exists()) return;
        Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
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
