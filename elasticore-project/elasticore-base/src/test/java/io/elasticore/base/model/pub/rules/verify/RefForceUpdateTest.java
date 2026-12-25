package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.extract.ModelExtractor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * assigneeId: string @ref(assignee.employeeId) @forceupdate takes the relation
 * away when a full update sends no id, and a PATCH - which skips what it does
 * not send - leaves it. Both generators write the same else after the
 * attaching if, in both overloads (with and without an EntityManager), in
 * Java and Kotlin. What it cannot mean is refused: a relation that is
 * required, a target that is not the key, a path past relation.key. Where the
 * mapper does not write the relation at all, it is said that it does nothing.
 * The behavior itself runs in the template's AttachmentArticleForceUpdateTest.
 */
public class RefForceUpdateTest {

    private static final String DESK = String.join(
            "\n",
            "entity:",
            "  RfEmployee:",
            "    meta: entity",
            "    fields:",
            "      employeeId: string(20) @id",
            "      name: string(50)",
            "",
            "  RfTicket:",
            "    meta: entity",
            "    fields:",
            "      ticketId: long @id @sequence",
            "      title: string(100)",
            "      assignee: RfEmployee @ManyToOne",
            "      owner: RfEmployee! @ManyToOne",
            "      reviewer: RfEmployee @ManyToOne @cascade(ALL)",
            "",
            "dto:",
            "  RfTicketDTO:",
            "    meta: dto @template(RfTicket)",
            "    fields:",
            "      assigneeId: string(20) @ref(assignee.employeeId) @forceupdate",
            "      ownerId: string(20) @ref(owner.employeeId)",
            "      reviewerId: string(20) @ref(reviewer.employeeId) @forceupdate",
            "");

    private static final String CLEAR_JAVA =
            "        else if(!isSkipNull){\n            to.setAssignee(null);\n        }\n";

    private final List<File> projects = new ArrayList<File>();

    @Test
    public void aFullUpdateWithoutTheIdClearsTheRelationInBothOverloads() throws Exception {
        for (String output : new String[] {"elasticore.rules.v2", "elasticore.rules.v3"}) {
            File project = project(DESK, "jpa");
            String log = run(project, "layered", "java", output, 0);
            String mapper = found(project, "RfdeskMapper.java");
            assertEquals(2, count(mapper, CLEAR_JAVA), output + ":\n" + mapper);
            // Only the field that asks for it: ownerId has no @forceupdate.
            assertFalse(mapper.contains("to.setOwner(null)"), mapper);
            assertTrue(
                    log.contains("RfTicketDTO.reviewerId @ref(reviewer.employeeId) @forceupdate does nothing:"
                            + " reviewer cascades, so the mapper writes it whole"),
                    log);
        }
    }

    @Test
    public void kotlinClearsItToo() throws Exception {
        File project = project(DESK, "jpa");
        run(project, "layered", "kotlin", "elasticore.rules.v3", 0);
        String mapper = found(project, "RfdeskMapper.kt");
        assertEquals(
                2, count(mapper, "        else if(!isSkipNull){\n            to.assignee = null\n        }\n"), mapper);
    }

    /** mode: mybatis has no EntityManager, so its one overload clears it. */
    @Test
    public void myBatisClearsItToo() throws Exception {
        File project = project(DESK.replace("    meta: entity\n", "    meta: entity @expose(20)\n"), "mybatis");
        run(project, "layered", "java", "elasticore.rules.v3", 0);
        String mapper = found(project, "RfdeskMapper.java");
        assertEquals(1, count(mapper, CLEAR_JAVA), mapper);
        assertFalse(mapper.contains("EntityManager"), mapper);
    }

