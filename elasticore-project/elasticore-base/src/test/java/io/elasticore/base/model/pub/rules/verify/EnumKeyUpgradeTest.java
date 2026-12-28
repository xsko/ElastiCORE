package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.ColumnType;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.EnumKeyCodes;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.Table;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The rows made before 3.1 whose key is an enumeration have the constant's number: the build that gives the key its code, the
 * check before it and the next migration say what to run, and it is run here.
 */
public class EnumKeyUpgradeTest {

    /** A member and an entity without a service, which 3.0 generated so that they compiled; and a key of two fields. */
    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Pupil:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      pupilId: long @id @sequence",
            "      marks: List<Mark> @OneToMany(mappedBy=\"pupil\") @dtype(List<MarkDTO>)",
            "  Mark:",
            "    meta: entity @aggregate(Pupil) @dto",
            "    fields:",
            "      subject: Kind @id",
            "      pupil: Pupil @ManyToOne",
            "  Topic:",
            "    meta: entity @audited",
            "    fields:",
            "      kind: Kind @id",
            "      label: string(20)",
            "  Remark:",
            "    meta: entity",
            "    fields:",
            "      remarkId: long @id @sequence",
            "      topic: Topic @ManyToOne",
            "  Rack:",
            "    meta: entity",
            "    fields:",
            "      level: Level @id",
            "  Slot:",
            "    meta: entity",
            "    fields:",
            "      kind: Kind @id",
            "      no: int @id",
            "  Plain:",
            "    meta: entity",
            "    fields:",
            "      tone: Tone @id",
            "enumeration:",
            "  Kind:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(3) @code",
            "      label: string(20)",
            "    enum:",
            "      WOOD: WOD, Wood",
            "      IRON: IRN, Iron",
            "  Level:",
            "    meta: enum @db(no)",
            "    fields:",
            "      no: int",
            "      label: string(20)",
            "    enum:",
            "      LOW: 10, low",
            "      HIGH: 20, high",
            "  Tone:",
            "    meta: enum",
            "    fields:",
            "      label: string(20)",
            "    enum:",
            "      SOFT: soft",
            "");

    private static final String SAID = "[elcore3] A key that is an enumeration is kept by its code from this build on";
    private static final String COLUMNS = "Topic.kind: remark.topic_kind, topic.kind, topic_aud.kind";
    private static final String BY_HIBERNATE =
            "-- H2, the column is a number; it fits a text with the number in it too";
    private static final String BY_SCRIPT =
            "-- H2, the column is a text with the number in it, and the foreign keys are called fk_...";

    /** Puts back what 3.0 wrote: the converter alone, which Hibernate does not apply to an id. The base of the merge too. */
    private static void asBefore(GeneratedProject p) throws IOException {
        asBefore(p, 4); // Mark, Topic, Rack, Slot
    }

    private static void asBefore(GeneratedProject p, int classes) throws IOException {
        GeneratedCache cache = GeneratedCache.load(p.project);
        int changed = 0;
        for (String path : new ArrayList<String>(cache.paths())) {
            String text = cache.get(path);
            if (!text.contains("EnumKeyType") || text.contains("class SlotIdentity")) continue;
            String before = text.replaceAll(
                    "@Convert\\(disableConversion = true\\)(\\s+)@org\\.hibernate\\.annotations\\.Type\\([^\\n]*EnumKeyType(?:\\.class|::class)\\)((?:\\s+@[^\\n]*)*\\s+(?:private (\\w+) |open var \\w+: (\\w+)))",
                    "@Convert(converter = $3$4.EntityConverter)$2");
            before = before.replace(
                    ".EntityConverter)", path.endsWith(".kt") ? ".EntityConverter::class)" : ".EntityConverter.class)");
            // Mapped by orm.xml the class had no annotation there.
            before =
                    before.replaceAll("(?:[ \\t]*@[^\\n]*\\n)*[ \\t]*@org\\.hibernate[^\\n]*EnumKeyType[^\\n]*\\n", "");
            assertFalse(before.contains("EnumKeyType"), before);
            cache.put(path, before);
            Files.write(new File(p.project, path).toPath(), before.getBytes(StandardCharsets.UTF_8));
            changed++;
        }
        cache.save();
        assertEquals(classes, changed);
    }

    private static String line(String text, String start) {
        int at = text.indexOf(start);
        assertTrue(at >= 0, start + " in " + text);
        return text.substring(at, text.indexOf('\n', at));
    }

    /** The statements below a heading, up to the next line that is none. */
    private static List<String> statements(String log, String heading) {
        List<String> out = new ArrayList<String>();
        String text = log.substring(log.indexOf(line(log, heading)));
        for (String l : text.substring(text.indexOf('\n') + 1).split("\\r?\\n")) {
            if (!l.endsWith(";")) break;
            out.add(l.substring(0, l.length() - 1));
        }
        return out;
    }

    private static void execute(Connection c, List<String> statements) throws SQLException {
        try (Statement s = c.createStatement()) {
            for (String sql : statements) s.execute(sql);
        }
    }

    private static String rows(Connection c, String sql) throws SQLException {
        List<String> out = new ArrayList<String>();
        try (Statement s = c.createStatement();
                ResultSet r = s.executeQuery(sql)) {
            while (r.next()) out.add(r.getString(1));
        }
        return String.join(",", out);
    }

    /** The project's own script, a statement each. */
    private static List<String> script(String sql) {
        List<String> out = new ArrayList<String>();
        for (String s : sql.replaceAll("(?m)^--.*$", "").split(";"))
            if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    private static final List<String> KEYED = Arrays.asList(
            "SELECT kind FROM topic ORDER BY 1",
            "SELECT kind FROM topic_aud ORDER BY 1",
            "SELECT topic_kind FROM remark ORDER BY 1",
            "SELECT subject FROM mark ORDER BY 1");

    @Test
    public void theBuildSaysOnceWhatToRun() throws Exception {
        for (String[] of : new String[][] {
            {"layered", "java", ""},
            {"ddd", "java", ""},
            {"hexagonal", "kotlin", ""},
            {"layered", "java", "    mapping: xml\n"}
        }) {
            String at = String.join(" ", of);
            // A part of a key of several fields had the code in Java with annotations, and the number otherwise.
            boolean number = of[1].equals("kotlin") || !of[2].isEmpty();
            try (GeneratedProject p = GeneratedProject.ok(of[0], of[1], "jpa", of[2], MODEL)) {
                assertFalse(p.log.contains(SAID), at + ": a new project has no rows");
                assertFalse(p.again("elasticore.ddl.databases=h2").log.contains(SAID), at);
                asBefore(p);
                String log = p.again("elasticore.ddl.databases=h2").log;
                String said = line(log, SAID);
                // Of one key in the order the classes are read, and orm.xml has an order of its own.
                String topic = said.substring(said.indexOf("Topic.kind: ")).split(";|\\. ")[0];
                for (String column : new String[] {"topic.kind", "topic_aud.kind", "remark.topic_kind"})
                    assertTrue(topic.contains(" " + column), at + topic);
                assertTrue(said.contains("Mark.subject: mark.subject"), at + said);
                assertTrue(said.contains("Rack.level: rack.level"), at + said);
                assertEquals(number, said.contains("Slot.kind: slot.kind"), at + "\n" + said);
                assertEquals(number, said.contains("slot"), at + "\n" + said);
                assertFalse(said.contains("plain"), at + "\n" + said);
                assertTrue(log.contains("-- Whether there is anything to do: SELECT DISTINCT "), at + log);
                assertFalse(p.again("elasticore.ddl.databases=h2").log.contains(SAID), at + ": once");

                // The tables of the project's script, with the rows 3.0 wrote.
                try (Connection c = DriverManager.getConnection("jdbc:h2:mem:")) {
                    execute(c, script(p.named("schema-h2.sql")));
                    execute(
                            c,
                            Arrays.asList(
                                    "INSERT INTO topic (kind) VALUES ('0'), ('1')",
                                    "INSERT INTO revinfo (revtstmp) VALUES (1)",
                                    "INSERT INTO topic_aud (kind, rev) VALUES ('0', 1), ('1', 1)",
                                    "INSERT INTO remark (remark_id, topic_kind) VALUES (1, '1'), (2, '0'), (3, NULL)",
                                    "INSERT INTO mark (subject) VALUES ('0'), ('1'), ('X')",
                                    "INSERT INTO rack (level) VALUES (0), (1)",
                                    "INSERT INTO slot (kind, no) VALUES (" + (number ? "'1'" : "'IRN'") + ", 1)"));
                    // Twice: the second time finds nothing to change.
                    execute(c, statements(log, BY_SCRIPT));
                    execute(c, statements(log, BY_SCRIPT));
                    for (String sql : KEYED.subList(0, 2)) assertEquals("IRN,WOD", rows(c, sql), at + sql);
                    assertEquals("null,IRN,WOD", rows(c, KEYED.get(2)), at);
                    assertEquals("IRN,WOD,X", rows(c, KEYED.get(3)), at + ": what is no number stays");
                    assertEquals("10,20", rows(c, "SELECT level FROM rack ORDER BY 1"), at);
                    assertEquals("IRN", rows(c, "SELECT kind FROM slot"), at);
                    assertThrows(
                            SQLException.class,
                            () -> execute(
                                    c,
                                    Collections.singletonList(
                                            "INSERT INTO remark (remark_id, topic_kind) VALUES (9, 'ZZZ')")),
                            at + ": the foreign key is there again");
                }

                // Those Hibernate made: numbers, checked, with keys of its own names. After a start of the new code
                // with
                // ddl-auto: update they are texts, the number still in them.
                for (String type : new String[] {"TINYINT", "VARCHAR(3)"})
                    try (Connection c = DriverManager.getConnection("jdbc:h2:mem:")) {
                        execute(
                                c,
                                Arrays.asList(
                                        "CREATE TABLE topic (kind " + type
                                                + " NOT NULL CHECK (kind BETWEEN 0 AND 1), label VARCHAR(20), PRIMARY KEY (kind))",
                                        "CREATE TABLE topic_aud (kind " + type
                                                + " NOT NULL, rev INTEGER NOT NULL, label VARCHAR(20), PRIMARY KEY (rev, kind))",
                                        "CREATE TABLE remark (remark_id BIGINT NOT NULL, topic_kind " + type
                                                + " CHECK (topic_kind BETWEEN 0 AND 1), PRIMARY KEY (remark_id))",
                                        "ALTER TABLE remark ADD CONSTRAINT FKdeadbeef FOREIGN KEY (topic_kind) REFERENCES topic",
                                        "CREATE TABLE mark (subject " + type + " NOT NULL, PRIMARY KEY (subject))",
                                        "CREATE TABLE rack (level TINYINT NOT NULL, PRIMARY KEY (level))",
                                        "CREATE TABLE slot (kind " + (number ? type : "VARCHAR(3)")
                                                + " NOT NULL, no INTEGER NOT NULL, PRIMARY KEY (kind, no))",
                                        "INSERT INTO slot (kind, no) VALUES (" + (number ? "1" : "'IRN'") + ", 1)",
                                        "INSERT INTO topic (kind) VALUES (0), (1)",
                                        "INSERT INTO topic_aud (kind, rev) VALUES (0, 1), (1, 1)",
                                        "INSERT INTO remark (remark_id, topic_kind) VALUES (1, 1), (2, 0), (3, NULL)",
                                        "INSERT INTO mark (subject) VALUES (0), (1)",
                                        "INSERT INTO rack (level) VALUES (0), (1)"));
                        execute(c, statements(log, BY_HIBERNATE));
                        for (String sql : KEYED)
                            assertEquals("IRN,WOD", rows(c, sql).replace("null,", ""), at + sql);
                        assertEquals("IRN", rows(c, "SELECT kind FROM slot"), at);
                        assertEquals("10,20", rows(c, "SELECT level FROM rack ORDER BY 1"), at);
                        assertThrows(
                                SQLException.class,
                                () -> execute(c, Collections.singletonList("INSERT INTO topic (kind) VALUES ('IRN')")),
                                at + ": the key is one again");
                        assertThrows(
                                SQLException.class,
                                () -> execute(
                                        c,
                                        Collections.singletonList(
                                                "INSERT INTO remark (remark_id, topic_kind) VALUES (9, 'ZZZ')")),
                                at + ": and the foreign key");
                    }
            }
        }
    }

    /** The DDL said the code's type all along: the schemas are the same, and the next migration says it all the same, once. */
    @Test
    public void theNextMigrationHasItToReviewOnce() throws Exception {
        String[] flyway = {"elasticore.ddl.databases=h2", "elasticore.ddl.migration=flyway", ""};
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", MODEL)) {
            flyway[2] = "elasticore.ddl.now=20260101000000";
            p.again(flyway);
            File state = new File(p.project, "src/main/resources/db/migration/schema-state.json");
            String now = new String(Files.readAllBytes(state.toPath()), StandardCharsets.UTF_8);
            assertTrue(now.contains("\"enumKeys\" : \"coded\","), now);
            Files.write(
                    state.toPath(), now.replace("\"enumKeys\" : \"coded\",", "").getBytes(StandardCharsets.UTF_8));
            asBefore(p);

            flyway[2] = "elasticore.ddl.now=20260102000000";
            p.again(flyway);
            File[] migrations = new File(state.getParentFile(), "h2").listFiles();
            assertEquals(2, migrations.length, Arrays.toString(migrations));
            Arrays.sort(migrations);
            String text = new String(Files.readAllBytes(migrations[1].toPath()), StandardCharsets.UTF_8);
            assertTrue(text.contains("-- REVIEW: 1 change waits"), text);
            assertTrue(text.contains(COLUMNS), text);
            assertTrue(
                    text.contains("\n-- UPDATE topic SET kind = CASE kind WHEN '0' THEN 'WOD' WHEN '1' THEN 'IRN' END"
                            + " WHERE kind IN ('0', '1');\n"),
                    text);
            assertFalse(text.contains("slot"), text);
            now = new String(Files.readAllBytes(state.toPath()), StandardCharsets.UTF_8);
            assertTrue(now.contains("\"enumKeys\" : \"coded\""), now);

            // Taken out of the comment it runs on the database of the first migration.
            try (Connection c = DriverManager.getConnection("jdbc:h2:mem:")) {
                execute(c, script(new String(Files.readAllBytes(migrations[0].toPath()), StandardCharsets.UTF_8)));
                execute(
                        c,
                        Arrays.asList(
                                "INSERT INTO topic (kind) VALUES ('0'), ('1')",
                                "INSERT INTO remark (remark_id, topic_kind) VALUES (1, '1')"));
                List<String> review = new ArrayList<String>();
                for (String l : text.split("\n"))
                    if (l.startsWith("-- ") && l.endsWith(";")) review.add(l.substring(3, l.length() - 1));
                execute(c, review);
                assertEquals("IRN,WOD", rows(c, KEYED.get(0)));
                assertEquals("IRN", rows(c, KEYED.get(2)));
            }

            flyway[2] = "elasticore.ddl.now=20260103000000";
            p.again(flyway);
            assertEquals(2, new File(state.getParentFile(), "h2").listFiles().length, "once");
        }
    }

    /** With mapping: xml the DDL itself had number columns: the type is not changed alone, which would keep the numbers. */
    @Test
    public void aNumberColumnOfTheMigrationsIsReplaced() throws Exception {
        String[] flyway = {
            "elasticore.ddl.databases=h2", "elasticore.ddl.migration=flyway", "elasticore.ddl.now=20260101000000"
        };
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "    mapping: xml\n", MODEL)) {
            p.again(flyway);
            File state = new File(p.project, "src/main/resources/db/migration/schema-state.json");
            String now = new String(Files.readAllBytes(state.toPath()), StandardCharsets.UTF_8);
            // What 3.1.0-rc5 wrote: TINYINT for each such key, in the state and in the first migration.
            now = now.replace("\"enumKeys\" : \"coded\",", "")
                    .replaceAll("\"type\" : \"TEXT\",(\\s+)\"length\" : 3\\b", "\"type\" : \"TINYINT\"")
                    .replaceAll("(\"name\" : \"level\",\\s+\"type\" : )\"INTEGER\"", "$1\"TINYINT\"");
            Files.write(state.toPath(), now.getBytes(StandardCharsets.UTF_8));
            asBefore(p);
            flyway[2] = "elasticore.ddl.now=20260102000000";
            p.again(flyway);

            File[] migrations = new File(state.getParentFile(), "h2").listFiles();
            Arrays.sort(migrations);
            assertEquals(2, migrations.length, Arrays.toString(migrations));
            String init = new String(Files.readAllBytes(migrations[0].toPath()), StandardCharsets.UTF_8)
                    .replace("VARCHAR(3)", "TINYINT")
                    .replace("level INTEGER", "level TINYINT");
            String text = new String(Files.readAllBytes(migrations[1].toPath()), StandardCharsets.UTF_8);
            assertTrue(text.contains("-- REVIEW: 1 change waits"), text);
            assertTrue(text.contains("Slot.kind: slot.kind"), text);
            assertFalse(text.contains("SET DATA TYPE"), text);
            try (Connection c = DriverManager.getConnection("jdbc:h2:mem:")) {
                execute(c, script(init));
                execute(
                        c,
                        Arrays.asList(
                                "INSERT INTO topic (kind) VALUES (0), (1)",
                                "INSERT INTO remark (remark_id, topic_kind) VALUES (1, 1)",
                                "INSERT INTO rack (level) VALUES (0), (1)",
                                "INSERT INTO slot (kind, no) VALUES (1, 1)"));
                List<String> review = new ArrayList<String>();
                for (String l : text.split("\n"))
                    if (l.startsWith("-- ") && l.endsWith(";")) review.add(l.substring(3, l.length() - 1));
                execute(c, review);
                assertEquals("IRN,WOD", rows(c, KEYED.get(0)));
                assertEquals("IRN", rows(c, KEYED.get(2)));
                assertEquals("IRN", rows(c, "SELECT kind FROM slot"));
                assertEquals("10,20", rows(c, "SELECT level FROM rack ORDER BY 1"));
            }
            flyway[2] = "elasticore.ddl.now=20260103000000";
            p.again(flyway);
            assertEquals(2, new File(state.getParentFile(), "h2").listFiles().length, "once");
        }
    }

    @Test
    public void theCheckListsThem() throws Exception {
        String[] check = {RulesGenRunner.PROP_MIGRATION_CHECK + "=true", "elasticore.ddl.databases=h2,oracle"};
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", MODEL)) {
            asBefore(p);
            String was = p.file("MarkBase");
            p.again(check);
            String report = p.named("migration-check.md");
            String section = report.substring(report.indexOf("### A key that is an enumeration\n"));
            for (String line : new String[] {
                "\n- " + COLUMNS + "\n",
                "\n- Mark.subject: mark.subject\n",
                "\n" + BY_HIBERNATE + "\n",
                "\n" + BY_SCRIPT + "\n",
                "\n-- Oracle 12c or later, the column is a number; it fits a text with the number in it too\n",
                "\nALTER TABLE topic DROP COLUMN kind CASCADE CONSTRAINTS;\n"
            }) assertTrue(section.contains(line), line + " in " + report);
            assertEquals(was, p.file("MarkBase"), "the check writes nothing");
            assertTrue(p.again().log.contains(SAID), "and the build still says it");
            p.again(check);
            assertFalse(p.named("migration-check.md").contains(COLUMNS), "none is left");
        }
        // The code 2.x generates left such a key to Hibernate too.
        try (GeneratedProject p = GeneratedProject.twoX("jpa", "", MODEL)) {
            assertFalse(p.file("Topic").contains("EnumKeyType"), p.file("Topic"));
            p.again(check);
            String report = p.named("migration-check.md");
            assertTrue(report.contains("\n- " + COLUMNS + "\n"), report);
            assertTrue(report.contains("\n" + BY_SCRIPT + "\n"), report);
        }
    }

    /** Over MyBatis such a key has its code already. */
    @Test
    public void nothingIsSaidOverMyBatis() throws Exception {
        // It has neither @audited nor a key of two fields.
        String model = MODEL.replace("      no: int @id\n", "      no: int\n").replace(" @audited", "");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mybatis", "", model)) {
            GeneratedProject again = p.again("elasticore.ddl.databases=h2", "elasticore.ddl.migration=flyway");
            assertFalse(again.log.contains(SAID), again.log);
            assertFalse(p.named("schema-state.json").contains("enumKeys"), p.named("schema-state.json"));
        }
    }

    // ---- each database's words ------------------------------------------------------

    private static EnumKeyCodes keys(String... codes) {
        return keys(Column.of("kind", ColumnType.TEXT).length(3), codes);
    }

    private static EnumKeyCodes keys(Column of, String... codes) {
        Column kind = of.nullable(false).enumKey(new EnumKeyCodes.Key("Topic", "kind", Arrays.asList(codes)));
        Schema s = new Schema();
        s.table(new Table("topic", "Topic").column(kind).primaryKey("kind"));
        s.table(new Table("remark", "Remark")
                .column(Column.of("remark_id", ColumnType.BIGINT).nullable(false))
                .column(kind.named("topic_kind").nullable(true))
                .primaryKey("remark_id")
                .index(new Table.Index("idx_remark_topic", Arrays.asList("topic_kind", "remark_id"), false))
                .foreignKey(new Table.ForeignKey(
                        "fk_remark_topic",
                        Collections.singletonList("topic_kind"),
                        "topic",
                        Collections.singletonList("kind"))));
        return EnumKeyCodes.in(s, (t, c) -> true);
    }

    @Test
    public void eachDatabaseTakesTheColumnAwayInItsWords() {
        EnumKeyCodes keys = keys("WOD", "IRN");
        List<String> postgres = keys.numbersReplaced(Database.POSTGRESQL, 0);
        assertEquals(
                Arrays.asList(
                        "ALTER TABLE topic ADD COLUMN kind_new VARCHAR(3)",
                        "UPDATE topic SET kind_new = CASE CAST(kind AS VARCHAR(10)) WHEN '0' THEN 'WOD' WHEN '1' THEN 'IRN'"
                                + " ELSE CAST(kind AS VARCHAR(10)) END",
                        "ALTER TABLE topic DROP COLUMN kind CASCADE",
                        "ALTER TABLE topic RENAME COLUMN kind_new TO kind",
                        "ALTER TABLE topic ALTER COLUMN kind SET NOT NULL",
                        "ALTER TABLE topic ADD PRIMARY KEY (kind)"),
                postgres.subList(0, 6));
        assertEquals(
                Arrays.asList(
                        "ALTER TABLE remark DROP COLUMN topic_kind CASCADE",
                        "ALTER TABLE remark RENAME COLUMN topic_kind_new TO topic_kind",
                        "CREATE INDEX idx_remark_topic ON remark (topic_kind, remark_id)",
                        "ALTER TABLE remark ADD CONSTRAINT fk_remark_topic FOREIGN KEY (topic_kind) REFERENCES topic (kind)"),
                postgres.subList(8, 12));
        String oracle = String.join("\n", keys.numbersReplaced(Database.ORACLE, 0));
        assertTrue(oracle.contains("ALTER TABLE topic ADD (kind_new VARCHAR2(3 CHAR))\n"), oracle);
        assertTrue(oracle.contains("\nALTER TABLE topic DROP COLUMN kind CASCADE CONSTRAINTS\n"), oracle);
        List<String> sqlServer = keys.numbersReplaced(Database.SQLSERVER, 0);
        // What is on a column goes first there, by the catalog: the names are Hibernate's and the database's.
        for (int i = 0; i < 2; i++) {
            for (String of : new String[] {"sys.foreign_keys", "sys.check_constraints", "sys.indexes"})
                assertTrue(sqlServer.get(i).contains(of), sqlServer.get(i));
        }
        assertTrue(
                sqlServer
                        .get(3)
                        .startsWith(
                                "EXEC('UPDATE topic SET kind_new = CASE CAST(kind AS NVARCHAR(10)) WHEN ''0'' THEN ''WOD''"),
                sqlServer.get(3));
        for (Database db : Database.values()) {
            List<String> text = keys.numbersInPlace(db);
            assertEquals("ALTER TABLE remark DROP CONSTRAINT fk_remark_topic", text.get(0), db.id);
            assertEquals(
                    "UPDATE topic SET kind = CASE kind WHEN '0' THEN 'WOD' WHEN '1' THEN 'IRN' END WHERE kind IN ('0', '1')",
                    text.get(1),
                    db.id);
            assertEquals(4, text.size(), db.id);
        }
    }

    /** A code that is a number itself: its own changes nothing, another's can be told once only. */
    @Test
    public void aCodeThatIsANumber() {
        assertTrue(keys("0", "1").numbersInPlace(Database.H2).isEmpty(), "they are the same");
        assertFalse(keys("0", "1").onceOnly());
        assertFalse(keys("WOD", "IRN").onceOnly());
        EnumKeyCodes swapped = keys("1", "2");
        assertTrue(swapped.onceOnly());
        assertTrue(EnumKeys.statements(swapped, Collections.singletonList(Database.H2), 0)
                .contains("-- Run them once only: a code is the number of another constant.\n"));
        // PostgreSQL would meet the 1 that is still to become 2: a new column takes the codes there.
        assertEquals(swapped.numbersReplaced(Database.POSTGRESQL, 0), swapped.numbersInPlace(Database.POSTGRESQL));
        String said = EnumKeys.statements(swapped, Collections.singletonList(Database.POSTGRESQL), 0);
        assertFalse(said.contains("the column is a text with the number in it"), said);
        assertEquals(said.indexOf("ADD COLUMN kind_new"), said.lastIndexOf("ADD COLUMN kind_new"), said);
        assertTrue(keys("O'K", "1").numbersInPlace(Database.H2).get(1).contains("WHEN '0' THEN 'O''K' END"));
    }

    /** A code that is a boolean: the number of a constant was 0 or 1, and a column of booleans had it as one. */
    @Test
    public void aCodeThatIsABoolean() {
        EnumKeyCodes keys = keys(Column.of("kind", ColumnType.BOOLEAN), "true", "false");
        for (Database db : Database.values()) {
            boolean bit = db == Database.ORACLE || db == Database.SQLSERVER;
            String yes = bit ? "1" : "true";
            String no = bit ? "0" : "false";
            if (db != Database.POSTGRESQL)
                assertEquals(
                        "UPDATE topic SET kind = CASE kind WHEN " + no + " THEN " + yes + " WHEN " + yes + " THEN " + no
                                + " END WHERE kind IN (" + no + ", " + yes + ")",
                        keys.numbersInPlace(db).get(1),
                        db.id);
            String replaced = String.join("\n", keys.numbersReplaced(db, 0));
            assertTrue(
                    replaced.contains("topic SET kind_new = CASE CAST(kind AS "
                            + db.type(Column.of("kind", ColumnType.INTEGER)) + ") WHEN 0 THEN " + yes + " WHEN 1 THEN "
                            + no + " END"),
                    db.id + replaced);
        }
        assertTrue(keys.onceOnly(), "true was the second constant and is the first");
        EnumKeyCodes same = keys(Column.of("kind", ColumnType.BOOLEAN), "false", "true");
        assertTrue(same.numbersInPlace(Database.H2).isEmpty());
        assertFalse(same.onceOnly());
    }

    /** The codes 3.0 compiled beside a text and an int: a boolean, and a decimal written as the Java of it. */
    @Test
    public void aCodeOfAnotherTypeIsGivenToTheRows() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Berth:",
                "    meta: entity",
                "    fields:",
                "      share: Share @id",
                "  Gate:",
                "    meta: entity",
                "    fields:",
                "      lane: Lane @id",
                "enumeration:",
                "  Share:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: %s",
                "      label: string(20)",
                "    enum:",
                "      HALF: new java.math.BigDecimal(\"1.50\"), Half",
                "      MORE: new java.math.BigDecimal(\"2.25\"), More",
                "  Lane:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: boolean",
                "      label: string(20)",
                "    enum:",
                "      WIDE: true, Wide",
                "      NARROW: false, Narrow",
                "");
        // The field of the second says fewer digits than 2.25 has.
        for (String[] of :
                new String[][] {{"java", "decimal(5,2)"}, {"java", "decimal(9,1)"}, {"kotlin", "decimal(9,1)"}}) {
            String language = of[0];
            try (GeneratedProject p =
                    GeneratedProject.ok("layered", language, "jpa", "", String.format(model, of[1]))) {
                p.again("elasticore.ddl.databases=h2");
                asBefore(p, 2);
                String log = p.again("elasticore.ddl.databases=h2").log;
                assertTrue(log.contains("Run them once only"), log);
                try (Connection c = DriverManager.getConnection("jdbc:h2:mem:")) {
                    execute(c, script(p.named("schema-h2.sql")));
                    execute(
                            c,
                            Arrays.asList(
                                    "INSERT INTO berth (share) VALUES (0), (1)",
                                    "INSERT INTO gate (lane) VALUES (FALSE)"));
                    execute(c, statements(log, BY_SCRIPT));
                    assertEquals("1.50,2.25", rows(c, "SELECT share FROM berth ORDER BY 1"), language);
                    assertEquals("TRUE", rows(c, "SELECT lane FROM gate"), language + ": WIDE, the first");
                }
                try (Connection c = DriverManager.getConnection("jdbc:h2:mem:")) {
                    execute(
                            c,
                            Arrays.asList(
                                    "CREATE TABLE berth (share TINYINT NOT NULL CHECK (share BETWEEN 0 AND 1), PRIMARY KEY (share))",
                                    "CREATE TABLE gate (lane TINYINT NOT NULL CHECK (lane BETWEEN 0 AND 1), PRIMARY KEY (lane))",
                                    "INSERT INTO berth (share) VALUES (0), (1)",
                                    "INSERT INTO gate (lane) VALUES (0)"));
                    execute(c, statements(log, BY_HIBERNATE));
                    assertEquals("1.50,2.25", rows(c, "SELECT share FROM berth ORDER BY 1"), language);
                    assertEquals("TRUE", rows(c, "SELECT lane FROM gate"), language + ": WIDE, the first");
                }
            }
        }
    }
}
