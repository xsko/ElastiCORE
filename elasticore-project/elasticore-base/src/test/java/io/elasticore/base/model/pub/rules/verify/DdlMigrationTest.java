package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.naming.PhysicalNames;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The project's DDL across changes of the model: the first run writes the
 * schema and the first migration of each database's history; a change writes
 * what changed - what adds as statements, what can lose data as comments to
 * review - and a run with nothing changed writes nothing. The migrations are
 * run in order on H2, which ends with the tables of the last model.
 */
public class DdlMigrationTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.rules.force",
        DdlConfig.DATABASES,
        DdlConfig.MIGRATION,
        DdlConfig.COMMENTS,
        DdlConfig.ORACLE_VERSION,
        "elasticore.ddl.now",
        DdlRun.BASELINE,
        DdlConfig.ERD,
        PhysicalNames.DICTIONARY,
        PhysicalNames.TABLE,
        PhysicalNames.LETTER_CASE,
        "elasticore.architecture",
        "elasticore.language"
    };

    private final String[] saved = new String[KEYS.length];
    private final List<File> projects = new ArrayList<File>();

    /** What the last {@link #change} printed. */
    private String lastLog = "";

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
    }

    private static final String V1 = String.join("\n",
            "entity:",
            "  Customer:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      customerId: long @id @sequence",
            "      name: string(30)!",
            "      nickname: string(20)",
            "      grade: int",
            "");

    private static final String V2 = String.join("\n",
            "entity:",
            "  Customer:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      customerId: long @id @sequence",
            "      name: string(60)!",             // longer: widened
            "      grade: int",                    // nickname gone: a column to review
            "      email: string(100)",            // new, may be empty
            "      tier: int!",                    // new, required: added empty, closed by review
            "  Visit:",                            // a new table, and its key to Customer
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      visitId: long @id @sequence",
            "      customer: Customer @ManyToOne",
            "      memo: string(200)",
            "");

    @Test
    public void eachChangeOfTheModelIsAMigrationAndTheyBuildTheLastSchema() throws Exception {
        File project = project(V1);
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql,oracle,sqlserver");
        System.setProperty(DdlConfig.MIGRATION, "flyway");

        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        File h2 = new File(project, "src/main/resources/db/migration/h2/V20260101000000__init.sql");
        assertTrue(h2.isFile(), "the first migration of H2's history");
        assertTrue(new File(project, "src/main/resources/db/migration/oracle/V20260101000000__init.sql").isFile());
        assertTrue(new File(project, "src/main/resources/db/migration/schema-state.json").isFile());
        assertTrue(new File(project, "src/main/resources/db/schema-sqlserver.sql").isFile());
        // MyBatis's own H2 file gives way to the project's schema.
        assertNull(find(project, "dgshop-schema.sql"));

        // Nothing changed: nothing written.
        System.setProperty("elasticore.ddl.now", "20260102000000");
        run(project);
        assertFalse(new File(project, "src/main/resources/db/migration/h2").list().length > 1, "a run without a change wrote a migration");

        // The model changes.
        Files.write(new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                V2.getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", "20260103000000");
        run(project);
        File[] h2s = new File(project, "src/main/resources/db/migration/h2").listFiles();
        assertEquals(2, h2s.length);
        File change = null;
        for (File f : h2s) if (f.getName().startsWith("V20260103000000__")) change = f;
        assertNotNull(change, "the change's migration");
        String sql = new String(Files.readAllBytes(change.toPath()), StandardCharsets.UTF_8);
        assertTrue(sql.contains("CREATE TABLE visit ("), sql);
        assertTrue(sql.contains("ALTER TABLE customer ADD COLUMN email VARCHAR(100);"), sql);
        assertTrue(sql.contains("ALTER TABLE customer ALTER COLUMN name SET DATA TYPE VARCHAR(60);"), sql);
        assertTrue(sql.contains("ALTER TABLE visit ADD CONSTRAINT fk_visit_customer FOREIGN KEY (customer_customer_id)"), sql);
        // What can lose data waits, commented.
        assertTrue(sql.contains("-- REVIEW: 2 changes wait"), sql);
        assertTrue(sql.contains("-- ALTER TABLE customer DROP COLUMN nickname;"), sql);
        assertTrue(sql.contains("-- ALTER TABLE customer ALTER COLUMN tier SET NOT NULL;"), sql);
        assertTrue(sql.contains("ALTER TABLE customer ADD COLUMN tier INTEGER;"), sql);
        // Each database in its words.
        String oracle = read(new File(project, "src/main/resources/db/migration/oracle/" + change.getName()));
        assertTrue(oracle.contains("ALTER TABLE customer ADD (email VARCHAR2(100 CHAR));"), oracle);
        assertTrue(oracle.contains("ALTER TABLE customer MODIFY (name VARCHAR2(60 CHAR));"), oracle);
        String sqlServer = read(new File(project, "src/main/resources/db/migration/sqlserver/" + change.getName()));
        assertTrue(sqlServer.contains("ALTER TABLE customer ALTER COLUMN name NVARCHAR(60) NOT NULL;"), sqlServer);
        String postgres = read(new File(project, "src/main/resources/db/migration/postgresql/" + change.getName()));
        assertTrue(postgres.contains("ALTER TABLE customer ALTER COLUMN name TYPE VARCHAR(60);"), postgres);

        // The migrations in order, on H2, make the tables the last model needs.
        try (Connection c = DriverManager.getConnection("jdbc:h2:mem:ddl" + System.nanoTime() + ";DB_CLOSE_DELAY=-1")) {
            List<File> ordered = new ArrayList<File>();
            for (File f : h2s) ordered.add(f);
            ordered.sort((a, b) -> a.getName().compareTo(b.getName()));
            for (File f : ordered) execute(c, read(f));
            DatabaseMetaData md = c.getMetaData();
            assertEquals(60, columnSize(md, "CUSTOMER", "NAME"));
            assertTrue(columnSize(md, "CUSTOMER", "EMAIL") > 0);
            assertTrue(columnSize(md, "VISIT", "MEMO") > 0);
            // The dropped column waits for review: it is still there.
            assertTrue(columnSize(md, "CUSTOMER", "NICKNAME") > 0);
        }
    }

    @Test
    public void aNamingDictionaryOverAHistoryIsRefusedUntilTheTablesAreRenamed() throws Exception {
        File project = project(V1);
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        File migration = new File(project, "src/main/resources/db/migration");
        File h2 = new File(migration, "h2");
        File state = new File(migration, "schema-state.json");
        String had = read(state);

        // The tables of the history under other names: it says which, and writes no empty ones beside them.
        File words = new File(project, "meta/words.yml");
        assertTrue(words.getParentFile().mkdirs());
        Files.write(
                words.toPath(),
                String.join(
                                "\n",
                                "area:",
                                "  dgshop: DG",
                                "words:",
                                "  customer: CUST",
                                "  nickname: NICK",
                                "  grade: GRD",
                                "  email: EML",
                                "classes:",
                                "  name: NM",
                                "  id: ID")
                        .getBytes(StandardCharsets.UTF_8));
        System.setProperty(PhysicalNames.DICTIONARY, words.getAbsolutePath());
        System.setProperty(PhysicalNames.TABLE, "{area}_{words}");
        System.setProperty("elasticore.ddl.now", "20260102000000");
        String refused = run(project, 1);
        assertTrue(
                refused.contains(
                        "[elcore3] ddl: the naming dictionary renames tables and columns src/main/resources/db/migration/"
                                + "schema-state.json holds: customer -> dg_cust (customer_id -> cust_id, name -> nm,"
                                + " nickname -> nick, grade -> grd) - a migration from it would make them again, empty"),
                refused);
        assertEquals(1, h2.list().length, Arrays.toString(h2.list()));
        assertEquals(had, read(state));

        // Renamed by hand, and the state started again from the model: the next change is a migration as ever.
        Files.write(
                new File(h2, "V20260103000000__names.sql").toPath(),
                String.join(
                                "\n",
                                "ALTER TABLE customer RENAME TO dg_cust;",
                                "ALTER TABLE dg_cust ALTER COLUMN customer_id RENAME TO cust_id;",
                                "ALTER TABLE dg_cust ALTER COLUMN name RENAME TO nm;",
                                "ALTER TABLE dg_cust ALTER COLUMN nickname RENAME TO nick;",
                                "ALTER TABLE dg_cust ALTER COLUMN grade RENAME TO grd;")
                        .getBytes(StandardCharsets.UTF_8));
        Files.delete(state.toPath());
        System.setProperty(DdlRun.BASELINE, "true");
        System.setProperty("elasticore.ddl.now", "20260104000000");
        run(project);
        assertEquals(2, h2.list().length, Arrays.toString(h2.list()));
        System.clearProperty(DdlRun.BASELINE);
        String change = change(project, V1 + "      email: string(100)\n", "20260105000000");
        assertTrue(change.contains("ALTER TABLE dg_cust ADD COLUMN eml VARCHAR(100);"), change);

        // The case they are written in is no change of the tables.
        System.setProperty(PhysicalNames.LETTER_CASE, "upper");
        System.setProperty("elasticore.ddl.now", "20260106000000");
        run(project);
        assertEquals(3, h2.list().length, Arrays.toString(h2.list()));
        String schema = read(new File(project, "src/main/resources/db/schema-h2.sql"));
        assertTrue(schema.contains("CREATE TABLE DG_CUST (") && schema.contains("    EML VARCHAR(100)"), schema);
        change = change(project, V1 + "      email: string(120)\n", "20260107000000");
        assertTrue(change.contains("ALTER TABLE DG_CUST ALTER COLUMN EML SET DATA TYPE VARCHAR(120);"), change);
        assertTrue(read(state).contains("\"dg_cust\""), read(state));
        // An abbreviation changed later is the same column by another name: said, and not added beside the old one.
        Files.write(words.toPath(), read(words).replace("EML", "MAIL").getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", "20260108000000");
        refused = run(project, 1);
        assertTrue(refused.contains("schema-state.json holds: dg_cust (eml -> mail) - a migration from it"), refused);
        assertEquals(4, h2.list().length, Arrays.toString(h2.list()));
        System.setProperty(DdlConfig.ERD, "true");
        run(project);
        String erd = read(new File(project, "build/elasticore/erd/" + project.getName() + "/h2.json"));
        assertTrue(erd.contains("\"DG_CUST\"") && erd.contains("\"MAIL\""), erd);

        try (Connection c =
                DriverManager.getConnection("jdbc:h2:mem:names" + System.nanoTime() + ";DB_CLOSE_DELAY=-1")) {
            File[] all = h2.listFiles();
            Arrays.sort(all);
            for (File f : all) execute(c, read(f));
            assertEquals(120, columnSize(c.getMetaData(), "DG_CUST", "EML"));
        }
    }

    /**
     * A field by another name, a reference to another entity and a key that is another one are the DSL's changes, though the
     * new column stands at the old one's place or shares a name with it: a migration as without a dictionary, never a
     * rename of the dictionary's, which would leave the old values in a column of another meaning.
     */
    @Test
    public void whatTheDslChangesUnderADictionaryIsAMigration() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        String model = CLUBS.replace(" @audited", "").replaceAll(" @(TC|TM|C\\d)\\b", "");
        String jpa = "jpa";
        String[][] changes = {
            // mode, from, to, what the migration makes
            {"mybatis", "phone: string(20)", "title: string(20)", "ADD COLUMN ttl VARCHAR(20)"},
            {jpa, "note: string(30)", "title: string(30)", "ADD COLUMN ttl VARCHAR(30)"},
            {"mybatis", "home: Club @ManyToOne", "home: Guest @ManyToOne", "ADD COLUMN hm_gst_id BIGINT"},
            {jpa, "home: Club @ManyToOne", "home: Member @ManyToOne", "ADD COLUMN hm_mbr_id BIGINT"},
            {jpa, "clubs: List<Club> @ManyToMany", "clubs: List<Member> @ManyToMany", "ADD COLUMN clbs_mbr_id BIGINT"},
            {jpa, "roles: List<Role>", "roles: List<Club> @ManyToMany", "ADD COLUMN clb_id BIGINT"},
            {jpa, "club: Club @ManyToOne", "club: Member @ManyToOne", "ADD COLUMN spt_clb_mbr_id BIGINT"},
            {jpa, "clubId: long @id @sequence", "title: string(9) @id", "ADD COLUMN ttl VARCHAR(9)"},
            {jpa, "note: string(30)", "note: string(30) @column(remark)", "ADD COLUMN remark VARCHAR(30)"},
        };
        for (String[] change : changes) {
            String before = "mybatis".equals(change[0]) ? CLUBS_MYBATIS : model;
            if (change[2].contains("@id")) before = before.replace("      title: string(30)\n", "");
            String after = before.replace(change[1], change[2]);
            assertFalse(after.equals(before), change[1]);
            File project = project(before, change[0]);
            naming(project, WORDS);
            System.setProperty("elasticore.ddl.now", "20260201000000");
            run(project);
            Files.write(
                    new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                    after.getBytes(StandardCharsets.UTF_8));
            System.setProperty("elasticore.ddl.now", "20260202000000");
            String log = run(project);
            assertFalse(log.contains("renames tables and columns"), change[2] + "\n" + log);
            String sql = "";
            for (File f : new File(project, "src/main/resources/db/migration/h2").listFiles()) {
                if (f.getName().startsWith("V20260202")) sql = read(f);
            }
            assertTrue(sql.contains(change[3]), change[2] + "\n" + sql);
        }
    }

    private static final String CLUBS_MYBATIS = String.join(
            "\n",
            "entity:",
            "  Club:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      clubId: long @id @sequence",
            "  Guest:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      guestId: long @id @sequence",
            "  Member:",
            "    meta: entity @expose(20) @access(*=public)",
            "    fields:",
            "      memberId: long @id @sequence",
            "      phone: string(20)",
            "      home: Club @ManyToOne",
            "");

    private static final String CLUBS = String.join(
            "\n",
            "enumeration:",
            "  Role:",
            "    meta: enum",
            "    fields:",
            "      label: string(20)",
            "    enum:",
            "      A: a",
            "entity:",
            "  Club:",
            "    meta: entity @expose(20) @access(*=public) @audited @TC",
            "    fields:",
            "      clubId: long @id @sequence @C1",
            "      title: string(30) @C2",
            "  Spot:",
            "    meta: entity @embeddable",
            "    fields:",
            "      note: string(40)",
            "      club: Club @ManyToOne",
            "  Member:",
            "    meta: entity @expose(20) @access(*=public) @audited @TM",
            "    fields:",
            "      memberId: long @id @sequence @C3",
            "      phone: string(20) @encrypt @s(eq) @C4",
            "      home: Club @ManyToOne",
            "      clubs: List<Club> @ManyToMany",
            "      roles: List<Role>",
            "      spot: Spot @embedded(spot)",
            "      spots: List<Spot>",
            "  Guest:",
            "    meta: entity @expose(20) @access(*=public) @extend(Member) @rollup",
            "    fields:",
            "      note: string(30)",
            "");

    /** The names given in the DSL stay, and the tables of the collections are the dictionary's all the same. */
    private static String clubs(boolean given) {
        String[][] names = {
            {"TC", "table(tb_club)"},
            {"TM", "table(tb_member)"},
            {"C1", "column(club_id)"},
            {"C2", "column(title)"},
            {"C3", "column(member_id)"},
            {"C4", "column(phone)"}
        };
        String text = CLUBS;
        for (String[] n : names) text = text.replace(" @" + n[0], given ? " @" + n[1] : "");
        return text;
    }

    private static final String WORDS =
            "words:\n  member: MBR\n  club: CLB\n  clubs: CLBS\n  roles: ROLS\n  title: TTL\n  phone: PHN\n  home: HM\n"
                    + "  note: NTE\n  guest: GST\n  spot: SPT\n  spots: SPTS\nclasses:\n  id: ID\n";

    private static void naming(File project, String words) throws Exception {
        System.clearProperty(PhysicalNames.DICTIONARY);
        if (words == null) return;
        File file = new File(project, "words.yml");
        Files.write(file.toPath(), words.getBytes(StandardCharsets.UTF_8));
        System.setProperty(PhysicalNames.DICTIONARY, file.getAbsolutePath());
    }

    /**
     * The refusal lists every table and column that is called otherwise - a join table, a list of codes and the audit
     * tables with the entities' - when the dictionary is turned on, when its words change and when it is taken out:
     * renamed as it says, the database is the one the new schema makes.
     */
    @Test
    public void whatTheDictionaryIsRefusedForIsAllThereIsToRename() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        String other = WORDS.replace("MBR", "MB")
                .replace("CLBS", "CBS")
                .replace("CLB", "CB")
                .replace("ROLS", "RLS")
                .replace("TTL", "TL")
                .replace("PHN", "PH")
                .replace("HM", "HOM")
                .replace("NTE", "NT")
                .replace("SPT", "SP");
        // Two tables, two columns of one, and two collections that change names with each other.
        String swapped = WORDS.replace("MBR", "X")
                .replace("CLB\n", "MBR\n")
                .replace("X", "CLB")
                .replace("NTE", "X")
                .replace("PHN", "NTE")
                .replace("X", "PHN")
                .replace("CLBS", "X")
                .replace("ROLS", "CLBS")
                .replace("X", "ROLS");
        String[][] changes = {{null, WORDS}, {WORDS, other}, {WORDS, null}, {WORDS, swapped}};
        for (int i = 0; i < 2 * changes.length; i++) {
            boolean given = i % 2 == 1;
            String[] change = changes[i / 2];
            File project = project(clubs(given), "jpa");
            naming(project, change[0]);
            System.setProperty("elasticore.ddl.now", "20260201000000");
            run(project);
            File h2 = new File(project, "src/main/resources/db/migration/h2");
            File[] first = h2.listFiles();
            assertEquals(1, first.length);
            // The names without a dictionary are in the state of a history written with one alone.
            String state = read(new File(h2.getParentFile(), "schema-state.json"));
            assertEquals(change[0] != null, state.contains("\"withoutNaming\""), state);

            naming(project, change[1]);
            System.setProperty("elasticore.ddl.now", "20260202000000");
            String refused = run(project, 1);
            assertEquals(1, h2.list().length, "no migration: " + Arrays.toString(h2.list()));
            assertTrue(
                    refused.contains((change[1] == null
                                    ? "the build has no naming dictionary any more, which renames"
                                    : "the naming dictionary renames")
                            + " tables and columns src/main/resources/db/migration/schema-state.json holds: "),
                    refused);
            String list = refused.replaceFirst("(?s).*schema-state\\.json holds: ", "")
                    .replaceFirst("(?s) - a migration from it.*", "");
            if (change[0] == null) {
                String join = given ? "tb_member_clubs -> tb_member_clbs" : "member_clubs -> mbr_clbs";
                assertTrue(list.contains(join + " (member_member_id -> "), list);
                assertEquals(!given, list.contains("phone_bidx -> phn_bidx"), list);
                assertTrue(
                        list.contains(given ? "member_roles -> tb_member_rols (" : "member_roles -> mbr_rols ("), list);
                assertTrue(
                        list.contains((given ? "member_spots -> tb_member_spts (" : "member_spots -> mbr_spts (")
                                + "member_member_id -> " + (given ? "mbr_member_id" : "mbr_id")
                                + ", note -> nte, club_"),
                        list);
                assertTrue(list.contains("spot_club -> spt_clb_"), list);
                assertTrue(
                        list.contains((given ? "tb_member_clubs_aud -> tb_member_clbs_aud" : "member_aud -> mbr_aud")),
                        list);
            } else if (change[1] == swapped) {
                assertTrue(list.contains(given ? "tb_member (" : "clb -> mbr (clb_id -> mbr_id"), list);
                assertTrue(given || list.contains("mbr -> clb ("), list);
            } else if (change[1] == null) {
                assertTrue(list.contains(given ? "tb_member (nte -> note" : "mbr -> member (nte -> note"), list);
                assertEquals(!given, list.contains("mbr_id -> member_id"), list);
            }

            assertEquals(change[1] == swapped, refused.contains("a new name here is another's old one"), refused);
            assertFalse(refused.contains("no pair was found"), refused);

            try (Connection had = DriverManager.getConnection("jdbc:h2:mem:had" + System.nanoTime());
                    Connection now = DriverManager.getConnection("jdbc:h2:mem:now" + System.nanoTime())) {
                execute(had, read(first[0]));
                rename(had, list.split("; "));
                execute(now, read(new File(project, "src/main/resources/db/schema-h2.sql")));
                assertEquals(columns(now), columns(had), list);
            }

            // Done as it says, the state follows the model again and the next build has nothing to write.
            assertTrue(new File(h2.getParentFile(), "schema-state.json").delete());
            System.setProperty("elasticore.ddl.baseline", "true");
            run(project);
            System.clearProperty("elasticore.ddl.baseline");
            run(project);
            assertEquals(1, h2.list().length, "no migration: " + Arrays.toString(h2.list()));
        }
    }

    /** A name the DSL changes is no rename of the dictionary's: a new column, and a new table, as without one. */
    @Test
    public void aNameTheDslChangesIsNotTheDictionarys() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        File project = project(clubs(false), "jpa");
        naming(project, WORDS);
        System.setProperty("elasticore.ddl.now", "20260201000000");
        run(project);
        Files.write(
                new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                clubs(false)
                        .replace("note: string(30)", "title: string(30)")
                        .replace(
                                "@audited\n    fields:\n      clubId",
                                "@audited @table(CLB_NEW)\n    fields:\n      clubId")
                        .getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", "20260202000000");
        run(project);
        File h2 = new File(project, "src/main/resources/db/migration/h2");
        assertEquals(2, h2.list().length);
        for (File f : h2.listFiles()) {
            if (!f.getName().startsWith("V20260202")) continue;
            String sql = read(f);
            assertTrue(sql.contains("ALTER TABLE mbr ADD COLUMN ttl VARCHAR(30)"), sql);
            assertTrue(sql.contains("CREATE TABLE clb_new ("), sql);
        }
    }

    /** The list as a developer does it: member -> mbr (member_id -> mbr_id), or a table's columns alone. */
    private static void rename(Connection c, String... entries) throws Exception {
        try (Statement st = c.createStatement()) {
            // Over names in between, for one may be another's old one.
            for (boolean last : new boolean[] {false, true}) {
                for (String entry : entries) {
                    String[] parts = entry.replace(")", "").split(" \\(");
                    String[] table = parts[0].trim().split(" -> ");
                    String name = table[table.length - 1];
                    if (table.length > 1) {
                        st.execute("ALTER TABLE " + (last ? "between_" + name : table[0]) + " RENAME TO "
                                + (last ? name : "between_" + name));
                    }
                    String at = table.length > 1 && !last ? "between_" + name : name;
                    for (String column : parts.length > 1 ? parts[1].split(", ") : new String[0]) {
                        String[] names = column.trim().split(" -> ");
                        st.execute("ALTER TABLE " + at + " ALTER COLUMN "
                                + (last ? "between_" + names[1] : names[0]) + " RENAME TO "
                                + (last ? names[1] : "between_" + names[1]));
                    }
                }
            }
        }
    }

    /**
     * What the DSL changes in the step that turns the dictionary on is no rename: names given by hand and left to the
     * dictionary, and a list that holds another entity. The message says what has no pair, for the state that starts again
     * from the model has it.
     */
    @Test
    public void whatHasNoPairIsSaid() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        String model = CLUBS.replace(" @audited", "").replaceAll(" @(TC|C\\d)\\b", "");
        File project = project(
                model.replace("@TM", "@table(tb_member)")
                        .replace("note: string(30)", "note: string(30) @column(remark)"),
                "jpa");
        naming(project, null);
        System.setProperty("elasticore.ddl.now", "20260201000000");
        run(project);
        Files.write(
                new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                model.replace(" @TM", "")
                        .replace("clubs: List<Club>", "clubs: List<Member>")
                        .getBytes(StandardCharsets.UTF_8));
        naming(project, WORDS);
        System.setProperty("elasticore.ddl.now", "20260202000000");
        String refused = run(project, 1);
        assertTrue(refused.contains("tb_member -> mbr (member_id -> mbr_id"), refused);
        assertFalse(refused.contains("clubs_club_id -> "), refused);
        assertTrue(refused.contains("tb_member.remark"), refused);
        assertTrue(refused.contains("mbr.nte"), refused);
        assertTrue(refused.contains("which that migration has to rename or make too"), refused);
    }

    private static List<String> columns(Connection c) throws Exception {
        List<String> out = new ArrayList<String>();
        try (Statement st = c.createStatement();
                ResultSet rs =
                        st.executeQuery("SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS"
                                + " WHERE TABLE_SCHEMA = 'PUBLIC' ORDER BY 1, 2")) {
            while (rs.next()) out.add(rs.getString(1) + "." + rs.getString(2) + " " + rs.getString(3));
        }
        return out;
    }

    /**
     * An enumeration's column was the field's name until 3.1, whatever @column said: a history that has it so is the
     * same as one of the model without the word. The values move with the column, NOT NULL and all.
     */
    @Test
    public void theColumnOfAnEnumerationIsRenamedWithItsValues() throws Exception {
        String enums = "enumeration:\n  Grade:\n    meta: enum @db(code)\n    fields:\n      code: string(3)\n"
                + "    enum:\n      GOLD: GLD\n      IRON: IRN\n";
        String was = V1.replace("grade: int", "grade: Grade!\n      former: Grade @unique") + enums;
        String now =
                V1.replace("grade: int", "grade: Grade! @column(GRADE_CD)\n      former: Grade @unique @db(FORMER_CD)")
                        + enums;
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project = project(was, mode);
            System.setProperty(DdlConfig.DATABASES, "h2,postgresql,oracle,sqlserver");
            System.setProperty(DdlConfig.MIGRATION, "flyway");
            System.setProperty("elasticore.ddl.now", "20260101000000");
            run(project);
            File migration = new File(project, "src/main/resources/db/migration");
            // MyBatis read @column before 3.1, and not @db: there, only the second is called otherwise.
            boolean jpa = mode.equals("jpa");
            String change = change(project, now, "20260102000000");
            String[] oracles = new File(migration, "oracle").list();
            Arrays.sort(oracles);
            String after = oracles[1];
            if (jpa) {
                assertTrue(change.contains("\nALTER TABLE customer ALTER COLUMN grade RENAME TO grade_cd;\n"), change);
                assertFalse(change.contains("REVIEW"), change);
            }
            assertTrue(change.contains("\nALTER TABLE customer ALTER COLUMN former RENAME TO former_cd;\n"), change);
            // Its unique index goes with it. JPA's DDL names one by the column, so there it is made again by that name.
            assertEquals(jpa, change.contains("\nDROP INDEX uk_customer_former;\n"), change);
            assertEquals(
                    jpa,
                    change.contains("\nCREATE UNIQUE INDEX uk_customer_former_cd ON customer (former_cd);\n"),
                    change);
            assertFalse(change.contains("DROP COLUMN former"), change);
            String oracle = read(new File(migration, "oracle/" + after));
            assertTrue(oracle.contains("\nALTER TABLE customer RENAME COLUMN former TO former_cd;\n"), oracle);
            String postgresql = read(new File(migration, "postgresql/" + after));
            assertTrue(postgresql.contains("\nALTER TABLE customer RENAME COLUMN former TO former_cd;\n"), postgresql);
            String sqlServer = read(new File(migration, "sqlserver/" + after));
            assertTrue(sqlServer.contains("\nEXEC sp_rename 'customer.former', 'former_cd', 'COLUMN';\n"), sqlServer);

            try (Connection c =
                    DriverManager.getConnection("jdbc:h2:mem:enum" + System.nanoTime() + ";DB_CLOSE_DELAY=-1")) {
                execute(c, read(new File(migration, "h2/V20260101000000__init.sql")));
                try (Statement st = c.createStatement()) {
                    st.execute("INSERT INTO customer (name, grade, former) VALUES ('Kim', 'GLD', 'IRN')");
                }
                execute(c, change);
                try (Statement st = c.createStatement();
                        ResultSet r = st.executeQuery("SELECT * FROM customer")) {
                    assertTrue(r.next());
                    assertEquals("IRN", r.getString("former_cd"));
                    if (jpa) assertEquals("GLD", r.getString("grade_cd"));
                }
            }
            // The state says the new names: nothing is left to change.
            System.setProperty("elasticore.ddl.now", "20260103000000");
            run(project);
            assertEquals(2, new File(migration, "h2").list().length);
        }
    }

    private static String ranks(String role, String rank, String more) {
        return String.join(
                "\n",
                "enumeration:",
                "  Role:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: string(3)",
                "    enum:",
                "      ADMIN: ADM",
                "      USER: USR",
                "entity:",
                "  Desk:",
                "    meta: entity @embeddable",
                "    fields:",
                "      chief: Role" + role.replace("role", "chief").replace("rank", "aide"),
                "      aide: Role" + rank.replace("role", "chief").replace("rank", "aide"),
                "  Member:",
                "    meta: entity @expose(20) @Index(name=\"ix_name\", columnList=\"name\")",
                "    fields:",
                "      memberId: long @id @sequence",
                "      name: string(20)",
                "      role: Role! @unique" + role,
                "      rank: Role!" + rank,
                "      desk: Desk @Embedded" + more,
                "");
    }

    /**
     * A name that goes from one enumeration to another, in a history an earlier release wrote: a chain, and two that
     * change places - each field reads its own values behind it. The next build writes nothing, although the names of
     * the state and the model may be the same in both orders, and one with another change writes that alone.
     */
    @Test
    public void aNameThatGoesFromOneEnumerationToAnotherTakesNoValues() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            // MyBatis reads @column as it did; @db is what it did not.
            String word = mode.equals("jpa") ? " @column(" : " @db(";
            for (String last : new String[] {"rank_cd", "role"}) {
                String role = word + "rank)";
                String rank = word + last + ")";
                String where = mode + " " + last + "\n";
                File project = project(ranks("", "", ""), mode);
                System.setProperty(DdlConfig.DATABASES, "h2");
                System.setProperty(DdlConfig.MIGRATION, "flyway");
                System.setProperty("elasticore.ddl.now", "20260101000000");
                run(project);
                String change = change(project, ranks(role, rank, ""), "20260102000000");
                assertFalse(change.contains("REVIEW") || change.contains("DROP COLUMN"), where + change);
                assertFalse(change.contains("ADD COLUMN"), where + change);

                System.setProperty("elasticore.ddl.now", "20260103000000");
                run(project);
                assertEquals(2, migrations(project).length, where + Arrays.toString(migrations(project)));
                String later = change(project, ranks(role, rank, "\n      note: string(5)"), "20260104000000");
                assertFalse(later.contains("RENAME"), where + later);
                assertTrue(later.contains("ADD COLUMN note"), where + later);

                try (Connection c =
                        DriverManager.getConnection("jdbc:h2:mem:ranks" + System.nanoTime() + ";DB_CLOSE_DELAY=-1")) {
                    execute(c, read(new File(project, "src/main/resources/db/migration/h2/V20260101000000__init.sql")));
                    try (Statement st = c.createStatement()) {
                        st.execute("INSERT INTO member (name, role, rank, chief, aide)"
                                + " VALUES ('Kim', 'ADM', 'USR', 'ADM', 'USR')");
                    }
                    execute(c, change);
                    execute(c, later);
                    try (Statement st = c.createStatement();
                            ResultSet r = st.executeQuery("SELECT * FROM member")) {
                        assertTrue(r.next());
                        assertEquals("ADM", r.getString("rank"), where + "the role is in rank now");
                        assertEquals("USR", r.getString(last), where + "and the rank in " + last);
                        assertEquals("ADM", r.getString("aide"), where);
                        assertEquals("USR", r.getString(last.equals("role") ? "chief" : "aide_cd"), where);
                    }
                    // The unique index is the role's still.
                    try (Statement st = c.createStatement()) {
                        st.execute("INSERT INTO member (name, rank, " + last + ") VALUES ('Lee', 'USR', 'USR')");
                        try {
                            st.execute("INSERT INTO member (name, rank, " + last + ") VALUES ('Choi', 'USR', 'ADM')");
                            org.junit.jupiter.api.Assertions.fail(where + "two of one role");
                        } catch (java.sql.SQLException twice) {
                            assertEquals("23505", twice.getSQLState(), where + twice);
                        }
                    }
                }
            }
        }
    }

    /**
     * A dictionary turned on over a history of rc5: its stop comes first and lists the enumerations by the columns they
     * have there, also where a name goes from one to another; no migration is written. With the dictionary there from
     * the start, the rename of an enumeration is a migration.
     */
    @Test
    public void aDictionaryListsAnEnumerationByTheColumnTheHistoryHas() throws Exception {
        String words = "words:\n  member: MBR\n  name: NM\n  desk: DSK\n  role: ROLE\n  rank: RANK\n  chief: CHIEF\n"
                + "  aide: AIDE\nclasses:\n  id: ID\n";
        String[][] cases = {
            {" @column(role_cd)", "", "role -> role_cd", ""},
            {" @column(rank)", " @column(rank_cd)", "role -> rank", "rank -> rank_cd"},
            {" @column(rank)", " @column(role)", "role -> rank", "rank -> role"},
        };
        for (String mode : new String[] {"jpa", "mybatis"}) {
            for (String[] each : cases) {
                String role = mode.equals("jpa") ? each[0] : each[0].replace("@column", "@db");
                String rank = mode.equals("jpa") ? each[1] : each[1].replace("@column", "@db");
                File project = project(ranks("", "", ""), mode);
                System.setProperty(DdlConfig.DATABASES, "h2");
                System.setProperty(DdlConfig.MIGRATION, "flyway");
                naming(project, null);
                System.setProperty("elasticore.ddl.now", "20260101000000");
                run(project);
                naming(project, words);
                model(project, ranks(role, rank, ""));
                System.setProperty("elasticore.ddl.now", "20260102000000");
                String log = run(project, 1);
                String line = log.substring(log.indexOf("the naming dictionary renames tables and columns"));
                line = line.substring(0, line.indexOf('\n'));
                assertTrue(line.contains("member -> mbr ("), mode + "\n" + line);
                assertTrue(line.contains(each[2]) && line.contains(each[3]), mode + "\n" + line);
                assertFalse(line.contains("no pair was found"), mode + "\n" + line);
                assertEquals(1, migrations(project).length, mode + Arrays.toString(migrations(project)));

                project = project(ranks("", "", ""), mode);
                naming(project, words);
                System.setProperty("elasticore.ddl.now", "20260101000000");
                run(project);
                String change = change(project, ranks(role, rank, ""), "20260102000000");
                assertTrue(change.contains("ALTER TABLE mbr ALTER COLUMN role RENAME TO "), mode + "\n" + change);
                assertFalse(change.contains("ADD COLUMN"), mode + "\n" + change);
            }
        }
        naming(null, null);
    }

    private static String payments(String card, String bank) {
        return String.join(
                "\n",
                "enumeration:",
                "  Kind:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: string(3)",
                "    enum:",
                "      FAST: FST",
                "      SLOW: SLW",
                "entity:",
                "  Payment:",
                "    meta: entity @expose(20) @audited",
                "    fields:",
                "      paymentId: long @id @sequence",
                "      amount: int",
                "  Card:",
                "    meta: entity @expose(20) @audited @extend(Payment) @rollup(type=CARD)",
                "    fields:",
                "      kind: Kind" + card,
                "  Bank:",
                "    meta: entity @expose(20) @audited @extend(Payment) @rollup(type=BANK)",
                "    fields:",
                "      kind: Kind" + bank,
                "");
    }

    /** Children of one table: where one keeps the column, the values of the other are copied - in the history's too. */
    @Test
    public void aColumnAnotherChildKeepsIsCopied() throws Exception {
        for (String mapping : new String[] {"", "    mapping: xml\n"}) {
            System.setProperty("elasticore.architecture", mapping.isEmpty() ? "layered" : "hexagonal");
            File project = project(payments("", ""), "jpa");
            File env = new File(project, "src/main/resources/blueprint/dgshop/env.yml");
            Files.write(
                    env.toPath(),
                    read(env)
                            .replace("    j2ee: jakarta\n", "    j2ee: jakarta\n" + mapping)
                            .getBytes(StandardCharsets.UTF_8));
            System.setProperty(DdlConfig.DATABASES, "h2");
            System.setProperty(DdlConfig.MIGRATION, "flyway");
            System.setProperty("elasticore.ddl.now", "20260101000000");
            run(project);
            String change = change(project, payments(" @column(KIND_CD)", ""), "20260102000000");
            assertFalse(change.contains("RENAME"), change);
            for (String table : new String[] {"payment", "payment_aud"}) {
                assertTrue(change.contains("\nALTER TABLE " + table + " ADD COLUMN kind_cd VARCHAR(3);\n"), change);
                assertTrue(
                        change.contains("\nUPDATE " + table + " SET kind_cd = kind WHERE dtype IN ('CARD');\n"),
                        change);
            }
            System.setProperty("elasticore.ddl.now", "20260103000000");
            run(project);
            assertEquals(2, migrations(project).length, Arrays.toString(migrations(project)));
            // One of them called otherwise behind it, with the value its rows have: they are not copied over again.
            model(project, payments(" @column(KIND_CD)", "").replace("  Card:", "  Plastic:"));
            System.setProperty("elasticore.ddl.now", "20260104000000");
            run(project);
            assertEquals(2, migrations(project).length, Arrays.toString(migrations(project)));

            try (Connection c =
                    DriverManager.getConnection("jdbc:h2:mem:kinds" + System.nanoTime() + ";DB_CLOSE_DELAY=-1")) {
                execute(c, read(new File(project, "src/main/resources/db/migration/h2/V20260101000000__init.sql")));
                try (Statement st = c.createStatement()) {
                    st.execute(
                            "INSERT INTO payment (dtype, amount, kind) VALUES ('CARD', 1, 'FST'), ('BANK', 2, 'SLW')");
                }
                execute(c, change);
                try (Statement st = c.createStatement();
                        ResultSet r = st.executeQuery("SELECT kind_cd, kind FROM payment ORDER BY amount")) {
                    assertTrue(r.next());
                    assertEquals("FST", r.getString(1));
                    assertTrue(r.next());
                    assertNull(r.getString(1));
                    assertEquals("SLW", r.getString(2));
                }
            }
        }
    }

    /** The text of a field that is gone is no enumeration's; and an entity named in lower case has its table too. */
    @Test
    public void whatHeldSomethingElseStaysBeside() throws Exception {
        String[] enumeration = {
            "enumeration:",
            "  Role:",
            "    meta: enum @db(code)",
            "    fields:",
            "      code: string(3)",
            "    enum:",
            "      ADMIN: ADM",
            "entity:",
            "  member:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      memberId: long @id @sequence",
            ""
        };
        String head = String.join("\n", enumeration);
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        File project = project(head + "      oldRole: string(3) @column(role)\n", "jpa");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        String change = change(project, head + "      role: Role @column(ROLE_CD)\n", "20260102000000");
        assertTrue(change.contains("\nALTER TABLE member ADD COLUMN role_cd VARCHAR(3);\n"), change);
        assertTrue(change.contains("\n-- ALTER TABLE member DROP COLUMN role;\n"), change);

        project = project(head + "      role: Role\n", "jpa");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        change = change(project, head + "      role: Role @column(ROLE_CD)\n", "20260102000000");
        assertTrue(change.contains("\nALTER TABLE member ALTER COLUMN role RENAME TO role_cd;\n"), change);
    }

    private static final String FLAG = "\"enumColumns\" : \"named\"";

    private static File state(File project) {
        return new File(project, "src/main/resources/db/migration/schema-state.json");
    }

    /** What changes behind the upgrade is the DSL's change: an entity called otherwise, a swap taken back, a new one. */
    @Test
    public void theUpgradeIsMadeOnce() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        String words = ranks(" @column(rank)", " @column(role)", "");
        File project = project(ranks("", "", ""), "jpa");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        // Without a name of the DSL there is one reading of the state, and nothing said of it.
        assertFalse(read(state(project)).contains("enumColumns"), read(state(project)));
        change(project, words, "20260102000000");
        assertTrue(read(state(project)).contains(FLAG), read(state(project)));

        // The entity called otherwise, on the table it has: no column of it changes.
        model(
                project,
                words.replace("  Member:", "  Person:")
                        .replace("columnList=\"name\")", "columnList=\"name\") @table(member)"));
        System.setProperty("elasticore.ddl.now", "20260103000000");
        run(project);
        assertEquals(2, migrations(project).length, Arrays.toString(migrations(project)));

        // The swap taken back has the same columns: as for any other field, it is not seen in them. The unique index
        // is.
        String back = change(project, ranks("", "", ""), "20260104000000");
        assertFalse(back.contains("COLUMN"), back);
        assertTrue(back.contains("CREATE UNIQUE INDEX uk_member_role ON member (role)"), back);
        assertTrue(read(state(project)).contains(FLAG), "once and for good");
        back = change(project, words, "20260104000001");
        assertFalse(back.contains("COLUMN"), back);

        // Another name later: a new column, and the old one to review.
        String change = change(project, words.replace("@column(rank)", "@column(rk)"), "20260105000000");
        assertFalse(change.contains("RENAME"), change);
        assertTrue(change.contains("ADD COLUMN rk "), change);
    }

    /** The entity gets another name in the build of the upgrade: its table is the same one, and so are its columns. */
    @Test
    public void anEntityRenamedWithTheUpgradeKeepsItsValues() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        for (String mode : new String[] {"jpa", "mybatis"}) {
            String word = mode.equals("jpa") ? " @column(" : " @db(";
            File project = project(ranks("", "", ""), mode);
            System.setProperty("elasticore.ddl.now", "20260101000000");
            run(project);
            String change = change(
                    project,
                    ranks(word + "rank)", word + "rank_cd)", "")
                            .replace("  Member:", "  Person:")
                            .replace("columnList=\"name\")", "columnList=\"name\") @table(member)"),
                    "20260102000000");
            int first = change.indexOf("\nALTER TABLE member ALTER COLUMN rank RENAME TO rank_cd;\n");
            assertTrue(first >= 0, mode + change);
            assertTrue(
                    change.indexOf("\nALTER TABLE member ALTER COLUMN role RENAME TO rank;\n") > first, mode + change);
            assertFalse(change.contains("ADD COLUMN"), mode + change);
        }
    }

    /** elcoreDdl first behind the upgrade reads the classes of before: no migration by names they do not have. */
    @Test
    public void theDdlAloneWaitsForTheClasses() throws Exception {
        for (String last : new String[] {"rank_cd", "role"}) {
            File project = project(ranks("", "", ""), "jpa");
            System.setProperty(DdlConfig.DATABASES, "h2");
            System.setProperty(DdlConfig.MIGRATION, "flyway");
            System.setProperty("elasticore.ddl.now", "20260101000000");
            run(project);
            String before = read(state(project));
            model(project, ranks(" @column(rank)", " @column(" + last + ")", ""));
            System.setProperty("elasticore.ddl.now", "20260102000000");
            System.setProperty("elasticore.ddl.only", "true");
            String log;
            try {
                log = run(project, 1);
            } finally {
                System.clearProperty("elasticore.ddl.only");
            }
            assertTrue(
                    log.contains(
                            "Member.rank, Member.role have the column of before 3.1 - run elcore3 first; nothing was"
                                    + " written"),
                    log);
            assertEquals(1, migrations(project).length);
            assertEquals(before, read(state(project)));
            // The build writes the classes and the migration, and the DDL alone has nothing to add.
            run(project);
            assertEquals(2, migrations(project).length);
            assertTrue(read(state(project)).contains(FLAG));
            System.setProperty("elasticore.ddl.only", "true");
            try {
                System.setProperty("elasticore.ddl.now", "20260103000000");
                run(project);
            } finally {
                System.clearProperty("elasticore.ddl.only");
            }
            assertEquals(2, migrations(project).length);
        }
    }

    /** An older schema.yml, of a project that does not commit it: it has no one in the column, so the field is none that is new. */
    @Test
    public void anOlderSchemaFileMakesNoFieldNew() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        File project = project(renamedModel("other", ""), "jpa");
        File yml = new File(project, "src/main/resources/blueprint/schema.yml");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        String older = read(yml).replaceAll("      (role|kind|frame): [^\\n]*\\n", "");
        assertFalse(older.contains("(name = \"role\""), older);
        write(yml, older);
        String change = change(project, renamedModel("other", " @column(X)"), "20260102000000");
        for (String column : new String[] {"role", "kind", "frame"}) {
            assertTrue(
                    change.contains("\nALTER TABLE member ALTER COLUMN " + column + " RENAME TO " + column + "_cd;\n"),
                    change);
        }
        assertFalse(change.contains("DROP COLUMN role"), change);
    }

    /** A class that says the old column itself keeps it, and the build that names the others says so. */
    @Test
    public void aClassThatKeepsItsColumnIsSaid() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        File project = project(renamedModel("other", ""), "jpa");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        // The developer said the column in the class: the DSL's change is on the same line.
        File entity = new File(project, "src/main/java/io/acme/dgshop/domain/model/Member.java");
        String mine = read(entity);
        int column = mine.lastIndexOf("@Column(", mine.indexOf("private Role role;")) + "@Column(".length();
        write(entity, mine.substring(0, column) + "name = \"role\", " + mine.substring(column));
        model(project, renamedModel("other", " @column(X)"));
        System.setProperty("elasticore.ddl.now", "20260102000000");
        assertTrue(run(project, 1).contains("1 conflict(s)"));
        assertEquals(1, migrations(project).length, "nothing is written before it is resolved");
        write(
                entity,
                read(entity)
                        .replaceAll("(?s)<<<<<<< yours[^\\n]*\\n(.*?)=======.*?>>>>>>> elasticore[^\\n]*\\n", "$1"));
        String log = run(project);
        assertTrue(read(entity).contains("@Column(name = \"role\""), read(entity));
        assertTrue(log.contains("ddl: Member.role stayed in the column of before 3.1, since the class says so"), log);
        assertFalse(log.contains("Addr.kind stayed"), log);
        System.setProperty("elasticore.ddl.now", "20260103000000");
        assertFalse(run(project).contains("stayed in the column"));
        assertEquals(2, migrations(project).length);
    }

    /** A state that starts from the model as it is has the names of now: nothing is renamed behind it. */
    @Test
    public void aBaselineHasTheNamesOfNow() throws Exception {
        for (String last : new String[] {"rank_cd", "role"}) {
            String model = ranks(" @column(rank)", " @column(" + last + ")", "");
            File project = project(model, "jpa");
            System.setProperty(DdlConfig.DATABASES, "h2");
            System.setProperty(DdlConfig.MIGRATION, "flyway");
            write(
                    new File(project, "src/main/resources/db/migration/h2/V1__own.sql"),
                    "CREATE TABLE member (member_id BIGINT);\n");
            System.setProperty("elasticore.ddl.now", "20260101000000");
            System.setProperty(DdlRun.BASELINE, "true");
            run(project);
            System.clearProperty(DdlRun.BASELINE);
            assertEquals(1, migrations(project).length);
            String change = change(
                    project,
                    model.replace("      name: string(20)", "      name: string(20)\n      note: string(5)"),
                    "20260102000000");
            assertTrue(change.contains("ADD COLUMN note"), change);
            assertFalse(change.contains("RENAME"), change);
        }
    }

    /** One domain's build says what it changes; the others' columns are said by the build that writes their code. */
    @Test
    public void aBuildOfOneDomainSaysItsOwn() throws Exception {
        String said = "This build calls these columns otherwise - ";
        File project = project(renamedModel("role", ""), "jpa");
        String store =
                "enumeration:\n  Shelf:\n    meta: enum @db(code)\n    fields:\n      code: string(3)\n    enum:\n"
                        + "      TOP: TOP\nentity:\n  Box:\n    meta: entity @expose(20)\n    fields:\n      boxId: long @id @sequence\n"
                        + "      shelf: Shelf\n";
        File blueprint = new File(project, "src/main/resources/blueprint");
        write(
                new File(blueprint, "store/env.yml"),
                read(new File(blueprint, "dgshop/env.yml")).replace("dgshop", "store"));
        write(new File(blueprint, "store/model/model.yml"), store);
        run(project);
        model(project, renamedModel("role", " @column(X)"));
        write(
                new File(blueprint, "store/model/model.yml"),
                store.replace("shelf: Shelf", "shelf: Shelf @column(SHELF_CD)"));

        // The client's run writes no column.
        assertFalse(client(project).contains(said));
        System.setProperty("elasticore.domain", "store");
        String log;
        try {
            log = run(project);
        } finally {
            System.clearProperty("elasticore.domain");
        }
        assertTrue(log.contains(said + "`[store] Box.shelf`: column `shelf` is now `shelf_cd`. Rename"), log);
        String yml = read(new File(blueprint, "schema.yml"));
        assertTrue(yml.contains("@Column(name = \"SHELF_CD\""), yml);
        assertFalse(yml.contains("role_cd"), "the code there has the old name: " + yml);

        log = run(project);
        assertTrue(log.contains("`[dgshop] Member.role`: column `role` is now `role_cd`"), log);
        assertFalse(log.contains("Box.shelf`: column"), log);
        assertTrue(read(new File(blueprint, "schema.yml")).contains("role_cd"));
        assertFalse(run(project).contains(said));
    }

    /** What stays in the same table is said where no migration copies it. */
    @Test
    public void whatOthersKeepIsSaid() throws Exception {
        File project = project(payments("", ""), "jpa");
        run(project);
        model(project, payments(" @column(KIND_CD)", ""));
        String log = run(project);
        assertTrue(
                log.contains(
                        "`[dgshop] Card.kind`: column `kind` is now `kind_cd` (`kind` stays for Bank: add `kind_cd` and"
                                + " copy the values of the other rows into it)"),
                log);
    }

    /** Without migrations the order is the hand's to keep: it is said beside each. */
    @Test
    public void theOrderIsSaidWhereNoMigrationKeepsIt() throws Exception {
        String[][] cases = {
            {
                "rank_cd",
                "`[dgshop] Member.rank`: column `rank` is now `rank_cd`; ",
                "`[dgshop] Member.role`: column `role` is now `rank` (once `rank` is free)"
            },
            {
                "role",
                "`[dgshop] Member.role`: column `role` is now `rank` (`rank` is the name of another until then: rename that"
                        + " one to a name in between first)",
                "`[dgshop] Member.rank`: column `rank` is now `role`"
            }
        };
        for (String[] each : cases) {
            File project = project(ranks("", "", ""), "jpa");
            run(project);
            model(project, ranks(" @column(rank)", " @column(" + each[0] + ")", ""));
            String log = run(project);
            assertTrue(log.contains(each[1]) && log.contains(each[2]), log);
            assertTrue(log.indexOf(each[1]) < log.indexOf(each[2]), log);
        }
    }

    private static void write(File file, String text) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private String[] migrations(File project) {
        // By name: the directory's own order differs from one file system to the next.
        String[] files = new File(project, "src/main/resources/db/migration/h2").list();
        Arrays.sort(files);
        return files;
    }

    private static String clubs(String name, String more) {
        return String.join(
                "\n",
                "entity:",
                "  " + name + ":",
                "    meta: entity @expose(20)",
                "    fields:",
                "      no: long @id @sequence",
                "      title: string(30)" + more,
                "  Venue:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      venueId: long @id @sequence",
                "      city: string(30)",
                "");
    }

    /**
     * An entity called otherwise is a new table and an old one, in the migration of the build that changes it: the
     * tables are read off the sources, and the old entity's is removed only behind that. The next build has nothing to
     * write, and elcoreValidate nothing to say. The same for an entity that is gone.
     */
    @Test
    public void anEntityRenamedOrRemovedIsOneMigration() throws Exception {
        String[][] shapes = {
            {"java", "layered", "jpa", ""},
            {"java", "hexagonal", "jpa", ""},
            {"java", "hexagonal", "jpa", "    mapping: xml\n"},
            {"kotlin", "layered", "jpa", ""},
            {"kotlin", "hexagonal", "jpa", ""},
            {"java", "layered", "mybatis", ""},
            {"kotlin", "hexagonal", "mybatis", ""},
        };
        for (String[] shape : shapes) {
            String where = String.join(" ", shape).trim() + "\n";
            System.setProperty("elasticore.language", shape[0]);
            System.setProperty("elasticore.architecture", shape[1]);
            for (boolean renamed : new boolean[] {true, false}) {
                File project = project(clubs("Club", ""), shape[2]);
                File env = new File(project, "src/main/resources/blueprint/dgshop/env.yml");
                Files.write(
                        env.toPath(),
                        read(env)
                                .replace("    j2ee: jakarta\n", "    j2ee: jakarta\n" + shape[3])
                                .getBytes(StandardCharsets.UTF_8));
                System.setProperty(DdlConfig.DATABASES, "h2");
                System.setProperty(DdlConfig.MIGRATION, "flyway");
                System.setProperty("elasticore.ddl.now", "20260101000000");
                run(project);
                String all = clubs("Team", "\n      nick: string(10)");
                String now = renamed ? all : "entity:\n" + all.substring(all.indexOf("  Venue:"));
                String change = where + change(project, now, "20260102000000");
                assertEquals(renamed, change.contains("\nCREATE TABLE team ("), change);
                assertTrue(change.contains("\n-- DROP TABLE club"), change);
                // The full schema has the tables the application has.
                assertFalse(
                        read(new File(project, "src/main/resources/db/schema-h2.sql"))
                                .contains(" club "),
                        where);

                System.setProperty("elasticore.ddl.now", "20260103000000");
                run(project);
                assertEquals(2, migrations(project).length, where + Arrays.toString(migrations(project)));
                System.setProperty(RulesGenRunner.PROP_VALIDATE, "true");
                try {
                    run(project);
                } finally {
                    System.clearProperty(RulesGenRunner.PROP_VALIDATE);
                }
            }
        }
    }

    /** The rows of an entity that points at the renamed one point at the old table: the new key waits with its drop. */
    @Test
    public void aKeyToATableThatIsNewAndEmptyWaits() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            String model = clubs("Club", "")
                    + "  Fan:\n    meta: entity @expose(20)\n    fields:\n      fanId: long @id @sequence\n      club: Club @ManyToOne\n";
            File project = project(model, mode);
            System.setProperty(DdlConfig.DATABASES, "h2");
            System.setProperty(DdlConfig.MIGRATION, "flyway");
            System.setProperty("elasticore.ddl.now", "20260101000000");
            run(project);
            String change = change(project, model.replace("Club", "Team"), "20260102000000");
            assertTrue(change.contains("\nCREATE TABLE team ("), mode + change);
            assertTrue(change.contains("\nALTER TABLE fan DROP CONSTRAINT fk_fan_club;\n"), mode + change);
            assertTrue(
                    change.contains(
                            "\n-- foreign key fk_fan_club - team is new and empty: move the rows there first\n"),
                    mode + change);
            assertTrue(change.contains("\n-- ALTER TABLE fan ADD CONSTRAINT fk_fan_club FOREIGN KEY"), mode + change);
            try (Connection c =
                    DriverManager.getConnection("jdbc:h2:mem:fans" + System.nanoTime() + ";DB_CLOSE_DELAY=-1")) {
                execute(c, read(new File(project, "src/main/resources/db/migration/h2/V20260101000000__init.sql")));
                try (Statement st = c.createStatement()) {
                    st.execute("INSERT INTO club (title) VALUES ('one')");
                    st.execute("INSERT INTO fan (club_no) SELECT no FROM club");
                }
                execute(c, change);
            }
        }
    }

    /**
     * Two branches that each wrote a migration, merged: the migrations of both stay, and the state starts from the model of
     * both. Going on from the state of one, the build wrote what the other had written once more.
     */
    @Test
    public void twoBranchesGoOnFromTheModelOfBoth() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            System.setProperty(DdlConfig.DATABASES, "h2");
            System.setProperty(DdlConfig.MIGRATION, "flyway");
            File mine = project(clubs("Club", ""), mode);
            System.setProperty("elasticore.ddl.now", "20260101000000");
            run(mine);
            File theirs = project(clubs("Club", ""), mode);
            run(theirs);
            change(mine, clubs("Club", "\n      memo: string(50)"), "20260102000000");
            change(theirs, clubs("Club", "\n      nick: string(20)"), "20260103000000");
            // The merge: the model and the migrations of both.
            String merged = clubs("Club", "\n      memo: string(50)\n      nick: string(20)");
            File h2 = new File(mine, "src/main/resources/db/migration/h2");
            for (File f : new File(theirs, "src/main/resources/db/migration/h2").listFiles()) {
                write(new File(h2, f.getName()), read(f));
            }
            String conflict =
                    "<<<<<<< HEAD\n" + read(state(mine)) + "=======\n" + read(state(theirs)) + ">>>>>>> theirs\n";
            // The state of one of them has not what the other wrote: the column is added a second time.
            write(state(mine), read(state(theirs)));
            String twice = change(mine, merged, "20260104000000");
            assertTrue(twice.contains("ADD COLUMN memo"), twice);
            assertFalse(twice.contains("ADD COLUMN nick"), twice);
            for (File f : h2.listFiles()) if (f.getName().startsWith("V20260104000000__")) Files.delete(f.toPath());
            write(state(mine), conflict);
            assertTrue(run(mine, 1)
                    .contains("keep the migrations of both, delete the state and build once with -PddlBaseline"));
            Files.delete(state(mine).toPath());
            System.setProperty(DdlRun.BASELINE, "true");
            run(mine);
            System.clearProperty(DdlRun.BASELINE);
            String[] all = h2.list();
            Arrays.sort(all);
            assertEquals(3, all.length, Arrays.toString(all));
            // From there on as ever.
            String next = change(
                    mine, merged.replace("nick: string(20)", "nick: string(20)\n      since: int"), "20260105000000");
            assertTrue(next.contains("ADD COLUMN since"), next);
            assertFalse(next.contains("memo") || next.contains("nick"), next);
            try (Connection c =
                    DriverManager.getConnection("jdbc:h2:mem:merged" + System.nanoTime() + ";DB_CLOSE_DELAY=-1")) {
                all = h2.list();
                Arrays.sort(all);
                for (String name : all) execute(c, read(new File(h2, name)));
                try (Statement st = c.createStatement()) {
                    st.execute("INSERT INTO club (title, memo, nick, since) VALUES ('one', 'm', 'n', 1)");
                }
            }
        }
    }

    /** A class that stays keeps its table: one that was edited, one the project's own code uses, one written by hand. */
    @Test
    public void anEntityThatStaysInTheSourcesKeepsItsTable() throws Exception {
        for (String how : new String[] {"edited", "used", "own"}) {
            File project = project(clubs("Club", ""), "jpa");
            System.setProperty(DdlConfig.DATABASES, "h2");
            System.setProperty(DdlConfig.MIGRATION, "flyway");
            System.setProperty("elasticore.ddl.now", "20260101000000");
            File entity = new File(project, "src/main/java/io/acme/dgshop/domain/model/Club.java");
            if (how.equals("own")) {
                write(
                        new File(entity.getParentFile(), "Coach.java"),
                        "package io.acme.dgshop.domain.model;\n\nimport jakarta.persistence.Entity;\nimport jakarta.persistence.Id;\n\n"
                                + "@Entity\npublic class Coach {\n    @Id\n    private Long coachId;\n}\n");
            }
            run(project);
            assertTrue(entity.isFile(), entity.getPath());
            if (how.equals("edited")) {
                write(
                        entity,
                        read(entity)
                                .replace("private String title;", "private String title;\n\n\tprivate String mine;"));
            } else if (how.equals("used")) {
                write(
                        new File(entity.getParentFile(), "Fans.java"),
                        "package io.acme.dgshop.domain.model;\n\npublic class Fans {\n    private Club club;\n}\n");
            }
            String change = how + "\n" + change(project, clubs("Team", ""), "20260102000000");
            assertTrue(change.contains("\nCREATE TABLE team ("), change);
            assertEquals(how.equals("own"), change.contains("DROP TABLE club"), change);
            assertEquals(!how.equals("own"), entity.isFile(), how);
            assertFalse(change.contains("coach"), change);
            System.setProperty("elasticore.ddl.now", "20260103000000");
            run(project);
            assertEquals(2, migrations(project).length, how + Arrays.toString(migrations(project)));
        }
    }

    /** The tables that have the field: a parent's, a value object's, a list of value objects, a subclass's row. */
    private static String renamedModel(String role, String column) {
        return String.join(
                "\n",
                "enumeration:",
                "  Role:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: string(3)",
                "    enum:",
                "      ADMIN: ADM",
                "entity:",
                "  Stamp:",
                "    meta: entity @abstract",
                "    fields:",
                "      frame: Role" + column.replace("X", "frame_cd"),
                "  Place:",
                "    meta: entity @embeddable",
                "    fields:",
                "      zone: Role" + column.replace("X", "zone_cd"),
                "  Origin:",
                "    meta: entity @abstract",
                "    fields:",
                "      origin: Role" + column.replace("X", "origin_cd"),
                "  Parcel:",
                "    meta: entity @embeddable @extend(Origin)",
                "    fields:",
                "      parcel: string(20)",
                "  Addr:",
                "    meta: entity @embeddable @extend(Place)",
                "    fields:",
                "      kind: Role" + column.replace("X", "kind_cd"),
                "  Member:",
                "    meta: entity @expose(20) @extend(Stamp)",
                "    fields:",
                "      memberId: long @id @sequence",
                "      role: Role" + column.replace("X", "role_cd"),
                "      home: Addr @Embedded",
                "      work: Addr @embedded(wk)",
                "      parcel: Parcel @Embedded",
                // Another table, which never had such a field: one column goes and another comes.
                "  MemberLog:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      logId: long @id @sequence",
                "      " + role + ": string(20)",
                "");
    }

    @Test
    public void aColumnIsRenamedInTheTablesThatHaveTheFieldAlone() throws Exception {
        for (String language : new String[] {"java", "kotlin"}) {
            for (String architecture : new String[] {"layered", "hexagonal"}) {
                for (String mode : new String[] {"jpa", "mybatis"}) {
                    String where = language + " " + architecture + " " + mode + "\n";
                    System.setProperty("elasticore.language", language);
                    System.setProperty("elasticore.architecture", architecture);
                    File project = project(renamedModel("role", ""), mode);
                    System.setProperty(DdlConfig.DATABASES, "h2");
                    System.setProperty(DdlConfig.MIGRATION, "flyway");
                    System.setProperty("elasticore.ddl.now", "20260101000000");
                    run(project);
                    // MyBatis reads @column on an enumeration as it did; @db is what it did not.
                    String change = where
                            + change(
                                    project,
                                    renamedModel("role_cd", mode.equals("jpa") ? " @column(X)" : " @db(X)"),
                                    "20260102000000");
                    for (String column : new String[] {"role", "kind", "frame", "zone"}) {
                        assertTrue(
                                change.contains(
                                        "ALTER TABLE member ALTER COLUMN " + column + " RENAME TO " + column + "_cd;"),
                                change);
                    }
                    assertFalse(change.contains("wk_"), change);
                    assertFalse(change.contains("ALTER TABLE member_log ALTER COLUMN role RENAME"), change);
                    assertTrue(change.contains("ALTER TABLE member_log ADD COLUMN role_cd VARCHAR(20)"), change);
                    assertTrue(change.contains("-- ALTER TABLE member_log DROP COLUMN role"), change);
                }
            }
        }
    }

    /** A list of values has a table of its own, a subclass's column lies in its root's table. */
    @Test
    public void aColumnIsRenamedInTheTableOfAListAndInTheRootsOfASubclass() throws Exception {
        String model = String.join(
                "\n",
                "enumeration:",
                "  Role:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: string(3)",
                "    enum:",
                "      ADMIN: ADM",
                "entity:",
                "  Addr:",
                "    meta: entity @embeddable",
                "    fields:",
                "      kind: Role COLUMN(kind_cd)",
                "  Party:",
                "    meta: entity @expose(20)",
                "    fields:",
                "      partyId: long @id @sequence",
                "      homes: List<Addr> @jpa:ElementCollection",
                "  Person:",
                "    meta: entity @extend(Party)",
                "    fields:",
                "      grade: Role COLUMN(grade_cd)",
                "");
        File project = project(model.replaceAll(" COLUMN\\(\\w+\\)", ""), "jpa");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        String change = change(project, model.replace("COLUMN", "@column"), "20260102000000");
        assertTrue(change.contains("ALTER TABLE party ALTER COLUMN grade RENAME TO grade_cd;"), change);
        assertTrue(change.contains("ALTER TABLE party_homes ALTER COLUMN kind RENAME TO kind_cd;"), change);
        assertFalse(change.contains("DROP COLUMN"), change);
    }

    /** A list in a class the entities take over, and one in a value object: %s is what more the model has. */
    private static String lists(String store, String more) {
        return String.join(
                        "\n",
                        "enumeration:",
                        "  Role:",
                        "    meta: enum @db(code)",
                        "    fields:",
                        "      code: string(3)",
                        "    enum:",
                        "      ADMIN: ADM",
                        "entity:",
                        "  Clerk:",
                        "    meta: entity @expose(20)",
                        "    fields:",
                        "      clerkId: long @id @sequence",
                        "      name: string(20)",
                        "  Frame:",
                        "    meta: entity @abstract",
                        "    fields:",
                        "      grades: List<Role>",
                        "  Place:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      city: string(20)",
                        "      helpers: List<Clerk> @ManyToMany",
                        "      roles: List<Role>",
                        "  Store:",
                        "    meta: entity @expose(20) @audited" + (store.contains("Frame") ? " @extend(Frame)" : ""),
                        "    fields:",
                        "      storeId: long @id @sequence",
                        "      name: string(20)")
                + "\n" + store.replace("Frame\n", "") + more;
    }

    private static String desk(String extend, String fields) {
        return "  Desk:\n    meta: entity @expose(20)" + extend + "\n    fields:\n      deskId: long @id @sequence\n"
                + fields;
    }

    private static List<String> rows(Connection c, String table) throws Exception {
        List<String> out = new ArrayList<String>();
        try (Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT * FROM " + table)) {
            int n = rs.getMetaData().getColumnCount();
            while (rs.next()) {
                StringBuilder row = new StringBuilder();
                for (int i = 1; i <= n; i++) row.append(i > 1 ? " " : "").append(rs.getString(i));
                out.add(row.toString());
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    /**
     * The table of a list is named after the class that declares it, or the entity, and otherwise once the class is in a
     * second place: the rows were the first one's, and stay its own. There and back again.
     */
    @Test
    public void theRowsOfAListGoWithItsTable() throws Exception {
        String home = "      home: Place @embedded(home)\n";
        String work = "      work: Place @embedded(work)\n";
        String[][] steps = {
            // the model before, the model after, the tables with the rows before and after
            {lists("Frame\n", ""), lists("Frame\n", desk(" @extend(Frame)", "")), "frame_grades", "store_grades"},
            {lists(home, ""), lists(home, desk("", home)), "place_roles", "store_roles"},
            {lists(home, ""), lists(home, desk("", home)), "store_helpers", "store_helpers"},
            {lists(home, ""), lists(home + work, ""), "store_helpers", "store_home_helpers"},
            {lists(home, ""), lists(home + work, ""), "place_roles", "store_home_roles"},
            // The entity takes a list of the name itself: the value's gives way, and takes its rows along.
            {
                lists(home, ""),
                lists(home + "      helpers: List<Clerk> @ManyToMany\n", ""),
                "store_helpers",
                "store_home_helpers"
            },
        };
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql,oracle,sqlserver");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        for (String[] step : steps) {
            for (boolean older : new boolean[] {false, true}) {
                // What a state of before does not say is whose the rows are where the entity has both.
                if (older && !step[2].startsWith("frame") && !step[3].equals("store_roles")) continue;
                File project = project(step[0], "jpa");
                System.setProperty("elasticore.ddl.now", "20260101000000");
                run(project);
                File state = state(project);
                String said = read(state);
                assertTrue(said.contains("\"list\" : \""), said);
                if (older)
                    Files.write(
                            state.toPath(),
                            said.replaceAll("(?m)^ *\"list\" : .*\\R", "").getBytes(StandardCharsets.UTF_8));
                String change = change(project, step[1], "20260102000000");
                try (Connection c = DriverManager.getConnection("jdbc:h2:mem:lists" + System.nanoTime())) {
                    execute(c, read(new File(project, "src/main/resources/db/migration/h2/" + migrations(project)[0])));
                    try (Statement st = c.createStatement()) {
                        st.execute("INSERT INTO clerk (name) VALUES ('a')");
                        st.execute("INSERT INTO store (name) VALUES ('s')");
                        st.execute("INSERT INTO " + step[2] + " VALUES (1, "
                                + (step[2].endsWith("helpers") ? "1" : "'ADM'") + ")");
                    }
                    List<String> had = rows(c, step[2]);
                    assertEquals(1, had.size());
                    execute(c, change);
                    assertEquals(had, rows(c, step[3]), change);
                    // The database is the one the model makes new.
                    try (Connection now = DriverManager.getConnection("jdbc:h2:mem:now" + System.nanoTime())) {
                        execute(now, read(new File(project, "src/main/resources/db/schema-h2.sql")));
                        assertEquals(columns(now), columns(c), change);
                    }
                    if (!step[2].equals(step[3])) {
                        assertTrue(change.contains("ALTER TABLE " + step[2] + " RENAME TO " + step[3] + ";"), change);
                        assertFalse(change.contains("DROP TABLE " + step[2]), change);
                        assertTrue(
                                change.contains("ALTER TABLE " + step[2] + "_aud RENAME TO " + step[3] + "_aud;"),
                                change);
                        String file = migrations(project)[1];
                        String sqlServer = read(new File(project, "src/main/resources/db/migration/sqlserver/" + file));
                        assertTrue(
                                sqlServer.contains("EXEC sp_rename '" + step[2] + "', '" + step[3] + "';"), sqlServer);
                        for (String db : new String[] {"postgresql", "oracle"}) {
                            String other =
                                    read(new File(project, "src/main/resources/db/migration/" + db + "/" + file));
                            assertTrue(other.contains("ALTER TABLE " + step[2] + " RENAME TO " + step[3] + ";"), other);
                        }
                    }
                    if (older) continue;
                    String back = change(project, step[0], "20260103000000");
                    execute(c, back);
                    assertEquals(had, rows(c, step[2]), back);
                    // The entity's own list was beside it by that name: out of the way, and its rows are kept.
                    if (step[1].contains(
                            "storeId: long @id @sequence\n      name: string(20)\n" + home + "      helpers"))
                        assertTrue(back.contains("ALTER TABLE store_helpers RENAME TO store_helpers_was;"), back);
                }
            }
        }
    }

    /**
     * A table whose name another list takes is out of the way first: lists that change names with one another, and one the
     * model has no more, whose rows are kept. The rows follow each list.
     */
    @Test
    public void aTableWhoseNameAnotherListTakesIsOutOfTheWay() throws Exception {
        String place = "      %s: Place @embedded(%s)\n";
        String home = String.format(place, "home", "home");
        String three = home + String.format(place, "work", "work") + String.format(place, "yard", "yard");
        String[][] steps = {
            // the model before and after, the rows before (table, clerk) and where they are after
            {
                lists(home + String.format(place, "work", "work"), ""),
                lists(String.format(place, "home", "work") + String.format(place, "work", "home"), ""),
                "store_home_helpers 1, store_work_helpers 2",
                "store_work_helpers 1, store_home_helpers 2"
            },
            {
                lists(three, ""),
                lists(
                        String.format(place, "home", "work")
                                + String.format(place, "work", "yard")
                                + String.format(place, "yard", "home"),
                        ""),
                "store_home_helpers 1, store_work_helpers 2, store_yard_helpers 3",
                "store_work_helpers 1, store_yard_helpers 2, store_home_helpers 3"
            },
            {
                lists(home + "      helpers: List<Clerk> @ManyToMany\n", ""),
                lists(home, ""),
                "store_home_helpers 1, store_helpers 2",
                "store_helpers 1, store_helpers_was 2"
            },
        };
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql,oracle,sqlserver");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        for (String[] step : steps) {
            File project = project(step[0], "jpa");
            System.setProperty("elasticore.ddl.now", "20260101000000");
            run(project);
            String change = change(project, step[1], "20260102000000");
            assertTrue(change.contains("_was"), change);
            assertFalse(change.contains("null"), change);
            try (Connection c = DriverManager.getConnection("jdbc:h2:mem:aside" + System.nanoTime())) {
                execute(c, read(new File(project, "src/main/resources/db/migration/h2/" + migrations(project)[0])));
                try (Statement st = c.createStatement()) {
                    for (int i = 1; i < 4; i++) st.execute("INSERT INTO clerk (name) VALUES ('c" + i + "')");
                    st.execute("INSERT INTO store (name) VALUES ('s')");
                    for (String row : step[2].split(", ")) {
                        String[] of = row.split(" ");
                        st.execute("INSERT INTO " + of[0] + " VALUES (1, " + of[1] + ")");
                    }
                }
                execute(c, change);
                for (String row : step[3].split(", ")) {
                    String[] of = row.split(" ");
                    assertEquals(
                            java.util.Collections.singletonList("1 " + of[1]), rows(c, of[0]), of[0] + "\n" + change);
                }
                // The database is the one the model makes new, but for what the model has no more.
                try (Connection now = DriverManager.getConnection("jdbc:h2:mem:now" + System.nanoTime())) {
                    execute(now, read(new File(project, "src/main/resources/db/schema-h2.sql")));
                    List<String> has = columns(c);
                    has.removeIf(column -> column.contains("_WAS"));
                    assertEquals(columns(now), has, change);
                }
            }
        }
    }

    /** One table kept the rows of two entities' lists, and does not say whose each is: the statements are for review. */
    @Test
    public void rowsOfTwoOwnersAreCopiedByHand() throws Exception {
        String both = lists("Frame\n", desk(" @extend(Frame)", ""));
        File project = project(both, "jpa");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        // As a release before had it: one table, with a key to each.
        File state = state(project);
        String said = read(state).replaceAll("(?m)^ *\"list\" : .*\\R", "");
        int desk = said.indexOf("\n    \"name\" : \"desk_grades\"");
        int next = said.indexOf("\n    \"name\" : ", desk + 10);
        String deskKey = "{\n      \"name\" : \"fk_frame_grades_desk\",\n      \"columns\" : [ \"map_seq\" ],\n"
                + "      \"table\" : \"desk\",\n      \"referenced\" : [ \"desk_id\" ]\n    }";
        assertTrue(desk > 0 && next > desk, said);
        said = said.substring(0, desk) + said.substring(next);
        said = said.replace("\"store_grades\"", "\"frame_grades\"")
                .replace("store_store_id", "map_seq")
                .replace("fk_store_grades_store", "fk_frame_grades_store");
        int key = said.indexOf("fk_frame_grades_store");
        int end = said.indexOf("} ]", key);
        said = said.substring(0, end + 1) + ", " + deskKey + said.substring(end + 1);
        Files.write(state.toPath(), said.getBytes(StandardCharsets.UTF_8));
        String change = change(project, both, "20260102000000");
        assertTrue(
                change.contains("CREATE TABLE store_grades (") && change.contains("CREATE TABLE desk_grades ("),
                change);
        assertTrue(
                change.contains(
                        "-- INSERT INTO store_grades (store_store_id, code) SELECT DISTINCT map_seq, code FROM frame_grades"
                                + " WHERE map_seq IN (SELECT store_id FROM store);"),
                change);
        assertTrue(change.contains("-- INSERT INTO desk_grades (desk_desk_id, code) SELECT"), change);
        assertTrue(
                change.contains("drop it once its rows are in store_grades and desk_grades")
                        || change.contains("drop it once its rows are in desk_grades and store_grades"),
                change);
        assertFalse(change.contains("RENAME"), change);
    }

    /** Without migrations the build that calls the table of a list otherwise says so, and no later one. */
    @Test
    public void aBuildWithoutMigrationsSaysOnceWhichListHasMoved() throws Exception {
        String said = "This build keeps these lists in tables called otherwise - ";
        String one = lists("Frame\n", "");
        String two = lists("Frame\n", desk(" @extend(Frame)", ""));
        for (boolean ddl : new boolean[] {false, true}) {
            if (ddl) System.setProperty(DdlConfig.DATABASES, "h2");
            File project = project(one, "jpa");
            assertFalse(run(project).contains(said));
            assertFalse(run(project).contains(said));
            model(project, two);
            String log = run(project);
            assertTrue(
                    log.contains(said + "`Store.grades`: `frame_grades` (map_seq, code) is now `store_grades`"
                            + " (store_store_id, code). Rename each with its columns"),
                    log);
            assertFalse(run(project).contains(said));
            assertFalse(run(project(two, "jpa")).contains(said));
        }
        // Where a migration renames it there is nothing to do by hand.
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        File project = project(one, "jpa");
        run(project);
        change(project, two, "20260102000000");
        assertFalse(lastLog.contains(said), lastLog);
    }

    /**
     * A database no migration changes: the build that calls the columns otherwise says so, and no later one. A client's
     * run before it writes schema.yml too, and no column: it leaves the word to the server's.
     */
    @Test
    public void aBuildWithoutMigrationsSaysOnceWhatToRename() throws Exception {
        String said = "This build calls these columns otherwise - ";
        for (String mode : new String[] {"jpa", "mybatis"}) {
            String now = renamedModel("role", mode.equals("jpa") ? " @column(X)" : " @db(X)");
            for (String first : new String[] {"server", "client"}) {
                File project = project(renamedModel("role", ""), mode);
                assertFalse(run(project).contains(said), mode);
                assertFalse(run(project).contains(said), mode);
                model(project, now);
                if (first.equals("client")) assertFalse(client(project).contains(said), mode);
                String log = run(project);
                int at = log.indexOf(said);
                assertTrue(at >= 0, log);
                String line = log.substring(at, log.indexOf('\n', at));
                for (String column : new String[] {
                    "`[dgshop] Member.role`: column `role` is now `role_cd`",
                    "`[dgshop] Addr.kind`: column `kind` is now `kind_cd`",
                    "`[dgshop] Stamp.frame`: column `frame` is now `frame_cd`",
                    "Rename them in the database before the new code runs"
                }) {
                    assertTrue(line.contains(column), line);
                }
                // 3.0 stored nothing a value object inherits from another: it had no such column.
                assertFalse(line.contains("Place.zone"), line);
                // From an @abstract class it did over JPA.
                assertEquals(mode.equals("jpa"), line.contains("Origin.origin"), line);
                assertFalse(line.contains("MemberLog"), line);
                assertFalse(client(project).contains(said), mode);
                assertFalse(run(project).contains(said), mode);
            }
            // A new project has no such database yet.
            assertFalse(run(project(now, mode)).contains(said), mode);
        }
    }

    /** What renames the column in a database is a migration, where the domain has them; and a column that stays is not said. */
    @Test
    public void whatAMigrationRenamesOrAPrefixKeepsIsNotSaid() throws Exception {
        String said = "This build calls these columns otherwise - ";
        File project = project(renamedModel("role", ""), "jpa");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        change(project, renamedModel("role", " @column(X)"), "20260102000000");
        assertFalse(lastLog.contains(said), lastLog);

        System.clearProperty(DdlConfig.DATABASES);
        System.clearProperty(DdlConfig.MIGRATION);
        // Migrations that start with the build that changes the columns create the tables: they rename nothing.
        project = project(renamedModel("role", ""), "jpa");
        run(project);
        model(project, renamedModel("role", " @column(X)"));
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        String starting = run(project);
        assertTrue(starting.contains(said) && starting.contains("Member.role`: column"), starting);
        assertFalse(run(project).contains(said));

        System.clearProperty(DdlConfig.DATABASES);
        System.clearProperty(DdlConfig.MIGRATION);
        String under = "      home: Addr @Embedded\n";
        String place = "      home: Place @Embedded\n";
        project = project(renamedModel("role", "").replace(under, place), "jpa");
        run(project);
        model(project, renamedModel("role", " @column(X)").replace(under, place));
        String log = run(project);
        assertTrue(log.contains("Member.role`: column"), log);
        assertTrue(log.contains("Place.zone`: column"), log);
        assertFalse(log.contains("Addr.kind`: column"), log);
    }

    private static void model(File project, String model) throws IOException {
        Files.write(
                new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                model.getBytes(StandardCharsets.UTF_8));
    }

    private String client(File project) throws Exception {
        System.setProperty("elasticore.rules.ts", "true");
        try {
            return run(project);
        } finally {
            System.clearProperty("elasticore.rules.ts");
        }
    }

    @Test
    public void turningOracle23OnIsAMigrationOfOraclesBooleanColumnsAlone() throws Exception {
        File project = project(V1.replace("      grade: int\n", "      grade: int\n      vip: boolean\n"));
        System.setProperty(DdlConfig.DATABASES, "h2,oracle");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        File migration = new File(project, "src/main/resources/db/migration");
        assertTrue(read(new File(migration, "oracle/V20260101000000__init.sql")).contains("    vip NUMBER(1),\n"));
        assertFalse(read(new File(migration, "schema-state.json")).contains("oracleVersion"));

        System.setProperty(DdlConfig.ORACLE_VERSION, "23");
        System.setProperty("elasticore.ddl.now", "20260102000000");
        String log = run(project);
        // A generated file, in the platform's line endings.
        String schema = read(new File(project, "src/main/resources/db/schema-oracle.sql"))
                .replace("\r\n", "\n");
        assertTrue(schema.startsWith("-- The tables of the project, for Oracle 23 or later.\n"), schema);
        assertTrue(schema.contains("    vip BOOLEAN,\n"), schema);
        assertTrue(read(new File(migration, "schema-state.json")).contains("\"oracleVersion\" : 23"));
        // Oracle changes the type of an empty column only: the values are copied, for review.
        String[] oracle = new File(migration, "oracle").list();
        assertEquals(2, oracle.length, Arrays.toString(oracle));
        String change = read(new File(migration, "oracle/V20260102000000__change_customer.sql"));
        assertTrue(
                change.startsWith("-- The change of the project's model since the last migration, for Oracle 23 or"
                        + " later.\n"),
                change);
        assertTrue(
                change.contains(
                        "-- ALTER TABLE customer ADD (vip_new BOOLEAN);\n-- UPDATE customer SET vip_new = vip;\n"
                                + "-- ALTER TABLE customer DROP COLUMN vip;\n-- ALTER TABLE customer RENAME COLUMN vip_new TO vip;\n"),
                change);
        assertTrue(
                log.contains("REVIEW src/main/resources/db/migration/oracle/V20260102000000: customer.vip: NUMBER(1)"
                        + " -> BOOLEAN"),
                log);
        // H2 holds a boolean as it did: no migration in its history.
        assertEquals(1, new File(migration, "h2").list().length);
        assertFalse(log.contains("migration/h2/V20260102000000"), log);

        // Built again: nothing more.
        System.setProperty("elasticore.ddl.now", "20260103000000");
        run(project);
        assertEquals(2, new File(migration, "oracle").list().length);
    }

    @Test
    public void aRunThatWouldBreakAHistoryIsRefused() throws Exception {
        File project = project(V1);
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        File migration = new File(project, "src/main/resources/db/migration");
        File state = new File(migration, "schema-state.json");

        System.setProperty(DdlConfig.DATABASES, "h2,postgresql");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project);
        // PostgreSQL leaves the list: its history stops.
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty("elasticore.ddl.now", "20260102000000");
        assertTrue(run(project, 0).contains("postgresql is no longer among the databases"));
        assertFalse(read(state).contains("postgresql"), read(state));
        // And comes back: a new init over the old history would fail, so nothing is written.
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql");
        System.setProperty("elasticore.ddl.now", "20260103000000");
        String log = run(project, 1);
        assertTrue(log.contains("taken out of the databases and put back"), log);
        assertEquals(1, new File(migration, "postgresql").list().length);
        assertFalse(read(state).contains("postgresql"), "the state did not move");

        // The state lost while migrations remain: every table would be new again.
        System.setProperty(DdlConfig.DATABASES, "h2");
        assertTrue(state.delete());
        log = run(project, 1);
        assertTrue(log.contains("holds migrations but no schema-state.json"), log);
        assertFalse(state.exists());
        assertEquals(1, new File(migration, "h2").list().length);

        // A history of the project's own: -PddlBaseline starts the state from the model, with no init.
        System.setProperty("elasticore.ddl.baseline", "");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.ddl.baseline");
        }
        assertTrue(state.isFile());
        assertEquals(1, new File(migration, "h2").list().length);

        // A state a merge left its markers in is refused, not a crash.
        Files.write(state.toPath(), "<<<<<<< HEAD\n{}\n=======\n{}\n>>>>>>> other\n".getBytes(StandardCharsets.UTF_8));
        log = run(project, 1);
        assertTrue(log.contains("cannot be read"), log);

        // A migration of this run's version already there, whatever its name: Flyway takes one per version.
        assertTrue(state.delete());
        System.setProperty("elasticore.ddl.baseline", "");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.ddl.baseline");
        }
        Files.write(new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                V2.getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", "20260109000000");
        Files.write(new File(migration, "h2/V20260109000000__mine.sql").toPath(), "-- mine\n".getBytes(StandardCharsets.UTF_8));
        String before = read(state);
        log = run(project, 1);
        assertTrue(log.contains("has this run's version already"), log);
        assertEquals(before, read(state), "the state did not move");
    }

    @Test
    public void aKeyNamedByAHistoryTakenOverIsNotDroppedAsWritten() throws Exception {
        // The project's own history built the database - Hibernate names a key by a hash - and the state
        // starts from the model (-PddlBaseline), naming its keys as the model would. A statement by such a
        // name waits for review; a key the migrations made later is theirs, and goes as written.
        File project = project(V2);
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty(DdlConfig.DATABASES, "h2");
        File migration = new File(project, "src/main/resources/db/migration");
        File state = new File(migration, "schema-state.json");
        File h2 = new File(migration, "h2");
        assertTrue(h2.mkdirs());
        Files.write(new File(h2, "V1__mine.sql").toPath(), "-- the project's own\n".getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.baseline", "");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.ddl.baseline");
        }
        assertTrue(read(state).contains("\"takenOver\""), read(state));
        assertTrue(read(state).contains("\"fk_visit_customer\""), read(state));

        // A change elsewhere keeps the name taken over while the model still has the key.
        String sql = change(project, V2 + "      note: string(40)\n", "20260101120000");
        assertTrue(sql.contains("note"), sql);
        assertTrue(read(state).contains("\"fk_visit_customer\""), "the name taken over was forgotten: " + read(state));

        String withoutCustomer = V2.replace("      customer: Customer @ManyToOne\n", "");
        sql = change(project, withoutCustomer, "20260102000000");
        assertTrue(sql.contains("-- ALTER TABLE visit DROP CONSTRAINT fk_visit_customer;"), sql);
        assertFalse(sql.contains("\nALTER TABLE visit DROP CONSTRAINT fk_visit_customer;"), sql);
        assertTrue(sql.contains("taken over with -PddlBaseline"), sql);
        // The build says so, for every database's file.
        assertTrue(
                lastLog.contains("[elcore3] ddl: REVIEW ")
                        && lastLog.contains("/*/V20260102000000: drop foreign key fk_visit_customer"),
                lastLog);
        assertFalse(read(state).contains("\"takenOver\""), "nothing by a taken-over name is left: " + read(state));

        // A key the migrations make is named by them: dropped later, as written.
        sql = change(project, withoutCustomer + "      owner: Customer @ManyToOne\n", "20260103000000");
        assertTrue(sql.contains("\nALTER TABLE visit ADD CONSTRAINT fk_visit_owner FOREIGN KEY"), sql);
        assertFalse(read(state).contains("\"takenOver\""), read(state));
        sql = change(project, withoutCustomer, "20260104000000");
        assertTrue(sql.contains("\nALTER TABLE visit DROP CONSTRAINT fk_visit_owner;"), sql);
        assertFalse(sql.contains("-- ALTER TABLE visit DROP CONSTRAINT fk_visit_owner"), sql);
        assertFalse(lastLog.contains("fk_visit_owner"), lastLog);
    }

    @Test
    public void whatOnlySqlServerDropsAndMakesAgainWaitsThereAlone() throws Exception {
        // A history of the project's own for H2 and SQL Server, taken over with its index. Widening the
        // column the index is on: SQL Server drops the index and makes it again by the name taken over -
        // that waits there; H2 widens the column as written.
        String model = V1.replace(
                "@access(*=public)", "@access(*=public) @Index(name=\"ix_customer_name\", columnList=\"name\")");
        File project = project(model);
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty(DdlConfig.DATABASES, "h2,sqlserver");
        File migration = new File(project, "src/main/resources/db/migration");
        for (String db : new String[] {"h2", "sqlserver"}) {
            File dir = new File(migration, db);
            assertTrue(dir.mkdirs());
            Files.write(
                    new File(dir, "V1__mine.sql").toPath(), "-- the project's own\n".getBytes(StandardCharsets.UTF_8));
        }
        System.setProperty("elasticore.ddl.baseline", "");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.ddl.baseline");
        }
        assertTrue(read(new File(migration, "schema-state.json")).contains("\"ix_customer_name\""));

        String h2 = change(project, model.replace("name: string(30)!", "name: string(60)!"), "20260105000000");
        assertTrue(h2.contains("\nALTER TABLE customer ALTER COLUMN name"), h2);
        File sqlserver = null;
        for (File each : new File(migration, "sqlserver").listFiles()) {
            if (each.getName().startsWith("V20260105000000__")) sqlserver = each;
        }
        assertNotNull(sqlserver);
        String ms = read(sqlserver);
        assertTrue(ms.contains("-- ALTER TABLE customer ALTER COLUMN name") && ms.contains("ix_customer_name"), ms);
        assertTrue(lastLog.contains("/sqlserver/V20260105000000: customer.name"), lastLog);
        assertFalse(
                lastLog.contains("REVIEW src/main/resources/db/migration/h2/")
                        || lastLog.contains("/*/V20260105000000"),
                lastLog);
    }

    /** The model changes; the migration of that change, for H2. */
    private String change(File project, String model, String version) throws Exception {
        model(project, model);
        System.setProperty("elasticore.ddl.now", version);
        lastLog = run(project, 0);
        File f = null;
        File[] all = new File(project, "src/main/resources/db/migration/h2").listFiles();
        assertNotNull(all);
        for (File each : all) if (each.getName().startsWith("V" + version + "__")) f = each;
        assertNotNull(f, "a migration of " + version);
        return read(f);
    }

    @Test
    public void whatOnlyOracleRefusesIsSaidOnlyForASchemaForOracle() throws Exception {
        // The DSL's text is columnDefinition "TEXT" on a JPA entity: Oracle has no such type.
        File project = project(
                String.join(
                        "\n",
                        "entity:",
                        "  Note:",
                        "    meta: entity @expose(20) @access(*=public)",
                        "    fields:",
                        "      noteId: long @id @sequence",
                        "      body: text",
                        ""),
                "jpa");
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql");
        String log = run(project);
        assertTrue(
                read(new File(project, "src/main/resources/db/schema-postgresql.sql"))
                        .contains("CREATE TABLE note ("),
                log);
        assertFalse(log.contains("Oracle has no TEXT"), log);

        System.setProperty(DdlConfig.DATABASES, "h2,oracle");
        log = run(project);
        assertTrue(log.contains("columnDefinition \"TEXT\" (Note.body): Oracle has no TEXT"), log);
    }

    @Test
    public void aDomainCanLeaveTheProjectsDdlOrHaveADatabaseOfItsOwn() throws Exception {
        File project = project(V1);
        System.setProperty(DdlConfig.DATABASES, "h2");
        addDomain(project, "legacy", "  ddl: false\n");
        addDomain(project, "billing", "  ddl:\n    separate: true\n    databases: [oracle]\n");
        run(project);
        String common = read(new File(project, "src/main/resources/db/schema-h2.sql"));
        assertTrue(common.contains("CREATE TABLE customer ("), common);
        assertFalse(common.contains("legacy_entry"), common);
        assertFalse(common.contains("billing_entry"), common);
        String billing = read(new File(project, "src/main/resources/db/billing/schema-oracle.sql"));
        assertTrue(billing.contains("CREATE TABLE billing_entry ("), billing);
        assertFalse(new File(project, "src/main/resources/db/billing/schema-h2.sql").exists());
    }

    // ---- helpers -----------------------------------------------------------------

    private void addDomain(File project, String domain, String ddl) throws IOException {
        File blueprint = new File(project, "src/main/resources/blueprint/" + domain);
        assertTrue(new File(blueprint, "model").mkdirs());
        Files.write(new File(blueprint, "env.yml").toPath(), String.join("\n",
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: " + domain,
                "    framework: springboot",
                "    mode: mybatis",
                "    j2ee: jakarta",
                ddl.replaceAll("(?m)^", "  ").replaceAll("\\s+$", ""),
                "  namespace:",
                "    base: io.acme." + domain,
                "").getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), String.join("\n",
                "entity:",
                "  " + Character.toUpperCase(domain.charAt(0)) + domain.substring(1) + "Entry:",
                "    meta: entity @expose(20) @access(*=public)",
                "    fields:",
                "      entryId: long @id @sequence",
                "      note: string(40)",
                "").getBytes(StandardCharsets.UTF_8));
    }

    private static void execute(Connection c, String script) throws Exception {
        try (Statement st = c.createStatement()) {
            StringBuilder sb = new StringBuilder();
            for (String line : script.split("\n")) {
                String t = line.trim();
                if (t.startsWith("--") || t.isEmpty()) continue;
                sb.append(line).append('\n');
                if (t.endsWith(";")) {
                    String s = sb.toString().trim();
                    st.execute(s.substring(0, s.length() - 1));
                    sb.setLength(0);
                }
            }
        }
    }

    private static int columnSize(DatabaseMetaData md, String table, String column) throws Exception {
        try (ResultSet rs = md.getColumns(null, null, table, column)) {
            return rs.next() ? rs.getInt("COLUMN_SIZE") : -1;
        }
    }

    private String run(File project) throws Exception {
        return run(project, 0);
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
            System.setProperty("elasticore.rules.force", "true");
            code = CheckedRun.run();
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        out.print(log);
        assertEquals(expected, code, log);
        return log;
    }

    private static String labelled(String titleLabel) {
        return String.join(
                "\n",
                "entity:",
                "  Category:",
                "    meta: entity @expose(20) @access(*=public)",
                "    fields:",
                "      categoryId: long @id @sequence",
                "      name: string(50)",
                "  Note:",
                "    meta: entity @expose(20) @access(*=public)",
                "    fields:",
                "      noteId: long @id @sequence",
                "      title: string(100) -- " + titleLabel,
                "      body: string(200)",
                "      category: Category @ManyToOne -- the note's category",
                "");
    }

    @Test
    public void withCommentsOnALabelIsItsColumnsCommentAndItsChangeAMigration() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project = project(labelled("the note's title"), mode);
            System.setProperty(DdlConfig.DATABASES, "h2,sqlserver");
            System.setProperty(DdlConfig.MIGRATION, "flyway");
            System.setProperty(DdlConfig.COMMENTS, "true");
            System.setProperty("elasticore.ddl.now", "20260101000001");
            String log = run(project);
            String h2 = read(new File(project, "src/main/resources/db/schema-h2.sql"));
            assertTrue(h2.contains("COMMENT ON COLUMN note.title IS 'the note''s title';"), mode + "\n" + h2 + log);
            assertFalse(h2.contains("note.body"), mode + ": a column without a label says nothing\n" + h2);
            // A relation's label is its join column's: the column holds this row's reference, not the key's label.
            assertTrue(
                    java.util.regex.Pattern.compile("COMMENT ON COLUMN note\\.category\\w* IS 'the note''s category';")
                            .matcher(h2)
                            .find(),
                    mode + "\n" + h2);
            assertTrue(read(new File(project, "src/main/resources/db/schema-sqlserver.sql"))
                    .contains("EXEC sp_addextendedproperty @name = N'MS_Description', @value = N'the note''s title'"));
            File migration = new File(project, "src/main/resources/db/migration");
            assertTrue(
                    read(new File(migration, "h2/V20260101000001__init.sql"))
                            .contains("COMMENT ON COLUMN note.title IS 'the note''s title';"),
                    mode);
            assertTrue(read(new File(migration, "schema-state.json")).contains("\"comment\" : \"the note's title\""));

            Files.write(
                    new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                    labelled("the title").getBytes(StandardCharsets.UTF_8));
            System.setProperty("elasticore.ddl.now", "20260101000002");
            run(project);
            String change = read(new File(migration, "h2/V20260101000002__change_note.sql"));
            assertTrue(
                    change.contains("-- comment of note.title\nCOMMENT ON COLUMN note.title IS 'the title';"), change);
            assertFalse(change.contains("REVIEW"), change);
            assertTrue(read(new File(migration, "sqlserver/V20260101000002__change_note.sql"))
                    .contains("EXEC sp_updateextendedproperty"));
        }
    }

    /** A Kotlin entity escapes a dollar in its @Comment ("\$"): the comment is the label as written. */
    @Test
    public void aKotlinEntitysCommentIsTheLabelAsWritten() throws Exception {
        File project = project(labelled("costs $5 \"a\" month"), "jpa");
        System.setProperty("elasticore.language", "kotlin");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.setProperty(DdlConfig.COMMENTS, "true");
        String log = run(project);
        String h2 = read(new File(project, "src/main/resources/db/schema-h2.sql"));
        assertTrue(h2.contains("COMMENT ON COLUMN note.title IS 'costs $5 \"a\" month';"), h2 + log);
    }

    /**
     * Issue 345: a label with '=' and ',' is the whole "--" text in the column comment, the migration and the
     * entity, not the fragment ("day)") its key=value reading left.
     */
    @Test
    public void aLabelWithEqualsIsTheWholeTextEverywhere() throws Exception {
        String label = "shortest term in months (1 = to the same day of the next month, or that month's last day)";
        String sql = "COMMENT ON COLUMN note.title IS '" + label.replace("'", "''") + "';";
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project = project(labelled(label), mode);
            System.setProperty(DdlConfig.DATABASES, "h2");
            System.setProperty(DdlConfig.MIGRATION, "flyway");
            System.setProperty(DdlConfig.COMMENTS, "true");
            System.setProperty("elasticore.ddl.now", "20260101000001");
            String log = run(project);
            String h2 = read(new File(project, "src/main/resources/db/schema-h2.sql"));
            assertTrue(h2.contains(sql), mode + "\n" + h2 + log);
            assertTrue(
                    read(new File(project, "src/main/resources/db/migration/h2/V20260101000001__init.sql"))
                            .contains(sql),
                    mode);
            Path note;
            try (Stream<Path> all = Files.walk(new File(project, "src/main/java").toPath())) {
                note = all.filter(p -> p.getFileName().toString().equals("Note.java"))
                        .findFirst()
                        .orElse(null);
            }
            assertTrue(note != null, mode + "\n" + log);
            String entity = read(note.toFile());
            assertTrue(entity.contains(label), mode + "\n" + entity);
        }
    }

    @Test
    public void withCommentsOffNoLabelIsSaidUnlessTheDomainAsks() throws Exception {
        for (String mode : new String[] {"jpa", "mybatis"}) {
            File project = project(labelled("the note's title"), mode);
            System.setProperty(DdlConfig.DATABASES, "h2");
            System.clearProperty(DdlConfig.COMMENTS);
            run(project);
            String h2 = read(new File(project, "src/main/resources/db/schema-h2.sql"));
            assertFalse(h2.contains("COMMENT ON"), mode + "\n" + h2);

            // The domain turns them on where the project has them off.
            File env = new File(project, "src/main/resources/blueprint/dgshop/env.yml");
            String text =
                    read(env).replace("    mode: " + mode, "    mode: " + mode + "\n    ddl:\n      comments: true");
            Files.write(env.toPath(), text.getBytes(StandardCharsets.UTF_8));
            run(project);
            assertTrue(
                    read(new File(project, "src/main/resources/db/schema-h2.sql"))
                            .contains("COMMENT ON COLUMN note.title IS"),
                    mode);
        }
    }

    @Test
    public void aCommentLongerThanADatabaseKeepsStopsTheRun() throws Exception {
        StringBuilder label = new StringBuilder();
        for (int i = 0; i < 1400; i++) label.append('가'); // 4200 bytes in UTF-8, 2800 in UTF-16
        File project = project(labelled(label.toString()), "mybatis");
        System.setProperty(DdlConfig.COMMENTS, "true");
        System.setProperty(DdlConfig.DATABASES, "h2,sqlserver");
        run(project);
        assertTrue(new File(project, "src/main/resources/db/schema-h2.sql").isFile(), "SQL Server keeps 7500 bytes");

        System.setProperty(DdlConfig.DATABASES, "h2,oracle");
        assertTrue(new File(project, "src/main/resources/db/schema-h2.sql").delete());
        String log = run(project, 1);
        assertTrue(
                log.contains("the label of note.title is 4200 bytes, more than Oracle 12c or later keeps in a"
                        + " comment (4000) - shorten it; nothing was written for the project"),
                log);
        assertFalse(new File(project, "src/main/resources/db/schema-h2.sql").exists());

        // Exactly what Oracle keeps is kept.
        StringBuilder exact = new StringBuilder();
        for (int i = 0; i < 1333; i++) exact.append('가');
        exact.append('a'); // 1333 * 3 + 1 = 4000 bytes
        Files.write(
                new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                labelled(exact.toString()).getBytes(StandardCharsets.UTF_8));
        run(project);
        assertTrue(new File(project, "src/main/resources/db/schema-oracle.sql").isFile());
    }

    private static String board(String pinnedMemoType) {
        return String.join(
                "\n",
                "entity:",
                "  Board:",
                "    meta: entity @expose(20) @access(*=public)",
                "    fields:",
                "      boardId: long @id @sequence",
                "      title: string(100)!",
                "      pinnedMemo: " + pinnedMemoType,
                "");
    }

    /**
     * Issue 447: a field whose type does not resolve has no column. With a migration history that holds its
     * column, the run writes nothing - no migration that drops it, the state as it was - and says why; the run
     * after the type is fixed has nothing to add.
     */
    @Test
    public void aColumnNotReadIsNotMigratedAsADrop() throws Exception {
        File project = project(board("boolean"), "jpa");
        File model = new File(project, "src/main/resources/blueprint/dgshop/model/model.yml");
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql");
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty("elasticore.ddl.now", "20260101000001");
        run(project);
        File migration = new File(project, "src/main/resources/db/migration");
        File state = new File(migration, "schema-state.json");
        String stateBefore = read(state);
        assertTrue(stateBefore.contains("pinned_memo"), stateBefore);
        String schemaBefore = read(new File(project, "src/main/resources/db/schema-postgresql.sql"));
        assertTrue(schemaBefore.contains("pinned_memo"), schemaBefore);

        // The type mistyped: no column for it.
        Files.write(model.toPath(), board("PinnedKind!").getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", "20260101000002");
        String log = run(project);
        assertTrue(
                log.contains("Board.pinnedMemo (board.pinned_memo) has no column type, so its column was not read, and"
                        + " src/main/resources/db/migration/schema-state.json holds it - a migration now would drop it;"
                        + " no migration was written for the project and the state is as it was"),
                log);
        for (String db : new String[] {"h2", "postgresql"}) {
            assertEquals(
                    Arrays.asList("V20260101000001__init.sql"),
                    Arrays.asList(new File(migration, db).list()),
                    db + "\n" + log);
        }
        assertEquals(stateBefore, read(state));
        assertFalse(log.contains("REVIEW"), log);
        // The schema file, written again on every run, is the model as it was read.
        assertFalse(read(new File(project, "src/main/resources/db/schema-postgresql.sql"))
                .contains("pinned_memo"));

        // Fixed: the column was never dropped, so there is nothing to add.
        Files.write(model.toPath(), board("boolean").getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", "20260101000003");
        log = run(project);
        for (String db : new String[] {"h2", "postgresql"}) {
            assertEquals(
                    Arrays.asList("V20260101000001__init.sql"),
                    Arrays.asList(new File(migration, db).list()),
                    db + "\n" + log);
        }
        assertEquals(stateBefore, read(state));
        assertEquals(schemaBefore, read(new File(project, "src/main/resources/db/schema-postgresql.sql")));
    }

    /**
     * Issue 447, without a migration history: the schema is written again on every run, the column left out
     * while its type does not resolve and back once it does - there is no history for it to break.
     */
    @Test
    public void withoutMigrationsAColumnNotReadIsLeftOutOfTheSchemaUntilItsTypeIsFixed() throws Exception {
        File project = project(board("boolean"), "jpa");
        File model = new File(project, "src/main/resources/blueprint/dgshop/model/model.yml");
        File schema = new File(project, "src/main/resources/db/schema-h2.sql");
        System.setProperty(DdlConfig.DATABASES, "h2");
        System.clearProperty(DdlConfig.MIGRATION);
        run(project);
        assertTrue(read(schema).contains("pinned_memo"), read(schema));

        Files.write(model.toPath(), board("PinnedKind!").getBytes(StandardCharsets.UTF_8));
        String log = run(project);
        assertTrue(log.contains("Board.pinnedMemo: no column type for PinnedKind - left out"), log);
        assertFalse(log.contains("no migration was written"), log);
        assertFalse(read(schema).contains("pinned_memo"), read(schema));
        assertFalse(new File(project, "src/main/resources/db/migration").exists());

        Files.write(model.toPath(), board("boolean").getBytes(StandardCharsets.UTF_8));
        run(project);
        assertTrue(read(schema).contains("pinned_memo"), read(schema));
    }

    private File project(String model) throws IOException {
        return project(model, "mybatis");
    }

    private File project(String model, String mode) throws IOException {
        File dir = Files.createTempDirectory("elcore-ddl").toFile();
        projects.add(dir);
        File blueprint = new File(dir, "src/main/resources/blueprint/dgshop");
        assertTrue(new File(blueprint, "model").mkdirs());
        Files.write(
                new File(blueprint, "env.yml").toPath(),
                String.join(
                                "\n",
                                "elasticore:",
                                "  enable: true",
                                "  config:",
                                "    domainName: dgshop",
                                "    framework: springboot",
                                "    mode: " + mode,
                                "    j2ee: jakarta",
                                "  namespace:",
                                "    base: io.acme.dgshop",
                                "")
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(new File(blueprint, "model/model.yml").toPath(), model.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static Path find(File project, String name) throws IOException {
        File root = new File(project, "src/main/resources");
        if (!root.isDirectory()) return null;
        try (Stream<Path> all = Files.walk(root.toPath())) {
            return all.filter(p -> p.getFileName().toString().equals(name)).findFirst().orElse(null);
        }
    }

    private static void delete(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> all = Files.walk(root)) {
            List<Path> paths = new ArrayList<Path>();
            all.forEach(paths::add);
            for (int i = paths.size() - 1; i >= 0; i--) Files.deleteIfExists(paths.get(i));
        }
    }

    @Test
    public void aHistoryOfTheProjectsOwnInTheDefaultLocationIsNotWrittenOver() throws Exception {
        // Spring Boot's default, classpath:db/migration, holds the project's own history - and Flyway
        // reads the folders under it, so a first migration in migration/h2/ would create every table again.
        File project = project(V1);
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty(DdlConfig.DATABASES, "h2");
        File migration = new File(project, "src/main/resources/db/migration");
        File state = new File(migration, "schema-state.json");
        assertTrue(migration.mkdirs());
        Files.write(
                new File(migration, "V1__baseline.sql").toPath(),
                "-- the project's own\n".getBytes(StandardCharsets.UTF_8));

        System.setProperty("elasticore.ddl.now", "20260101000000");
        String log = run(project, 1);
        assertTrue(log.contains("holds a Flyway history of the project's own"), log);
        assertFalse(state.exists(), "no state");
        assertFalse(new File(migration, "h2").exists(), "no first migration beside the history");

        // -PddlBaseline: the state starts from the model, and the next change goes into migration/h2/.
        System.setProperty("elasticore.ddl.baseline", "");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.ddl.baseline");
        }
        assertTrue(state.isFile());
        assertFalse(new File(migration, "h2").exists(), "a baseline writes no init");
        Files.write(
                new File(project, "src/main/resources/blueprint/dgshop/model/model.yml").toPath(),
                V2.getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.now", "20260102000000");
        run(project, 0);
        String[] h2 = new File(migration, "h2").list();
        assertNotNull(h2);
        assertEquals(1, h2.length);
        assertTrue(h2[0].startsWith("V20260102000000__") && !h2[0].contains("init"), h2[0]);
        assertTrue(read(new File(migration, "h2/" + h2[0])).contains("CREATE TABLE visit ("));
    }

    @Test
    public void aHistoryInTheDefaultLocationIsNotForSeveralDatabases() throws Exception {
        // Flyway reading migration/ and its folders would run each database's migrations on the other.
        File project = project(V1);
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql");
        File migration = new File(project, "src/main/resources/db/migration");
        assertTrue(migration.mkdirs());
        Files.write(
                new File(migration, "V1__baseline.sql").toPath(),
                "-- the project's own\n".getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.baseline", "");
        String log;
        try {
            log = run(project, 1);
        } finally {
            System.clearProperty("elasticore.ddl.baseline");
        }
        assertTrue(log.contains("Move the history into"), log);
        assertFalse(new File(migration, "schema-state.json").exists());
        assertFalse(new File(migration, "h2").exists());
        assertFalse(new File(migration, "postgresql").exists());
    }

    @Test
    public void aBaselineOverTheDefaultLocationTakesTheNamesOverAndASecondDatabaseIsRefusedLater() throws Exception {
        // The history in migration/ itself, for one database, built with a key the model names fk_visit_customer.
        File project = project(V2);
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty(DdlConfig.DATABASES, "h2");
        File migration = new File(project, "src/main/resources/db/migration");
        File state = new File(migration, "schema-state.json");
        assertTrue(migration.mkdirs());
        Files.write(
                new File(migration, "V1__baseline.sql").toPath(),
                "-- the project's own\n".getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.baseline", "");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.ddl.baseline");
        }
        // As for a history in migration/{db}/: the names are taken over, so dropping the key waits for review.
        assertTrue(read(state).contains("\"fk_visit_customer\""), read(state));
        String sql = change(project, V2.replace("      customer: Customer @ManyToOne\n", ""), "20260102000000");
        assertTrue(sql.contains("-- ALTER TABLE visit DROP CONSTRAINT fk_visit_customer;"), sql);

        // A second database after the baseline: its first migration would sit where Flyway reads the other's.
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql");
        System.setProperty("elasticore.ddl.now", "20260103000000");
        String log = run(project, 1);
        assertTrue(log.contains("Move the history into"), log);
        // The file it found is named, for a stray one Flyway no longer reads there.
        assertTrue(log.contains("(V1__baseline.sql)") && log.contains("move V1__baseline.sql out of it"), log);
        assertFalse(new File(migration, "postgresql").exists(), "no init beside the history");
    }

    @Test
    public void aDatabaseAddedAfterTheBaselineHasTheModelsNames() throws Exception {
        // H2's history is the project's own, taken over; PostgreSQL comes later and starts from the model,
        // so its keys are named as the model names them: a drop waits on H2 alone.
        File project = project(V2);
        System.setProperty(DdlConfig.MIGRATION, "flyway");
        System.setProperty(DdlConfig.DATABASES, "h2");
        File migration = new File(project, "src/main/resources/db/migration");
        File state = new File(migration, "schema-state.json");
        File h2 = new File(migration, "h2");
        assertTrue(h2.mkdirs());
        Files.write(new File(h2, "V1__mine.sql").toPath(), "-- the project's own\n".getBytes(StandardCharsets.UTF_8));
        System.setProperty("elasticore.ddl.baseline", "");
        try {
            run(project, 0);
        } finally {
            System.clearProperty("elasticore.ddl.baseline");
        }
        System.setProperty(DdlConfig.DATABASES, "h2,postgresql");
        System.setProperty("elasticore.ddl.now", "20260101000000");
        run(project, 0);
        File postgresql = new File(migration, "postgresql");
        assertTrue(new File(postgresql, "V20260101000000__init.sql").isFile());
        assertTrue(read(state).contains("\"takenOverOn\" : [ \"h2\" ]"), read(state));

        String sql = change(project, V2.replace("      customer: Customer @ManyToOne\n", ""), "20260102000000");
        assertTrue(sql.contains("-- ALTER TABLE visit DROP CONSTRAINT fk_visit_customer;"), sql);
        File pg = null;
        for (File each : postgresql.listFiles()) if (each.getName().startsWith("V20260102000000__")) pg = each;
        assertNotNull(pg);
        assertTrue(read(pg).contains("\nALTER TABLE visit DROP CONSTRAINT fk_visit_customer;"), read(pg));
        assertTrue(lastLog.contains("/h2/V20260102000000: drop foreign key fk_visit_customer"), lastLog);
        assertFalse(
                lastLog.contains("REVIEW src/main/resources/db/migration/postgresql/")
                        || lastLog.contains("/*/V20260102000000: drop foreign key"),
                lastLog);
    }

    @Test
    public void aHistoryOfTheProjectsOwnIsAnyMigrationFlywayReadsOutsideTheDatabasesFolders() throws Exception {
        File migration = Files.createTempDirectory("elcore-history").toFile();
        projects.add(migration);
        assertFalse(DdlRun.hasOwnHistory(migration));
        // The databases' own folders are ElastiCORE's.
        File h2 = new File(migration, "h2");
        assertTrue(h2.mkdirs());
        Files.write(new File(h2, "V1__init.sql").toPath(), new byte[0]);
        Files.write(new File(migration, "schema-state.json").toPath(), new byte[0]);
        Files.write(new File(migration, "README.sql").toPath(), new byte[0]);
        assertFalse(DdlRun.hasOwnHistory(migration));
        // A repeatable migration in migration/ itself.
        File repeatable = new File(migration, "R__views.sql");
        Files.write(repeatable.toPath(), new byte[0]);
        assertTrue(DdlRun.hasOwnHistory(migration));
        assertTrue(repeatable.delete());
        // Flyway's "common" beside "{vendor}": read only where the project's locations name it - not
        // a sign of the default location, so not counted (a multi-database build with it stays fine).
        File common = new File(migration, "common");
        assertTrue(common.mkdirs());
        Files.write(new File(common, "V2__seed.sql").toPath(), new byte[0]);
        Files.write(new File(common, "R__reference.sql").toPath(), new byte[0]);
        assertFalse(DdlRun.hasOwnHistory(migration));
        // A versioned one straight in migration/: the default location.
        Files.write(new File(migration, "V1__mine.sql").toPath(), new byte[0]);
        assertTrue(DdlRun.hasOwnHistory(migration));
        assertEquals("V1__mine.sql", DdlRun.ownHistoryFile(migration));
    }
}
