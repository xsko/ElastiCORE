package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A search DTO and a whole row (buyer: Buyer) or a whole value object (home: Spot). JPA compares a row with a row; MyBatis
 * and MongoDB compare a column or a value of the document, so where nobody asked to search by the whole the search DTO has
 * none of it - it stopped the build - and where the model does ask, the build says what to write instead.
 */
public class WholeRowSearchTest {

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private static final String BUYER_AND_SPOT = lines(
            "entity:",
            "  Spot:",
            "    meta: entity @embeddable",
            "    fields:",
            "      city: string(30)",
            "  Buyer:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      title: string(9)");

    /** The relation and the value in the entity itself; %s: its meta, a mark of the relation, one of the value. */
    private static final String OWN = BUYER_AND_SPOT
            + lines(
                    "  Sale:",
                    "    meta: entity%s",
                    "    fields:",
                    "      saleId: long @id @sequence",
                    "      name: string(30)",
                    "      buyer: Buyer @ManyToOne%s",
                    "      home: Spot @embedded(home)%s");

    /** The same in an @abstract parent; %s: the parent's meta, the marks, the entity's meta. */
    private static final String INHERITED = BUYER_AND_SPOT
            + lines(
                    "  Base:",
                    "    meta: entity @abstract%s",
                    "    fields:",
                    "      memo: string(30)",
                    "      buyer: Buyer @ManyToOne%s",
                    "      home: Spot @embedded(home)%s",
                    "  Sale:",
                    "    meta: entity%s @extend(Base)",
                    "    fields:",
                    "      saleId: long @id @sequence",
                    "      name: string(30)");

    /** %s: a mark of the DTO, a line of its own. */
    private static final String DECLARED = lines(
            "dto:",
            "  SaleSrchDTO:",
            "    meta: dto @searchable(entity=Sale,pageSize=20)%s",
            "    fields:",
            "      name: string(30) @search(eq)%s");

    private static String own(String meta) {
        return String.format(OWN, meta, "", "");
    }

    private static String inherited(String parent, String meta) {
        return String.format(INHERITED, parent, "", "", meta);
    }

    private static String declared(String mark, String line) {
        return String.format(DECLARED, mark, line.isEmpty() ? "" : "\n      " + line);
    }

    /** What the search DTO declares, without the generated page and sort properties. */
    private static boolean has(GeneratedProject p, String type, String name) throws Exception {
        return p.file("SaleSrchDTO")
                .matches("(?s).*(private " + type + " " + name + ";|var " + name + ": " + type + "\\b).*");
    }

    private static void none(GeneratedProject p, String at) throws Exception {
        assertFalse(has(p, "Buyer", "buyer"), at + "\n" + p.file("SaleSrchDTO"));
        assertFalse(has(p, "Spot", "home"), at + "\n" + p.file("SaleSrchDTO"));
        assertTrue(has(p, "String", "name"), at + "\n" + p.file("SaleSrchDTO"));
        // Nobody wrote anything to change, so no search of a whole row or value is refused or given advice. (A word a
        // store does not read, as @embedded(prefix) over MongoDB, is the loader's own warning and another matter.)
        assertFalse(p.log.contains("searches the row and the rows it joins"), p.log);
        assertFalse(p.log.contains("is not stored in the"), p.log);
        assertFalse(p.log.contains("@search(eq) @ref("), p.log);
    }

