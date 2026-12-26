package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The DDL of the four databases is the same whichever of two fields that share a column is written first. */
class ColumnOfTwoFieldsTest {

    /** Two lines, and where the first stands: in the entity, in an entity it extends, in a value object. */
    private static final class Pair {
        final String name;
        final String first;
        final String second;
        final String place;

        Pair(String name, String first, String second, String place) {
            this.name = name;
            this.first = first;
            this.second = second;
            this.place = place;
        }
    }

    private static final String REF = " @ManyToOne @joinBy(refNo)";

    /** A relation that reads the column of a field. */
    private static final List<Pair> READ = Arrays.asList(
            new Pair("both required", "ref: Card!" + REF, "refNo: long!", ""),
            new Pair("relation required", "ref: Card!" + REF, "refNo: long", ""),
            new Pair("key required", "ref: Card" + REF, "refNo: long!", ""),
            new Pair("neither", "ref: Card" + REF, "refNo: long", ""),
            new Pair("text", "ref: Deck!" + REF, "refNo: string(8)!", ""),
            new Pair("wider", "ref: Deck" + REF, "refNo: string(30)", ""),
            new Pair("narrower", "ref: Deck" + REF, "refNo: string(5)", ""),
            new Pair("unique", "ref: Card" + REF, "refNo: long @unique", ""),
            new Pair("index", "ref: Card" + REF, "refNo: long @index", ""),
            new Pair("default", "ref: Card" + REF, "refNo: long! @default(0)", ""),
            new Pair("named", "ref: Card!" + REF, "refNo: long! @column(other_no)", ""),
            new Pair("one to one", "ref: Card! @OneToOne @joinBy(refNo)", "refNo: long!", ""),
            new Pair("lazy", "ref: Card!" + REF + " @fetch(LAZY)", "refNo: long!", ""),
            new Pair("labels", "ref: Card" + REF + " -- the card", "refNo: long -- its number", ""),
            new Pair("relation inherited", "ref: Card!" + REF, "refNo: long", "above"),
            new Pair("key inherited", "refNo: long", "ref: Card!" + REF, "above"));

    /** Two fields that both write the column: such an entity never started over JPA. */
    private static final List<Pair> WRITTEN_TWICE = Arrays.asList(
            new Pair(
                    "relation and key",
                    "ref: Card! @ManyToOne @column(c_id)",
                    "cNo: long! @column(c_id) @readonly",
                    ""),
            new Pair("key required", "ref: Card @ManyToOne @column(c_id)", "cNo: long! @column(c_id) @readonly", ""),
            new Pair("texts", "one: string(10) @column(c_t)", "two: string(40)! @column(c_t) @readonly", ""),
            new Pair("decimals", "one: decimal(5,2) @column(c_t)", "two: decimal(9,4)! @column(c_t) @readonly", ""),
            new Pair("in a value", "zip: string(5) @column(z)", "zipToo: string(9)! @column(z) @readonly", "value"),
            new Pair("relation in a value", "ref: Card! @ManyToOne @column(z)", "zNo: long! @column(z)", "value"),
            new Pair("two relations", "ref: Card @ManyToOne", "ref: Card @ManyToOne", "value"));

    private static String model(List<Pair> pairs, boolean turned, String cardLine) {
        StringBuilder b = new StringBuilder("entity:\n  Card:\n    meta: entity @root @editable @expose(20)" + cardLine
                + "\n    fields:\n      cardId: long @id @sequence\n      name: string(20)\n"
                + "  Deck:\n    meta: entity @root @editable @expose(20)\n    fields:\n      code: string(8) @id\n");
        for (int i = 0; i < pairs.size(); i++) {
            Pair p = pairs.get(i);
            String first = p.first;
            String extend = "";
            if (p.place.equals("above")) {
                b.append("  Above" + i + ":\n    meta: entity @abstract\n    fields:\n      ")
                        .append(first)
                        .append('\n');
                extend = " @extend(Above" + i + ")";
                first = "name: string(20)";
            } else if (p.place.equals("value")) {
                b.append("  Place" + i + ":\n    meta: entity @embeddable @dto\n    fields:\n      ")
                        .append(first)
                        .append('\n');
                first = "place: Place" + i + " @Embedded";
            }
            b.append("  Item" + i + ":\n    meta: entity @root @editable @expose(20)" + extend
                    + "\n    fields:\n      itemId: long @id @sequence\n      " + (turned ? p.second : first)
                    + "\n      "
                    + (turned ? first : p.second) + "\n");
        }
        return b.toString();
    }

