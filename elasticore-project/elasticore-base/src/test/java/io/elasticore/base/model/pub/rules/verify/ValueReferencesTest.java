package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The rows the references in a value object name are looked up before the entity is saved, as those of its own are. */
public class ValueReferencesTest {

    private static final String KEYED = String.join(
            "\n",
            "  Zone:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      zoneId: long @id @sequence",
            "  Cell:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      area: string(4) @id",
            "      no: long @id",
            "  Drawer:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      zone: Zone @id @ManyToOne",
            "      no: long @id");

    private static final String MODEL = String.join(
            "\n",
            "entity:",
            "  Clerk:",
            "    meta: entity @root @editable @dto @expose(20)",
            "    fields:",
            "      clerkId: long @id @sequence",
            "      name: string(20)",
            "KEYED",
            "  Covered:",
            "    meta: entity @abstract",
            "    fields:",
            "      deputy: Clerk @ManyToOne",
            "  Stop:",
            "    meta: entity @embeddable",
            "    fields:",
            "      clerk: Clerk @ManyToOne",
            "      note: string(20)",
            "  Place:",
            "    meta: entity @embeddable @extend(Covered)",
            "    fields:",
            "      city: string(20)",
            "PARTS",
            "      stop: Stop @embedded(st)",
            "  Frame:",
            "    meta: entity @abstract",
            "    fields:",
            "      first: Stop @embedded(fs)",
            "  Store:",
            "    meta: entity @root @editable @dto @expose(20) @extend(Frame)",
            "    fields:",
            "      storeId: long @id @sequence",
            "      home: Place @embedded(hm)",
            "      owner: Clerk @ManyToOne",
            "      stops: List<Stop>",
            "      lines: List<Line> @OneToMany(mappedBy=store) @cascade",
            "  Line:",
            "    meta: entity",
            "    fields:",
            "      lineId: long @id @sequence",
            "      store: Store @ManyToOne",
            "      spot: Stop @embedded(sp)",
            "  Plain:",
            "    meta: entity @root @editable @dto @expose(20)",
            "    fields:",
            "      plainId: long @id @sequence",
            "      name: string(20)",
            "");

    private static String model(String keyed, String... parts) {
        StringBuilder lines = new StringBuilder();
        for (String part : parts)
            lines.append(lines.length() == 0 ? "" : "\n").append("      ").append(part);
        return MODEL.replace("KEYED\n", keyed.isEmpty() ? "" : keyed + "\n").replace("PARTS\n", lines + "\n");
    }

    /** The codes the class refuses a row by, without the word they all begin with. */
    private static Set<String> asked(String file) {
        Set<String> codes = new TreeSet<String>();
        Matcher m = Pattern.compile("ReferencedRows\\.require\\(lookup, \"reference\\.([\\w.]+)\"")
                .matcher(file);
        while (m.find()) codes.add(m.group(1));
        return codes;
    }

    private static String flat(String file) {
        return file.replaceAll("\\s+", " ");
    }

