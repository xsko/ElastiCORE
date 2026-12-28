package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A name of the model that leads nowhere is said, and the code is written so that it compiles: the mapper called
 * setOther_cust_no() for a @joinBy of no field, and derive() read the name of a Long.
 */
public class NamesOfNothingTest {

    private static String model(String... fields) {
        return String.join(
                        "\n",
                        "entity:",
                        "  Customer:",
                        "    meta: entity @root @editable @expose(20)",
                        "    fields:",
                        "      customerId: long @id @sequence",
                        "      name: string(20)",
                        "  Purchase:",
                        "    meta: entity @root @editable @expose(20)",
                        "    fields:",
                        "      purchaseId: long @id @sequence")
                + "\n      " + String.join("\n      ", fields) + "\n";
    }

    @ParameterizedTest
    @CsvSource({
        "layered, java, jpa",
        "layered, java, mybatis",
        "layered, java, mongodb",
        "ddd, java, jpa",
        "hexagonal, java, mybatis",
        "layered, kotlin, jpa",
        "ddd, kotlin, jpa"
    })
    @DisplayName("a relation joined on a field that is not there is written as one without the @joinBy, and said")
    public void joinedOnNothing(String architecture, String language, String mode) throws Exception {
        String said = "[crm] Purchase.other @joinBy(other_cust_no): Purchase has no field other_cust_no";
        String without;
        try (GeneratedProject p = GeneratedProject.ok(
                architecture, language, mode, "", model("other: Customer @ManyToOne", "memo: string(20)"))) {
            without = p.file("CrmMapper") + p.file("Purchase") + p.file("PurchaseDTO");
            assertFalse(p.log.contains(said), p.log);
        }
        try (GeneratedProject p = GeneratedProject.ok(
                architecture,
                language,
                mode,
                "",
                model("other: Customer @ManyToOne @joinBy(other_cust_no)", "memo: string(20)"))) {
            assertTrue(p.log.contains(said), p.log);
            assertEquals(without, p.file("CrmMapper") + p.file("Purchase") + p.file("PurchaseDTO"));
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java, jpa", "layered, java, mybatis", "ddd, java, mongodb", "ddd, kotlin, jpa"})
    @DisplayName("a relation joined on a relation, which holds no key, is said and written as one without the @joinBy")
    public void joinedOnARelation(String architecture, String language, String mode) throws Exception {
        String with = model("host: Customer @ManyToOne", "guest: Customer @ManyToOne @joinBy(host)");
        try (GeneratedProject one = GeneratedProject.ok(architecture, language, mode, "", with);
                GeneratedProject other =
                        GeneratedProject.ok(architecture, language, mode, "", with.replace(" @joinBy(host)", ""))) {
            assertTrue(
                    one.log.contains(
                            "[crm] Purchase.guest @joinBy(host): host is a relation or a list, and holds no key"),
                    one.log);
            assertEquals(other.file("CrmMapper"), one.file("CrmMapper"));
            assertEquals(other.file("Purchase"), one.file("Purchase"));
        }
    }

    @ParameterizedTest
    @CsvSource({"layered, java", "ddd, java", "layered, kotlin"})
    @DisplayName("MongoDB: the key of a relation joined on a value of the document is searched by that value")
    public void searchedByTheJoinedValue(String architecture, String language) throws Exception {
        String model = model("guestNo: long", "guest: Customer @ManyToOne @joinBy(guestNo)");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, "mongodb", "", model)) {
            assertTrue(p.file("PurchaseSrchDTO").contains("guestCustomerId"), p.file("PurchaseSrchDTO"));
            boolean found = false;
            for (String line : p.file("PurchaseRepository").split("\n")) {
                found |= line.contains("uestCustomerId") && line.contains("\"guestNo\"");
            }
            assertTrue(found, p.file("PurchaseRepository"));
        }
    }

