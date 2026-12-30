package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * elcoreDdl --squash: the migrations a session of small changes left, not committed yet, made into the one the
 * same change would have been in one step - and what it does not touch: a committed migration, one the developer
 * edited or wrote, a history git does not keep.
 */
public class MigrationSquashTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.rules.force",
        "elasticore.rules.v3",
        "elasticore.ddl.only",
        "elasticore.ddl.now",
        "elasticore.ddl.baseline",
        "elasticore.architecture",
        "elasticore.language",
        DdlConfig.DATABASES,
        DdlConfig.COMMENTS,
        DdlConfig.MIGRATION,
        DdlConfig.ERD,
        DdlConfig.ERD_DIR,
        DdlConfig.SQUASH
    };

    private static final String[] ALL = {"h2", "postgresql", "oracle", "sqlserver"};

    private static final String MIGRATION = "src/main/resources/db/migration";

    private final String[] saved = new String[KEYS.length];
    private final List<File> projects = new ArrayList<File>();

    @BeforeEach
    void setUp() {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
        System.setProperty(DdlConfig.DATABASES, String.join(",", ALL));
        System.setProperty(DdlConfig.MIGRATION, "flyway");
    }

    @AfterEach
    void clean() throws IOException {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        for (File p : projects) delete(p.toPath());
    }

    /** An entity with these fields beside its key and name. */
    private static String model(String... fields) {
        List<String> lines = new ArrayList<String>(Arrays.asList(
                "entity:",
                "  Customer:",
                "    meta: entity @expose(20) @access(*=public) @Index(name=\"ix_customer_name\", columnList=\"name\")",
                "    fields:",
                "      customerId: long @id @sequence",
                "      name: string(30)!"));
        for (String f : fields) lines.add("      " + f);
        lines.add("");
        return String.join("\n", lines);
    }

    @ParameterizedTest
    @CsvSource({"jpa,java", "jpa,kotlin", "mybatis,java"})
    public void aSessionsMigrationsBecomeTheOneOfTheWholeChange(String mode, String language) throws Exception {
        System.setProperty("elasticore.language", language);
        String last = model("remark: string(50)", "grade: int", "channel: string(10)!");
        File project = committed(mode, model("nickname: string(20)"));
        build(project, model("nickname: string(20)", "memo: string(50)"), "20260102000001");
        build(project, model("nickname: string(20)", "remark: string(50)"), "20260102000002");
        build(project, last, "20260102000003");
        String state = read(new File(project, MIGRATION + "/schema-state.json"));
        for (String db : ALL) assertEquals(4, names(project, db).length, db);

        String log = squash(project, "20260102000004", 0);

        // The same change made in one step, in a project of its own.
        File once = committed(mode, model("nickname: string(20)"));
        build(once, last, "20260102000004");
        for (String db : ALL) {
            assertArrayEquals(names(once, db), names(project, db), db);
            String one = names(project, db)[1];
            assertEquals(read(once, db, one), read(project, db, one), db);
            assertFalse(read(project, db, one).contains("memo"), "a column of a step in between: " + db);
        }
        // What the model needs did not change, so the state did not either: the next build writes nothing.
        assertEquals(state, read(new File(project, MIGRATION + "/schema-state.json")));
        build(project, last, "20260102000005");
        assertEquals(2, names(project, "h2").length);
        // What waits for review is said again, for the file it is in now.
        assertTrue(log.contains("REVIEW " + MIGRATION + "/*/V20260102000004: customer.channel is required"), log);
        assertTrue(log.contains("12 not committed -> 4"), log);
        // The replaced ones are kept.
        File kept = new File(project, "build/elasticore/ddl/squashed/20260102000004/" + MIGRATION + "/oracle");
        assertEquals(3, kept.list().length);

        // Again: it is one already.
        assertTrue(squash(project, "20260102000006", 0).contains("nothing to squash"));
        assertTrue(new File(project, MIGRATION + "/h2").list().length == 2);
    }

    /** With ddl comments, what the columns hold is in the one migration as it was in the ones it replaces. */
    @Test
    public void theCommentsOfTheColumnsStay() throws Exception {
        System.setProperty(DdlConfig.COMMENTS, "true");
        String before = model("nickname: string(20) -- what friends say");
        String last = model("nickname: string(20)", "memo: string(50) -- a note", "grade: int -- one to five");
        File project = committed("jpa", before);
        build(project, model("nickname: string(20)", "memo: string(50) -- a memo"), "20260102000001");
        build(project, last, "20260102000002");
        squash(project, "20260102000003", 0);
        File once = committed("jpa", before);
        build(once, last, "20260102000003");
        for (String db : ALL) {
            String one = names(project, db)[1];
            assertEquals(read(once, db, one), read(project, db, one), db);
            assertTrue(read(project, db, one).contains("a note"), read(project, db, one));
        }

        // The labels alone, and the last one of the table: a migration of its own, and not none.
        File labels = committed("jpa", before);
        build(labels, model("nickname: string(20)"), "20260102000001");
        String said = read(labels, "postgresql", names(labels, "postgresql")[1]);
        squash(labels, "20260102000002", 0);
        assertEquals(2, names(labels, "postgresql").length);
        assertTrue(said.contains("COMMENT ON COLUMN"), said);
        assertTrue(read(labels, "postgresql", names(labels, "postgresql")[1]).contains("COMMENT ON COLUMN"));
    }

    /** The names of the DSL are given to the columns of enumerations once: that migration is committed as it is. */
    @Test
    public void theUpgradeOfTheColumnsIsNotSquashed() throws Exception {
        String enumeration =
                "enumeration:\n  Role:\n    meta: enum @db(code)\n    fields:\n      code: string(3)\n    enum:\n"
                        + "      ADMIN: ADM\n";
        String last = model("role: Role @column(rank)", "rank: Role @column(role)", "memo: string(50)") + enumeration;
        File project = committed("jpa", model("role: Role", "rank: Role") + enumeration);
        build(project, model("role: Role", "rank: Role", "memo: string(50)") + enumeration, "20260102000001");
        build(project, last, "20260102000002");
        String[] made = names(project, "h2");
        String log = squash(project, "20260102000003", 1);
        assertTrue(log.contains("commit them as they are, and squash what comes after"), log);
        assertArrayEquals(made, names(project, "h2"));

        commit(project);
        build(project, last.replace("memo: string(50)", "remark: string(50)"), "20260103000001");
        build(project, last.replace("memo: string(50)", "note: string(50)"), "20260103000002");
        squash(project, "20260103000003", 0);
        for (String db : ALL) {
            assertEquals(4, names(project, db).length, db);
            assertFalse(read(project, db, names(project, db)[3]).contains("rank"), db);
        }
        build(project, last.replace("memo: string(50)", "note: string(50)"), "20260103000004");
        assertEquals(4, names(project, "h2").length);
    }

    @Test
    public void aHistoryNotCommittedAtAllBecomesItsFirstMigration() throws Exception {
        File project = project("jpa", model());
        git(project, "init", "-q");
        build(project, model(), "20260101000000");
        build(project, model("memo: string(50)"), "20260101000001");
        build(project, model("remark: string(50)"), "20260101000002");

        squash(project, "20260101000003", 0);

        File once = project("jpa", model("remark: string(50)"));
        build(once, model("remark: string(50)"), "20260101000003");
        for (String db : ALL) {
            assertArrayEquals(new String[] {"V20260101000003__init.sql"}, names(project, db), db);
            assertEquals(
                    read(once, db, "V20260101000003__init.sql"), read(project, db, "V20260101000003__init.sql"), db);
        }
    }

    @Test
    public void aDatabaseAddedInTheSessionStartsWithOneFirstMigration() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        File project = committed("jpa", model());
        System.setProperty(DdlConfig.DATABASES, "h2,oracle");
        build(project, model("memo: string(50)"), "20260102000001");
        build(project, model("remark: string(50)"), "20260102000002");

        squash(project, "20260102000003", 0);

        assertArrayEquals(
                new String[] {"V20260101000000__init.sql", "V20260102000003__add_customer_remark.sql"},
                names(project, "h2"));
        assertArrayEquals(new String[] {"V20260102000003__init.sql"}, names(project, "oracle"));
    }

    @Test
    public void aChangeTakenBackLeavesNoMigration() throws Exception {
        String without = model().replace(" @Index(name=\"ix_customer_name\", columnList=\"name\")", "");
        File project = committed("jpa", without);
        build(project, model(), "20260102000001");
        build(project, without, "20260102000002");
        assertEquals(3, names(project, "h2").length);

        String log = squash(project, "20260102000003", 0);

        for (String db : ALL) assertArrayEquals(new String[] {"V20260101000000__init.sql"}, names(project, db), db);
        assertTrue(log.contains("8 not committed -> 0"), log);
    }

    @Test
    public void aCommittedMigrationIsNotTouched() throws Exception {
        File project = committed("jpa", model());
        build(project, model("memo: string(50)"), "20260102000001");
        commit(project);
        String memo = read(project, "h2", names(project, "h2")[1]);
        build(project, model("memo: string(50)", "a: int"), "20260103000001");
        build(project, model("memo: string(50)", "b: int"), "20260103000002");

        squash(project, "20260103000003", 0);

        assertArrayEquals(
                new String[] {
                    "V20260101000000__init.sql",
                    "V20260102000001__add_customer_memo.sql",
                    "V20260103000003__add_customer_b.sql"
                },
                names(project, "h2"));
        assertEquals(memo, read(project, "h2", names(project, "h2")[1]));
    }

    @Test
    public void anEditedMigrationStopsItAndDeletingTheFileLetsItGoOn() throws Exception {
        File project = committed("jpa", model());
        build(project, model("a: int"), "20260102000001");
        build(project, model("a: int", "b: int"), "20260102000002");
        File edited = new File(project, MIGRATION + "/oracle/V20260102000001__add_customer_a.sql");
        Files.write(edited.toPath(), (read(edited) + "UPDATE customer SET a = 1;\n").getBytes(StandardCharsets.UTF_8));
        String[] before = names(project, "h2");

        String log = squash(project, "20260102000003", 1);

        assertTrue(
                log.contains("oracle/V20260102000001__add_customer_a.sql was edited after ElastiCORE wrote it"), log);
        assertTrue(log.contains("no migration was changed"), log);
        assertArrayEquals(before, names(project, "h2"), "a database before the refused one was changed");

        // As it says: the file deleted, the new migration has the file's change of the model too.
        assertTrue(edited.delete());
        squash(project, "20260102000003", 0);
        String[] oracle = names(project, "oracle");
        assertEquals(2, oracle.length);
        String one = read(project, "oracle", oracle[1]);
        assertTrue(one.contains("ADD (a ") && one.contains("ADD (b "), one);

        // Line endings an editor or git changed are not an edit.
        build(project, model("a: int", "b: int", "c: int"), "20260102000004");
        File c = new File(project, MIGRATION + "/h2/V20260102000004__add_customer_c.sql");
        Files.write(c.toPath(), read(c).replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8));
        squash(project, "20260102000005", 0);
        assertEquals(2, names(project, "h2").length);
    }

    @Test
    public void aStateCommittedApartFromItsMigrationIsRefused() throws Exception {
        // git commit -a: the state, which git knows, and not the new file.
        File project = committed("jpa", model());
        build(project, model("a: int"), "20260102000001");
        git(project, "add", "-u");
        commitStaged(project);
        String log = squash(project, "20260102000002", 1);
        assertTrue(log.contains("one was committed without the other"), log);
        assertEquals(2, names(project, "h2").length, "the only migration of the column was taken away");

        // With a step more on top: the first one would be lost all the same.
        build(project, model("a: int", "b: int"), "20260102000003");
        squash(project, "20260102000004", 1);
        assertEquals(3, names(project, "h2").length);

        // Committed together, as it says, it goes on.
        commit(project);
        build(project, model("a: int", "c: int"), "20260102000005");
        build(project, model("a: int", "d: int"), "20260102000006");
        squash(project, "20260102000007", 0);
        assertEquals(4, names(project, "h2").length);
    }

    @Test
    public void aMigrationCommittedApartFromItsStateIsRefused() throws Exception {
        File project = committed("jpa", model());
        build(project, model("a: int"), "20260102000001");
        git(project, "add", MIGRATION + "/h2");
        commitStaged(project);
        String log = squash(project, "20260102000002", 1);
        assertTrue(log.contains("migrations in " + MIGRATION + "/h2 of different builds"), log);
        assertEquals(2, names(project, "h2").length);
        commit(project);

        // The one a squash wrote, too.
        build(project, model("a: int", "b: int"), "20260103000001");
        build(project, model("a: int", "c: int"), "20260103000002");
        squash(project, "20260103000003", 0);
        git(
                project,
                "add",
                MIGRATION + "/h2",
                MIGRATION + "/oracle",
                MIGRATION + "/postgresql",
                MIGRATION + "/sqlserver");
        commitStaged(project);
        assertTrue(squash(project, "20260103000004", 1).contains("of different builds"));
        assertEquals(3, names(project, "h2").length);
    }

    @Test
    public void anOpenMigrationBeforeACommittedOneStays() throws Exception {
        // The developer's own, committed, fills the column an open one adds: a later version would run after it.
        System.setProperty(DdlConfig.DATABASES, "h2");
        File project = committed("jpa", model());
        build(project, model("a: int"), "20260102000001");
        File mine = new File(project, MIGRATION + "/h2/V20260102000002__mine.sql");
        Files.write(mine.toPath(), "UPDATE customer SET a = 1;\n".getBytes(StandardCharsets.UTF_8));
        git(project, "add", MIGRATION + "/h2/" + mine.getName());
        commitStaged(project);
        build(project, model("a: int", "b: int"), "20260102000003");

        String log = squash(project, "20260102000004", 1);

        assertTrue(log.contains("V20260102000002__mine.sql is committed and comes after"), log);
        assertEquals(4, names(project, "h2").length);
    }

    @Test
    public void versionsAreComparedAsFlywayOrdersThem() {
        assertTrue(MigrationSquash.compareVersions("V1.2__a.sql", "V1.10__b.sql") < 0);
        assertTrue(MigrationSquash.compareVersions("V9__a.sql", "V20260102000001__b.sql") < 0);
        assertTrue(MigrationSquash.compareVersions("V2__a.sql", "V1_9__b.sql") > 0);
        assertEquals(0, MigrationSquash.compareVersions("V1__a.sql", "V1.0__b.sql"));
        assertEquals(0, MigrationSquash.compareVersions("Vx__a.sql", "V0__b.sql"));
    }

    @Test
    public void oneHistoryRefusedLeavesTheOthersToo() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        File project = project("jpa", model());
        File billing = new File(project, "src/main/resources/blueprint/billing");
        assertTrue(new File(billing, "model").mkdirs());
        Files.write(
                new File(billing, "env.yml").toPath(),
                read(new File(project, "src/main/resources/blueprint/shop/env.yml"))
                        .replace("shop", "billing")
                        .replace(
                                "    j2ee: jakarta\n",
                                "    j2ee: jakarta\n    ddl:\n      separate: true\n      databases: [oracle]\n"
                                        + "      migration: flyway\n")
                        .getBytes(StandardCharsets.UTF_8));
        File invoice = new File(billing, "model/model.yml");
        Files.write(invoice.toPath(), model().replace("ustomer", "harge").getBytes(StandardCharsets.UTF_8));
        git(project, "init", "-q");
        build(project, model(), "20260101000000");
        commit(project);
        for (String step : new String[] {"a: int", "b: int"}) {
            Files.write(
                    invoice.toPath(), model(step).replace("ustomer", "harge").getBytes(StandardCharsets.UTF_8));
            build(project, model(step), step.startsWith("a") ? "20260102000001" : "20260102000002");
        }
        File oracle = new File(project, "src/main/resources/db/billing/migration/oracle");
        File edited = null;
        for (File f : oracle.listFiles()) if (f.getName().startsWith("V20260102000001__")) edited = f;
        String was = read(edited);
        Files.write(edited.toPath(), (was + "-- mine\n").getBytes(StandardCharsets.UTF_8));

        String log = squash(project, "20260102000003", 1);
        assertTrue(log.contains("was edited after ElastiCORE wrote it"), log);
        assertEquals(3, names(project, "h2").length, "the project's history was changed beside a refused one");
        assertEquals(3, oracle.list().length);

        Files.write(edited.toPath(), was.getBytes(StandardCharsets.UTF_8));
        squash(project, "20260102000004", 0);
        assertEquals(2, names(project, "h2").length);
        assertEquals(2, oracle.list().length);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS) // another system deletes a file that is open
    public void aFileThatCannotBeReplacedLeavesAllAsTheyWere() throws Exception {
        File project = committed("jpa", model());
        build(project, model("a: int"), "20260102000001");
        build(project, model("b: int"), "20260102000002");
        String[] before = names(project, "h2");
        File held = new File(project, MIGRATION + "/sqlserver/" + names(project, "sqlserver")[2]);
        try (FileInputStream open = new FileInputStream(held)) {
            assertTrue(open.read() >= 0);
            String log = squash(project, "20260102000003", 1);
            assertTrue(log.contains("are as they were"), log);
        }
        assertArrayEquals(before, names(project, "h2"));
        assertEquals(3, names(project, "sqlserver").length);
        squash(project, "20260102000004", 0);
        for (String db : ALL) assertEquals(2, names(project, db).length, db);
    }

    @Test
    public void aMigrationOfTheDevelopersOwnStopsIt() throws Exception {
        File project = committed("jpa", model());
        build(project, model("a: int"), "20260102000001");
        File mine = new File(project, MIGRATION + "/h2/V20260102000002__mine.sql");
        Files.write(mine.toPath(), "UPDATE customer SET a = 1;\n".getBytes(StandardCharsets.UTF_8));

        String log = squash(project, "20260102000003", 1);

        assertTrue(log.contains("h2/V20260102000002__mine.sql is not known to be ElastiCORE's"), log);
        assertEquals(3, names(project, "h2").length);
    }

    @ParameterizedTest
    @ValueSource(strings = {"no repository", "ignored"})
    public void whatGitDoesNotKeepIsNotSquashed(String how) throws Exception {
        File project = project("jpa", model());
        if (how.equals("ignored")) {
            git(project, "init", "-q");
            Files.write(new File(project, ".gitignore").toPath(), "db/\n".getBytes(StandardCharsets.UTF_8));
        }
        build(project, model(), "20260101000000");
        build(project, model("a: int"), "20260101000001");

        String log = squash(project, "20260101000002", 1);

        assertTrue(log.contains(how.equals("ignored") ? "is ignored by git" : "is not in a git repository"), log);
        assertEquals(2, names(project, "h2").length);
    }

    @Test
    public void aBaselineNotCommittedYetIsRefused() throws Exception {
        // The project's own history, committed; the state that takes it over is not.
        System.setProperty(DdlConfig.DATABASES, "h2");
        File project = project("jpa", model());
        File own = new File(project, MIGRATION + "/h2");
        assertTrue(own.mkdirs());
        Files.write(new File(own, "V1__mine.sql").toPath(), "-- mine\n".getBytes(StandardCharsets.UTF_8));
        git(project, "init", "-q");
        commit(project);
        System.setProperty("elasticore.ddl.baseline", "");
        build(project, model(), "20260101000000");
        System.clearProperty("elasticore.ddl.baseline");
        build(project, model("a: int"), "20260101000001");

        String log = squash(project, "20260101000002", 1);
        assertTrue(log.contains("-PddlBaseline) and is not committed yet"), log);
        assertEquals(2, names(project, "h2").length);
    }

    @Test
    public void aDomainWithADatabaseOfItsOwnHasItsOwn() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        File project = project("jpa", model());
        File env = new File(project, "src/main/resources/blueprint/shop/env.yml");
        Files.write(
                env.toPath(),
                read(env)
                        .replace(
                                "    j2ee: jakarta\n",
                                "    j2ee: jakarta\n    ddl:\n      separate: true\n      databases: [oracle]\n"
                                        + "      migration: flyway\n")
                        .getBytes(StandardCharsets.UTF_8));
        git(project, "init", "-q");
        build(project, model(), "20260101000000");
        commit(project);
        build(project, model("a: int"), "20260102000001");
        build(project, model("b: int"), "20260102000002");

        squash(project, "20260102000003", 0);

        String[] oracle = new File(project, "src/main/resources/db/shop/migration/oracle").list();
        Arrays.sort(oracle);
        assertArrayEquals(new String[] {"V20260101000000__init.sql", "V20260102000003__add_customer_b.sql"}, oracle);
    }

    @Test
    public void withoutMigrationsOrWithTheDiagramsItSaysSo() throws Exception {
        System.setProperty(DdlConfig.MIGRATION, "none");
        File project = project("jpa", model());
        build(project, model(), "20260101000000");
        assertTrue(squash(project, "20260101000001", 1).contains("there is nothing to squash"));

        System.setProperty(DdlConfig.ERD, "true");
        assertTrue(squash(project, "20260101000001", 1).contains("--erd or --squash, one at a time"));
    }

    // ---- helpers -----------------------------------------------------------------

    /** A project whose first migrations are committed. */
    private File committed(String mode, String model) throws Exception {
        File project = project(mode, model);
        git(project, "init", "-q");
        build(project, model, "20260101000000");
        commit(project);
        return project;
    }

    private File project(String mode, String model) throws IOException {
        File dir = Files.createTempDirectory("elcore-squash").toFile();
        projects.add(dir);
        File blueprint = new File(dir, "src/main/resources/blueprint/shop");
        assertTrue(new File(blueprint, "model").mkdirs());
        Files.write(
                new File(blueprint, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: shop",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.shop",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    /** elcore3 with this model, at this time. */
    private void build(File project, String model, String now) throws Exception {
        Files.write(
                new File(project, "src/main/resources/blueprint/shop/model/model.yml").toPath(),
                model.getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", now);
        System.setProperty("elasticore.rules.force", "true");
        run(project, 0);
    }

    /** elcoreDdl --squash, as the task runs it. */
    private String squash(File project, String now, int expected) throws Exception {
        System.setProperty("elasticore.ddl.now", now);
        System.setProperty("elasticore.ddl.only", "true");
        System.setProperty(DdlConfig.SQUASH, "true");
        try {
            return run(project, expected);
        } finally {
            System.clearProperty("elasticore.ddl.only");
            System.clearProperty(DdlConfig.SQUASH);
        }
    }

    private String run(File project, int expected) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = System.out;
        PrintStream err = System.err;
        PrintStream both = new PrintStream(bytes, true, "UTF-8");
        System.setOut(both);
        System.setErr(both);
        int code;
        try {
            System.setProperty("elasticore.base.path", project.getAbsolutePath());
            code = CheckedRun.run();
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        assertEquals(expected, code, log);
        return log;
    }

    private static void commit(File project) throws Exception {
        git(project, "add", "-A");
        commitStaged(project);
    }

    private static void commitStaged(File project) throws Exception {
        git(
                project,
                "-c",
                "user.name=test",
                "-c",
                "user.email=test@localhost",
                "-c",
                "commit.gpgsign=false",
                "commit",
                "-q",
                "-m",
                "as it is");
    }

    private static void git(File dir, String... args) throws Exception {
        List<String> command = new ArrayList<String>(Arrays.asList("git", "-C", dir.getAbsolutePath()));
        command.addAll(Arrays.asList(args));
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        try (InputStream in = p.getInputStream()) {
            byte[] buffer = new byte[4096];
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) said.write(buffer, 0, n);
        }
        assertEquals(0, p.waitFor(), command + ": " + new String(said.toByteArray(), StandardCharsets.UTF_8));
    }

    private static String[] names(File project, String db) {
        String[] names = new File(project, MIGRATION + "/" + db).list();
        if (names == null) return new String[0];
        Arrays.sort(names);
        return names;
    }

    private static String read(File project, String db, String name) throws IOException {
        return read(new File(project, MIGRATION + "/" + db + "/" + name));
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static void delete(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> all = Files.walk(root)) {
            List<Path> paths = new ArrayList<Path>();
            all.forEach(paths::add);
            for (int i = paths.size() - 1; i >= 0; i--) {
                // git writes its objects read-only, which Windows does not delete.
                paths.get(i).toFile().setWritable(true);
                Files.deleteIfExists(paths.get(i));
            }
        }
    }
}