    @Test
    public void whatCannotBeClearedIsRefusedAndStopsTheRun() throws Exception {
        File project = project(
                DESK.replace("@ref(owner.employeeId)", "@ref(owner.employeeId) @forceupdate")
                        + String.join(
                                "\n",
                                "  RfNoteDTO:",
                                "    meta: dto @template(RfTicket)",
                                "    fields:",
                                "      assigneeName: string(50) @ref(assignee.name) @forceupdate",
                                "      deepId: string(20) @ref(assignee.manager.employeeId) @forceupdate",
                                ""),
                "jpa");
        String log = run(project, "layered", "java", "elasticore.rules.v3", 1);
        assertTrue(
                log.contains("RfTicketDTO.ownerId @ref(owner.employeeId) @forceupdate: owner is required,"
                        + " so it cannot be cleared"),
                log);
        assertTrue(
                log.contains("RfNoteDTO.assigneeName @ref(assignee.name) @forceupdate: only a relation's own key"
                        + " is cleared, and assignee.name is not assignee.employeeId"),
                log);
        assertTrue(
                log.contains("RfNoteDTO.deepId @ref(assignee.manager.employeeId) @forceupdate: only a relation's"
                        + " own key is cleared, and assignee.manager.employeeId goes further"),
                log);
        assertFalse(log.contains("RfTicketDTO.assigneeId @ref(assignee.employeeId) @forceupdate:"), log);
    }

    /** A DDD reference to another aggregate is held by its id field: the relation is not written. */
    @Test
    public void aReferenceHeldByItsIdIsSaidToDoNothing() throws Exception {
        File project = Files.createTempDirectory("elcore-forceref-ddd").toFile();
        projects.add(project);
        domain(
                project,
                "rfshop",
                null,
                String.join(
                        "\n",
                        "entity:",
                        "  RfCustomer:",
                        "    meta: entity @root @expose(20)",
                        "    fields:",
                        "      customerId: long @id @sequence",
                        "  RfOrder:",
                        "    meta: entity @root @expose(20)",
                        "    fields:",
                        "      orderId: long @id @sequence",
                        "      customer: RfCustomer @ManyToOne",
                        "",
                        "dto:",
                        "  RfOrderEditDTO:",
                        "    meta: dto @template(RfOrder)",
                        "    fields:",
                        "      customerKey: long @ref(customer.customerId) @forceupdate",
                        ""));
        String log = run(project, "hexagonal", "java", null, 0);
        assertTrue(
                log.contains("@ref(customer.customerId) @forceupdate does nothing: the relation is another"
                        + " aggregate's, held by its id field - send that id instead"),
                log);
    }

    private static final String JOINED_READ_ONLY = "RfTicketDTO.assigneeId @ref(assignee.employeeId) @forceupdate does"
            + " nothing: assignee is joined read-only on the column of assigneeKey, so the row keeps its value - send"
            + " assigneeKey instead";

    /**
     * A relation joined read-only on its id field's column is mapped insertable = false, updatable =
     * false: the 2.x and compatible mappers clear it in memory and the row keeps its value, and the
     * 3.0 code writes that field instead - in every output it does nothing, said once.
     */
    @Test
    public void aReadOnlyJoinIsSaidToDoNothingInEveryOutput() throws Exception {
        String joined = DESK.replace(
                "      assignee: RfEmployee @ManyToOne",
                "      assigneeKey: string(20)\n      assignee: RfEmployee @ManyToOne @joinBy(assigneeKey)");
        for (String output : new String[] {"elasticore.rules.v2", "elasticore.rules.v3"}) {
            String log = run(project(joined, "jpa"), "layered", "java", output, 0);
            assertEquals(1, count(log, JOINED_READ_ONLY), output + "\n" + log);
        }
        String[] run = extract(project(joined, "jpa"));
        assertEquals("0", run[0], run[1]);
        assertTrue(run[1].contains(JOINED_READ_ONLY), run[1]);
    }

