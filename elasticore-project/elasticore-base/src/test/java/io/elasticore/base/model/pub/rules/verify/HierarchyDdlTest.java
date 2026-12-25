package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.ColumnType;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.SchemaDiff;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The tables of a hierarchy of one to four entities, under each of JPA's strategies: the discriminator is the root's, in
 * the one table of SINGLE_TABLE and nowhere else. That Hibernate writes the same is {@code elasticore-behavior}'s
 * HierarchyTest.
 */
public class HierarchyDdlTest {

    private static final String[] NAMES = {"Vessel", "Ferry", "Speeder", "Racer"};
    private static final String[] FIELDS = {"name: string(20)", "cars: int", "knots: int", "cups: int"};
    private static final String[] COLUMNS = {"name", "cars", "knots", "cups"};

    private final String databases = System.getProperty(DdlConfig.DATABASES);

    @TempDir
    Path dir;

    @AfterEach
    void restore() {
        if (databases == null) System.clearProperty(DdlConfig.DATABASES);
        else System.setProperty(DdlConfig.DATABASES, databases);
    }

    private static String model(int levels, String strategy) {
        StringBuilder out = new StringBuilder("entity:\n");
        for (int i = 0; i < levels; i++) {
            out.append("  ").append(NAMES[i]).append(":\n    meta: entity @expose(20)");
            if (i > 0) out.append(" @extend(").append(NAMES[i - 1]).append(')');
            else if (strategy != null) {
                out.append(" @jpa:Inheritance(strategy = InheritanceType.")
                        .append(strategy)
                        .append(')');
            }
            out.append("\n    fields:\n");
            if (i == 0) out.append("      vesselId: long @id\n");
            out.append("      ").append(FIELDS[i]).append('\n');
        }
        return out.toString();
    }

