package io.elasticore.base.model.pub.rules.verify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.ModelCheck;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A name of the model that names nothing is said, with the nearest one: "repository: order:" beside the entity Order
 * lost its queries, "@joinBy(custmerId)" became a relation with a column of its own, without a word.
 */
public class UnresolvedNamesTest {

    private static final String[] KEYS = {
        "elasticore.base.path",
        "elasticore.architecture",
        "elasticore.language",
        "elasticore.rules.v3",
        "elasticore.merge"
    };

    private final String[] saved = new String[KEYS.length];

    @TempDir
    Path dir;

    @BeforeEach
    void settings() throws IOException {
        for (int i = 0; i < KEYS.length; i++) saved[i] = System.getProperty(KEYS[i]);
        String[] values = {dir.toString(), "layered", "java", "true", "false"};
        for (int i = 0; i < KEYS.length; i++) System.setProperty(KEYS[i], values[i]);
        domain(
                "crm",
                "entity:",
                "  Partner:",
                "    meta: entity @expose(20)",
                "    fields: { partnerId: long @id @sequence }");
    }

    @AfterEach
    void clean() throws Exception {
        for (int i = 0; i < KEYS.length; i++) {
            if (saved[i] == null) System.clearProperty(KEYS[i]);
            else System.setProperty(KEYS[i], saved[i]);
        }
        java.lang.reflect.Field tmp =
                io.elasticore.base.model.core.BaseECoreModelContext.class.getDeclaredField("tmpCtx");
        tmp.setAccessible(true);
        tmp.set(null, null);
        ModelCheck.reset();
        SpecFactory.valueObjectsInDto(false);
        SpecFactory.rootsSplitByDefault(false);
        SpecFactory.commandOnlyRoots(false);
    }

    @Test
    public void eachIsSaidWithTheNearestName() throws Exception {
        domain("shop", model(true));
        assertEquals(
                String.join(
                        "\n",
                        ":4: [shop] Order @aggregate(Custmer): no domain declares an entity Custmer - did you mean Customer?",
                        ":9: [shop] Order.customer @joinBy(custmerId): Order has no field custmerId - did you mean customerId?",
                        ":10: [shop] Order.nick @ref(customer.nik): Customer has no field nik - did you mean nick?",
                        ":11: [shop] Order.lines @OneToMany(mappedBy=\"ordr\"): Line has no field ordr - did you mean order?",
                        ":12: [shop] Order.a @fk(Custmer.customerId): no domain declares an entity Custmer - did you mean"
                                + " Customer?",
                        ":13: [shop] Order.b @fk(Customer.id): Customer has no field id",
                        ":26: [shop] Status @db(cod): Status has no field cod - did you mean code?",
                        ":32: [shop] OrderView @template(Ordr): no domain has a model Ordr - did you mean Order?; the DTO has"
                                + " the fields of its own alone",
                        ":35: [shop] OrderRow @searchResult(Ordr): no domain declares an entity Ordr - did you mean Order?",
                        ":39: [shop] OrderSearch.nam @search: Order has no field nam - did you mean name?",
                        ":41: [shop] repository order: no entity has the name - did you mean Order?; its queries are written"
                                + " nowhere",
                        ":43: [shop] repository Partner: Partner is an entity of crm - declare its queries there; these are"
                                + " written nowhere"),
                said());
    }

    @Test
    public void namesThatNameSomethingAreNot() throws Exception {
        domain("shop", model(false));
        assertEquals("", said());
    }

    /** ddd and hexagonal hold another root by its id, and a search DTO asks for it by that name; layered does not. */
    @Test
    public void theIdAReferenceIsHeldByIsAField() throws Exception {
        String[] model = {
            "entity:",
            "  Customer:",
            "    meta: entity @root @expose(20)",
            "    fields: { customerId: long @id @sequence, name: string(20) }",
            "  Order:",
            "    meta: entity @root @expose(20) @table(orders)",
            "    fields: { orderId: long @id @sequence, customer: Customer @ManyToOne }",
            "dto:",
            "  OrderSrchDTO:",
            "    meta: dto @searchable(entity=Order, pageSize=20)",
            "    fields: { customerId: long @search(eq), customerName: string @search(eq) }"
        };
        domain("shop", model);
        String none = ":11: [shop] OrderSrchDTO.%s @search: Order has no field %1$s";
        for (String architecture : new String[] {"ddd", "hexagonal"}) {
            System.setProperty("elasticore.architecture", architecture);
            String said = said();
            assertFalse(said.contains("customerId @search"), architecture + ": " + said);
            assertTrue(said.contains(String.format(none, "customerName")), architecture + ": " + said);
        }
        System.setProperty("elasticore.architecture", "layered");
        assertTrue(said().contains(String.format(none, "customerId")), said());
    }