    private static BuiltProject project(String arch, String mode, String config, String model) throws Exception {
        return new BuiltProject(arch, "java", mode)
                .set("elasticore.ddl.databases", "h2,postgresql,oracle,mssql")
                .set("elasticore.ddl.comments", "true")
                .domain("shop", config, model);
    }

    /** The lines of each schema file, by the table they are of: the order of the columns is the DSL's. */
    private static Map<String, TreeSet<String>> tables(BuiltProject project) throws Exception {
        Map<String, TreeSet<String>> out = new TreeMap<String, TreeSet<String>>();
        for (Map.Entry<String, String> f :
                project.texts("src/main/resources/db").entrySet()) {
            String table = "";
            for (String line : f.getValue().split("\n")) {
                String text = line.trim().replaceAll(",$", "");
                if (text.startsWith("--") || text.isEmpty()) continue;
                if (text.toUpperCase(java.util.Locale.ROOT).startsWith("CREATE TABLE")) table = text;
                else if (text.endsWith(";")) table = "";
                out.computeIfAbsent(f.getKey() + " " + table, k -> new TreeSet<String>())
                        .add(text);
            }
        }
        assertTrue(out.size() > 40, out.keySet().toString());
        return out;
    }

    @ParameterizedTest
    @CsvSource({
        "layered,jpa,false,''",
        "ddd,jpa,false,''",
        "hexagonal,jpa,false,''",
        "layered,jpa,true,''",
        "hexagonal,jpa,true,'mapping: xml'",
        "layered,mybatis,false,''",
        "hexagonal,mybatis,false,''"
    })
    @DisplayName("a field and a relation read through it")
    void read(String arch, String mode, boolean filtered, String config) throws Exception {
        String line = filtered ? " @jpa:SQLRestriction(\"name <> 'x'\")" : "";
        List<Pair> pairs = new ArrayList<Pair>(READ);
        // MyBatis stops on a relation of an abstract entity.
        if (mode.equals("mybatis")) pairs.removeIf(p -> p.name.equals("relation inherited"));
        String env = config.isEmpty() ? "" : "    " + config + "\n";
        try (BuiltProject one = project(arch, mode, env, model(pairs, false, line));
                BuiltProject two = project(arch, mode, env, model(pairs, true, line))) {
            one.build();
            two.build();
            Map<String, TreeSet<String>> listed = tables(one);
            Map<String, TreeSet<String>> turned = tables(two);
            StringBuilder differ = new StringBuilder();
            for (String table : listed.keySet()) {
                if (listed.get(table).equals(turned.get(table))) continue;
                TreeSet<String> only = new TreeSet<String>(listed.get(table));
                TreeSet<String> other = new TreeSet<String>();
                if (turned.containsKey(table)) other.addAll(turned.get(table));
                only.removeAll(other);
                other.removeAll(listed.get(table));
                differ.append("\n" + table + "\n  as listed " + only + "\n  turned " + other);
            }
            assertEquals("", differ.toString());
        }
    }

    @Test
    @DisplayName("two fields that write one column are refused over JPA, whichever is first")
    void writtenTwice() throws Exception {
        for (Pair p : WRITTEN_TWICE) {
            for (boolean turned : new boolean[] {false, true}) {
                try (BuiltProject project = project("layered", "jpa", "", model(Arrays.asList(p), turned, ""))) {
                    assertNotEquals(0, project.run(CheckedRun::run), p.name);
                    assertTrue(project.said().contains("does not start on two fields that write one column"), p.name);
                }
            }
        }
    }
}