    @Test
    @DisplayName("one to four levels: a row of each is stored by the statements Hibernate writes, under each strategy")
    public void aRowOfEachLevel() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        for (String strategy : new String[] {null, "SINGLE_TABLE", "JOINED", "TABLE_PER_CLASS"}) {
            for (String language : new String[] {"java", "kotlin"}) {
                for (int levels = 1; levels <= 4; levels++) {
                    String where = strategy + " " + language + " " + levels + "\n";
                    try (GeneratedProject p =
                            GeneratedProject.ok("layered", language, "jpa", "", model(levels, strategy))) {
                        String ddl = p.named("schema-h2.sql");
                        boolean one = strategy == null || strategy.equals("SINGLE_TABLE");
                        assertEquals(one ? 1 : levels, ddl.split("CREATE TABLE ", -1).length - 1, where + ddl);
                        assertEquals(one && levels > 1, ddl.contains("dtype"), where + ddl);
                        stored(ddl, levels, strategy == null ? "SINGLE_TABLE" : strategy, where);
                    }
                }
            }
        }
    }

    /** Hibernate's inserts: the row of a level in one table, in one of each level above it, or in its own alone. */
    private static void stored(String ddl, int levels, String strategy, String where) throws Exception {
        try (Connection c =
                        DriverManager.getConnection("jdbc:h2:mem:levels" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
                Statement st = c.createStatement()) {
            for (String s : ddl.replaceAll("(?m)^--.*$", "").split(";"))
                if (!s.trim().isEmpty()) st.execute(s);
            for (int level = 0; level < levels; level++) {
                if (strategy.equals("JOINED")) {
                    for (int i = 0; i <= level; i++) {
                        st.execute("INSERT INTO " + NAMES[i] + " (vessel_id, " + COLUMNS[i] + ") VALUES (" + level
                                + ", 1)");
                    }
                    continue;
                }
                boolean own = strategy.equals("TABLE_PER_CLASS");
                StringBuilder names = new StringBuilder("vessel_id");
                StringBuilder values = new StringBuilder(String.valueOf(level));
                for (int i = 0; i <= level; i++) {
                    names.append(", ").append(COLUMNS[i]);
                    values.append(", 1");
                }
                if (!own && levels > 1) {
                    names.append(", dtype");
                    values.append(", '").append(NAMES[level]).append('\'');
                }
                st.execute(
                        "INSERT INTO " + (own ? NAMES[level] : NAMES[0]) + " (" + names + ") VALUES (" + values + ")");
            }
            int rows = 0;
            for (int i = 0; i < (strategy.equals("SINGLE_TABLE") ? 1 : levels); i++) {
                try (ResultSet r = st.executeQuery("SELECT COUNT(*) FROM " + NAMES[i])) {
                    r.next();
                    rows += r.getInt(1);
                }
            }
            assertEquals(strategy.equals("JOINED") ? levels * (levels + 1) / 2 : levels, rows, where);
        }
    }

    private String said = "";

    private Schema read(String strategy, boolean audited, String... names) throws Exception {
        // Of its own: what an earlier one wrote is no part of it.
        File sources = Files.createTempDirectory(dir, "sources").toFile();
        List<String> classes = new ArrayList<String>();
        for (int i = 0; i < names.length; i++) {
            String type = names[i];
            boolean frame = type.equals("Frame");
            Files.write(
                    new File(sources, type + ".java").toPath(),
                    String.join(
                                    "\n",
                                    "package acme;",
                                    "import jakarta.persistence.*;",
                                    frame ? "@MappedSuperclass" : "@Entity",
                                    i == 0 && strategy != null
                                            ? "@Inheritance(strategy = InheritanceType." + strategy + ")"
                                            : "",
                                    i == 0 ? said : "",
                                    audited ? "@org.hibernate.envers.Audited" : "",
                                    "public class " + type + (i == 0 ? "" : " extends " + names[i - 1]) + " {",
                                    i == 0 ? "    @Id private Long vesselId;" : "",
                                    "    private Integer of" + type + ";",
                                    "}")
                            .getBytes(StandardCharsets.UTF_8));
            if (!frame) classes.add("acme." + type);
        }
        return new JpaSchemaReader().read(Collections.singletonList(sources)).schema(classes);
    }

    private static Schema withTheOldColumn(Schema now, String... tables) {
        Schema was = Schema.fromJson(now.toJson());
        for (String t : tables)
            was.table(t).column(Column.of("dtype", ColumnType.TEXT).length(31).nullable(false));
        return was;
    }

    @Test
    @DisplayName("the column the DDL of before had is dropped by a statement: no row was stored past it")
    public void theColumnOfBeforeIsDropped() throws Exception {
        for (String strategy : new String[] {"JOINED", "TABLE_PER_CLASS"}) {
            Schema now = read(strategy, true, "Vessel", "Ferry", "Speeder");
            assertEquals(null, now.table("ferry").column("dtype"));
            assertEquals(null, now.table("ferry_aud").column("dtype"));
            List<SchemaDiff.Change> changes = SchemaDiff.between(withTheOldColumn(now, "ferry", "ferry_aud"), now);
            assertEquals(2, changes.size(), changes.toString());
            for (SchemaDiff.Change change : changes) assertTrue(change.safe, change.description);
            for (Database db : Database.values()) {
                List<String> said = new ArrayList<String>();
                for (SchemaDiff.Change change : changes) said.addAll(change.sql(db));
                assertTrue(said.contains("ALTER TABLE ferry DROP COLUMN dtype"), db + ": " + said);
                assertTrue(said.contains("ALTER TABLE ferry_aud DROP COLUMN dtype"), db + ": " + said);
            }
        }
    }

    @Test
    @DisplayName("one with values waits for review: a hierarchy that had one table until now")
    public void aColumnWithValuesWaits() throws Exception {
        // Ferry had its own rows and Speeder's in one table; from now on it extends Vessel, and each has a table.
        Schema now = read("JOINED", false, "Vessel", "Ferry", "Speeder");
        Schema was = Schema.fromJson(read(null, false, "Ferry", "Speeder").toJson());
        assertTrue(was.table("ferry").column("dtype") != null && was.table("speeder") == null, was.toJson());
        boolean seen = false;
        for (SchemaDiff.Change change : SchemaDiff.between(was, now)) {
            if (!change.description.startsWith("ferry.dtype")) continue;
            seen = true;
            assertFalse(change.safe, change.description);
        }
        assertTrue(seen);
    }

    @Test
    @DisplayName(
            "one said by name is in the root's table under JOINED too, and with nothing below it; never under TABLE_PER_CLASS")
    public void aDiscriminatorSaidByName() throws Exception {
        said = "@DiscriminatorColumn(name = \"kind\", length = 12)";
        for (String strategy : new String[] {null, "JOINED"}) {
            for (String[] names : new String[][] {{"Vessel"}, {"Vessel", "Ferry"}, {"Vessel", "Ferry", "Speeder"}}) {
                Schema s = read(strategy, true, names);
                for (String table : new String[] {"vessel", "vessel_aud"}) {
                    Column kind = s.table(table).column("kind");
                    assertTrue(kind != null && kind.length == 12 && !kind.nullable, table + s.toJson());
                }
                if (strategy != null && names.length > 1)
                    assertEquals(null, s.table("ferry").column("kind"));
            }
        }
        Schema perClass = read("TABLE_PER_CLASS", false, "Vessel", "Ferry", "Speeder");
        for (String table : new String[] {"vessel", "ferry", "speeder"})
            assertEquals(null, perClass.table(table).column("kind"), table);
    }

    @Test
    @DisplayName("one that is a number is a number's column")
    public void aNumberTellsThemApart() throws Exception {
        said = "@DiscriminatorColumn(name = \"kind\", discriminatorType = DiscriminatorType.INTEGER)";
        assertEquals(
                ColumnType.INTEGER,
                read(null, false, "Vessel", "Ferry").table("vessel").column("kind").type);
        said = "@DiscriminatorColumn(name = \"kind\", discriminatorType = DiscriminatorType.CHAR)";
        assertEquals(1, read(null, false, "Vessel", "Ferry").table("vessel").column("kind").length);
    }

    @Test
    @DisplayName("under TABLE_PER_CLASS an audit table has what the entities above have, under JOINED its own alone")
    public void theAuditTablesOfAHierarchy() throws Exception {
        Schema perClass = read("TABLE_PER_CLASS", true, "Vessel", "Ferry", "Speeder");
        for (String column : new String[] {"of_vessel", "of_ferry", "of_speeder"})
            assertTrue(perClass.table("speeder_aud").column(column) != null, column + perClass.toJson());
        Schema joined = read("JOINED", true, "Vessel", "Ferry", "Speeder");
        assertEquals(null, joined.table("speeder_aud").column("of_vessel"));
        assertTrue(joined.table("speeder_aud").column("of_speeder") != null);
    }

    @Test
    @DisplayName(
            "no foreign key points at one table of a class whose rows are in those below it too, as Hibernate makes none")
    public void rowsInTheTablesBelow() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String quay = "  Quay:\n    meta: entity @expose(20)\n    fields:\n      quayId: long @id @sequence\n"
                + "      vessel: Vessel @ManyToOne\n      ferry: Ferry @ManyToOne\n      past: List<Vessel> @ManyToMany\n";
        for (String strategy : new String[] {"TABLE_PER_CLASS", "JOINED"}) {
            String model = model(2, strategy)
                    .replace(
                            "      name: string(20)\n",
                            "      name: string(20)\n      tags: List<String> @jpa:ElementCollection\n"
                                    + "      quays: List<Quay> @ManyToMany\n");
            try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model + quay)) {
                String ddl = p.named("schema-h2.sql");
                boolean one = strategy.equals("JOINED");
                for (String key : new String[] {
                    "FOREIGN KEY (vessel_vessel_id) REFERENCES vessel (vessel_id)",
                    "FOREIGN KEY (past_vessel_id) REFERENCES vessel (vessel_id)",
                    "ALTER TABLE vessel_tags ADD CONSTRAINT",
                    "FOREIGN KEY (vessel_vessel_id) REFERENCES vessel (vessel_id)"
                }) {
                    assertEquals(one, ddl.contains(key), key + "\n" + ddl);
                }
                // The rows of the last class are in its own table alone.
                assertTrue(ddl.contains("FOREIGN KEY (ferry_vessel_id) REFERENCES ferry (vessel_id)"), ddl);
                assertTrue(ddl.contains("FOREIGN KEY (quays_quay_id) REFERENCES quay (quay_id)"), ddl);
            }
        }
    }

    @Test
    @DisplayName("a root has it too where only a mapped superclass stands between it and the entities below")
    public void aClassBetweenThatIsNoEntity() throws Exception {
        Schema s = read(null, false, "Vessel", "Frame", "Ferry");
        assertTrue(s.table("vessel").column("dtype") != null, s.toJson());
        assertTrue(s.table("vessel").column("of_frame") != null, s.toJson());
        Schema joined = read("JOINED", false, "Vessel", "Frame", "Ferry", "Speeder");
        for (String t : new String[] {"vessel", "ferry", "speeder"})
            assertTrue(joined.table(t).column("dtype") == null, t + joined.toJson());
    }
}
