package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.schema.DdlConfig;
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

    @Test
    @DisplayName(
            "two lists the written classes have in one table stop the build, whatever the rules expect of the model")
    public void theClassesAreAsked() throws Exception {
        System.setProperty(DdlConfig.DATABASES, "h2");
        String crew = " @ManyToMany @jpa:JoinTable(name=\"crew\")";
        String model = model(
                "helpers: List<Clerk>" + crew + "\n      guards: List<Clerk>" + crew,
                entity("Store", "", "home: Place @embedded(home)"));
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "3", "", model)) {
            assertEquals(1, p.code, p.log);
            assertTrue(
                    p.failures.toString().contains("is in the table crew, and so is home.")
                            && p.failures
                                    .toString()
                                    .contains("Hold the list on Store itself, or give each place a value"),
                    p.failures.toString());
        }
        // A condition tells the rows of the two apart: that is the model's to say.
        String apart =
                model.replace("guards: List<Clerk>", "guards: List<Clerk> @jpa:SQLJoinTableRestriction(\"guard = 1\")");
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "3", "", apart)) {
            assertEquals(0, p.code, p.log);
        }
        // A table the DSL names for two entities is theirs to share: the owner's key tells their rows apart.
        String shared = "  Frame:\n    meta: entity @abstract\n    fields:\n      helpers: List<Clerk>" + crew;
        String two = model(
                "note: string(9)",
                shared,
                entity("Store", " @extend(Frame)", "name: string(9)"),
                entity("Desk", " @extend(Frame)", "name: string(9)"));
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "3", "", two)) {
            assertEquals(0, p.code, p.log);
        }
        // One relation seen from its two ends: the columns of the one are those of the other, the other way round.
        String ends =
                " @ManyToMany @jpa:JoinTable(name=\"friendship\", joinColumns=@jakarta.persistence.JoinColumn(name=\"%s\"),"
                        + " inverseJoinColumns=@jakarta.persistence.JoinColumn(name=\"%s\"))";
        String friends = model(
                "note: string(9)",
                entity(
                        "Store",
                        "",
                        "friends: List<Store>" + String.format(ends, "one_id", "other_id"),
                        "friendOf: List<Store>" + String.format(ends, "other_id", "one_id")));
        try (GeneratedProject p = GeneratedProject.of("hexagonal", "java", "jpa", "3", "", friends)) {
            assertEquals(0, p.code, p.log);
            assertEquals(
                    "[friendship: one_id BIGINT, other_id BIGINT]",
                    tables(p, "ship").toString());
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
