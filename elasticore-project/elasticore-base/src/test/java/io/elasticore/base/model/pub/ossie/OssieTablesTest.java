package io.elasticore.base.model.pub.ossie;

import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.exportOf;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.exportOfTwoX;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.exportOver;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.extension;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.list;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.named;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.names;
import static io.elasticore.base.model.pub.ossie.OssieMetricScopeTest.parse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * What a dataset stands on, as the database has it: names a reader of YAML 1.1 takes for text, the table that holds
 * the rows of a @rollup entity and which of them are its own, and the whole of a key that holds a reference.
 */
public class OssieTablesTest {

    private static String model(String... lines) {
        return "entity:\n" + String.join("\n", lines) + "\n";
    }

    // ---- names ---------------------------------------------------------------------

    @Test
    @DisplayName(
            "a name YAML 1.1 reads as a boolean or nothing is quoted wherever it stands: field, key, source, dataset")
    public void namesAreText() throws Exception {
        String yaml = exportOf(
                "layered",
                "shop",
                model(
                        "  Bill:",
                        "    meta: entity @expose(20) @Index(name=\"ux\", columnList=\"no\", unique=true)",
                        "    fields:",
                        "      billId: long @id @sequence",
                        "      no: string(10)",
                        "      on: date",
                        "      y: int",
                        "      nothing: string(5) @column(null)",
                        "      yesOrNo: string(5) @column(true)",
                        "      size: string(5) @column(2024)",
                        "  On:",
                        "    meta: entity @table(off)",
                        "    fields:",
                        "      onId: long @id @sequence",
                        "      bill: Bill @ManyToOne",
                        "metrics:",
                        "  \"yes\": count(On)",
                        "  bills: count(Bill)",
                        "  share: \"yes / bills\""))[0];
        // As Ossie's own validator reads it (PyYAML), not as Jackson, which takes no and on for text.
        Map<String, Object> doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        List<Map<String, Object>> datasets = list(doc, "datasets");
        assertEquals(Arrays.asList("Bill", "On"), names(datasets));
        Map<String, Object> bill = named(datasets, "Bill");
        assertEquals(Arrays.asList("bill_id", "no", "on", "y", "null", "true", "2024"), names(list(bill, "fields")));
        assertEquals("[[no]]", String.valueOf(bill.get("unique_keys")));
        assertEquals("off", named(datasets, "On").get("source"));
        Map<String, Object> join = named(list(doc, "relationships"), "On_bill");
        assertEquals("On", join.get("from"));
        assertEquals(Arrays.asList("yes"), names(list(named(datasets, "On"), "metrics")));
        assertTrue(yaml.contains("- name: \"y\"\n"), "y is a boolean to YAML 1.1 too: " + yaml);

        // In SQL on and null are no names, and 2024 is a number: the column is quoted.
        assertEquals("no", sql(bill, "no"));
        assertEquals("\"on\"", sql(bill, "on"));
        assertEquals("\"null\"", sql(bill, "null"));
        assertEquals("\"2024\"", sql(bill, "2024"));
        assertEquals(
                "CAST(AGG(\"On\".yes) AS DECIMAL(38, 10)) / NULLIF(AGG(Bill.bills), 0)",
                sql(named(list(doc, "metrics"), "share")));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "total | total",
                "select_flag | select_flag",
                "Select | \"Select\"",
                "a:b | \"a:b\"",
                "a-b | \"a-b\"",
                "`order` | \"order\"",
                "\"state\" | \"state\"",
            })
    public void aColumnInAnExpression(String column, String sql) {
        assertEquals(sql, OssieSql.column(column));
    }

    private static String sql(Map<String, Object> dataset, String field) {
        return sql(named(list(dataset, "fields"), field));
    }

    private static String sql(Map<String, Object> entry) {
        return String.valueOf(((Map<?, ?>) entry.get("expression")).get("sql"));
    }

    // ---- the table of a hierarchy ----------------------------------------------------

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"layered", "hexagonal"})
    @DisplayName("a @rollup entity is a dataset over its parent's table, its rows told by the discriminator")
    public void aRollupIsInItsParentsTable(String architecture) throws Exception {
        String[] out = exportOf(
                architecture,
                "shop",
                model(
                        "  Frame:",
                        "    meta: entity @abstract",
                        "    fields:",
                        "      made: date",
                        "  Base:",
                        "    meta: entity @extend(Frame) @table(goods)",
                        "    fields:",
                        "      baseId: long @id @sequence",
                        "      weight: double",
                        "  Heavy:",
                        "    meta: entity @extend(Base) @rollup(type=H) -- Heavy goods",
                        "    fields:",
                        "      crane: string(20) @unique",
                        "  Huge:",
                        "    meta: entity @extend(Heavy) @rollup",
                        "    fields:",
                        "      gone: int",
                        "  Loose:",
                        "    meta: entity @rollup(entity=Base, value=\"it's\")",
                        "    fields:",
                        "      rope: string(20)",
                        "metrics:",
                        "  heavies: count(Heavy)"));
        List<Map<String, Object>> datasets = list(parse(out[0]), "datasets");
        Map<String, Object> base = named(datasets, "Base");
        assertEquals("goods", base.get("source"));
        assertFalse(extension(base).containsKey("row_filter"), "its table's rows are all its own: " + out[0]);

        Map<String, Object> heavy = named(datasets, "Heavy");
        assertEquals("goods", heavy.get("source"));
        assertEquals(Arrays.asList("base_id"), heavy.get("primary_key"));
        assertEquals("Heavy goods (rows only where: dtype IN ('H', 'Huge'))", heavy.get("description"));
        assertEquals("dtype IN ('H', 'Huge')", extension(heavy).get("row_filter"));
        assertTrue(
                names(list(heavy, "fields")).containsAll(Arrays.asList("crane", "base_id", "weight", "made")), out[0]);
        assertEquals(true, extension(named(list(heavy, "metrics"), "heavies")).get("dataset_row_filter"));

        Map<String, Object> huge = named(datasets, "Huge");
        assertEquals("goods", huge.get("source"));
        assertEquals("dtype = 'Huge'", extension(huge).get("row_filter"));
        assertEquals("goods", named(datasets, "Loose").get("source"));
        assertEquals("dtype = 'it''s'", extension(named(datasets, "Loose")).get("row_filter"));
    }

    @Test
    @DisplayName("the discriminator is the column the model names, and a number where it is one")
    public void theDiscriminatorIsTheOneTheModelNames() throws Exception {
        String[] out = exportOf(
                "layered",
                "shop",
                model(
                        "  Shape:",
                        "    meta: entity",
                        "    fields:",
                        "      shapeId: long @id @sequence",
                        "      shapeKind: string(10) @discriminator",
                        "  Circle:",
                        "    meta: entity @extend(Shape) @rollup(value=CIR)",
                        "    fields:",
                        "      radius: int",
                        "  Kind:",
                        "    meta: entity @abstract",
                        "    fields:",
                        "      carKind: string(10) @discriminator",
                        "  Car:",
                        "    meta: entity @extend(Kind)",
                        "    fields:",
                        "      carId: long @id @sequence",
                        "  Van:",
                        "    meta: entity @extend(Car) @rollup(value=VAN)",
                        "    fields:",
                        "      load: int",
                        "  Pay:",
                        "    meta: entity @jpa:DiscriminatorColumn(name = \"payType\", discriminatorType ="
                                + " DiscriminatorType.INTEGER)",
                        "    fields:",
                        "      payId: long @id @sequence",
                        "  Card:",
                        "    meta: entity @extend(Pay) @jpa:DiscriminatorValue(\"2\")",
                        "    fields:",
                        "      cardNo: string(20)",
                        "  Cash:",
                        "    meta: entity @extend(Pay) @rollup",
                        "    fields:",
                        "      till: string(20)"));
        List<Map<String, Object>> datasets = list(parse(out[0]), "datasets");
        assertEquals("shape_kind = 'CIR'", extension(named(datasets, "Circle")).get("row_filter"));
        assertEquals("car_kind = 'VAN'", extension(named(datasets, "Van")).get("row_filter"));
        assertEquals("pay_type = 2", extension(named(datasets, "Card")).get("row_filter"));
        // A number is wanted and the model gives none: said, not guessed.
        assertEquals("pay", named(datasets, "Cash").get("source"));
        assertNull(extension(named(datasets, "Cash")).get("row_filter"));
        assertTrue(
                out[1].contains("[ossie] Cash: its rows are in the table of Pay, and which of them they are cannot be"
                        + " said"),
                out[1]);
    }

    @Test
    @DisplayName("a @rollup that names itself is an entity of its own table, and the export ends")
    public void aRollupOfItselfEnds() throws Exception {
        String[] out = exportOf(
                "layered",
                "shop",
                model("  Loose:", "    meta: entity @rollup(entity=Loose)", "    fields:", "      rope: string(20)"));
        assertEquals("loose", named(list(parse(out[0]), "datasets"), "Loose").get("source"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"JOINED", "TABLE_PER_CLASS"})
    @DisplayName("a hierarchy that is not one table keeps a table for each entity, @rollup or not")
    public void otherStrategiesKeepTheirTables(String strategy) throws Exception {
        String[] out = exportOf(
                "layered",
                "shop",
                model(
                        "  Base:",
                        "    meta: entity @jpa:Inheritance(strategy = InheritanceType." + strategy + ")",
                        "    fields:",
                        "      baseId: string(20) @id",
                        "  Heavy:",
                        "    meta: entity @extend(Base) @rollup",
                        "    fields:",
                        "      crane: string(20)"));
        Map<String, Object> heavy = named(list(parse(out[0]), "datasets"), "Heavy");
        assertEquals("heavy", heavy.get("source"));
        assertFalse(extension(heavy).containsKey("row_filter"), out[0]);
    }

    // ---- a row filter in a hierarchy ----------------------------------------------------

    /** A hierarchy kept that way: a root with a filter, an entity that extends it, and one with a filter of its own. */
    private static String filtered(String strategy) {
        return model(
                "  Doc:",
                "    meta: entity @jpa:Inheritance(strategy = InheritanceType." + strategy + ")"
                        + " @jpa:SQLRestriction(\"gone = 0\")",
                "    fields:",
                "      docId: long @id @sequence",
                "      size: int",
                "      gone: int",
                "  Letter:",
                "    meta: entity @extend(Doc) @rollup",
                "    fields:",
                "      stamps: int",
                "  Memo:",
                "    meta: entity @extend(Letter) @rollup @jpa:Where(clause = \"pages > 1\")",
                "    fields:",
                "      pages: int",
                "metrics:",
                "  letterStamps: sum(Letter.stamps)",
                "  memoSize: sum(Memo.size)",
                "  memoStamps: sum(Memo.pages) where stamps > 1");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
            delimiter = '|',
            value = {
                "SINGLE_TABLE | dtype IN ('Letter', 'Memo') AND (gone = 0) | dtype = 'Memo' AND (gone = 0)",
                "TABLE_PER_CLASS | gone = 0 | gone = 0",
                "JOINED | doc_id IN (SELECT doc_id FROM doc WHERE gone = 0) | doc_id IN (SELECT doc_id FROM doc WHERE"
                        + " gone = 0)",
            })
    @DisplayName("the filter of the entity a hierarchy starts with is that of each entity in it, and no other's is")
    public void aHierarchyHasTheFilterOfItsRoot(String strategy, String letter, String memo) throws Exception {
        String[] out = exportOf("layered", "shop", filtered(strategy));
        rootsFilter(out, strategy, letter, memo);
        assertTrue(
                out[1].contains("[Shop] Memo @jpa:Where(clause = \"pages > 1\"): the row filter is not written, as"),
                out[1]);
        assertFalse(out[1].contains("[ossie] Memo: @Where"), "said once: " + out[1]);

        String[] twoX = exportOfTwoX("jpa", "shop", filtered(strategy));
        rootsFilter(twoX, strategy, letter, memo);
        assertTrue(
                twoX[1].contains(
                        "[ossie] Memo: @Where(clause = \"pages > 1\") is not exported - Hibernate takes the row"
                                + " filter of a hierarchy from the entity it starts with, Doc, and reads none on Memo."),
                twoX[1]);
    }

    private static void rootsFilter(String[] out, String strategy, String letter, String memo) throws Exception {
        List<Map<String, Object>> datasets = list(parse(out[0]), "datasets");
        assertEquals("gone = 0", extension(named(datasets, "Doc")).get("row_filter"));
        assertEquals(letter, extension(named(datasets, "Letter")).get("row_filter"));
        assertEquals(memo, extension(named(datasets, "Memo")).get("row_filter"));
        assertEquals(
                true,
                extension(named(list(named(datasets, "Letter"), "metrics"), "letterStamps"))
                        .get("dataset_row_filter"));
        assertFalse(out[1].contains("is written as an entity"), "Doc and Letter are entities: " + out[1]);
        assertEquals("(rows only where: " + memo + ")", named(datasets, "Memo").get("description"));
        assertEquals(
                "(rows only where: gone = 0)"
                        + (strategy.equals("TABLE_PER_CLASS")
                                ? " (without the rows of Letter, Memo, each in a table of its own)"
                                : ""),
                named(datasets, "Doc").get("description"));
    }

    @Test
    @DisplayName("a metric on a column of a JOINED parent's table is left out, and the entity that has it is named")
    public void aMetricReadsTheTableOfItsDataset() throws Exception {
        String[] out = exportOf("layered", "shop", filtered("JOINED"));
        List<Map<String, Object>> datasets = list(parse(out[0]), "datasets");
        assertEquals(Arrays.asList("stamps", "doc_id"), names(list(named(datasets, "Letter"), "fields")));
        assertTrue(list(named(datasets, "Memo"), "metrics").isEmpty(), out[0]);
        String why = "'s (JOINED), and a metric reads the one table of its dataset - write ";
        assertTrue(
                out[1].contains("[ossie] [shop] metric memoSize: Memo.size is a column of Doc's table and not of Memo"
                        + why + "Doc.size; it is left out."),
                out[1]);
        assertTrue(
                out[1].contains("metric memoStamps: Memo.stamps is a column of Letter's table and not of Memo" + why
                        + "Letter.stamps; it is left out."),
                out[1]);

        // In one table each entity has every column.
        String[] single = exportOf("layered", "shop", filtered("SINGLE_TABLE"));
        assertEquals(
                Arrays.asList("memoSize", "memoStamps"),
                names(list(named(list(parse(single[0]), "datasets"), "Memo"), "metrics")));
    }

    @Test
    @DisplayName("the filter of an @abstract(entity) and a composite key: the rows the two tables share by the key")
    public void aFilterInAnotherTableIsReachedByTheKey() throws Exception {
        String[] out = exportOf(
                "layered",
                "shop",
                model(
                        "  Doc:",
                        "    meta: entity @abstract(entity) @table(docs) @jpa:Inheritance(strategy ="
                                + " InheritanceType.JOINED) @jpa:Where(clause = \"gone = 0\")",
                        "    fields:",
                        "      area: string(5) @id",
                        "      no: int @id",
                        "      gone: int",
                        "  Letter:",
                        "    meta: entity @extend(Doc)",
                        "    fields:",
                        "      stamps: int",
                        "  Open:",
                        "    meta: entity @abstract(entity) @jpa:Inheritance(strategy = InheritanceType.JOINED)"
                                + " @jpa:Where(clause = Filters.LIVE)",
                        "    fields:",
                        "      openId: long @id @sequence",
                        "  Bill:",
                        "    meta: entity @extend(Open)",
                        "    fields:",
                        "      total: int",
                        "metrics:",
                        "  gone: sum(Letter.gone)"));
        List<Map<String, Object>> datasets = list(parse(out[0]), "datasets");
        assertEquals(
                "(area, no) IN (SELECT area, no FROM docs WHERE gone = 0)",
                extension(named(datasets, "Letter")).get("row_filter"));
        assertFalse(extension(named(datasets, "Bill")).containsKey("row_filter"), out[0]);
        assertTrue(
                out[1].contains("[ossie] Bill: @Where(clause = Filters.LIVE) of Open is not one string literal"),
                out[1]);
        // Doc has no dataset to take the field of.
        assertTrue(
                out[1].contains(
                        "Letter.gone is a column of Doc's table and not of Letter's (JOINED), and a metric reads"
                                + " the one table of its dataset; it is left out."),
                out[1]);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"mybatis", "mongo"})
    @DisplayName("over MyBatis and MongoDB no statement has Hibernate's filter: it is not exported, and that is said")
    public void aFilterNobodyReadsIsNotExported(String mode) throws Exception {
        String model = model(
                "  Note:",
                "    meta: entity @jpa:Where(clause = \"hidden = 0\")",
                "    fields:",
                "      noteId: string(20) @id",
                "      hidden: int",
                "  Kept:",
                "    meta: entity @abstract @jpa:Where(clause = \"gone = 0\")",
                "    fields:",
                "      gone: int",
                "  Card:",
                "    meta: entity @extend(Kept)",
                "    fields:",
                "      cardId: string(20) @id",
                "  Free:",
                "    meta: entity",
                "    fields:",
                "      freeId: string(20) @id");
        String[] out = exportOver(mode, "shop", model);
        assertFalse(out[0].contains("row_filter") || out[0].contains("rows only where"), out[0]);
        String why = "): it is Hibernate's and does nothing over mode: " + mode + " - the rows it hides are read.";
        assertTrue(out[1].contains("[Shop] Note @jpa:Where(clause = \"hidden = 0\"" + why), out[1]);
        assertTrue(out[1].contains("[Shop] Card @jpa:Where(clause = \"gone = 0\"" + why), out[1]);
        assertFalse(out[1].contains("[ossie] Note") || out[1].contains("[ossie] Card"), "said once: " + out[1]);
    }

    // ---- the key ---------------------------------------------------------------------

    private static final String LINES = model(
            "  Bill:",
            "    meta: entity",
            "    fields:",
            "      billId: long @id @sequence",
            "  Line:",
            "    meta: entity",
            "    fields:",
            "      bill: Bill @id @ManyToOne",
            "      seq: int @id",
            "      amount: int",
            "  Note:",
            "    meta: entity",
            "    fields:",
            "      noteId: long @id @sequence",
            "      line: Line @ManyToOne",
            "  Part:",
            "    meta: entity",
            "    fields:",
            "      line: Line @id @ManyToOne",
            "      no: int @id",
            "metrics:",
            "  lines: count(Line)");

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"layered", "hexagonal"})
    @DisplayName("a key that holds a reference is exported whole, and nothing joins on a part of it")
    public void aKeyIsWholeOrNone(String architecture) throws Exception {
        String[] out = exportOf(architecture, "shop", LINES);
        Map<String, Object> doc = parse(out[0]);
        List<Map<String, Object>> datasets = list(doc, "datasets");
        Map<String, Object> line = named(datasets, "Line");
        assertEquals(2, ((List<?>) line.get("primary_key")).size(), out[0]);
        assertTrue(((List<?>) line.get("primary_key")).containsAll(Arrays.asList("bill_bill_id", "seq")), out[0]);
        assertTrue(names(list(line, "fields")).containsAll(Arrays.asList("bill_bill_id", "seq")), out[0]);
        assertTrue(sql(named(list(line, "metrics"), "lines")).matches("COUNT\\((bill_bill_id|seq)\\)"), out[0]);

        if (architecture.equals("hexagonal")) {
            // Another aggregate is held by its id, in a key too: each of the columns is known.
            List<Map<String, Object>> joins = list(doc, "relationships");
            assertEquals(3, joins.size(), out[0]);
            assertTrue(names(joins).containsAll(Arrays.asList("Line_bill", "Note_line", "Part_line")), out[0]);
            for (String join : new String[] {"Note_line", "Part_line"}) {
                List<?> from = (List<?>) named(joins, join).get("from_columns");
                assertEquals(Arrays.asList("line_bill_bill_id", "line_seq"), from, out[0]);
                assertEquals(
                        Arrays.asList("bill_bill_id", "seq"), named(joins, join).get("to_columns"), out[0]);
            }
            List<?> part = (List<?>) named(datasets, "Part").get("primary_key");
            assertEquals(3, part.size(), out[0]);
            assertTrue(part.containsAll(Arrays.asList("line_bill_bill_id", "line_seq", "no")), out[0]);
            assertTrue(!out[1].contains("[ossie] Note.line") && !out[1].contains("[ossie] Part"), out[1]);
            return;
        }
        assertEquals(Arrays.asList("Line_bill"), names(list(doc, "relationships")), out[0]);
        assertTrue(
                out[1].contains("[ossie] Note.line joins on the key of Line, which holds the reference bill - the"
                        + " relationship is not exported."),
                out[1]);
        // What Hibernate names the columns of a reference in a key of a key is not known here.
        assertNull(named(datasets, "Part").get("primary_key"), out[0]);
        assertTrue(
                out[1].contains("[ossie] Part: the primary key is not exported - the columns of line, the key of Line,"
                        + " cannot be named."),
                out[1]);
    }

    @Test
    @DisplayName("an enum in a key is a column of it, and of a reference to it")
    public void anEnumIsPartOfTheKey() throws Exception {
        String[] out = exportOf(
                "layered",
                "shop",
                "enumeration:\n  Kind:\n    fields:\n      code: string(1)\n    enum:\n      A: A\n"
                        + model(
                                "  Rate:",
                                "    meta: entity",
                                "    fields:",
                                "      kind: Kind @id",
                                "      year: int @id",
                                "  Use:",
                                "    meta: entity",
                                "    fields:",
                                "      useId: long @id @sequence",
                                "      rate: Rate @ManyToOne"));
        Map<String, Object> doc = parse(out[0]);
        assertEquals(
                Arrays.asList("kind", "year"),
                named(list(doc, "datasets"), "Rate").get("primary_key"));
        Map<String, Object> join = named(list(doc, "relationships"), "Use_rate");
        assertEquals(Arrays.asList("rate_kind", "rate_year"), join.get("from_columns"));
        assertEquals(Arrays.asList("kind", "year"), join.get("to_columns"));
    }
}
