package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The table of each list a value object holds (JPA): one for every place the value is in, said alike by the entity, its
 * orm.xml and the DDL; and the build stops where JPA would make one table of two lists.
 */
public class ValueListTablesTest {

    @BeforeEach
    @AfterEach
    void unset() {
        System.clearProperty(DdlConfig.DATABASES);
    }

    private static final String REFERENCES = "helpers: List<Clerk> @ManyToMany";

    /** Clerk, a value Place with the list, and what holds it. */
    private static String model(String list, String... holders) {
        return String.join(
                        "\n",
                        "enumeration:",
                        "  Role:",
                        "    meta: enum @db(code) @json(code)",
                        "    fields:",
                        "      code: string(5)",
                        "      name: string(10)",
                        "    enum:",
                        "      A: a,Aa",
                        "entity:",
                        "  Clerk:",
                        "    meta: entity @root @dto",
                        "    fields:",
                        "      clerkId: long @id @sequence",
                        "      name: string(50)",
                        "  Spot:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      lat: int",
                        "  Place:",
                        "    meta: entity @embeddable",
                        "    fields:",
                        "      city: string(20)",
                        "      " + list)
                + "\n"
                + String.join("\n", holders)
                + "\n";
    }

    private static String entity(String name, String extend, String... fields) {
        String id = Character.toLowerCase(name.charAt(0)) + name.substring(1) + "Id";
        return "  " + name + ":\n    meta: entity @root @editable @dto @expose(20)" + extend + "\n    fields:\n      "
                + id + ": long @id @sequence\n      " + String.join("\n      ", fields);
    }

    private static final String TWICE =
            entity("Store", "", "home: Place @embedded(home)", "work: Place @embedded(work)");

    /** The tables of the DDL a list has: their names, each with its columns. */
    private static TreeSet<String> tables(GeneratedProject p, String of) throws Exception {
        TreeSet<String> out = new TreeSet<String>();
        Matcher m = Pattern.compile("CREATE TABLE (\\w*" + of + ") \\((.*?)\\);", Pattern.DOTALL)
                .matcher(p.named("schema-h2.sql"));
        while (m.find()) {
            out.add(m.group(1) + ": "
                    + m.group(2).trim().replaceAll("\\s+", " ").replace(" NOT NULL", ""));
        }
        return out;
    }

    private static TreeSet<String> joined(String... names) {
        TreeSet<String> out = new TreeSet<String>();
        for (String name : names) out.add(name + ": store_store_id BIGINT, helpers_clerk_id BIGINT");
        return out;
    }

