package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * What a value object's columns are besides their names and types, in each place the value is embedded: the key of a
 * relation in it, whether a column may be empty, and whether no two rows may hold the same. The generated tables, the
 * mapping Hibernate reads and MongoDB's indexes have to say one thing.
 */
public class ValueObjectColumnsTest {

    @BeforeEach
    @AfterEach
    void unset() {
        System.clearProperty(DdlConfig.DATABASES);
    }

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private static final String CLERK = lines(
            "entity:",
            "  Clerk:",
            "    meta: entity @root @dto",
            "    fields:",
            "      clerkId: long @id @sequence",
            "      name: string(50)");

    private static String table(String ddl, String name) {
        int at = ddl.indexOf("CREATE TABLE " + name + " (");
        assertTrue(at >= 0, name + "\n" + ddl);
        return ddl.substring(at, ddl.indexOf(");", at));
    }

    /** The annotations of a field, as one text: a list of them takes several lines. */
    private static String above(String source, String field) {
        Matcher m = Pattern.compile("(?m)^\\s*(private \\S+ |open var )" + field + "\\b.*$")
                .matcher(source);
        assertTrue(m.find(), field + "\n" + source);
        int from = Math.max(source.lastIndexOf("private ", m.start()), source.lastIndexOf("var ", m.start()));
        return source.substring(Math.max(from, 0), m.start());
    }

    private static final String RELATIONS = CLERK
            + lines(
                    "  Place:",
                    "    meta: entity @embeddable",
                    "    fields:",
                    "      city: string(50)",
                    "      clerk: Clerk! @ManyToOne",
                    "      owner: Clerk @ManyToOne @column(own_id)",
                    "      seenId: long",
                    "      seen: Clerk @ManyToOne @joinBy(seenId)",
                    "      crew: List<Clerk> @ManyToMany",
                    "  Site:",
                    "    meta: entity @embeddable",
                    "    fields:",
                    "      spot: Place @embedded(spot)",
                    "  Store:",
                    "    meta: entity @root @editable @expose(20)",
                    "    fields:",
                    "      storeId: long @id @sequence",
                    "      home: Place @embedded(home)",
                    "      work: Place @embedded(work)",
                    "  Mall:",
                    "    meta: entity @root @editable @expose(20)",
                    "    fields:",
                    "      mallId: long @id @sequence",
                    "      site: Site @embedded(site)");

    @ParameterizedTest
    @CsvSource({"layered, java, ''", "hexagonal, kotlin, ''", "hexagonal, java, xml"})
    @DisplayName("a relation of a value is read by the column its prefix gives it, in each place it is embedded")
    public void aRelationHasThePrefix(String architecture, String language, String mapping) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String config = mapping.isEmpty() ? "" : "    mapping: xml\n";
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", config, RELATIONS)) {
            String store = table(p.named("schema-h2.sql"), "store");
            for (String column : new String[] {
                "home_clerk BIGINT,",
                "home_owner BIGINT,",
                "home_seen_id BIGINT,",
                "work_clerk BIGINT,",
                "work_owner BIGINT,"
            }) {
                assertTrue(store.contains("    " + column + "\n"), column + "\n" + store);
            }
            // One foreign key for each place, on the column of that place.
            String ddl = p.named("schema-h2.sql");
            for (String key : new String[] {
                "fk_store_clerk FOREIGN KEY (home_clerk)", "fk_store_work_clerk FOREIGN KEY (work_clerk)",
                "fk_store_seen FOREIGN KEY (home_seen_id)", "fk_store_work_seen_id FOREIGN KEY (work_seen_id)",
                "fk_mall_clerk FOREIGN KEY (site_spot_clerk)"
            }) {
                assertTrue(ddl.contains("CONSTRAINT " + key), key + "\n" + ddl);
            }