    /** A relation that keeps the one it was created with is not cleared either; a head that is no relation is said. */
    @Test
    public void aRelationNotUpdatedOrNoRelationAtAllIsSaid() throws Exception {
        String model = DESK.replace(
                        "      assignee: RfEmployee @ManyToOne",
                        "      assignee: RfEmployee @ManyToOne @updatable(false)")
                + String.join(
                        "\n",
                        "  RfTitleDTO:",
                        "    meta: dto @template(RfTicket)",
                        "    fields:",
                        "      titleKey: string(20) @ref(title.employeeId) @forceupdate",
                        "");
        String log = run(project(model, "jpa"), "layered", "java", "elasticore.rules.v3", 0);
        assertTrue(
                log.contains("RfTicketDTO.assigneeId @ref(assignee.employeeId) @forceupdate does nothing on an update:"
                        + " assignee is @updatable(false), so the row keeps the relation it was created with"),
                log);
        assertTrue(
                log.contains("RfTitleDTO.titleKey @ref(title.employeeId) @forceupdate does nothing: title is no"
                        + " relation of RfTicket to an entity"),
                log);
    }

    /** And it does keep it: the column of the relation is not updated, named or not, required or not. */
    @Test
    public void aRelationSetOnceIsNotUpdated() throws Exception {
        String once =
                "      assignee: RfEmployee @ManyToOne @updatable(false)\n      first: RfEmployee! @ManyToOne @updatable(false)\n"
                        + "      named: RfEmployee @ManyToOne @db(who) @updatable(false)\n"
                        + "      last: RfEmployee! @ManyToOne @db(whom) @updatable(false)\n"
                        + "      own: RfEmployee @ManyToOne @updatable(false) @jpa:jakarta.persistence.JoinColumn(name = \"o\")";
        try (GeneratedProject p = GeneratedProject.of(
                "layered", "java", "jpa", "3", "", DESK.replace("      assignee: RfEmployee @ManyToOne", once))) {
            assertEquals("[]", p.failures.toString());
            for (String name : new String[] {"assignee", "first", "named", "last"}) {
                assertTrue(
                        String.join(" ", p.annotations("RfTicket", name))
                                .replace(" ", "")
                                .contains("updatable=false"),
                        name + " " + p.annotations("RfTicket", name));
            }
            // A definition of the developer's own stays the only one; the mapper keeps that relation too.
            assertEquals(
                    1,
                    String.join("|", p.annotations("RfTicket", "own")).split("JoinColumn", -1).length - 1,
                    p.file("RfTicket"));
        }
    }

    /** What an update sends for it, its key or its row, is written only where the row has none, in every form. */
    @ParameterizedTest
    @CsvSource({
        "layered,java,jpa",
        "layered,kotlin,jpa",
        "layered,java,mybatis",
        "layered,kotlin,mybatis",
        "layered,java,mongo"
    })
    public void aRelationSetOnceIsWrittenWhereThereIsNone(String architecture, String language, String mode)
            throws Exception {
        String once =
                "      assignee: RfEmployee @ManyToOne @updatable(false)\n      first: RfEmployee! @ManyToOne @updatable(false)\n"
                        + "      other: RfEmployee @ManyToOne";
        // Each is named by the DTO, and the employee has a service of its own: MyBatis refuses to hold it as a member.
        String model = DESK.replace("      assignee: RfEmployee @ManyToOne", once)
                        .replace("  RfEmployee:\n    meta: entity\n", "  RfEmployee:\n    meta: entity @expose(20)\n")
                + "      firstId: string(20) @ref(first.employeeId)\n      otherId: string(20) @ref(other.employeeId)\n";
        try (GeneratedProject p = GeneratedProject.of(architecture, language, mode, "3", "", model)) {
            assertEquals("[]", p.failures.toString());
            String mapper = p.file("CrmMapper");
            boolean kt = "kotlin".equals(language);
            for (String name : new String[] {"assignee", "first"}) {
                String getter =
                        kt ? "to." + name : "to.get" + Character.toUpperCase(name.charAt(0)) + name.substring(1) + "()";
                assertTrue(
                        mapper.contains((kt ? "val " : "boolean ") + name + "Unset = " + getter + " == null"), mapper);
                assertTrue(mapper.contains("if(" + name + "Unset && hasValue("), mapper);
            }
            assertTrue(mapper.contains(kt ? "from.otherId" : "from.getOtherId()"), mapper);
            assertTrue(!mapper.contains("otherUnset"), mapper);
        }
    }