    @Test
    @DisplayName("at every depth, in a list, from a class above and in a member; by one key and by several")
    public void inJava() throws Exception {
        String model =
                model(KEYED, "cell: Cell @ManyToOne", "drawer: Drawer @ManyToOne", "helpers: List<Clerk> @ManyToMany");
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", model)) {
            String store = flat(p.file("Store"));
            assertEquals(
                    "[Store.first.clerk, Store.home.cell, Store.home.deputy, Store.home.drawer, Store.home.helpers,"
                            + " Store.home.stop.clerk, Store.stops.clerk]",
                    asked(store).toString());
            String type = "io.acme.crm.domain.model.";
            for (String line : new String[] {
                "if (this.getFirst() != null) io.elasticore.springboot3.domain.ReferencedRows.require(lookup,"
                        + " \"reference.Store.first.clerk\", " + type + "Clerk.class, this.getFirst().getClerk(),"
                        + " row -> row.getClerkId(), \"clerkId\");",
                "if (this.home != null) io.elasticore.springboot3.domain.ReferencedRows.require(lookup,"
                        + " \"reference.Store.home.cell\", " + type + "Cell.class, this.home.getCell(), row -> new "
                        + type
                        + "CellIdentity(row.getArea(), row.getNo()), \"area\", \"no\");",
                "row -> new " + type + "DrawerIdentity(row.getZoneId(), row.getNo()), \"zoneId\", \"no\");",
                "if (this.home != null && this.home.getStop() != null) io.elasticore",
                "this.home.getStop().getClerk(), row -> row.getClerkId(), \"clerkId\");",
                "if (this.stops != null) for (" + type + "Stop one : this.stops) if (one != null) io.elasticore",
                "for (Line member : this.lines) member.requireReferences(lookup);"
            }) assertTrue(store.contains(line), line + "\n" + store);
            assertFalse(p.file("Frame").contains("requireReferences"), p.file("Frame"));
            assertEquals("[Line.spot.clerk]", asked(p.file("Line")).toString());
            assertFalse(p.file("Plain").contains("requireReferences"), p.file("Plain"));
            assertFalse(p.file("Place").contains("requireReferences"), p.file("Place"));
            String service = p.file("StoreCoreService");
            assertTrue(service.contains("entity.requireReferences(entityManager::find);"), service);
            String messages = p.named("crm-messages.properties");
            assertTrue(messages.contains("reference.Store.home.cell=Cell {0} does not exist"), messages);
        }
    }

    @Test
    @DisplayName("in Kotlin the same")
    public void inKotlin() throws Exception {
        String model = model(KEYED, "cell: Cell @ManyToOne", "drawer: Drawer @ManyToOne");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", "jpa", "", model)) {
            String store = flat(p.file("Store"));
            assertEquals(
                    "[Store.first.clerk, Store.home.cell, Store.home.deputy, Store.home.drawer, Store.home.stop.clerk,"
                            + " Store.stops.clerk]",
                    asked(store).toString());
            String type = "io.acme.crm.domain.model.";
            for (String line : new String[] {
                type + "Cell::class.java, this.home?.cell, { row -> " + type
                        + "CellIdentity(row.area, row.no) }, \"area\", \"no\")",
                "{ row -> " + type + "DrawerIdentity(row.zoneId, row.no) }, \"zoneId\", \"no\")",
                "this.home?.stop?.clerk, { row -> row.clerkId }, \"clerkId\")",
                "this.stops?.filterNotNull()?.forEach { one -> io.elasticore"
            }) assertTrue(store.contains(line), line + "\n" + store);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "clerkNo: long, guide: Clerk @ManyToOne @joinBy(clerkNo)",
                "guide: Clerk @OneToOne @cascade",
                "guide: Clerk @jpa:ManyToOne(cascade = jakarta.persistence.CascadeType.PERSIST)",
                "guide: Clerk @ManyToOne @transient"
            })
    @DisplayName("not one that is written with the entity, joined on another field, or not stored")
    public void whatIsWrittenElsewhere(String parts) throws Exception {
        try (GeneratedProject p =
                GeneratedProject.of("ddd", "java", "jpa", "3", "", model("", parts.split(", (?=\\w+:)")))) {
            assertEquals(0, p.code, p.log);
            assertEquals(
                    "[Store.first.clerk, Store.home.deputy, Store.home.stop.clerk, Store.stops.clerk]",
                    asked(p.file("Store")).toString());
        }
    }

    private static final String UNREAD =
            ": @cascade counts on @OneToOne only; on @ManyToOne nothing is cascaded: send the"
                    + " key of a stored row, or model it @OneToOne.";

    @ParameterizedTest
    @ValueSource(strings = {"@ManyToOne @cascade", "@ManyToOne(cascade = CascadeType.PERSIST)"})
    @DisplayName("@cascade on a @ManyToOne is said to count for nothing, and the row is asked for")
    public void aCascadeNothingReads(String relation) throws Exception {
        // Its key alone is a field of the entity where the property says it, and is looked up by that one.
        boolean anObject = relation.endsWith("@cascade");
        String model = model("", "guide: Clerk " + relation)
                .replace("      owner: Clerk @ManyToOne", "      owner: Clerk " + relation);
        for (String architecture : new String[] {"ddd", "hexagonal"}) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", model)) {
                assertEquals(
                        "[Store.first.clerk, Store.home.deputy, Store.home.guide, Store.home.stop.clerk, "
                                + (anObject ? "Store.owner, " : "") + "Store.stops.clerk]",
                        asked(p.file("Store")).toString());
                assertTrue(p.log.contains("[crm] Place.guide" + UNREAD), p.log);
                assertTrue(p.log.contains("[crm] Store.owner" + UNREAD), p.log);
            }
        }
    }

    @Test
    @DisplayName("MyBatis: a row without a repository is not looked up, and its key is asked for")
    public void aCascadeOverMyBatis() throws Exception {
        String model = String.join(
                "\n",
                "entity:",
                "  Clerk:",
                "    meta: entity @root @dto",
                "    fields:",
                "      clerkId: long @id @sequence",
                "  Store:",
                "    meta: entity @root @editable @dto @expose(20)",
                "    fields:",
                "      storeId: long @id @sequence",
                "      owner: Clerk @ManyToOne @cascade",
                "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "mybatis", "", model)) {
            String store = flat(p.file("Store"));
            assertTrue(
                    store.contains(
                            "ReferencedRows.requireKey(\"owner\", io.acme.crm.domain.model.Clerk.class, this.owner,"),
                    store);
            assertEquals("[]", asked(store).toString());
        }
    }

    @Test
    @DisplayName("a member of the aggregate goes with its row, and a @OneToOne with its own: nothing is said")
    public void aCascadeThatCounts() throws Exception {
        String model = model("", "guide: Clerk @OneToOne @cascade")
                .replace(
                        "      owner: Clerk @ManyToOne",
                        "      owner: Clerk @OneToOne @cascade\n      first: Line @ManyToOne @cascade");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", model)) {
            assertFalse(p.log.contains("@cascade counts on"), p.log);
        }
    }

    @Test
    @DisplayName("layered: a reference sent as an object needs its key, asked for before each save")
    public void layeredAsksForTheKey() throws Exception {
        String model = model("", "guide: Clerk @ManyToOne @cascade")
                .replace("      owner: Clerk @ManyToOne", "      owner: Clerk @ManyToOne @dtype(ClerkDTO)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            String service = flat(p.file("StoreCoreService"));
            String type = "io.acme.crm.domain.model.";
            for (String line : new String[] {
                "ReferencedRows.requireKey(\"owner\", " + type
                        + "Clerk.class, entity.getOwner(), row -> row.getClerkId()," + " \"clerkId\");",
                "ReferencedRows.requireKey(\"home.guide\", " + type + "Clerk.class, entity.getHome().getGuide(),"
            }) assertTrue(service.split(Pattern.quote(line), -1).length > 2, line + "\n" + service);
            assertFalse(service.contains("ReferencedRows.require("), service);
        }
    }

    @Test
    @DisplayName("MongoDB finds a root of the domain; the layered code has its own way")
    public void perStore() throws Exception {
        String model = model("", "line: Line @ManyToOne");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "mongo", "", model)) {
            assertEquals(
                    "[Store.first.clerk, Store.home.deputy, Store.home.stop.clerk, Store.stops.clerk]",
                    asked(p.file("Store")).toString());
            assertTrue(p.file("StoreCoreService").contains("requireReferences(lookup::find)"), p.log);
        }
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model("", "tag: string(9)"))) {
            assertFalse(p.file("Store").contains("requireReferences"), p.file("Store"));
        }
    }
}
