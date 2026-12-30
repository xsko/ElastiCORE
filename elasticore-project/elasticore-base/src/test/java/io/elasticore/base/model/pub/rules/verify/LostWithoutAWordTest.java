package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * What was dropped, read as something else or run early without a word - an annotation, a setting, a table, a column's
 * type - and shapes whose code did not compile or answer (issues 604, 605, 606, 608).
 */
public class LostWithoutAWordTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.ddl.now",
        DdlConfig.DATABASES,
        DdlConfig.MIGRATION
    };

    private final String[] saved = new String[KEYS.length];
    private final List<File> projects = new ArrayList<File>();

    {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
    }

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
        // The error of a field name stops a 2.x run after it in this JVM.
        io.elasticore.base.util.ConsoleLog.clear();
    }

    private static final String MASK = "    annotations:\n      maskphone: \"@dto:io.elasticore.springboot3.mask.Mask("
            + "io.elasticore.springboot3.mask.MaskType.PHONE)\"\n";

    private static String root(String name, String meta, String... fields) {
        String id = Character.toLowerCase(name.charAt(0)) + name.substring(1) + "Id";
        StringBuilder s = new StringBuilder("  " + name + ":\n    meta: entity @root @expose(20) @access(*=public)"
                + meta + "\n    fields:\n      " + id + ": long @id @sequence\n");
        for (String f : fields) s.append("      ").append(f).append('\n');
        return s.toString();
    }

    @Test
    public void anEnvAnnotationNeedsNoBlankBeforeIt() throws Exception {
        File project = project();
        domain(
                project,
                "shop",
                "jpa",
                MASK,
                "entity:\n"
                        + root(
                                "Guest",
                                "",
                                "spaced: string(20) @env:maskphone",
                                "glued: string(20)@env:maskphone",
                                "both: string(20)!@env:maskphone@search"));
        run(project, 0);
        String dto = read(find(project, "GuestDTO.java"));
        for (String field : new String[] {"spaced", "glued", "both"}) {
            String before = dto.substring(0, dto.indexOf("String " + field + ";"));
            assertTrue(before.substring(before.lastIndexOf(';')).contains("MaskType.PHONE"), field + "\n" + dto);
        }
    }

    @Test
    public void aValueOfASettingThatIsNoneOfItsWordsIsSaid() throws Exception {
        File project = project();
        domain(project, "shop", "jpa", "    nestedRows: pubilc\n", "entity:\n" + root("Guest", "", "name: string(20)"));
        String log = run(project, 0);
        assertTrue(
                log.contains("config.nestedRows: pubilc is none of its values (readers, public)"
                        + " - did you mean public?; readers is used"),
                log);
        domain(project, "shop", "jpa", "    nestedRows: Public\n", "entity:\n" + root("Guest", "", "name: string(20)"));
        assertFalse(run(project, 0).contains("none of its values"));
    }

    @Test
    public void anEventThatCarriesAKeptFieldIsSaid() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            System.setProperty("elasticore.architecture", "ddd");
            System.setProperty("elasticore.language", language);
            File project = project();
            domain(
                    project,
                    "shop",
                    "jpa",
                    "",
                    "entity:\n"
                            + root(
                                    "Guest",
                                    " @event(Joined(phone, name))",
                                    "phone: string(200) @encrypt",
                                    "name: string(20)"));
            String log = run(project, 0);
            assertTrue(log.contains("Guest.@event(Joined(...)): 'phone' is @encrypt"), log);
            assertFalse(log.contains("'name' is @"), log);
        }
    }

    @Test
    public void anEntityThatDoesNotParseIsNotATableTakenOut() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        File project = project();
        domain(
                project,
                "shop",
                "jpa",
                "",
                "entity:\n" + root("Guest", "", "name: string(20)") + root("Room", "", "guest: Guest @ManyToOne"));
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project, 0);
        File migrations = new File(project, "src/main/resources/db/migration/h2");
        assertEquals(1, migrations.listFiles().length);
        Path guest = find(project, "Guest.java");
        String text = read(guest);
        Files.write(guest, text.replaceFirst("\\{", "{\n    int x = ;\n").getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", "20260102000000");
        String log = run(project, null);
        assertTrue(log.contains("Guest.java cannot be read - correct the source; nothing was written"), log);
        assertEquals(1, migrations.listFiles().length, log);
        Files.write(guest, text.getBytes(StandardCharsets.UTF_8));
        run(project, 0);
        assertEquals(1, migrations.listFiles().length);
    }

    @Test
    public void sqlServerDoesNotNarrowAColumnThroughItsNullability() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2,sqlserver");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        File project = project();
        domain(
                project,
                "shop",
                "mybatis",
                "",
                "entity:\n" + root("Item", "", "price: decimal(12.2)!", "note: string(20)!"));
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project, 0);
        domain(
                project,
                "shop",
                "mybatis",
                "",
                "entity:\n" + root("Item", "", "price: decimal(10.0)", "note: string(20)"));
        System.setProperty("elasticore.ddl.now", "20260102000000");
        run(project, 0);
        for (File f : new File(project, "src/main/resources/db/migration/sqlserver").listFiles()) {
            if (!f.getName().startsWith("V20260102")) continue;
            String sql = read(f.toPath());
            assertTrue(sql.contains("-- ALTER TABLE item ALTER COLUMN price DECIMAL(10"), sql);
            assertFalse(sql.contains("\nALTER TABLE item ALTER COLUMN price"), sql);
            // A column whose type stays is changed as before.
            assertTrue(sql.contains("\nALTER TABLE item ALTER COLUMN note"), sql);
            return;
        }
        throw new AssertionError("no migration of the change");
    }

    @Test
    public void aMyBatisRootHasItsTableWhicheverDomainIsGeneratedLast() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        System.setProperty(DdlConfig.DATABASES, "h2");
        File project = project();
        domain(
                project,
                "ashop",
                "mybatis",
                "",
                "entity:\n"
                        + root("Purchase", "", "delivery: Delivery @OneToOne @cascade(ALL)")
                        + "  Delivery:\n    meta: entity\n    fields:\n      deliveryId: long @id @sequence\n      city: string(20)\n");
        domain(project, "zcrm", "jpa", "", "entity:\n" + root("Lead", "", "name: string(20)"));
        String log = run(project, 0);
        String sql = read(find(project, "schema-h2.sql"));
        for (String table : new String[] {"purchase", "delivery", "lead"}) {
            assertTrue(sql.contains("CREATE TABLE " + table + " ("), table + "\n" + sql + "\n" + log);
        }
    }

    private static final String CLOSED = "entity:\n" + root("Haulier", " @editable", "name: string(30)")
            + root("Consignment", "", "note: string(30) @editable", "haulier: Haulier @ManyToOne @behavior%s");

    /** The relation is read-only beside its id, and closed as a @behavior field: two rules, one setter. */
    @Test
    public void aKotlinPropertyTwoRulesCloseHasOneSetter() throws Exception {
        System.setProperty("elasticore.architecture", "ddd");
        System.setProperty("elasticore.language", "kotlin");
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            File project = project();
            domain(project, "shop", mode, "", String.format(CLOSED, ""));
            run(project, 0);
            String base = read(find(project, "ConsignmentBase.kt"));
            String after = base.substring(base.indexOf("var haulier: Haulier? = null") + 28)
                    .trim();
            assertTrue(after.startsWith("protected set"), base);
            assertFalse(after.substring("protected set".length()).trim().startsWith("p"), mode + "\n" + base);
        }
    }

    @Test
    public void theMapperLeavesABehaviorRelationHeldAsAnObjectAlone() throws Exception {
        System.setProperty("elasticore.architecture", "hexagonal");
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            File project = project();
            domain(project, "shop", mode, "", String.format(CLOSED, " @objectref"));
            run(project, 0);
            String mapper = read(find(project, "ShopMapper.java"));
            assertFalse(mapper.contains("to.setHaulier(t)"), mode + "\n" + mapper);
            // Read as before.
            assertTrue(mapper.contains("to.setHaulierHaulierId("), mode + "\n" + mapper);
        }
    }

    @Test
    public void aValueNoPartOfWhichIsShownCanBeAnswered() throws Exception {
        for (String mode : new String[] {"mybatis", "mongo"}) {
            for (String part : new String[] {"", "      color: string(9)\n"}) {
                File project = project();
                domain(
                        project,
                        "shop",
                        mode,
                        "",
                        "entity:\n  Barcode:\n    meta: entity @embeddable\n    fields:\n"
                                + "      code: string(20) @writeonly\n" + part
                                + root("Carton", "", "barcode: Barcode @Embedded"));
                run(project, 0);
                String value = read(find(project, "Barcode.java"));
                assertEquals(part.isEmpty(), value.contains("@JsonAutoDetect"), mode + "\n" + value);
            }
        }
    }

    @Test
    public void aContractTestSendsTheCodeOfAnotherDomainsEnumeration() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            System.setProperty("elasticore.language", language);
            File project = project();
            domain(
                    project,
                    "catalog",
                    "jpa",
                    "",
                    "enumeration:\n  Caliber:\n    meta: enum @db(code) @json(code)\n"
                            + "    fields: { code: int, label: string(20) }\n    enum: { SMALL: '10,Small', LARGE: '20,Large' }\n"
                            + "  Glaze:\n    meta: enum @db(code) @json(code)\n    fields: { code: string(2), label: string(20) }\n"
                            + "    enum: { MATTE: 'MT,Matte', GLOSS: 'GL,Gloss' }\n");
            domain(
                    project,
                    "pantry",
                    "jpa",
                    "    testCode: contract\n",
                    "entity:\n" + root("Basket", "", "name: string(20)!", "caliber: Caliber!", "glaze: Glaze!"));
            run(project, 0);
            String row = text(new File(project, "src/test"), "BasketContractTest");
            assertTrue(row.contains("\"caliber\", 10") && row.contains("\"glaze\", \"MT\""), row);
        }
    }

    @Test
    public void aValueOfAnAnnotationIsReadInAnyCaseAndAWrongOneIsSaid() throws Exception {
        File project = project();
        domain(
                project,
                "shop",
                "jpa",
                "",
                "entity:\n"
                        + root("Coupon", "", "code: string(9) @updatable(FALSE)", "note: string(9) @updatable(flase)")
                        + "  Frame:\n    meta: entity @abstract(entty)\n    fields:\n      memo: string(9)\n");
        String log = run(project, 0);
        String entity = read(find(project, "Coupon.java"));
        assertTrue(entity.contains("name = \"code\", updatable = false"), entity);
        assertTrue(
                log.contains("@updatable(flase): flase is none of its values (true, false) - did you mean false?"),
                log);
        assertTrue(log.contains("@abstract(entty): entty is none of its values (entity) - did you mean entity?"), log);
        assertFalse(log.contains("@updatable(FALSE)"), log);
    }

    @Test
    public void aListIsReadByTheFieldThatPointsBack() throws Exception {
        String model = "entity:\n" + root("Board", "", "title: string(9)", "articles: List<Article>%s")
                + root("Article", "", "text: string(9)", "board: Board @ManyToOne");
        File project = project();
        domain(project, "shop", "jpa", "", String.format(model, ""));
        String log = run(project, 0);
        String board = read(find(project, "Board.java"));
        assertTrue(board.contains("mappedBy=\"board\""), board);
        assertTrue(log.contains("Board.articles: Article points back by board"), log);
        for (String own : new String[] {
            " @OneToMany(mappedBy=\"board\")", " @ManyToMany", " @jpa:JoinTable(name=\"board_articles\")"
        }) {
            project = project();
            domain(project, "shop", "jpa", "", String.format(model, own));
            assertFalse(run(project, 0).contains("points back by"), own);
            board = read(find(project, "Board.java"));
            assertEquals(own.contains("mappedBy"), board.contains("mappedBy"), board);
        }
        project = project();
        domain(project, "shop", "mybatis", "", String.format(model, ""));
        run(project, 0);
    }

    @Test
    public void whatIsOfNoEffectIsSaid() throws Exception {
        File project = project();
        domain(
                project,
                "shop",
                "jpa",
                "    jsonview: atuo\n    archTest: yep\n",
                "entity:\n"
                        + root(
                                "Stock",
                                " @index(state)",
                                "state: string(9)",
                                "tenant: long @fk(Depot.tenant, depotFk)",
                                "order-no: string(9)")
                        + root("Depot", "", "tenant: long")
                        + "enumeration:\n  Mark:\n    meta: enum\n    fields: { code: string(!00) }\n    enum: { ONE: A }\n"
                        + "port:\n  Bank:\n    meta: http @url(\"http://localhost\") @timeout(5000)\n    methods:\n"
                        + "      send:\n        meta: '@HttpEndpoint(url=\"/a\", contentType=\"text/plain\")'\n        params: { body: DepotDTO }\n        return: string\n"
                        + "  Idle:\n    meta: http @url(\"http://localhost\")\n");
        String log = run(project, 0);
        for (String said : new String[] {
            "config.jsonview: atuo is none of its values (false, true, auto) - did you mean auto?; false is used",
            "config.archTest: yep is none of its values",
            "Stock @index(state) names no columnList",
            "Stock.order-no: order-no is no name of a field",
            "Mark.code",
            "Bank: @timeout(5000) names none of connect, read, write, response",
            "Bank.send: @HttpEndpoint(url=\"/a\") names no method; POST is used",
            "port Idle has no methods:"
        }) assertTrue(log.contains(said), said + "\n" + log);
        assertFalse(log.contains("depotFk"), log);
        String port = read(find(project, "Bank.java"));
        assertTrue(port.contains("method=\"POST\"") && port.contains("text/plain"), port);
    }

    @Test
    public void theWordsOfTheMetaLineAreReadInAnyCase() throws Exception {
        for (String meta : new String[] {
            "@Expose(pageSize=50)", "@Service(pageSize=50, maxPageSize=100)", "@service(pageSize=50)", "@expose(50)"
        }) {
            File project = project();
            domain(
                    project,
                    "shop",
                    "jpa",
                    "",
                    "entity:\n  Coupon:\n    meta: entity @root " + meta
                            + "\n    fields:\n      couponId: long @id @sequence\n      code: string(9) @search(eq)\n");
            run(project, 0);
            assertNotNull(find(project, "CouponDTO.java"));
            String search = read(find(project, "CouponSrchDTO.java"));
            assertTrue(search.contains("pageSize=50") || search.contains("pageSize = 50"), meta + "\n" + search);
        }
    }

    @Test
    public void aRequiredReferenceIsNotSetToNull() throws Exception {
        for (String required : new String[] {"Post!", "Post @required", "Post @nn", "Post @notnull"}) {
            File project = project();
            domain(
                    project,
                    "shop",
                    "jpa",
                    "",
                    "entity:\n" + root("Post", "", "title: string(9)")
                            + root("Note", "", "post: " + required + " @ManyToOne @onDelete(setNull)"));
            String log = run(project, null);
            assertTrue(log.contains("the reference is required, so it cannot be set to null"), required + "\n" + log);
        }
    }

    private static final String MOVES =
            "enumeration:\n  TripStatus:\n    meta: enum @db(code) @json(code)\n    fields:\n"
                    + "      code: string(8) @code\n    enum:\n      OPEN: OPEN\n      DONE: DONE\n";

    private static final String STATES =
            "    states:\n      status:\n        initial: OPEN\n        finish: OPEN -> DONE\n";

    @Test
    public void twoCommandsAtOnceAreSaidOfAnEntityWithoutAVersion() throws Exception {
        for (String architecture : new String[] {"layered", "ddd"}) {
            for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
                System.setProperty("elasticore.architecture", architecture);
                File project = project();
                domain(
                        project,
                        "shop",
                        mode,
                        "",
                        "entity:\n" + root("Trip", "", "status: TripStatus") + STATES
                                + root("Tour", "", "status: TripStatus", "version: long @jpa:Version") + STATES
                                + MOVES);
                String log = run(project, 0);
                String in = architecture + " " + mode + "\n" + log;
                assertTrue(log.contains("Trip states.status: Trip has no version, so two commands given at once"), in);
                assertFalse(log.contains("Tour has no version"), in);
            }
        }
    }

    @Test
    public void aGraphQlUpdateMaySendAPart() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            System.setProperty("elasticore.language", language);
            File project = project();
            domain(
                    project,
                    "shop",
                    "jpa",
                    "    graphql:\n      enable: true\n",
                    "entity:\n" + root("Guest", "", "name: string(20)!"));
            run(project, 0);
            String controller = text(project, "GuestGraphQlController");
            String valid = "@Argument(\"input\") @Valid @NotNull";
            String create = controller.substring(controller.indexOf("@MutationMapping(\"createGuest\")"));
            assertTrue(create.substring(0, create.indexOf("service.")).contains(valid), controller);
            String update = controller.substring(controller.indexOf("@MutationMapping(\"updateGuest\")"));
            update = update.substring(0, update.indexOf("service."));
            assertTrue(update.contains("@Argument(\"input\") @NotNull"), controller);
        }
    }

    @Test
    public void aReferenceACommandStoresIsChecked() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis", "mongo"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                System.setProperty("elasticore.architecture", "ddd");
                System.setProperty("elasticore.language", language);
                File project = project();
                domain(
                        project,
                        "shop",
                        mode,
                        "",
                        "entity:\n" + root("Guide", "", "name: string(20)")
                                + root("Trip", "", "guide: Guide @ManyToOne", "memo: string(20)")
                                + "    commands:\n      assign:\n        guideId: long!\n      note:\n        text: string(20)\n");
                run(project, 0);
                String service = text(project, "TripCoreService");
                String in = mode + " " + language + "\n" + service;
                String assign = body(service, "assign(");
                int moved = assign.indexOf("entity.assign(");
                int checked = Math.max(assign.indexOf("equireReferences"), assign.indexOf("eferenceCheck"));
                assertTrue(moved > 0 && checked > moved, in);
                assertFalse(body(service, "note(").contains("equireReferences"), in);
            }
        }
    }

    /** From the declaration of a method to its save. */
    private static String body(String source, String method) {
        for (String line : source.split("\n")) {
            if (line.contains(" " + method) && line.trim().endsWith("{")) {
                String from = source.substring(source.indexOf(line));
                int end = from.indexOf("\n    }");
                return end < 0 ? from : from.substring(0, end);
            }
        }
        throw new AssertionError(method + " is not in\n" + source);
    }

    @Test
    public void aSortWithoutASignIsAscending() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                System.setProperty("elasticore.language", language);
                File project = project();
                domain(
                        project,
                        "shop",
                        mode,
                        "  interface:\n    sortable: io.acme.shop.base.SortableObject\n",
                        "entity:\n" + root("Guest", "", "name: string(20) @search(like)"));
                run(project, 0);
                try (Stream<Path> all = Files.walk(project.toPath())) {
                    Path p = all.filter(x -> x.getFileName().toString().startsWith("SortableObject."))
                            .sorted()
                            .findFirst()
                            .orElse(null);
                    if (p == null) continue;
                    String sort = read(p);
                    assertTrue(sort.contains("Without a sign, ascending"), sort);
                    assertFalse(sort.contains("param.endsWith("), sort);
                    written++;
                }
            }
        }
        assertTrue(written > 0, "no SortableObject was written");
    }

    private int written;

    private static String text(File root, String name) throws IOException {
        try (Stream<Path> all = Files.walk(root.toPath())) {
            Path p = all.filter(x -> x.getFileName().toString().startsWith(name + "."))
                    .sorted()
                    .findFirst()
                    .orElse(null);
            assertNotNull(p, name + " was not written");
            return read(p);
        }
    }

    // ---- a project ------------------------------------------------------------------------

    private File project() throws IOException {
        File dir = Files.createTempDirectory("elcore-lost").toFile();
        projects.add(dir);
        return dir;
    }

    private static void domain(File project, String name, String mode, String config, String model) throws IOException {
        File blueprint = new File(project, "src/main/resources/blueprint/" + name);
        new File(blueprint, "model").mkdirs();
        String env = "elasticore:\n  enable: true\n  config:\n    domainName: " + name
                + "\n    framework: springboot\n    mode: " + mode + "\n    j2ee: jakarta\n" + config
                + "  namespace:\n    base: io.acme." + name + "\n";
        Files.write(new File(blueprint, "env.yml").toPath(), env.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
    }

    /** Runs the generator; expected is its exit code, null for any that is no success. */
    private static String run(File project, Integer expected) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        PrintStream err = System.err;
        PrintStream both = new PrintStream(bytes, true, "UTF-8");
        System.setOut(both);
        System.setErr(both);
        int code;
        try {
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            System.setProperty("elasticore.rules.v3", "true");
            code = CheckedRun.run();
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        if (expected == null) assertNotEquals(0, code, log);
        else assertEquals(expected.intValue(), code, log);
        return log;
    }

    private static Path find(File project, String name) throws IOException {
        try (Stream<Path> all = Files.walk(new File(project, "src/main").toPath())) {
            Path p = all.filter(x -> x.getFileName().toString().equals(name))
                    .findFirst()
                    .orElse(null);
            assertNotNull(p, name + " was not written");
            return p;
        }
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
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