    /** Issue 479: an entity field whose @ref starts with an entity's name, not with a relation of the entity. */
    private static final String NO_RELATION = String.join(
            "\n",
            "entity:",
            "  RfModel:",
            "    meta: entity @expose -- car model",
            "    fields:",
            "      id: string(36)! @id -- model id",
            "      name: string(100)! -- model name",
            "",
            "  RfDealer:",
            "    meta: entity -- dealer",
            "    fields:",
            "      dealerId: string(36)! @id -- dealer id",
            "      name: string(100) -- dealer name",
            "",
            "  RfCar:",
            "    meta: entity @expose -- car",
            "    fields:",
            "      id: string(36)! @id -- car id",
            "      name: string(50) @search(like) -- car name",
            "      modelId: string(36)! @ref(RfModel.id) -- model id",
            "      dealer: RfDealer @ManyToOne -- dealer",
            "",
            "dto:",
            "  RfCarView:",
            "    meta: dto @template(RfCar)",
            "    fields:",
            "      dealerName: string @ref(Dealer.name) -- the relation dealer, written with a capital",
            "");

    private static final String NO_RELATION_SAID = "[rfdesk] RfCarDTO.modelId @ref(RfModel.id): RfModel is no"
            + " relation of RfCar - the @ref is ignored and modelId is copied as its own column; a @ref path"
            + " starts with a relation field, as in rfModel.id";

    private static final String CAPITAL_SAID = "[rfdesk] RfCarView.dealerName @ref(Dealer.name): Dealer names no"
            + " field of RfCar and is read as its field dealer; a @ref path starts with a relation field, as in"
            + " dealer.name";

    private static final String FORWARD = "mapping(RfCar from, RfCarDTO to, boolean isSkipNull, MappingContext c)";
    private static final String REVERSE = "mapping(RfCarDTO from, RfCar to, boolean isSkipNull, MappingContext c)";
    private static final String COLUMN = "setVal(from.getModelId(), to::setModelId, isSkipNull);";

    /**
     * Issue 479: the 3.0 mapper read @ref(RfModel.id) as the path rfModel.id through a relation RfCar does not
     * have - from.getRfModel(), which did not compile - and nothing was said. The 3.0 code now copies modelId
     * as the entity's own column both ways, in Java and Kotlin, searches and sorts by it, and says why, once
     * per DTO. A capital first letter that names a relation once lower-cased - @ref(Dealer.name) - reads
     * through that relation, as the Java getter always did, and is said too.
     */
    @Test
    public void aRefThroughNoRelationIsTheOwnColumnInTheV3CodeAndSaid() throws Exception {
        File java = project(NO_RELATION, "jpa");
        String log = run(java, "layered", "java", "elasticore.rules.v3", 0);
        String mapper = found(java, "RfdeskMapper.java");
        assertFalse(mapper.contains("getRfModel()"), mapper);
        assertTrue(body(mapper, FORWARD).contains(COLUMN), mapper);
        assertTrue(body(mapper, REVERSE).contains(COLUMN), mapper);
        assertEquals(1, count(log, NO_RELATION_SAID), log);
        // The search reads the column too, and is said for the search DTO.
        assertTrue(mapper.contains("sp=setSpec(sp, \"modelId\", searchDTO.getModelId());"), mapper);
        assertEquals(1, count(log, NO_RELATION_SAID.replace("RfCarDTO", "RfCarSrchDTO")), log);
        String search = found(java, "RfCarSrchDTO.java");
        assertTrue(search.contains("\"modelId\""), search);
        assertFalse(search.contains("\"RfModel.id\""), search);
        // @ref(Dealer.name): through dealer.
        assertTrue(mapper.contains("to.setDealerName(from.getDealer().getName());"), mapper);
        assertEquals(1, count(log, CAPITAL_SAID), log);

        File kotlin = project(NO_RELATION, "jpa");
        log = run(kotlin, "layered", "kotlin", "elasticore.rules.v3", 0);
        String kt = found(kotlin, "RfdeskMapper.kt");
        assertFalse(kt.contains(".rfModel"), kt);
        assertTrue(kt.contains("from.modelId"), kt);
        assertTrue(kt.contains("from.dealer"), kt);
        assertFalse(kt.contains(".Dealer"), kt);
        assertEquals(1, count(log, NO_RELATION_SAID), log);
        assertEquals(1, count(log, CAPITAL_SAID), log);
    }

