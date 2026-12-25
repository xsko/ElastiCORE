package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A relation an {@code @abstract} class declares, under the rules that hold another root by its identity. */
class InheritedReferenceTest {

    private static final String BUYER = String.join(
            "\n",
            "entity:",
            "  Buyer:",
            "    meta: entity @root @editable @expose(20)",
            "    fields:",
            "      buyerId: long @id @sequence",
            "      title: string(9)",
            "  Base:",
            "    meta: entity @abstract",
            "    fields:",
            "      buyer: Buyer @ManyToOne",
            "  Sale:",
            "    meta: entity @root @editable @expose(20) @extend(Base)",
            "    fields:",
            "      saleId: long @id @sequence",
            "      name: string(9)",
            "");

    /** Code of the application that sets the relation goes on compiling, and what it sets is stored. */
    @Test
    void theSetterStaysAndSetsTheIdentity() throws Exception {
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", BUYER)) {
            String base = p.file("Base");
            assertTrue(base.contains("private Long buyerId;"), base);
            assertTrue(base.contains("@Setter(AccessLevel.NONE)\n\tprivate Buyer buyer;"), base);
            assertTrue(
                    base.contains("@Deprecated\n\tpublic void setBuyer(Buyer buyer) {\n\t    this.buyer = buyer;\n"
                            + "\t    this.buyerId = buyer == null ? null : buyer.getBuyerId();\n\t}"),
                    base);
            assertTrue(p.file("SaleDTO").contains("private Long buyerId;"), p.file("SaleDTO"));
            // The row's own name, in its own class.
            assertTrue(p.file("Sale").contains("\"reference.Sale.buyer\""), p.file("Sale"));
            assertFalse(base.contains("requireReferences"), base);
        }
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "kotlin", "jpa", "", BUYER)) {
            String base = p.file("Base");
            assertTrue(base.contains("    var buyer: Buyer? = null\n        @Deprecated("), base);
            assertTrue(base.contains("            field = value\n            buyerId = value?.buyerId\n"), base);
        }
    }

    /** What a search takes today it goes on taking, over JPA: the row as a whole, beside its key. */
    @ParameterizedTest
    @ValueSource(strings = {"layered", "hexagonal"})
    void theSearchComparesTheWholeRowToo(String architecture) throws Exception {
        String key = "layered".equals(architecture) ? "buyerBuyerId" : "buyerId";
        try (GeneratedProject p = GeneratedProject.ok(architecture, "java", "jpa", "", BUYER)) {
            String search = p.file("SaleSrchDTO");
            assertTrue(search.contains("private Buyer buyer;"), search);
            assertTrue(search.contains("private Long " + key + ";"), search);
            assertTrue(p.file("CrmMapper").contains("c.equal(r.get(\"buyer\"),buyer)"), p.file("CrmMapper"));
        }
    }

    /** One the entity declares has no such setter: nothing was ever written through it. */
    @Test
    void aRelationOfItsOwnHasNoSetter() throws Exception {
        String own = BUYER.replace(
                        "    fields:\n      buyer: Buyer @ManyToOne\n", "    fields:\n      memo: string(9)\n")
                .replace("      name: string(9)\n", "      name: string(9)\n      buyer: Buyer @ManyToOne\n");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", own)) {
            assertFalse(p.file("Sale").contains("setBuyer("), p.file("Sale"));
        }
    }

    /** The class is a member's of the buyer too, whose way back to its root the relation is: an object for both. */
    @Test
    void itStaysAnObjectWhereOneOfThemHoldsItOtherwise() throws Exception {
        String shared = BUYER
                + String.join(
                        "\n",
                        "  Card:",
                        "    meta: entity @aggregate(Buyer) @dto @extend(Base)",
                        "    fields:",
                        "      cardId: long @id @sequence",
                        "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", shared)) {
            assertFalse(p.file("Base").contains("buyerId"), p.file("Base"));
            assertTrue(p.file("SaleDTO").contains("private Long buyerBuyerId;"), p.file("SaleDTO"));
        }
    }

    /** And where a DTO of the project's own names the key, as one had to before: what its clients send is still stored. */
    @Test
    void aDtoThatNamesTheKeyGoesOnWorking() throws Exception {
        String named = BUYER
                + String.join(
                        "\n",
                        "dto:",
                        "  SaleDTO:",
                        "    meta: dto @template(Sale)",
                        "    fields:",
                        "      buyerBuyerId: long @ref(buyer.buyerId)",
                        "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", named)) {
            assertFalse(p.file("Base").contains("buyerId"), p.file("Base"));
            assertTrue(p.file("SaleDTO").contains("private Long buyerBuyerId;"), p.file("SaleDTO"));
            assertTrue(p.file("CrmMapper").contains("from.getBuyerBuyerId()"), p.file("CrmMapper"));
        }
    }

    /** The column is the one the rows are in, whatever the setting for new projects says. */
    @ParameterizedTest
    @ValueSource(strings = {"short", "field"})
    void theColumnStays(String setting) throws Exception {
        try (GeneratedProject p =
                GeneratedProject.ok("hexagonal", "java", "jpa", "    referenceColumn: " + setting + "\n", BUYER)) {
            assertTrue(p.file("Base").contains("@Column(name = \"buyer_buyer_id\")"), p.file("Base"));
        }
    }

    /** An @abstract(entity) root has rows and an API of its own, which named the key already. */
    @Test
    void aRootOfAHierarchyKeepsItsApi() throws Exception {
        String root = BUYER.replace(
                        "    meta: entity @abstract\n    fields:\n",
                        "    meta: entity @abstract(entity) @expose(20) @jpa:Inheritance(strategy = InheritanceType.JOINED)\n"
                                + "    fields:\n      baseId: long @id @sequence\n")
                .replace("      saleId: long @id @sequence\n", "");
        try (GeneratedProject p = GeneratedProject.ok("hexagonal", "java", "jpa", "", root)) {
            assertTrue(p.file("BaseDTO").contains("private Long buyerBuyerId;"), p.file("BaseDTO"));
        }
    }
}