    @ParameterizedTest
    @CsvSource({"layered, java, ''", "hexagonal, kotlin, ''", "hexagonal, java, xml", "ddd, kotlin, xml"})
    @DisplayName("a list of references in a value an entity has twice is a table for each, by the value's prefix")
    public void aTableForEachPlace(String architecture, String language, String mapping) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String config = mapping.isEmpty() ? "" : "    mapping: xml\n";
        try (GeneratedProject p =
                GeneratedProject.ok(architecture, language, "jpa", config, model(REFERENCES, TWICE))) {
            assertEquals(joined("store_home_helpers", "store_work_helpers"), tables(p, "helpers"));
            String said = mapping.isEmpty() ? p.file("Store") : p.named("orm.xml");
            for (String place : new String[] {"home", "work"}) {
                String table = mapping.isEmpty()
                        ? "AssociationOverride(name = \"helpers\", joinTable = "
                                + ("kotlin".equals(language) ? "" : "@") + "JoinTable(name = \"store_" + place
                                + "_helpers\"))"
                        : "<join-table name=\"store_" + place + "_helpers\">";
                assertTrue(said.contains(table), table + "\n" + said);
            }
            assertTrue(
                    p.log.contains(
                            "Store: home.helpers is in the table store_home_helpers, work.helpers is in the table"
                                    + " store_work_helpers. JPA would give home.helpers and work.helpers one table"),
                    p.log);
        }
    }

    @ParameterizedTest
    @CsvSource({"java, ''", "kotlin, ''", "java, xml"})
    @DisplayName("codes an @abstract class above the value declares are a table for each place, and one keeps its name")
    public void codesAboveTheValue(String language, String mapping) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String config = mapping.isEmpty() ? "" : "    mapping: xml\n";
        String frame = "  Frame:\n    meta: entity @abstract\n    fields:\n      roles: List<Role>";
        String holder = "  Holder:\n    meta: entity @abstract\n    fields:\n      home: Place @embedded(home)";
        for (boolean twice : new boolean[] {true, false}) {
            String[] holders = twice
                    ? new String[] {frame, TWICE}
                    // The value is in one place, though the class of the entity takes it over from one above.
                    : new String[] {frame, holder, entity("Store", " @extend(Holder)", "name: string(9)")};
            String model = model("note: string(9)", holders)
                    .replace(
                            "  Place:\n    meta: entity @embeddable",
                            "  Place:\n    meta: entity @embeddable @extend(Frame)");
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", config, model)) {
                TreeSet<String> expected = new TreeSet<String>();
                if (twice) {
                    expected.add("store_home_roles: store_store_id BIGINT, home_roles VARCHAR(5)");
                    expected.add("store_work_roles: store_store_id BIGINT, work_roles VARCHAR(5)");
                } else {
                    expected.add("frame_roles: map_seq BIGINT, home_roles VARCHAR(5)");
                }
                assertEquals(expected, tables(p, "roles"));
                if (mapping.isEmpty())
                    assertEquals(!twice, p.file("Frame").contains("CollectionTable("), p.file("Frame"));
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    @DisplayName(
            "orm.xml: what an entity says of a value from an @abstract class is the entity's, not of the class generated above it")
    public void anOverrideIsTheEntitys(String language) throws Exception {
        String holder =
                "  Holder:\n    meta: entity @abstract\n    fields:\n      home: Place @embedded(home)\n      work: Place @embedded(work)";
        // Not @editable: its state is in StoreBase, which is no entity.
        String store = entity("Store", " @extend(Holder)", "name: string(9)").replace(" @editable", "");
        try (GeneratedProject p = GeneratedProject.ok(
                "hexagonal", language, "jpa", "    mapping: xml\n", model(REFERENCES, holder, store))) {
            String xml = p.named("orm.xml");
            String entity = xml.substring(xml.indexOf("<entity class=\"io.acme.crm.domain.model.Store\""));
            entity = entity.substring(0, entity.indexOf("</entity>"));
            for (String place : new String[] {"home", "work"}) {
                assertTrue(entity.contains("<association-override name=\"" + place + ".helpers\">"), xml);
                assertTrue(entity.contains("<join-table name=\"store_" + place + "_helpers\">"), xml);
            }
            String base = xml.substring(xml.indexOf("<mapped-superclass class=\"io.acme.crm.domain.model.StoreBase\""));
            assertFalse(base.substring(0, base.indexOf("</mapped-superclass>")).contains("association-override"), xml);
        }
    }

    /** What the build says of the model: that it stopped, the lists it warns of, or nothing. */
    private static String said(String model) throws Exception {
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "3", "", model)) {
            if (p.code != 0) return "stopped: " + p.failures;
            TreeSet<String> out = new TreeSet<String>();
            Matcher m = Pattern.compile(
                            "\\[Crm] ([\\w.]+ and [\\w.]+ (?:are the same rows of|both write) table [^\u001b\\r\\n]+)")
                    .matcher(p.log);
            while (m.find()) out.add(m.group(1).trim());
            return out.toString();
        }
    }

    /** What is said of two lists whose rows have the same columns. */
    private static String sameRows(String lists, String table, String condition) {
        return "[" + lists + " are the same rows of table " + table + ": give one a @jpa:org.hibernate.annotations."
                + condition + "(\"...\") or a table of its own]";
    }

    /** What is said of two lists that each have a column of their own. */
    private static String noRow(String lists, String table, String columns, String write) {
        return "[" + lists + " both write table " + table
                + ", and each leaves out a column of the other that is NOT NULL (" + columns
                + "), so no row can be stored in either. " + write + "]";
    }

    private static final String JOIN_TABLE = " a table of its own: @jpa:JoinTable(name=\"...\")";
    private static final String OR_ALIKE = ", or both the same columns (joinColumns, inverseJoinColumns)";

    private static final String CREW = " @ManyToMany @jpa:JoinTable(name=\"crew\")";
    /** The same table, and the same column of it for the clerk. */
    private static final String ALIKE = " @ManyToMany @jpa:JoinTable(name=\"crew\","
            + " inverseJoinColumns=@jakarta.persistence.JoinColumn(name=\"clerk_id\"))";

    private static final String APART = " @jpa:org.hibernate.annotations.SQLJoinTableRestriction(\"guard = 1\")";

    @ParameterizedTest
    @CsvSource({"true", "false"})
    @DisplayName(
            "two lists the generator's own names bring into one table stop the build, with a list in a value or without")
    public void theClassesAreAsked(boolean value) throws Exception {
        // store_home_helpers twice: the second place of the value, or a field, and the list of an entity called
        // StoreHome.
        String store = value ? TWICE : entity("Store", "", "homeHelpers: List<Clerk> @ManyToMany");
        String other = entity("StoreHome", "", REFERENCES);
        String said = said(model(value ? REFERENCES : "note: string(9)", store, other));
        assertTrue(
                said.startsWith("stopped: ") && said.contains("is in the table store_home_helpers, and so is "), said);
        assertTrue(said.contains("so no row can be stored in either."), said);
        // What to write is on the list an entity has itself, and with it the build goes on.
        assertTrue(said.contains("Give StoreHome.helpers a table of its own: @jpa:JoinTable(name=\"...\")."), said);
        String apart = entity("StoreHome", "", REFERENCES + " @jpa:JoinTable(name=\"home_helpers\")");
        assertEquals("[]", said(model(value ? REFERENCES : "note: string(9)", store, apart)));
        // The name of the one said in the model does not make the other's place one that was asked for.
        if (value) {
            String extra = TWICE + "\n      extra: List<Clerk> @ManyToMany @jpa:JoinTable(name=\"store_home_helpers\")";
            String beside = said(model(REFERENCES, extra));
            assertTrue(beside.startsWith("stopped: "), beside);
            assertTrue(beside.contains("Give Store.extra a table of its own: @jpa:JoinTable(name=\"...\")."), beside);
            // Neither is a list an entity declares: elsewhere the name is every place's.
            String frame = "  Frame:\n    meta: entity @abstract\n    fields:\n      " + REFERENCES;
            String neither =
                    said(model(REFERENCES, TWICE, frame, entity("StoreHome", " @extend(Frame)", "name: string(9)")));
            assertTrue(neither.startsWith("stopped: "), neither);
            assertTrue(neither.contains(" itself, or give each place a value type of its own."), neither);
        }
    }

    @Test
    @DisplayName("of values, the annotation that names the table is another")
    public void theClassesAreAskedOfValues() throws Exception {
        String said = said(model(
                "note: string(9)",
                entity("Store", "", "homeTags: List<String> @jpa:ElementCollection"),
                entity("StoreHome", "", "tags: List<String> @jpa:ElementCollection")));
        assertTrue(said.startsWith("stopped: ") && said.contains("is in the table store_home_tags, and so is "), said);
        assertTrue(said.contains("Give StoreHome.tags a table of its own: @jpa:CollectionTable(name=\"...\")."), said);
    }

    @ParameterizedTest
    @CsvSource({"hexagonal, java, ''", "layered, kotlin, ''", "hexagonal, java, xml", "ddd, kotlin, xml"})
    @DisplayName("the table the DSL names is that of a list of codes as it is of one of value objects")
    public void theTableTheDslNames(String architecture, String language, String mapping) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String config = mapping.isEmpty() ? "" : "    mapping: xml\n";
        String store = entity("Store", "", "homeRoles: List<Role>", "homeSpots: List<Spot>");
        String home = entity(
                "StoreHome",
                "",
                "roles: List<Role> @jpa:CollectionTable(name=\"own_roles\")",
                "spots: List<Spot> @jpa:CollectionTable(name=\"own_spots\")");
        try (GeneratedProject p = GeneratedProject.of(
                architecture,
                language,
                "jpa",
                "3",
                config,
                model("note: string(9)", store, home.replaceAll(" @jpa:Col.*", "")))) {
            String write = " a table of its own: @jpa:CollectionTable(name=\"...\").";
            String said = p.failures.toString();
            assertTrue(
                    said.contains("Give StoreHome.roles" + write) && said.contains("Give StoreHome.spots" + write),
                    said);
        }
        try (GeneratedProject p =
                GeneratedProject.ok(architecture, language, "jpa", config, model("note: string(9)", store, home))) {
            assertEquals(
                    "[own_roles: store_home_store_home_id BIGINT, code VARCHAR(5),"
                            + " store_home_roles: map_seq BIGINT, code VARCHAR(5)]",
                    tables(p, "roles").toString());
            assertEquals(
                    "[own_spots: store_home_store_home_id BIGINT, lat INTEGER,"
                            + " store_home_spots: store_store_id BIGINT, lat INTEGER]",
                    tables(p, "spots").toString());
            assertFalse(p.log.contains("the same rows"), p.log);
            String entity = p.file("StoreHome");
            // With mapping: xml too: orm.xml leaves a list of values to its annotations.
            for (String table : new String[] {"own_roles", "own_spots"})
                assertTrue(entity.contains("@CollectionTable(name=\"" + table + "\")"), entity);
            assertEquals(3, entity.split("@CollectionTable", -1).length, entity);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"java", "kotlin"})
    @DisplayName("of codes, each annotation of JPA the DSL writes takes the place of the generator's")
    public void whatTheDslSaysOfCodes(String language) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String column = "java".equals(language)
                ? "@jakarta.persistence.JoinColumn(name=\"home_id\")"
                : "[jakarta.persistence.JoinColumn(name=\"home_id\")]";
        String roles = "roles: List<Role> @jpa:ElementCollection @jpa:CollectionTable(name=\"own_roles\", joinColumns="
                + column + ") @jpa:Column(name=\"role_cd\", length=7)";
        try (GeneratedProject p = GeneratedProject.ok(
                "hexagonal", language, "jpa", "", model("note: string(9)", entity("Store", "", roles)))) {
            assertEquals(
                    "[own_roles: home_id BIGINT, role_cd VARCHAR(7)]",
                    tables(p, "roles").toString());
            String entity = p.file("Store");
            for (String one : new String[] {"@ElementCollection", "@CollectionTable", "@Column(name=\"role_cd\""})
                assertEquals(2, entity.split(Pattern.quote(one), -1).length, entity);
            assertFalse(entity.contains("name = \"code\""), entity);
        }
    }

    @Test
    @DisplayName("one table the model names for two lists is said, and builds as it did before")
    public void askedFor() throws Exception {
        String home = entity("Store", "", "home: Place @embedded(home)");
        String two = "helpers: List<Clerk>" + ALIKE + "\n      guards: List<Clerk>" + ALIKE;
        assertEquals(
                sameRows("Store.home.helpers and Store.home.guards", "crew", "SQLJoinTableRestriction"),
                said(model(two, home)));
        assertEquals("[]", said(model(two + APART, home)));
        // A column each: a row of the one leaves the other's empty, which no condition changes.
        String each = noRow(
                "Store.home.helpers and Store.home.guards",
                "crew",
                "helpers_clerk_id, guards_clerk_id",
                "Give Store.home.guards" + JOIN_TABLE + OR_ALIKE);
        assertEquals(each, said(model(two.replace(ALIKE, CREW), home)));
        assertEquals(each, said(model(two.replace(ALIKE, CREW) + APART, home)));
        // The same of the entity's own, in a project without a value that has a list, and of codes.
        assertEquals(
                sameRows("Store.helpers and Store.sorted", "crew", "SQLJoinTableRestriction"),
                said(model(
                        "note: string(9)",
                        entity(
                                "Store",
                                "",
                                "helpers: List<Clerk>" + ALIKE,
                                "sorted: List<Clerk>" + ALIKE + " @jpa:OrderBy(\"name\")"))));
        String codes = " @jpa:ElementCollection @jpa:CollectionTable(name=\"marks\")";
        assertEquals(
                sameRows("Store.tags and Store.words", "marks", "SQLRestriction"),
                said(model(
                        "note: string(9)",
                        entity("Store", "", "tags: List<String>" + codes, "words: List<String>" + codes))));
        // The name JPA gives the entity's own list, said on the other.
        assertEquals(
                noRow(
                        "Store.helpers and Store.sorted",
                        "store_helpers",
                        "helpers_clerk_id, sorted_clerk_id",
                        "Give Store.sorted" + JOIN_TABLE + OR_ALIKE),
                said(model(
                        "note: string(9)",
                        entity(
                                "Store",
                                "",
                                REFERENCES,
                                "sorted: List<Clerk> @ManyToMany @jpa:JoinTable(name=\"store_helpers\")"))));
        // The same of a list from an @abstract class with one entity, or in a value held once: JPA names those too.
        // With a second place the name is the generator's, and the build stops (theClassesAreAsked).
        String above =
                "  Above:\n    meta: entity @abstract\n    fields:\n      tags: List<String> @jpa:ElementCollection";
        String own = "extra: List<String> @jpa:ElementCollection @jpa:CollectionTable(name=\"store_tags\")";
        assertEquals(
                sameRows("Store.extra and Store.tags", "store_tags", "SQLRestriction"),
                said(model("note: string(9)", above, entity("Store", " @extend(Above)", own))));
        assertEquals(
                noRow(
                        "Store.home.helpers and Store.extra",
                        "store_helpers",
                        "helpers_clerk_id, extra_clerk_id",
                        "Give Store.extra" + JOIN_TABLE + OR_ALIKE),
                said(model(
                        REFERENCES,
                        entity(
                                "Store",
                                "",
                                "home: Place @embedded",
                                "extra: List<Clerk> @ManyToMany @jpa:JoinTable(name=\"store_helpers\")"))));
    }

    @Test
    @DisplayName(
            "two entities with one table have a key column each in it: no row can be stored, and the build says so")
    public void ofTwoEntities() throws Exception {
        String note = "note: string(9)";
        String keys = "desk_desk_id, store_store_id";
        String helpers = "helpers: List<Clerk>" + CREW;
        assertEquals(
                noRow("Desk.helpers and Store.helpers", "crew", keys, "Give Store.helpers" + JOIN_TABLE),
                said(model(note, entity("Store", "", helpers), entity("Desk", "", helpers))));
        String words = "words: List<String> @jpa:ElementCollection @jpa:CollectionTable(name=\"marks\")";
        assertEquals(
                noRow(
                        "Desk.words and Store.words",
                        "marks",
                        keys,
                        "Give Store.words" + JOIN_TABLE.replace("JoinTable", "CollectionTable")),
                said(model(note, entity("Store", "", words), entity("Desk", "", words))));
        // One field of the two: another name on it is another name for both.
        String frame = "  Frame:\n    meta: entity @abstract\n    fields:\n      " + helpers;
        assertEquals(
                noRow(
                        "Desk.helpers and Store.helpers",
                        "crew",
                        keys,
                        "Hold the list on Store itself, in a table of its own"),
                said(model(
                        note,
                        frame,
                        entity("Store", " @extend(Frame)", "name: string(9)"),
                        entity("Desk", " @extend(Frame)", "name: string(9)"))));
        // The names JPA gives, with a condition on the one: it built, so it is said. Without one the build stops.
        String named = "homeHelpers: List<Clerk> @ManyToMany" + APART;
        assertEquals(
                noRow(
                        "Store.homeHelpers and StoreHome.helpers",
                        "store_home_helpers",
                        "store_store_id, home_helpers_clerk_id, store_home_store_home_id, helpers_clerk_id",
                        "Give StoreHome.helpers" + JOIN_TABLE),
                said(model(note, entity("Store", "", named), entity("StoreHome", "", REFERENCES))));
    }

    @ParameterizedTest
    @CsvSource({"java, ''", "kotlin, ''", "java, xml", "kotlin, xml"})
    @DisplayName(
            "the columns the DSL gives a join table are those of the DDL, in either language, and make two lists the same rows")
    public void theColumnsOfAJoinTable(String language, String mapping) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String config = mapping.isEmpty() ? "" : "    mapping: xml\n";
        String column = "java".equals(language)
                ? "@jakarta.persistence.JoinColumn(name=\"%s\")"
                : "[jakarta.persistence.JoinColumn(name=\"%s\")]";
        String crew = ": List<Clerk> @ManyToMany @jpa:JoinTable(name=\"crew\", joinColumns="
                + String.format(column, "store_id") + ", inverseJoinColumns=" + String.format(column, "clerk_id") + ")";
        String model = model("note: string(9)", entity("Store", "", "helpers" + crew, "sorted" + crew));
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", config, model)) {
            assertEquals(
                    "[crew: store_id BIGINT, clerk_id BIGINT]",
                    tables(p, "crew").toString());
            assertTrue(p.log.contains("Store.helpers and Store.sorted are the same rows of table crew"), p.log);
            if (!mapping.isEmpty())
                assertTrue(p.named("orm.xml").contains("<join-column name=\"store_id\""), p.named("orm.xml"));
        }
    }

    @Test
    @DisplayName("a list of values beside one of references: the reference is what a row of the values leaves out")
    public void valuesBesideReferences() throws Exception {
        String tags = "tags: List<String> @jpa:ElementCollection @jpa:CollectionTable(name=\"crew\")";
        assertEquals(
                "[Store.helpers and Store.tags both write table crew, and Store.tags leaves out a column of the other that is"
                        + " NOT NULL (helpers_clerk_id), so no row can be stored in it. Give Store.tags"
                        + JOIN_TABLE.replace("JoinTable", "CollectionTable") + "]",
                said(model("note: string(9)", entity("Store", "", "helpers: List<Clerk>" + CREW, tags))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SINGLE_TABLE", "JOINED", "TABLE_PER_CLASS"})
    @DisplayName("a list an entity takes over is one with that of the class above it, and beside its own it is another")
    public void inAClassFurtherDown(String strategy) throws Exception {
        String above = entity(
                "Store",
                " @jpa:Inheritance(strategy = InheritanceType." + strategy + ")",
                "helpers: List<Clerk>" + CREW);
        String below =
                "  Depot:\n    meta: entity @root @editable @dto @expose(20) @extend(Store)\n    fields:\n      ";
        assertEquals("[]", said(model("note: string(9)", above, below + "note: string(9)")));
        String key =
                " @ManyToMany @jpa:JoinTable(name=\"crew\", joinColumns=@jakarta.persistence.JoinColumn(name=\"store_store_id\"))";
        String said = said(model("note: string(9)", above, below + "aides: List<Clerk>" + key));
        Matcher two = Pattern.compile(
                        "(\\w+\\.\\w+) and (\\w+\\.\\w+) both write table crew, and each leaves out a column of the"
                                + " other that is NOT NULL \\(\\w+_clerk_id, \\w+_clerk_id\\)")
                .matcher(said);
        assertTrue(two.find(), said);
        assertTrue(two.group().contains("Depot.aides") && two.group().contains(".helpers"), said);
        // Two beside one another: a row is of the one or of the other.
        String beside = below.replace("Depot", "Desk") + "aides: List<Clerk>" + key.replace("crew", "hands");
        String hands = below + "aides: List<Clerk>" + key.replace("crew", "hands");
        if (strategy.equals("SINGLE_TABLE")) assertEquals("[]", said(model("note: string(9)", above, hands, beside)));
    }

    /** A list in the table ties, from the column one to the column other. */
    private static String tie(String list, String one, String other) {
        return String.format(
                "%s @ManyToMany @jpa:JoinTable(name=\"ties\", joinColumns=@jakarta.persistence.JoinColumn(name=\"%s\"),"
                        + " inverseJoinColumns=@jakarta.persistence.JoinColumn(name=\"%s\"))",
                list, one, other);
    }

    private static final String FRIENDS = tie("friends: List<Store>", "one_id", "other_id");
    private static final String FRIEND_OF = tie("friendOf: List<Store>", "other_id", "one_id");

    @Test
    @DisplayName("one relation seen from its two ends is two lists in one table, a third is not")
    public void theTwoEndsOfARelation() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        try (GeneratedProject p = GeneratedProject.ok(
                "hexagonal", "java", "jpa", "", model("note: string(9)", entity("Store", "", FRIENDS, FRIEND_OF)))) {
            assertEquals(
                    "[ties: one_id BIGINT, other_id BIGINT]", tables(p, "ties").toString());
            assertFalse(p.log.contains("the same rows"), p.log);
        }
        String admirers = tie("admirers: List<Store>", "other_id", "one_id");
        String said = sameRows("Store.friendOf and Store.admirers", "ties", "SQLJoinTableRestriction");
        assertEquals(said, said(model("note: string(9)", entity("Store", "", FRIENDS, FRIEND_OF, admirers))));
        // A condition on the first of three parts it from each, and not the two from one another.
        assertEquals(said, said(model("note: string(9)", entity("Store", "", FRIENDS + APART, FRIEND_OF, admirers))));
        // Another entity's field of the name says nothing of this one.
        String friendOf = "friendOf: List<Clerk> @ManyToMany" + APART;
        assertEquals(
                said,
                said(model(
                        "note: string(9)",
                        entity("Store", "", FRIENDS, FRIEND_OF, admirers),
                        entity("Desk", "", friendOf))));
    }

    @Test
    @DisplayName("the columns the other way round are two ends only where each list is of the other's entity")
    public void theEntitiesAtTheTwoEnds() throws Exception {
        String clerks = tie("clerks: List<Clerk>", "other_id", "one_id");
        assertEquals(
                sameRows("Store.friends and Store.clerks", "ties", "SQLJoinTableRestriction"),
                said(model("note: string(9)", entity("Store", "", FRIENDS, clerks))));
        // Of two entities: each is what the other lists.
        String stores = tie("stores: List<Store>", "one_id", "other_id");
        String both = model("note: string(9)", entity("Store", "", clerks))
                .replace("      name: string(50)", "      name: string(50)\n      " + stores);
        assertEquals("[]", said(both));
    }

    @Test
    @DisplayName("a build of one domain asks its own classes, not those of another")
    public void anotherDomainsClasses() throws Exception {
        String depot = model(REFERENCES, TWICE)
                .replace("Clerk", "Porter")
                .replace("clerkId", "porterId")
                .replace("Place", "Bay")
                .replace("Role", "Rank")
                .replace("Spot", "Point")
                .replace("Store", "Depot")
                .replace("storeId", "depotId");
        String crm = model(REFERENCES, entity("Store", "", "home: Place @embedded(home)"));
        try (GeneratedProject p =
                GeneratedProject.ok("hexagonal", "java", "jpa", "", crm).beside("depot", depot)) {
            GeneratedProject whole = p.again();
            // One table for both, as it was before each place had its own.
            File file = whole.path("Depot.java").toFile();
            String now = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertTrue(now.contains("depot_home_helpers") && now.contains("depot_work_helpers"), now);
            String was =
                    now.replace("depot_home_helpers", "depot_helpers").replace("depot_work_helpers", "depot_helpers");
            Files.write(file.toPath(), was.getBytes(StandardCharsets.UTF_8));
            GeneratedProject one = whole.ran("elasticore.domain=crm");
            assertEquals(0, one.code, one.log);
            GeneratedProject other = whole.ran("elasticore.domain=depot");
            assertEquals(1, other.code, other.log);
            assertTrue(
                    other.failures.toString().contains("[Depot] Depot: work.helpers is in the table depot_helpers"),
                    other.failures.toString());
        }
    }

    @Test
    @DisplayName("embedded once, with a prefix or without, the list keeps the name JPA gives it")
    public void onceItKeepsItsName() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        for (String field : new String[] {"home: Place @embedded(home)", "home: Place @embedded"}) {
            String once = model(REFERENCES, entity("Store", "", field), entity("Desk", "", field));
            try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", once)) {
                TreeSet<String> each = joined("store_helpers");
                each.add("desk_helpers: desk_desk_id BIGINT, helpers_clerk_id BIGINT");
                assertEquals(each, tables(p, "helpers"));
                assertFalse(p.file("Store").contains("JoinTable"), p.file("Store"));
                assertFalse(p.log.contains("one table"), p.log);
            }
        }
    }

    @Test
    @DisplayName("beside one without a prefix, and beside the entity's own list, the other gives way")
    public void besideAnother() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String mixed = entity("Store", "", "home: Place @embedded", "work: Place @embedded(work)");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model(REFERENCES, mixed))) {
            assertEquals(joined("store_helpers", "store_work_helpers"), tables(p, "helpers"));
        }
        String own = entity("Store", "", REFERENCES, "home: Place @embedded");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model(REFERENCES, own))) {
            assertEquals(joined("store_helpers", "store_home_helpers"), tables(p, "helpers"));
        }
        // One the other side maps is no table of this entity's.
        String mapped =
                entity("Store", "", "helpers: List<Clerk> @OneToMany(mappedBy=\"store\")", "home: Place @embedded");
        String model = model(REFERENCES, mapped)
                .replace("      name: string(50)", "      name: string(50)\n      store: Store @ManyToOne");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model)) {
            assertEquals(joined("store_helpers"), tables(p, "helpers"));
        }
    }

    @ParameterizedTest
    @CsvSource({"hexagonal, java, ''", "layered, kotlin, ''", "ddd, java, xml"})
    @DisplayName("in a value in a value, and in the values of an @abstract class, each entity has its own")
    public void furtherAway(String architecture, String language, String mapping) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String config = mapping.isEmpty() ? "" : "    mapping: xml\n";
        String site = "  Site:\n    meta: entity @embeddable\n    fields:\n      home: Place @embedded(home)\n"
                + "      work: Place @embedded(work)";
        String inside = model(REFERENCES, site, entity("Store", "", "site: Site @embedded(site)"));
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", config, inside)) {
            assertEquals(joined("store_site_home_helpers", "store_site_work_helpers"), tables(p, "helpers"));
        }
        String frame = "  Frame:\n    meta: entity @abstract\n    fields:\n      home: Place @embedded(home)\n"
                + "      work: Place @embedded(work)";
        String above = model(
                REFERENCES,
                frame,
                entity("Store", " @extend(Frame)", "name: string(9)"),
                entity("Desk", " @extend(Frame)", "name: string(9)"));
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", config, above)) {
            TreeSet<String> each = joined("store_home_helpers", "store_work_helpers");
            each.add("desk_home_helpers: desk_desk_id BIGINT, helpers_clerk_id BIGINT");
            each.add("desk_work_helpers: desk_desk_id BIGINT, helpers_clerk_id BIGINT");
            assertEquals(each, tables(p, "helpers"));
            String said = mapping.isEmpty() ? p.file("Store") : p.named("orm.xml");
            assertTrue(said.contains(mapping.isEmpty() ? "name = \"home.helpers\"" : "name=\"home.helpers\""), said);
        }
    }

    @Test
    @DisplayName("an entity that extends one with a table shares its lists' names where the rows are in one table")
    public void belowAnotherEntity() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String child =
                "  Kiosk:\n    meta: entity @editable @dto @extend(Store)\n    fields:\n      work: Place @embedded(work)";
        String model = model(REFERENCES, entity("Store", "", "home: Place @embedded(home)"), child);
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertEquals(joined("store_helpers").first(), tables(p, "helpers").last());
            assertEquals("[kiosk_work_helpers, store_helpers]", names(p, "helpers"));
            assertTrue(
                    p.log.contains(
                            "Kiosk: work.helpers is in the table kiosk_work_helpers. JPA would give work.helpers and"
                                    + " home.helpers one table"),
                    p.log);
        }
        String joined = model.replace(
                        "storeId: long @id @sequence", "storeId: long @id @sequence\n      kind: string(5)")
                .replace(
                        "  Store:\n    meta: entity",
                        "  Store:\n    meta: entity @jpa:Inheritance(strategy=InheritanceType.JOINED)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", joined)) {
            assertEquals("[kiosk_helpers, store_helpers]", names(p, "helpers"));
            assertFalse(p.log.contains("one table"), p.log);
        }
    }

    private static String names(GeneratedProject p, String of) throws Exception {
        TreeSet<String> out = new TreeSet<String>();
        for (String table : tables(p, of)) out.add(table.substring(0, table.indexOf(':')));
        return out.toString();
    }

    @ParameterizedTest
    @CsvSource({
        "java, '', roles: List<Role>, 'roles VARCHAR(5)'",
        "kotlin, '', roles: List<Role>, 'roles VARCHAR(5)'",
        "java, xml, roles: List<Role>, 'roles VARCHAR(5)'",
        "java, '', tags: List<String> @jpa:ElementCollection, 'tags VARCHAR(255)'",
        "kotlin, xml, tags: List<String> @jpa:ElementCollection, 'tags VARCHAR(255)'",
        "java, '', spots: List<Spot>, 'lat INTEGER'",
        "kotlin, '', spots: List<Spot>, 'lat INTEGER'"
    })
    @DisplayName("a list of codes, of plain values and of value objects is a table for each place as well")
    public void listsOfValues(String language, String mapping, String list, String column) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String name = list.substring(0, list.indexOf(':'));
        String config = mapping.isEmpty() ? "" : "    mapping: xml\n";
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", config, model(list, TWICE))) {
            TreeSet<String> each = new TreeSet<String>();
            for (String place : new String[] {"home", "work"}) {
                // Under the prefix the entity names the column of a plain value or a code, not a value object's.
                String under = column.startsWith(name) ? place + "_" + column : column;
                each.add("store_" + place + "_" + name + ": store_store_id BIGINT, " + under);
            }
            assertEquals(each, tables(p, name));
            // A table the class of the value names would come before the one of the place.
            assertFalse(p.file("Place").contains("CollectionTable"), p.file("Place"));
        }
        // Held once, a list of codes is in the table of the class, as it was.
        String once = model(list, entity("Store", "", "home: Place @embedded"));
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", config, once)) {
            String expected = name.equals("roles")
                    ? "[place_roles: map_seq BIGINT, code VARCHAR(5)]"
                    : "[store_" + name + ": store_store_id BIGINT, " + column + "]";
            assertEquals(expected, tables(p, name).toString());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "'tags: List<String> @jpa:ElementCollection @jpa:CollectionTable(name=\"place_tags\")'",
        "'crew: List<Clerk> @OneToMany @jpa:JoinColumn(name=\"place_id\")'"
    })
    @DisplayName("a list whose table the DSL names on the value stops the build where two would be one")
    public void whatTheDslNamesOnce(String list) throws Exception {
        String name = list.substring(0, list.indexOf(':'));
        String said = "Store: home." + name + " and work." + name + " would be one table";
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "3", "", model(list, TWICE))) {
            assertTrue(p.failures.toString().contains(said), p.failures + p.log);
            assertEquals(1, p.failures.size(), p.failures.toString());
        }
        String once = model(list, entity("Store", "", "home: Place @embedded(home)"));
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", once)) {
            assertFalse(p.log.contains("would be one table"), p.log);
        }
        // A document has its lists in itself.
        try (GeneratedProject p = GeneratedProject.ok(
                "hexagonal", "java", "mongo", "", model(list.replaceAll(" @(jpa|OneToMany).*", ""), TWICE))) {
            assertFalse(p.log.contains("would be one table"), p.log);
        }
    }

    @Test
    @DisplayName("Hibernate 7 reads one table of a value's lists from orm.xml: two stop the build on Spring Boot 4")
    public void severalListsInOrmXmlOnSpringBoot4() throws Exception {
        String xml = "    mapping: xml\n";
        String two = REFERENCES + "\n      roles: List<Role>";
        String said = "Store: home.helpers and home.roles need a table each, and Hibernate 7";
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "4", xml, model(two, TWICE))) {
            assertTrue(p.failures.toString().contains(said), p.failures + p.log);
        }
        for (String[] fine : new String[][] {{"4", xml, REFERENCES}, {"4", "", two}, {"3", xml, two}}) {
            try (GeneratedProject p =
                    GeneratedProject.of("hexagonal", "java", "jpa", fine[0], fine[1], model(fine[2], TWICE))) {
                assertEquals("[]", p.failures.toString(), p.log);
            }
        }
    }

    @Test
    @DisplayName("a list of values that hold a list is refused where the mapping is written, not when Hibernate starts")
    public void aListInTheEntriesOfAList() throws Exception {
        String stops = entity("Store", "", "stops: List<Place>");
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "3", "", model(REFERENCES, stops))) {
            assertTrue(
                    p.failures
                            .toString()
                            .contains("Store.stops is a list of Place, which holds the list helpers itself"),
                    p.failures.toString());
        }
    }

    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    @DisplayName("a list of codes in a class several entities have in their rows is a table for each of them")
    public void codesOfSeveralEntities(String language) throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String codes = "roles: List<Role>";
        String home = "home: Place @embedded";
        try (GeneratedProject p = GeneratedProject.ok(
                "hexagonal", language, "jpa", "", model(codes, entity("Store", "", home), entity("Desk", "", home)))) {
            TreeSet<String> each = new TreeSet<String>();
            each.add("desk_roles: desk_desk_id BIGINT, code VARCHAR(5)");
            each.add("store_roles: store_store_id BIGINT, code VARCHAR(5)");
            assertEquals(each, tables(p, "roles"));
        }
        // An @abstract class two entities extend, and one alone: named after the class, as it was.
        String frame = "  Frame:\n    meta: entity @abstract\n    fields:\n      grades: List<Role>";
        String store = entity("Store", " @extend(Frame)", "name: string(9)");
        String desk = entity("Desk", " @extend(Frame)", "name: string(9)");
        try (GeneratedProject p =
                GeneratedProject.ok("hexagonal", language, "jpa", "", model(codes, frame, store, desk))) {
            assertEquals(2, tables(p, "grades").size(), p.named("schema-h2.sql"));
        }
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", "", model(codes, frame, store))) {
            assertEquals(
                    "[frame_grades: map_seq BIGINT, code VARCHAR(5)]",
                    tables(p, "grades").toString());
        }
        // Under a prefix the entity says the column of the codes, and the DDL has it.
        try (GeneratedProject p = GeneratedProject.ok(
                "hexagonal", language, "jpa", "", model(codes, entity("Store", "", home + "(home)")))) {
            assertEquals(
                    "[place_roles: map_seq BIGINT, home_roles VARCHAR(5)]",
                    tables(p, "roles").toString());
        }
    }

    @ParameterizedTest
    @CsvSource({"java", "kotlin"})
    @DisplayName("a value takes over a list of references from an @abstract class")
    public void aListTheValueTakesOver(String language) throws Exception {
        String frame = "  Frame:\n    meta: entity @abstract\n    fields:\n      " + REFERENCES;
        String model = model("note: string(9)", frame, entity("Store", "", "home: Place @embedded"))
                .replace(
                        "  Place:\n    meta: entity @embeddable",
                        "  Place:\n    meta: entity @embeddable @extend(Frame)");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", language, "jpa", "", model)) {
            if ("java".equals(language)) {
                assertTrue(p.file("Place").contains("this.setHelpers(helpers);"), p.file("Place"));
                assertTrue(p.file("Frame").contains("@Setter(AccessLevel.PROTECTED)"), p.file("Frame"));
            } else {
                assertTrue(p.file("Frame").contains("open var helpers: MutableList<Clerk>? = null"), p.file("Frame"));
                assertTrue(p.file("Place").contains("override var helpers: MutableList<Clerk>?"), p.file("Place"));
            }
        }
        // In layered Java no constructor names the type: the override of the getter does.
        String layered = model.replace("@embeddable @extend(Frame)", "@embeddable @dto @extend(Frame)")
                .replace(" @root @editable", "");
        try (GeneratedProject p = GeneratedProject.ok("layered", language, "jpa", "", layered)) {
            if ("java".equals(language)) {
                assertTrue(p.file("Place").contains("public List<Clerk> getHelpers()"), p.file("Place"));
                assertTrue(p.file("Place").contains("import java.util.List;"), p.file("Place"));
            }
        }
        // No value extends it: the list is written by no class below.
        try (GeneratedProject p = GeneratedProject.ok(
                "hexagonal",
                "java",
                "jpa",
                "",
                model("note: string(9)", frame, entity("Store", " @extend(Frame)", "home: Place @embedded")))) {
            assertTrue(p.file("Frame").contains("@Setter(AccessLevel.NONE)"), p.file("Frame"));
        }
    }
}