    /**
     * Over MyBatis the search reads the column as well: the path RfModel.id reached no column of the
     * mapper's WHERE clause, and stopped the build.
     */
    @Test
    public void myBatisSearchesByTheOwnColumnToo() throws Exception {
        File project = project(NO_RELATION, "mybatis");
        String log = run(project, "layered", "java", "elasticore.rules.v3", 0);
        assertTrue(body(found(project, "RfdeskMapper.java"), FORWARD).contains(COLUMN), log);
        assertEquals(1, count(log, NO_RELATION_SAID.replace("RfCarDTO", "RfCarSrchDTO")), log);
    }

    /**
     * The 2.x-compatible output writes what 2.x writes for both - nothing - and says nothing, as 2.x: the
     * mapping methods of RfCar are the 2.x generator's, line for line.
     */
    @Test
    public void theCompatibleMapperIsThe2xOnesForARefThroughNoRelation() throws Exception {
        File compatible = project(NO_RELATION, "jpa");
        String log = run(compatible, "layered", "java", "elasticore.rules.v2", 0);
        assertFalse(log.contains("is no relation of RfCar"), log);
        assertFalse(log.contains("names no field of RfCar"), log);
        String mapper = found(compatible, "RfdeskMapper.java");
        assertFalse(mapper.contains("getRfModel()"), mapper);
        assertFalse(mapper.contains("setDealerName"), mapper);

        File twoX = project(NO_RELATION, "jpa");
        String[] run = extract(twoX);
        assertEquals("0", run[0], run[1]);
        assertFalse(run[1].contains("is no relation of RfCar"), run[1]);
        String generated = found(twoX, "RfdeskMapper.java");
        for (String signature : new String[] {
            FORWARD,
            REVERSE,
            "mapping(RfCarDTO from, RfCar to, boolean isSkipNull, MappingContext c, EntityManager em)",
            "mapping(RfCar from, RfCarView to, boolean isSkipNull, MappingContext c)",
            "mapping(RfCarView from, RfCar to, boolean isSkipNull, MappingContext c)"
        }) {
            assertEquals(body(generated, signature), body(mapper, signature), signature);
        }
    }

    /** A method's text, from its signature to its closing brace. */
    private static String body(String text, String signature) {
        int at = text.indexOf(signature);
        assertTrue(at >= 0, signature + " not in\n" + text);
        int end = text.indexOf("\n    }\n", at);
        assertTrue(end > at, signature + " has no end in\n" + text);
        return text.substring(at, end);
    }

    /**
     * The same entity name in another domain, with another key: the template's own domain is read
     * first, as a model looks up its own - not the first domain that has the name.
     */
    @Test
    public void aNameInAnotherDomainIsNotTheTemplatesEntity() throws Exception {
        File project = project(DESK, "jpa");
        domain(
                project,
                "rfaa",
                "io.acme.rfaa",
                String.join(
                        "\n",
                        "entity:",
                        "  RfEmployee:",
                        "    meta: entity",
                        "    fields:",
                        "      staffNo: string(20) @id",
                        ""));
        String log = run(project, "layered", "java", "elasticore.rules.v3", 0);
        assertFalse(log.contains("is not assignee.staffNo"), log);
    }

    /** The 2.x generator, as ./gradlew elcore runs it: the same else, and the same refusal. */
    @Test
    public void the2xGeneratorClearsTheSameAndRefusesTheSame() throws Exception {
        File project = project(DESK, "jpa");
        String[] run = extract(project);
        assertEquals("0", run[0], run[1]);
        String mapper = found(project, "RfdeskMapper.java");
        assertEquals(2, count(mapper, CLEAR_JAVA), mapper);
        assertFalse(mapper.contains("to.setOwner(null)"), mapper);

        File refused = project(DESK.replace("@ref(owner.employeeId)", "@ref(owner.employeeId) @forceupdate"), "jpa");
        run = extract(refused);
        assertFalse("0".equals(run[0]), run[1]);
        assertTrue(
                run[1].contains("RfTicketDTO.ownerId @ref(owner.employeeId) @forceupdate: owner is required"), run[1]);
    }