    @ParameterizedTest
    @CsvSource({
        "mybatis, layered, java",
        "mybatis, ddd, java",
        "mybatis, hexagonal, java",
        "mybatis, layered, kotlin",
        "mybatis, hexagonal, kotlin",
        "mongo, layered, java",
        "mongo, hexagonal, java",
        "mongo, layered, kotlin"
    })
    @DisplayName("nobody asked for the whole of it: the build goes on, and the search DTO has none")
    public void aWholeNobodyAskedFor(String mode, String architecture, String language) throws Exception {
        String[] models = {
            // The loader marks each field of an entity that says @dto as searched.
            own(" @dto @expose(20)") + declared("", ""),
            own(" @dto @service") + declared("", ""),
            // An @expose search DTO derives a condition of every field.
            own(" @expose(20)") + declared(" @expose(20)", ""),
            // In a parent, whose fields the child's search DTO has as they are: no search DTO declared at all.
            inherited("", " @expose(20)"),
            inherited(" @dto", " @expose(20)"),
            inherited(" @dto", " @service") + declared("", ""),
        };
        for (String model : models) {
            try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model)) {
                none(p, mode + " " + architecture + " " + language + "\n" + model);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"mybatis", "mongo"})
    @DisplayName("the TypeScript client's search has what the server's has")
    public void theClient(String mode) throws Exception {
        try (GeneratedProject p =
                GeneratedProject.typescript("layered", mode, own(" @dto @expose(20)") + declared("", ""))) {
            String search = p.file("SaleSrchDTO");
            assertTrue(search.contains("  name?: string;"), search);
            assertFalse(search.contains("buyer") || search.contains("home"), search);
        }
    }

    @ParameterizedTest
    @CsvSource({"mybatis", "mongo"})
    @DisplayName("asked for by the model it stops the build, which says what to write - and that builds")
    public void aWholeTheModelAsksFor(String mode) throws Exception {
        String key = ", such as its key: declare buyerBuyerId in the search DTO with @search(eq) @ref(buyer.buyerId)";
        String part = ", such as a part of it: declare homeCity in the search DTO with @search(eq) @ref(home.city)";
        String e = " @expose(20)";
        String[][] asked = {
            {String.format(OWN, e, " @search(eq)", "") + declared("", ""), key},
            {String.format(OWN, e, "", " @search(eq)") + declared("", ""), part},
            {String.format(INHERITED, "", "", " @s(eq)", e), part},
            {own(e) + declared("", "buyer: Buyer @search(eq)"), key},
            {own(e) + declared("", "home: Spot @search(eq)"), part},
            {own(e) + declared(" @expose(20)", "home: Spot"), part},
        };
        for (String[] each : asked) {
            try (GeneratedProject p = GeneratedProject.of("layered", "java", mode, "3", "", each[0])) {
                assertEquals(1, p.code, each[0] + p.log);
                assertEquals(1, p.failures.size(), p.failures.toString());
                assertTrue(p.failures.get(0).endsWith(each[1]), p.failures.toString());
            }
        }
        // A relation of an @abstract class has its key in the search DTO, as one the entity declares.
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", mode, "", String.format(INHERITED, "", " @s(eq)", "", e))) {
            assertTrue(has(p, "Long", "buyerBuyerId"), p.file("SaleSrchDTO"));
            assertFalse(has(p, "Buyer", "buyer"), p.file("SaleSrchDTO"));
            String asks = "mybatis".equals(mode) ? p.named("SaleRepository.xml") : p.file("SaleRepository");
            assertTrue(asks.contains("uyerBuyerId"), asks);
        }
        // The DTO's own property without a condition is no search, and stays.
        try (GeneratedProject p =
                GeneratedProject.ok("layered", "java", mode, "", own(" @dto" + e) + declared("", "buyer: Buyer"))) {
            assertTrue(has(p, "Buyer", "buyer"), p.file("SaleSrchDTO"));
        }
        String written = own(" @dto" + e)
                + declared("", "homeCity: string(30) @search(eq) @ref(home.city)")
                + "      buyerBuyerId: long @search(eq) @ref(buyer.buyerId)\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", written)) {
            assertTrue(has(p, "String", "homeCity"), p.file("SaleSrchDTO"));
            assertTrue(has(p, "Long", "buyerBuyerId"), p.file("SaleSrchDTO"));
            String asks = "mybatis".equals(mode) ? p.named("SaleRepository.xml") : p.file("SaleRepository");
            assertTrue(asks.contains("mybatis".equals(mode) ? "t.home_city = #{s.homeCity" : "\"home.city\""), asks);
        }
    }

    @ParameterizedTest
    @CsvSource({"jpa", "mybatis", "mongo"})
    @DisplayName("a @search on a value object that the generated search DTO cannot have is said, in every store alike")
    public void aSearchOfAWholeValueIsSaid(String mode) throws Exception {
        String model = String.format(OWN, " @expose(20)", " @search(eq)", " @search(eq)");
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", mode, "", model)) {
            assertFalse(has(p, "Spot", "home"), p.file("SaleSrchDTO"));
            assertTrue(
                    p.log.contains(
                            "[Crm] Sale.home: @search on a whole value object is left out of the search DTO Sale is"
                                    + " generated with - declare a search DTO (@searchable(entity=Sale)) with a field for a part of"
                                    + " it, @search(eq) @ref(home.<part>)."),
                    p.log);
            // The relation has its key.
            assertTrue(has(p, "Long", "buyerBuyerId"), p.file("SaleSrchDTO"));
            assertFalse(p.log.contains("Sale.buyer"), p.log);
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "hexagonal, java", "layered, kotlin"})
    @DisplayName("JPA compares a row with a row, and keeps both")
    public void jpaKeepsBoth(String architecture, String language) throws Exception {
        String model = own(" @dto @expose(20)") + declared("", "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "jpa", "", model)) {
            assertTrue(has(p, "Buyer", "buyer"), p.file("SaleSrchDTO"));
            assertTrue(has(p, "Spot", "home"), p.file("SaleSrchDTO"));
        }
    }
}