    private static String[] model(boolean wrong) {
        return new String[] {
            "entity:",
            "  # the wrong names, one a line",
            "  Order:",
            "    meta: entity @expose(20)" + (wrong ? " @aggregate(Custmer)" : ""),
            "    fields:",
            "      orderId: long @id @sequence",
            "      name: string(30)",
            "      customerId: long",
            "      customer: Customer @joinBy(" + (wrong ? "custmerId)" : "customerId)"),
            "      nick: string @ref(customer." + (wrong ? "nik)" : "nick)"),
            "      lines: List<Line> @OneToMany(mappedBy=\"" + (wrong ? "ordr\")" : "order\")"),
            "      a: long @fk(" + (wrong ? "Custmer" : "Customer") + ".customerId)",
            "      b: long @fk(Customer" + (wrong ? ".id)" : ")"),
            "  Customer:",
            "    meta: entity @expose(20)",
            "    fields:",
            "      customerId: long @id @sequence",
            "      nick: string(30)",
            "  Line:",
            "    meta: entity @dto",
            "    fields:",
            "      lineId: long @id @sequence",
            "      order: Order",
            "enumeration:",
            "  Status:",
            "    meta: enum @db(" + (wrong ? "cod)" : "code)"),
            "    fields: { code: string(2), name: string(20) }",
            "    enum: { NEW: \"01, New\" }",
            "dto:",
            "  # made from an entity",
            "  OrderView:",
            "    meta: dto @template(" + (wrong ? "Ordr)" : "Order)"),
            "    fields: { extra: string }",
            "  OrderRow:",
            "    meta: dto @searchResult(entity=" + (wrong ? "Ordr)" : "Order)"),
            "    fields: { name: string }",
            "  OrderSearch:",
            "    meta: dto @searchable(entity=Order, pageSize=20)",
            "    fields: { " + (wrong ? "nam" : "name") + ": string @search(eq) }",
            "repository:",
            "  " + (wrong ? "order" : "Order") + ":",
            "    methods: [ { id: allNamed, params: { name: string }, return: List<Order>, query: SELECT o FROM Order o } ]",
            "  " + (wrong ? "Partner" : "Customer") + ":",
            "    methods: [ { id: findByNick, params: { nick: string }, return: List<Customer> } ]"
        };
    }

    /** The warnings about names, each from its line on, in the order of the lines. */
    private static String said() throws Exception {
        PrintStream out = System.out;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(log, true, "UTF-8"));
            CheckedRun.run();
        } finally {
            System.setOut(out);
        }
        return Arrays.stream(new String(log.toByteArray(), StandardCharsets.UTF_8).split("\r?\n"))
                .map(line -> line.replaceAll("\\u001B\\[\\d*m", "").trim())
                .filter(line ->
                        line.matches(".*(has no field|no domain (declares|has)|no entity has|is an entity of).*"))
                .map(line -> line.replaceAll("^.*?model\\.yml", ""))
                .distinct()
                .sorted(java.util.Comparator.comparingInt(
                        line -> Integer.parseInt("0" + line.replaceAll("^:?(\\d*).*", "$1"))))
                .collect(Collectors.joining("\n"));
    }

    private void domain(String name, String... model) throws IOException {
        Path at = dir.resolve("src/main/resources/blueprint/" + name);
        Files.createDirectories(at.resolve("model"));
        String env = "elasticore:\n  enable: true\n  config:\n    domainName: " + name
                + "\n    framework: springboot\n    mode: jpa\n    j2ee: jakarta\n  namespace:\n    base: io.acme."
                + name
                + "\n";
        Files.write(at.resolve("env.yml"), env.getBytes(StandardCharsets.UTF_8));
        Files.write(at.resolve("model/model.yml"), (String.join("\n", model) + "\n").getBytes(StandardCharsets.UTF_8));
    }
}