    private File project(String model, String mode) throws IOException {
        File project = Files.createTempDirectory("elcore-forceref").toFile();
        projects.add(project);
        domain(project, "rfdesk", "io.acme.rfdesk", model, mode);
        return project;
    }

    private static void domain(File project, String name, String ns, String model) throws IOException {
        domain(project, name, ns, model, "jpa");
    }

    private static void domain(File project, String name, String ns, String model, String mode) throws IOException {
        File dir = new File(project, "src/main/resources/blueprint/" + name);
        assertTrue(new File(dir, "model").mkdirs());
        String namespace = ns == null
                ? "    base: io.acme." + name
                : String.join(
                        "\n",
                        "    entity: " + ns + ".entity",
                        "    dto: " + ns + ".dto",
                        "    repository: " + ns + ".repository",
                        "    service: " + ns + ".service",
                        "    control: " + ns + ".controller");
        Files.write(
                new File(dir, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: " + name,
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                namespace,
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
    }

    /** One rule-engine run, its exit code checked; what it said, echoed. */
    private static String run(File project, String architecture, String language, String output, int expected)
            throws Exception {
        String[] keys = {
            "elasticore.base.path",
            "elasticore.architecture",
            "elasticore.language",
            "elasticore.rules.force",
            "elasticore.rules.v3",
            "elasticore.rules.v2"
        };
        String[] saved = new String[keys.length];
        for (int i = 0; i < keys.length; i++) saved[i] = System.getProperty(keys[i]);
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int status;
        try {
            for (String k : keys) System.clearProperty(k);
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.architecture", architecture);
            System.setProperty("elasticore.language", language);
            System.setProperty("elasticore.rules.force", "true");
            if (output != null) System.setProperty(output, "true");
            status = CheckedRun.run();
        } finally {
            System.setOut(out);
            for (int i = 0; i < keys.length; i++) {
                if (saved[i] == null) System.clearProperty(keys[i]);
                else System.setProperty(keys[i], saved[i]);
            }
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        assertEquals(expected, status, log);
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        return log;
    }

    /**
     * The 2.x generator in a JVM of its own, as ./gradlew elcore runs it: the
     * extractor keeps the loaded model in static state. Its exit code and log.
     */
    private static String[] extract(File project) throws Exception {
        File log = new File(project, "gen.log");
        Process p = new ProcessBuilder(
                        Paths.get(System.getProperty("java.home"), "bin", "java")
                                .toString(),
                        "-Xmx256m",
                        "-Dfile.encoding=UTF-8",
                        "-Delasticore.base.path=" + project.getAbsolutePath(),
                        "-cp",
                        System.getProperty("java.class.path"),
                        ModelExtractor.class.getName())
                .directory(project)
                .redirectErrorStream(true)
                .redirectOutput(log)
                .start();
        try {
            assertTrue(p.waitFor(120, TimeUnit.SECONDS), "generation did not finish");
        } finally {
            p.destroyForcibly();
        }
        return new String[] {
            String.valueOf(p.exitValue()), new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8)
        };
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    private static String found(File project, String fileName) throws IOException {
        List<File> hits = new ArrayList<File>();
        collect(project, fileName, hits);
        assertEquals(1, hits.size(), fileName + " in " + project + ": " + hits);
        return new String(Files.readAllBytes(hits.get(0).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static void collect(File dir, String fileName, List<File> hits) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collect(f, fileName, hits);
            else if (f.getName().equals(fileName)) hits.add(f);
        }
    }

    @AfterEach
    void clean() throws Exception {
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        io.elasticore.base.model.pub.rules.ModelCheck.reset();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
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
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