            if (!mapping.isEmpty()) {
                String orm = p.named("orm.xml").replaceAll("\\s+", " ");
                assertTrue(
                        orm.contains("<association-override name=\"clerk\"> <join-column name=\"home_clerk\"/>"
                                + " </association-override>"),
                        orm);
                assertTrue(
                        orm.contains(
                                "<association-override name=\"spot.clerk\"> <join-column name=\"site_spot_clerk\"/>"),
                        orm);
                return;
            }
            String home = above(p.file("Store"), "home");
            boolean kotlin = "kotlin".equals(language);
            for (String override : new String[] {
                "name = \"clerk\", joinColumns = {@JoinColumn(name = \"home_clerk\")}",
                "name = \"owner\", joinColumns = {@JoinColumn(name = \"home_owner\")}",
                "name = \"seen\", joinColumns = {@JoinColumn(name = \"home_seen_id\", insertable = false, updatable = false)}"
            }) {
                String said = kotlin ? override.replace("{@", "[").replace("}", "]") : override;
                assertTrue(home.contains(said), said + "\n" + home);
            }
            // A list is in a table of its own, not in a column; and an attribute's override says nothing of a relation.
            assertTrue(home.contains("name = \"crew\", joinTable = "), home);
            assertFalse(above(p.file("Mall"), "site").contains("crew"), p.file("Mall"));
            assertFalse(home.contains("AttributeOverride(name = \"clerk\""), home);
            assertTrue(above(p.file("Mall"), "site").contains("name = \"spot.clerk\""), p.file("Mall"));
        }
    }

    @Test
    @DisplayName("a relation to a key of two columns has both, behind the prefix too, and one foreign key over them")
    public void aKeyOfTwoColumns() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String model = lines(
                "entity:",
                "  Clerk:",
                "    meta: entity @root @dto",
                "    fields:",
                "      area: string(5) @id",
                "      no: long @id",
                "      tags: List<Tag> @ManyToMany",
                "  Tag:",
                "    meta: entity @root @dto",
                "    fields:",
                "      tagId: long @id @sequence",
                "  Place:",
                "    meta: entity @embeddable",
                "    fields:",
                "      clerk: Clerk @ManyToOne",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      own: Clerk @ManyToOne",
                "      home: Place @embedded(home)",
                "      crew: List<Clerk> @ManyToMany");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String ddl = p.named("schema-h2.sql");
            for (String key : new String[] {
                "ALTER TABLE store ADD CONSTRAINT fk_store_own FOREIGN KEY (own_area, own_no) REFERENCES clerk (area, no);",
                "ALTER TABLE store ADD CONSTRAINT fk_store_clerk FOREIGN KEY (home_clerk_area, home_clerk_no) REFERENCES clerk"
                        + " (area, no);",
                "FOREIGN KEY (clerk_area, clerk_no) REFERENCES clerk (area, no);",
                "FOREIGN KEY (crew_area, crew_no) REFERENCES clerk (area, no);"
            }) {
                assertTrue(ddl.contains(key), key + "\n" + ddl);
            }
            assertFalse(ddl.contains("REFERENCES clerk (area);"), ddl);
            assertTrue(
                    above(p.file("Store"), "home")
                            .contains(
                                    "joinColumns = {@JoinColumn(name = \"home_clerk_area\", referencedColumnName = \"area\"),"
                                            + " @JoinColumn(name = \"home_clerk_no\", referencedColumnName = \"no\")}"),
                    p.file("Store"));
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "hexagonal, java", "ddd, kotlin"})
    @DisplayName(
            "a part of the key without a name of its own, an enumeration or a relation, has the column the class gives it")
    public void aKeyWithAnEnumerationInIt(String architecture, String language) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String model = lines(
                "enumeration:",
                "  Grade:",
                "    meta: enum @db(code)",
                "    fields:",
                "      code: string(3)",
                "    enum:",
                "      A: a1",
                "entity:",
                "  Cell:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      topGrade: Grade @id",
                "      no: long @id @column(CELL_NO)",
                "  Place:",
                "    meta: entity @embeddable",
                "    fields:",
                "      cell: Cell @ManyToOne",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      home: Place @embedded(hm)");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", model)) {
            String store = p.file("Store");
            for (String column : new String[] {
                "JoinColumn(name = \"hm_cell_top_grade\", referencedColumnName = \"top_grade\")",
                "JoinColumn(name = \"hm_cell_CELL_NO\", referencedColumnName = \"CELL_NO\")"
            }) {
                assertTrue(store.contains(column), column + "\n" + store);
            }
            assertTrue(
                    p.named("schema-h2.sql")
                            .contains(
                                    "FOREIGN KEY (hm_cell_top_grade, hm_cell_cell_no) REFERENCES cell (top_grade, cell_no)"),
                    p.named("schema-h2.sql"));
        }
    }

    /** Required parts and a required relation of an @abstract class above two values, and an entity that extends it too. */
    private static final String REQUIRED = CLERK
            + lines(
                    "  Frame:",
                    "    meta: entity @abstract",
                    "    fields:",
                    "      memo: string(30)!",
                    "      code: string(5)! @column(CODE_CD)",
                    "      clerk: Clerk! @ManyToOne",
                    "  Place:",
                    "    meta: entity @embeddable @extend(Frame)",
                    "    fields:",
                    "      city: string(50)!",
                    "      boss: Clerk! @ManyToOne",
                    "  Card:",
                    "    meta: entity @embeddable @extend(Frame)",
                    "    fields:",
                    "      no: string(10)",
                    "  Store:",
                    "    meta: entity @root @editable @expose(20)",
                    "    fields:",
                    "      storeId: long @id @sequence",
                    "      place: Place @Embedded",
                    "      home: Place @embedded(home)",
                    "  Shop:",
                    "    meta: entity @root @editable @expose(20)",
                    "    fields:",
                    "      shopId: long @id @sequence",
                    "      card: Card! @Embedded",
                    "  Room:",
                    "    meta: entity @root @editable @expose(20) @extend(Frame)",
                    "    fields:",
                    "      roomId: long @id @sequence");

    @Test
    @DisplayName(
            "a required part above an optional value refuses no row without the value, and stays required elsewhere")
    public void aRequiredPartOfAnAbstractClass() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", REQUIRED)) {
            String place = above(p.file("Store"), "place");
            for (String override : new String[] {
                "name = \"memo\", column = @Column(name = \"memo\", length = 30, nullable = true)",
                "name = \"code\", column = @Column(name = \"CODE_CD\", length = 5, nullable = true)",
                "name = \"clerk\", joinColumns = {@JoinColumn(name = \"clerk_clerk_id\", nullable = true)}"
            }) {
                assertTrue(place.contains(override), override + "\n" + place);
            }
            // The value's own column is nullable already, and so is its relation's.
            assertFalse(place.contains("name = \"city\""), place);
            assertFalse(above(p.file("Place"), "boss").contains("nullable"), p.file("Place"));

            String store = table(p.named("schema-h2.sql"), "store");
            for (String column : new String[] {
                "memo VARCHAR(30),",
                "code_cd VARCHAR(5),",
                "clerk_clerk_id BIGINT,",
                "boss_clerk_id BIGINT,",
                "home_memo VARCHAR(30),",
                "home_code VARCHAR(5),"
            }) {
                assertTrue(store.contains("    " + column + "\n"), column + "\n" + store);
            }
            // The entity that extends the class, and the value that is always there, have them NOT NULL.
            assertTrue(
                    p.file("Frame").contains("@Column(name = \"memo\", nullable = false, length = 30)"),
                    p.file("Frame"));
            assertTrue(table(p.named("schema-h2.sql"), "room").contains("    memo VARCHAR(30) NOT NULL,\n"));
            assertFalse(above(p.file("Shop"), "card").contains("Override"), p.file("Shop"));
            assertTrue(table(p.named("schema-h2.sql"), "shop").contains("    memo VARCHAR(30) NOT NULL,\n"));
        }
    }

    @Test
    @DisplayName(
            "a lazy reference to an entity with a row filter is answered with its key where the filter hides the row")
    public void aLazyReferenceToAnEntityWithARowFilter() throws Exception {
        String model = lines(
                "entity:",
                "  Clerk:",
                "    meta: entity @dto @jpa:SQLRestriction(\"gone = 0\")",
                "    fields:",
                "      clerkId: long @id @sequence",
                "      gone: int @column(gone)",
                "  Seat:",
                "    meta: entity @dto @jpa:SQLRestriction(\"gone = 0\")",
                "    fields:",
                "      hall: string(10) @id",
                "      no: int @id",
                "      gone: int @column(gone)",
                "  Agent:",
                "    meta: entity @dto",
                "    fields:",
                "      agentId: long @id @sequence",
                "  Place:",
                "    meta: entity @embeddable @dto",
                "    fields:",
                "      city: string(50)",
                "      clerk: Clerk! @ManyToOne @fetch(LAZY)",
                "      seat: Seat @ManyToOne @fetch(LAZY)",
                "      agent: Agent! @ManyToOne @fetch(LAZY)",
                "  Store:",
                "    meta: entity @dto @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      place: Place @Embedded");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String mapper = p.file("CrmMapper");
            for (String line : new String[] {
                "HiddenRows.ifShown(e, r->toDTO(r,c))",
                "HiddenRows.keyOf(from, \"clerk\", \"clerkId\", from.getClerk(), r->r.getClerkId())",
                "HiddenRows.keyOf(from, \"seat\", \"no\", from.getSeat(), r->r.getNo())"
            }) {
                assertTrue(mapper.contains(line), line + "\n" + mapper);
            }
            // An entity without a filter is read as before.
            assertTrue(
                    mapper.contains("to.setAgentId(from.getAgent().getAgentId())")
                            || mapper.contains("to.setAgentAgentId(from.getAgent().getAgentId())"),
                    mapper);
            assertFalse(mapper.contains("keyOf(from.getAgent()"), mapper);
        }
    }

    /** A key that a value's reference names, required and optional, eager and lazy; {@code %s} is the reference's line. */
    @ParameterizedTest
    @CsvSource({"! @ManyToOne", "! @ManyToOne @fetch(LAZY)", "' @ManyToOne @fetch(LAZY)'"})
    @DisplayName("whatever its key is, a reference to an entity with a row filter keeps it")
    public void everyKindOfKeyBehindARowFilter(String reference) throws Exception {
        StringBuilder entities = new StringBuilder();
        for (String[] key : KeyKindsTest.KEYS) {
            String card = "CardOf" + key[0].substring(0, 1).toUpperCase(java.util.Locale.ROOT) + key[0].substring(1);
            entities.append("  " + card + ":\n    meta: entity @dto @jpa:SQLRestriction(\"gone = 0\")" + key[2]
                    + "\n    fields:\n      " + key[1] + "\n      gone: int @column(gone)\n");
            entities.append("  PlaceOf" + card + ":\n    meta: entity @embeddable @dto\n    fields:\n"
                    + "      city: string(50)\n      inside: " + card + reference + "\n");
            entities.append("  LoanOf" + card + ":\n    meta: entity @dto @expose(20)\n    fields:\n"
                    + "      loanId: long @id @sequence\n      place: PlaceOf" + card + " @Embedded\n");
        }
        String model = "entity:\n" + KeyKindsTest.KEYED_BY + entities
                + KeyKindsTest.LEVELS.substring(KeyKindsTest.LEVELS.indexOf("enumeration:"));
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String mapper = p.file("CrmMapper");
            for (String[] key : KeyKindsTest.KEYS) {
                String card =
                        "CardOf" + key[0].substring(0, 1).toUpperCase(java.util.Locale.ROOT) + key[0].substring(1);
                String inside = above(p.file("PlaceOf" + card), "inside");
                boolean several = key[0].startsWith("several");
                boolean required = reference.startsWith("!");
                // The key stands beside it, but where it is a relation or holds one: that is read lazily.
                boolean beside = !key[1].contains("ToOne");
                assertEquals(beside, p.file("PlaceOf" + card).contains("inside$"), key[0] + inside);
                assertTrue(beside || inside.contains("FetchType.LAZY"), key[0] + inside);
                // One @JoinColumn is one column: with a key of several Hibernate does not start.
                assertEquals(required && !beside && !several, inside.contains("@JoinColumn(nullable = false)"), inside);
                assertEquals(required && !beside && several, inside.contains("optional = false"), inside);
                assertFalse(several && inside.contains("@JoinColumn("), inside);
            }
            // Each part of a key an answer says beside the row is read without the row.
            Matcher said = Pattern.compile("to\\.setInside\\w+\\(([^;]*)\\);").matcher(mapper);
            int keys = 0;
            while (said.find()) {
                if (said.group(1).startsWith("from.getInside()")
                        || said.group(1).startsWith("io.")) {
                    assertTrue(
                            said.group(1).matches(".*HiddenRows\\.keyOf\\(from(\\.getInside\\(\\)|, \"inside\"), .*"),
                            said.group());
                    keys++;
                }
            }
            assertTrue(keys >= 13, keys + "\n" + mapper);
        }
    }

    /** Required references of optional values, to an entity with a row filter (Clerk), one that has it from above, and one without. */
    private static final String FILTERED = lines(
            "entity:",
            "  Kept:",
            "    meta: entity @abstract @jpa:Where(clause = \"gone = 0\")",
            "    fields:",
            "      gone: int @column(gone)",
            "  Clerk:",
            "    meta: entity @root @dto @jpa:SQLRestriction(\"gone = 0\")",
            "    fields:",
            "      clerkId: long @id @sequence",
            "      gone: int @column(gone)",
            "  Guard:",
            "    meta: entity @root @dto @extend(Kept)",
            "    fields:",
            "      guardId: long @id @sequence",
            "  Agent:",
            "    meta: entity @root @dto @jpa:DynamicUpdate",
            "    fields:",
            "      agentId: long @id @sequence",
            "  Frame:",
            "    meta: entity @abstract",
            "    fields:",
            "      chief: Clerk! @ManyToOne",
            "      deputy: Agent! @ManyToOne",
            "  Place:",
            "    meta: entity @embeddable @extend(Frame)",
            "    fields:",
            "      city: string(50)!",
            "      clerk: Clerk! @ManyToOne",
            "      owner: Clerk! @ManyToOne @column(own_id)",
            "      guard: Guard! @ManyToOne",
            "      agent: Agent! @ManyToOne",
            "      other: Clerk @ManyToOne",
            "  Store:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      storeId: long @id @sequence",
            "      place: Place @Embedded",
            "      home: Place @embedded(home)");

    @ParameterizedTest
    @CsvSource({"ddd, ''", "hexagonal, ''", "hexagonal, xml"})
    @DisplayName("a reference to an entity with a row filter does not say that there is a row; the table does")
    public void aReferenceToAnEntityWithARowFilter(String architecture, String mapping) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String config = mapping.isEmpty() ? "" : "    mapping: xml\n";
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", config, FILTERED)) {
            // The generated DDL takes a row without the value, whatever the mapping says of the reference.
            String store = table(p.named("schema-h2.sql"), "store");
            for (String column :
                    new String[] {"clerk_clerk_id", "own_id", "chief_clerk_id", "home_clerk", "home_chief"}) {
                assertTrue(store.contains("    " + column + " BIGINT,\n"), column + "\n" + store);
            }

            if (!mapping.isEmpty()) {
                String orm = p.named("orm.xml").replaceAll("\\s+", " ");
                assertTrue(orm.contains("<join-column name=\"own_id\"/>"), orm);
                assertTrue(orm.contains("<join-column name=\"home_clerk\"/>"), orm);
                assertTrue(orm.contains("<join-column name=\"home_agent\"/>"), orm);
                return;
            }
            String place = p.file("Place");
            assertFalse(place.contains("nullable"), place);
            assertTrue(above(place, "owner").contains("@JoinColumn(name = \"own_id\" )"), place);
            assertTrue(place.contains("private Long guard$guardId;"), place);

            // The holder takes the NOT NULL of an @abstract class off: of such a reference its key says it.
            String plain = above(p.file("Store"), "place");
            assertTrue(plain.contains("name = \"chief_clerk_id\", nullable = true"), plain);
            assertTrue(plain.contains("name = \"deputy_agent_id\", nullable = true"), plain);
            assertTrue(plain.contains("\"chief$clerkId\""), plain);
            // Behind a prefix the override stands for the reference's own column.
            String home = above(p.file("Store"), "home");
            for (String column : new String[] {"home_clerk", "home_owner", "home_chief", "home_guard"}) {
                assertTrue(home.contains("@JoinColumn(name = \"" + column + "\""), column + "\n" + home);
            }
            assertFalse(home.contains("nullable = false"), home);
            assertTrue(home.contains("@JoinColumn(name = \"home_agent\")"), home);
            assertTrue(home.contains("@JoinColumn(name = \"home_other\")"), home);
        }
    }

    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    @DisplayName(
            "a list of references in a value has its join table, and a lazy reference is read before it is handed on")
    public void referencesOfAValue(String language) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String model = CLERK
                + lines(
                        "  Frame:",
                        "    meta: entity @abstract",
                        "    fields:",
                        "      boss: Clerk @ManyToOne",
                        "  Place:",
                        "    meta: entity @embeddable @extend(Frame)",
                        "    fields:",
                        "      city: string(20)",
                        "      helpers: List<Clerk> @ManyToMany",
                        "  Site:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      own: Clerk @ManyToOne",
                        "  Tour:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      place: Place @embedded(in)",
                        "  Store:",
                        "    meta: entity @root @editable @expose(20)",
                        "    fields:",
                        "      storeId: long @id @sequence",
                        "      tour: Tour @embedded(tour)",
                        "      site: Site @embedded(site)");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", "", model)) {
            String ddl = p.named("schema-h2.sql");
            assertTrue(
                    ddl.contains("CREATE TABLE store_helpers (\n    store_store_id BIGINT NOT NULL,\n"
                            + "    helpers_clerk_id BIGINT NOT NULL\n);"),
                    ddl);
            String mapper = p.file("CrmMapper");
            assertTrue(mapper.contains("mapper.Copies.of(e, \"place\")"), mapper);
            // One the row is read with needs no copy.
            assertFalse(mapper.contains("mapper.Copies.of(e)"), mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({"hexagonal, java", "hexagonal, kotlin", "layered, kotlin"})
    @DisplayName("a part taken over from an @abstract class has the one column it is given")
    public void anInheritedPartHasOneColumn(String architecture, String language) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String model = lines(
                "entity:",
                "  Frame:",
                "    meta: entity @abstract",
                "    fields:",
                "      code: string(9)! @column(CODE_CD)",
                "      note: string(20) @column(NOTE_TXT)",
                "      size: int @max(5) @column(SIZE_NO)",
                "  Place:",
                "    meta: entity @embeddable @dto @extend(Frame)",
                "    fields:",
                "      city: string(20)",
                "  Store:",
                "    meta: entity @root @editable @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      home: Place! @embedded");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", model)) {
            // Kotlin says the rules of such a part on a property of its own, which has no field.
            assertEquals("kotlin".equals(language), p.file("Place").contains("override var note"), p.file("Place"));
            String store = table(p.named("schema-h2.sql"), "store");
            for (String column : new String[] {"code_cd VARCHAR(9)", "note_txt VARCHAR(20)", "size_no INTEGER"})
                assertTrue(store.contains("    " + column), store);
            assertFalse(
                    java.util.regex.Pattern.compile("(?m)^ +(code|note|size) ")
                            .matcher(store)
                            .find(),
                    store);
        }
    }

    /** A unique part of the value itself, of the value it extends, of an @abstract class above, and of a value inside. */
    private static String unique(boolean nested) {
        String model = CLERK
                + lines(
                        "  Top:",
                        "    meta: entity @abstract",
                        "    fields:",
                        "      tag: string(20) @unique",
                        "  Frame:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      serial: string(20) @unique",
                        "  Card:",
                        "    meta: entity @embeddable @extend(Frame)",
                        "    fields:",
                        "      no: long @unique",
                        "      zip: string(5) @unique @column(ZIP_CD)",
                        "      memo: string(20) @unique(false)",
                        "  Store:",
                        "    meta: entity @root @editable @expose(20) @extend(Top) @index(columnList=\"name\")"
                                + " @index(columnList=\"email,name\", unique=\"true\")",
                        "    fields:",
                        "      storeId: long @id @sequence",
                        "      name: string(50)",
                        "      email: string(50) @unique",
                        "      card: Card @Embedded",
                        "      home: Card @embedded(home)");
        return !nested
                ? model
                : model
                        + lines(
                                "  Site:",
                                "    meta: entity @embeddable",
                                "    fields:",
                                "      spot: Card @embedded(spot)",
                                "      boss: Clerk @OneToOne",
                                "  Mall:",
                                "    meta: entity @root @editable @expose(20)",
                                "    fields:",
                                "      mallId: long @id @sequence",
                                "      site: Site @embedded(site)");
    }

    private static Set<String> uniqueIndexes(String ddl) {
        Set<String> out = new TreeSet<String>();
        Matcher m = Pattern.compile("CREATE UNIQUE INDEX (\\w+ ON \\w+ \\([^)]*\\))")
                .matcher(ddl);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    @Test
    @DisplayName("a unique part has a unique index in each place the value is embedded, over MyBatis as over JPA")
    public void aUniquePart() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2,sqlserver");
        Set<String> jpa;
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", unique(false))) {
            jpa = uniqueIndexes(p.named("schema-h2.sql"));
            String home = above(p.file("Store"), "home");
            assertTrue(home.contains("@Column(name = \"home_no\", unique = true)"), home);
            assertTrue(home.contains("@Column(name = \"home_serial\", length = 20, unique = true)"), home);
            assertTrue(home.contains("@Column(name = \"home_memo\", length = 20))"), home);
            // A SQL Server unique index takes one empty value: the rows without the value are left out of it.
            assertTrue(
                    p.named("schema-sqlserver.sql")
                            .contains("uk_store_home_no ON store (home_no) WHERE home_no IS NOT NULL"),
                    p.named("schema-sqlserver.sql"));
        }
        assertEquals(
                new TreeSet<String>(java.util.Arrays.asList(
                        "uk_store_email ON store (email)",
                        "uk_store_email_name ON store (email, name)",
                        "uk_store_home_no ON store (home_no)",
                        "uk_store_home_serial ON store (home_serial)",
                        "uk_store_home_zip ON store (home_zip)",
                        "uk_store_no ON store (no)",
                        "uk_store_serial ON store (serial)",
                        "uk_store_tag ON store (tag)",
                        "uk_store_zip_cd ON store (zip_cd)")),
                jpa);
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "mybatis", "", unique(false))) {
            assertEquals(jpa, uniqueIndexes(p.named("schema-h2.sql")));
        }
    }

    @Test
    @DisplayName("so has one of a value inside a value, and the key of a one-to-one in it")
    public void aUniquePartInside() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", "jpa", "", unique(true))) {
            Set<String> found = uniqueIndexes(p.named("schema-h2.sql"));
            for (String index : new String[] {
                "uk_mall_site_spot_no ON mall (site_spot_no)",
                "uk_mall_site_spot_serial ON mall (site_spot_serial)",
                "uk_mall_site_boss ON mall (site_boss)"
            }) {
                assertTrue(found.contains(index), index + "\n" + found);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "hexagonal, kotlin"})
    @DisplayName("a MongoDB document has an index for each @index, and for a unique field its class does not declare")
    public void theIndexesOfADocument(String architecture, String language) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "mongo", "", unique(true))) {
            String store = p.file("Store");
            for (String index : new String[] {
                "CompoundIndex(name = \"store_ix1\", def = \"{'name': 1}\")",
                "CompoundIndex(name = \"store_ix2\", def = \"{'email': 1, 'name': 1}\", unique = true)",
                "CompoundIndex(name = \"uk_store_tag\", def = \"{'tag': 1}\", unique = true, sparse = true)",
                "CompoundIndex(name = \"uk_store_card_zip_cd\", def = \"{'card.ZIP_CD': 1}\", unique = true, sparse = true)",
                "CompoundIndex(name = \"uk_store_home_serial\", def = \"{'home.serial': 1}\", unique = true, sparse = true)"
            }) {
                assertTrue(store.contains(index), index + "\n" + store);
            }
            assertFalse(store.contains("memo"), store);
            assertTrue(p.file("Mall").contains("def = \"{'site.spot.no': 1}\""), p.file("Mall"));
            // On the document, not on the field's own class: that one is in other documents too.
            assertFalse(p.file("Card").contains("Indexed"), p.file("Card"));
        }
    }

    @Test
    @DisplayName("one index alone is written as it was")
    public void oneIndexOverMongo() throws Exception {
        String model = lines(
                "entity:",
                "  Store:",
                "    meta: entity @root @editable @expose(20) @index(columnList=\"name\")",
                "    fields:",
                "      storeId: long @id @sequence",
                "      name: string(50)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "mongo", "", model)) {
            assertTrue(
                    p.file("Store").contains("\n@CompoundIndex(name = \"store_ix1\", def = \"{'name': 1}\")\n"),
                    p.file("Store"));
            assertFalse(p.file("Store").contains("CompoundIndexes"), p.file("Store"));
        }
    }

    @Test
    @DisplayName("schema.yml says the prefix of an embedded value")
    public void schemaYmlSaysThePrefix() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", unique(false))) {
            String schema = p.named("schema.yml");
            assertTrue(schema.contains("      home: Card @Embedded(prefix = \"home\")\n"), schema);
            assertTrue(schema.contains("      card: Card @Embedded\n"), schema);
        }
    }
}