    @Test
    @DisplayName("the identity of the relation beside it is a field in ddd, and none in layered")
    public void joinedOnTheIdentityOfAnother() throws Exception {
        String model = model("customer: Customer @ManyToOne", "partner: Customer @ManyToOne @joinBy(customerId)");
        String said = "[crm] Purchase.partner @joinBy(customerId): Purchase has no field customerId - did you mean"
                + " customer?";
        try (GeneratedProject p = GeneratedProject.ok("layered", "java", "jpa", "", model)) {
            assertTrue(p.log.contains(said), p.log);
            assertFalse(
                    p.file("CrmMapper").contains("from.getPartnerCustomerId(), to::setCustomerId"),
                    p.file("CrmMapper"));
        }
        try (GeneratedProject p = GeneratedProject.ok("ddd", "java", "jpa", "", model)) {
            assertFalse(p.log.contains(said), p.log);
            assertEquals(
                    2,
                    p.file("Purchase").split("customer_customer_id\" , insertable = false", -1).length - 1,
                    p.file("Purchase"));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "java, io.acme.shop-order.dto, 'shop-order' cannot be part of a package's name",
        "java, io.acme.new.dto, new is a word of Java",
        "java, io.acme..dto, '' cannot be part of a package's name",
        "kotlin, io.acme.2nd.dto, '2nd' cannot be part of a package's name"
    })
    @DisplayName("a namespace that is no package stops the build, one nothing is written to does not")
    public void noPackage(String language, String name, String said) throws Exception {
        String config = "  namespace:\n    dto: " + name + "\n";
        try (GeneratedProject p =
                GeneratedProject.of("layered", language, "jpa", "3", config, model("memo: string(20)"))) {
            assertNotEquals(0, p.code, p.log);
            String failures = String.join("\n", p.failures);
            assertTrue(failures.contains("[crm] namespace.dto (" + name + "): " + said), failures);
        }
        GeneratedProject.ok("layered", language, "jpa", config.replace("dto:", "port:"), model("memo: string(20)"))
                .close();
    }

    @Test
    @DisplayName("Kotlin writes a word of the language in backticks, so a package may have it")
    public void aWordOfKotlin() throws Exception {
        String config = "  namespace:\n    dto: io.acme.new.dto\n";
        try (GeneratedProject p = GeneratedProject.ok("layered", "kotlin", "jpa", config, model("memo: string(20)"))) {
            assertTrue(p.file("PurchaseDTO").contains("package io.acme.new.dto"), p.file("PurchaseDTO"));
        }
    }

    @ParameterizedTest
    @CsvSource({"ddd, java, jpa", "hexagonal, java, mybatis", "ddd, java, mongodb", "ddd, kotlin, jpa"})
    @DisplayName("@snapshot of the identity's field is said with the relation to write, and derives nothing")
    public void takenFromAnIdentity(String architecture, String language, String mode) throws Exception {
        try (GeneratedProject p = GeneratedProject.ok(
                architecture,
                language,
                mode,
                "",
                model("customer: Customer @ManyToOne", "who: string(20) @snapshot(customerId.name)"))) {
            assertTrue(
                    p.log.contains("Purchase.who: @snapshot(customerId.name): customerId is a value, not a relation of"
                            + " Purchase - write @snapshot(customer.name)"),
                    p.log);
            assertFalse(p.file("Purchase").contains("Long source"), p.file("Purchase"));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "layered, java, jpa",
        "layered, java, mybatis",
        "layered, java, mongodb",
        "ddd, java, jpa",
        "hexagonal, java, mybatis",
        "layered, kotlin, jpa"
    })
    @DisplayName("a @ref of one part under a name of its own is said with the name to write; a dotted one is not")
    public void aReferenceWithoutAPath(String architecture, String language, String mode) throws Exception {
        String model = model("customer: Customer @ManyToOne", "memo: string(20)")
                + String.join(
                        "\n",
                        "",
                        "dto:",
                        "  PurchaseDTO:",
                        "    meta: dto @template(Purchase)",
                        "    fields:",
                        "      memo: --",
                        "      asked: string(20) @ref(memo)",
                        "      other: string(20) @ref(nothing)",
                        "      whose: string(20) @ref(customer.name)",
                        "");
        try (GeneratedProject p = GeneratedProject.ok(architecture, language, mode, "", model)) {
            String log = p.log.replaceAll("\\s+", " ");
            assertTrue(log.contains("PurchaseDTO.asked @ref(memo) reads nothing and stores nothing"), p.log);
            assertTrue(log.contains("call the field memo, as Purchase does"), p.log);
            assertTrue(log.contains("PurchaseDTO.other @ref(nothing) reads nothing and stores nothing"), p.log);
            assertTrue(log.contains("Purchase has no field nothing"), p.log);
            assertFalse(log.contains("PurchaseDTO.whose"), p.log);
        }
    }
}
