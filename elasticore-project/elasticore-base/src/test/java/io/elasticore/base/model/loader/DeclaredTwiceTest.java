package io.elasticore.base.model.loader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.pub.rules.verify.BlueprintLoader;
import io.elasticore.base.util.ConsoleLog;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A thing of the model declared twice: the loader keeps one and drops the other, which it did without a word - an entity
 * two branches add, after a merge without a conflict, lost the fields of one of them. Said now with both places.
 */
public class DeclaredTwiceTest {

    private static final String BLUEPRINT = "src/main/resources/blueprint/";

    @TempDir
    Path tmp;

    @BeforeEach
    void start() throws IOException {
        reset();
        BaseFieldType.ruleEngineTypes(true);
        domain("shop", "");
    }

    @AfterEach
    void reset() {
        BaseFieldType.ruleEngineTypes(false);
        System.clearProperty("elasticore.rules.ts");
        System.clearProperty("elasticore.language");
        DslLocations.stop();
        ConsoleLog.clear();
    }

    @Test
    public void anEntityInTwoFilesIsSaidAtTheOneThatIsNotGenerated() throws IOException {
        write(
                "shop/a.yml",
                "",
                "entity:",
                "  Item:",
                "    fields:",
                "      itemId: long @id",
                "  Order:",
                "    fields:",
                "      orderId: long @id",
                "      first: string");
        write(
                "shop/model/b.yml",
                "entity:",
                "  # the other branch's",
                "",
                "  \"Order\":",
                "    fields:",
                "      orderId: long @id",
                "      second: string");
        assertSaid(
                "shop/a.yml:6: [shop] entity Order is declared twice, here and in " + BLUEPRINT + "shop/model/b.yml:4"
                        + " - the entity is the one in b.yml, without the fields of this one; rename one, or write them as one");
    }

    /** The loader keeps the last enum, port and repository, and the first DTO and metric. */
    @Test
    public void ofEachKindTheOneTheLoaderKeepsIsNamed() throws IOException {
        String[] model = {
            "enumeration:",
            "  Kind:",
            "    fields: { code: string }",
            "    enum: { A: a }",
            "dto:",
            "  View:",
            "    fields:",
            "      a: string",
            "port:",
            "  Pay:",
            "    methods:",
            "      pay: { return: string }",
            "repository:",
            "  Order:",
            "    methods:",
            "      - id: findByName",
            "metrics:",
            "  all: count(Order)"
        };
        write("shop/a.yml", model);
        write("shop/b.yml", model);
        assertSaid(
                "shop/a.yml:2: [shop] enum Kind is declared twice, here and in " + BLUEPRINT
                        + "shop/b.yml:2 - the one in"
                        + " b.yml is used and this one is not, nor what is under it; rename one, or write them as one",
                "shop/a.yml:10: [shop] port Pay is declared twice, here and in " + BLUEPRINT + "shop/b.yml:10 - the one"
                        + " in b.yml is used and this one is not, nor what is under it; rename one, or write them as one",
                "shop/a.yml:14: [shop] repository Order is declared twice, here and in " + BLUEPRINT + "shop/b.yml:14 -"
                        + " the one in b.yml is used and this one is not, nor what is under it; write them as one",
                "shop/b.yml:6: [shop] DTO View is declared twice, here and in " + BLUEPRINT
                        + "shop/a.yml:6 - the one in"
                        + " a.yml is used and this one is not, nor what is under it; rename one, or write them as one",
                "shop/b.yml:18: [shop] metric all is declared twice, here and in " + BLUEPRINT
                        + "shop/a.yml:18 - the one"
                        + " in a.yml is used and this one is not; rename one, or write them as one");
    }

    /** What the loader makes nothing of is not the one it keeps, wherever it stands. */
    @Test
    public void aDeclarationTheLoaderDoesNotReadIsNotTheOneKept() throws IOException {
        write(
                "shop/a.yml",
                "port:",
                "  Pay:",
                "    methods:",
                "      pay: { return: string }",
                "enumeration:",
                "  Kind:",
                "    fields: { code: string }",
                "    enum: { A: a }");
        write("shop/b.yml", "port:", "  Pay:", "    meta: port @url(http://b)", "enumeration:", "  Kind:");
        assertSaid(
                "shop/b.yml:2: [shop] port Pay is declared twice, here and in " + BLUEPRINT
                        + "shop/a.yml:2 - the one in"
                        + " a.yml is used and this one is not, nor what is under it; rename one, or write them as one",
                "shop/b.yml:5: [shop] enum Kind is declared twice, here and in " + BLUEPRINT
                        + "shop/a.yml:6 - the one in"
                        + " a.yml is used and this one is not; rename one, or write them as one");
    }

    @Test
    public void threeOfOneNameAreTwoWarnings() throws IOException {
        for (String folder : new String[] {"a", "b", "c"}) {
            write(
                    "shop/" + folder + "/view.yml",
                    "enumeration:",
                    "  Kind:",
                    "    { fields: { code: string }, enum: { A: a } }");
        }
        String used =
                " - the other is used and this one is not, nor what is under it; rename one, or write them as one";
        assertSaid(
                "shop/a/view.yml:2: [shop] enum Kind is declared twice, here and in " + BLUEPRINT + "shop/c/view.yml:2"
                        + used,
                "shop/b/view.yml:2: [shop] enum Kind is declared twice, here and in " + BLUEPRINT + "shop/c/view.yml:2"
                        + used);
    }

    /** YAML takes the last of a key written twice in one mapping, and says nothing. */
    @Test
    public void aKeyTwiceInOneFileIsSaidWithItsLine() throws IOException {
        String[] model = {
            "entity:",
            "  Lost:",
            "    fields:",
            "      lostId: long @id",
            "      lostId: long @id",
            "",
            "'entity':",
            "  Order:",
            "    meta: entity @expose(10)",
            "    meta: entity",
            "    fields:",
            "      orderId: long @id",
            "    fields:",
            "      orderId: long @id",
            "      name: string(10)",
            "      \"name\": |",
            "        string(20)",
            "",
            "    commands:",
            "      ship: { box: string, box: int }",
            "      close:",
            "      close:",
            "    states:",
            "      status:",
            "        initial: NEW",
            "        close: NEW -> DONE",
            "        close: DONE -> NEW",
            "enumeration:",
            "  Status:",
            "    fields: { code: string }",
            "    enum:",
            "      NEW: n",
            "      DONE: d",
            "      NEW: x",
            "metrics:",
            "  all: count(Order)",
            "  all: sum(Order.total)",
            "port:",
            "  Pay:",
            "    methods:",
            "      pay:",
            "        return: string",
            "        return: int",
            "      pay:",
            "        return: long",
            ""
        };
        String field = " - the last is used and this one is not; rename one, or take it out";
        String[] expected = {
            "shop/model.yml:1: [shop] entity: is written twice, here and on line 7 - the last is used and this one is not,"
                    + " nor what is under it; write it once",
            "shop/model.yml:9: [shop] meta: of Order is written twice, here and on line 10 - the last is used and this one"
                    + " is not; write it once",
            "shop/model.yml:11: [shop] fields: of Order is written twice, here and on line 13 - the last is used and this"
                    + " one is not, nor what is under it; write it once",
            "shop/model.yml:15: [shop] Order.name is declared twice, here and on line 16" + field,
            "shop/model.yml:20: [shop] Order.ship(box) is declared twice on this line - the last is used and the one before"
                    + " it is not; rename one, or take it out",
            "shop/model.yml:21: [shop] Order.close is declared twice, here and on line 22" + field,
            "shop/model.yml:26: [shop] Order states.status.close is declared twice, here and on line 27" + field,
            "shop/model.yml:32: [shop] enum Status.NEW is declared twice, here and on line 34" + field,
            "shop/model.yml:36: [shop] metric all is declared twice, here and on line 37 - the last is used and this one is"
                    + " not; rename one, or write them as one",
            "shop/model.yml:41: [shop] port Pay.pay is declared twice, here and on line 44 - the last is used and this one"
                    + " is not, nor what is under it; rename one, or take it out"
        };
        // The same lines with either line end, and after a byte order mark.
        for (String end : new String[] {"\n", "\r\n"}) {
            bytes("shop/model.yml", String.join(end, model));
            assertSaid(expected);
        }
        bytes("shop/model.yml", "﻿" + String.join("\r\n", model));
        assertSaid(expected);
    }

    /** A name declared twice in one file, and once more in another. */
    @Test
    public void aNameTwiceInOneFileIsSaidAgainstTheOneTheLoaderKeeps() throws IOException {
        write(
                "shop/a.yml",
                "entity:",
                "  Club:",
                "    fields: { clubId: long @id }",
                "  Club:",
                "    fields: { id: long @id, id: int }");
        assertSaid(
                "shop/a.yml:2: [shop] entity Club is declared twice, here and on line 4 - the last is used and this one is"
                        + " not, nor what is under it; rename one, or write them as one",
                "shop/a.yml:5: [shop] Club.id is declared twice on this line - the last is used and the one before it is"
                        + " not; rename one, or take it out");
        write("shop/b.yml", "entity:", "  Club:", "    fields: { clubId: long @id }");
        String used =
                " - the entity is the one in b.yml, without the fields of this one; rename one, or write them as one";
        // What is twice in one that is not used is not said on top.
        assertSaid(
                "shop/a.yml:2: [shop] entity Club is declared twice, here and in " + BLUEPRINT + "shop/b.yml:2" + used,
                "shop/a.yml:4: [shop] entity Club is declared twice, here and in " + BLUEPRINT + "shop/b.yml:2" + used);
    }

    /** The methods of a repository are a list: the loader tells them apart by their id. */
    @Test
    public void twoMethodsOfARepositoryWithOneIdOrNoneAreSaid() throws IOException {
        write(
                "shop/a.yml",
                "repository:",
                "  Order:",
                "    methods:",
                "      - id: findByName",
                "        params: { name: string }",
                "      - id: byName",
                "        name: findByName",
                "        params: { name: string, no: long }",
                "      - name: findByNo",
                "      - id: findByName",
                "        params: { a: int, a: long }",
                "      - name: findAll");
        String ids = "; give each an id: of its own (name: may be the same)";
        assertSaid(
                "shop/a.yml:4: [shop] repository Order.findByName is declared twice, here and on line 10 - the last is used"
                        + " and this one is not, nor what is under it" + ids,
                "shop/a.yml:9: [shop] repository Order has a method without an id: twice, here and on line 12 - the last is"
                        + " used and this one is not, nor what is under it" + ids,
                "shop/a.yml:11: [shop] a: of repository Order.findByName is written twice on this line - the last is used and"
                        + " the one before it is not; write it once");
        // An entity's own methods: is read after repository:, for the same repository.
        write(
                "shop/a.yml",
                "entity:",
                "  Order:",
                "    fields: { id: long @id }",
                "    methods:",
                "      - id: findAll",
                "repository:",
                "  Order:",
                "    methods:",
                "      - id: findByName");
        assertSaid(
                "shop/a.yml:7: [shop] repository Order is declared twice, here and on line 2 - the one there is used and"
                        + " this one is not, nor what is under it; write them as one");
    }

    @Test
    public void aSettingWrittenTwiceIsSaidAndTheRootFilesOnce() throws IOException {
        domain("crm", "");
        write(
                "shop/env.yml",
                "elasticore:",
                "  config:",
                "    domainName: shop",
                "    mode: jpa",
                "    mode: mybatis",
                "  namespace:",
                "    base: io.acme.shop",
                "  config:",
                "    domainName: shop",
                "    mode: jpa",
                "    mode: jpa");
        write("env.yml", "elasticore:", "  config:", "    apiPath: /a", "    apiPath: /b");
        assertSaid(
                "env.yml:3: env.yml config.apiPath is written twice, here and on line 4 - the last is used and this one is"
                        + " not; write it once",
                "shop/env.yml:2: [shop] env.yml config is written twice, here and on line 8 - the last is used and this one"
                        + " is not, nor what is under it; write it once",
                "shop/env.yml:10: [shop] env.yml config.mode is written twice, here and on line 11 - the last is used and"
                        + " this one is not; write it once");
    }

    /** Two kinds of one name are two classes, unless their packages are one: then one file, written twice. */
    @Test
    public void anEntityAndAnEnumOfOneNameInOnePackageAreSaid() throws IOException {
        write(
                "shop/a.yml",
                "entity:",
                "  Kind:",
                "    fields: { id: long @id }",
                "enumeration:",
                "  Kind:",
                "    { fields: { code: string }, enum: { A: a } }");
        assertSaid("shop/a.yml:2: [shop] entity Kind here and enum Kind on line 5 are written as one file,"
                + " io.acme.shop.domain.model.Kind, and only one of them is left; rename one");
        write(
                "shop/env.yml",
                "elasticore:",
                "  config:",
                "    domainName: shop",
                "    mode: jpa",
                "  namespace:",
                "    entity: io.acme.shop.entity",
                "    enumeration: io.acme.shop.enums");
        assertSaid();
        // A TypeScript client has one folder, and no file for an entity.
        write("shop/b.yml", "dto:", "  Kind:", "    fields: { a: string }");
        assertSaid();
        String said = "shop/b.yml:2: [shop] DTO Kind here and enum Kind in " + BLUEPRINT
                + "shop/a.yml:5 are written as one file, Kind.ts, and only one of them is left; rename one";
        System.setProperty("elasticore.rules.ts", "true");
        assertSaid(said);
        // The build's word for it: elasticore { language = 'typescript' }.
        System.clearProperty("elasticore.rules.ts");
        System.setProperty("elasticore.language", "typescript");
        assertSaid(said);
    }

    private static final String ONE_FILE = " differ in case only: on Windows and macOS they are written as one file, ";
    private static final String LEFT = ", and only one of them is left; rename one";

    /** One file on Windows and macOS and two on Linux: said on each, for each kind of name a file is written under. */
    @Test
    public void namesThatDifferInCaseOnlyAreSaid() throws IOException {
        write(
                "shop/a.yml",
                "entity:",
                "  Order:",
                "    meta: entity @dto @expose(10)",
                "    fields: { id: long @id }",
                "  Kind:",
                "    fields: { id: long @id }",
                "  Address:",
                "    meta: entity @embeddable",
                "    fields: { city: string }",
                "  order:",
                "    meta: entity @dto @expose(10)",
                "    fields: { id: long @id }",
                "dto:",
                "  View:",
                "    fields: { a: string }",
                "port:",
                "  Pay:",
                "    methods: { pay: { return: string } }",
                "  view:",
                "    methods: { pay: { return: string } }");
        write(
                "shop/b.yml",
                "enumeration:",
                "  kind:",
                "    { fields: { code: string }, enum: { A: a, a: b } }",
                "  ADDRESS:",
                "    { fields: { code: string }, enum: { A: a } }",
                "dto:",
                "  VIEW:",
                "    fields: { a: string }",
                "  view:",
                "    fields: { a: string }",
                "port:",
                "  PAY:",
                "    methods: { pay: { return: string }, Pay: { return: string } }");
        String b = " in " + BLUEPRINT + "shop/b.yml:";
        // Not said of the DTOs and services of the two orders, nor of a DTO and a port, which are in two packages.
        assertSaid(
                "shop/a.yml:2: [shop] entity Order here and entity order on line 10" + ONE_FILE
                        + "io.acme.shop.domain.model.Order" + LEFT,
                "shop/a.yml:5: [shop] entity Kind here and enum kind" + b + "2" + ONE_FILE
                        + "io.acme.shop.domain.model.Kind" + LEFT,
                "shop/a.yml:7: [shop] entity Address here and enum ADDRESS" + b + "4" + ONE_FILE
                        + "io.acme.shop.domain.model.Address" + LEFT,
                "shop/a.yml:14: [shop] DTO View here and DTO VIEW" + b + "7" + ONE_FILE
                        + "io.acme.shop.application.dto.View" + LEFT,
                "shop/a.yml:14: [shop] DTO View here and DTO view" + b + "9" + ONE_FILE
                        + "io.acme.shop.application.dto.View" + LEFT,
                "shop/a.yml:17: [shop] port Pay here and port PAY" + b + "12" + ONE_FILE
                        + "io.acme.shop.application.port.out.Pay" + LEFT);
        // A TypeScript client has no file for an entity: its DTOs are said.
        write(
                "shop/a.yml",
                "entity:",
                "  Order:",
                "    meta: entity @dto",
                "    fields: { id: long @id, Id: long }",
                "  order:",
                "    meta: entity @dto",
                "    fields: { id: long @id }");
        write("shop/b.yml", "");
        System.setProperty("elasticore.rules.ts", "true");
        assertSaid(
                "shop/a.yml:2: [shop] OrderDTO of Order here and orderDTO of order on line 5" + ONE_FILE + "OrderDTO.ts"
                        + LEFT,
                "shop/a.yml:2: [shop] OrderKeyDTO of Order here and orderKeyDTO of order on line 5" + ONE_FILE
                        + "OrderKeyDTO.ts" + LEFT,
                "shop/a.yml:2: [shop] OrderSrchDTO of Order here and orderSrchDTO of order on line 5" + ONE_FILE
                        + "OrderSrchDTO.ts" + LEFT);
    }

    /** The names an entity is generated with are files too. */
    @Test
    public void aNameAnEntityIsGeneratedWithIsSaid() throws IOException {
        String dto = "io.acme.shop.application.dto.";
        String are = " are written as one file, ";
        write(
                "shop/a.yml",
                "entity:",
                "  Order:",
                "    meta: entity @dto @searchResult @expose(10)",
                "    fields: { id: long @id }",
                "    commands:",
                "      ship: { box: string }",
                "      Ship: { bag: string }",
                "      close:",
                "      Close:",
                "  Item:",
                "    fields: { id: long @id }",
                "  Plain:",
                "    fields: { id: long @id }",
                "dto:",
                "  OrderDto:",
                "    meta: dto @template(Order)",
                "  OrderSrchDto:",
                "    fields: { a: string }",
                "  OrderResultDto:",
                "    fields: { a: string }",
                "  OrderKeyDTO:",
                "    fields: { mine: string }",
                "  ItemView:",
                "    meta: dto @template(shop:Item[id])",
                "  itemKeyDTO:",
                "    fields: { a: string }",
                "  PlainDto:",
                "    fields: { a: string }",
                "  PlainSearch:",
                "    meta: dto @searchable @template(Plain)",
                "  PlainKeyDto:",
                "    fields: { a: string }");
        assertSaid(
                "shop/a.yml:15: [shop] DTO OrderDto here and OrderDTO of Order on line 2" + ONE_FILE + dto + "OrderDto"
                        + LEFT,
                "shop/a.yml:17: [shop] DTO OrderSrchDto here and OrderSrchDTO of Order on line 2" + ONE_FILE + dto
                        + "OrderSrchDto" + LEFT,
                "shop/a.yml:19: [shop] DTO OrderResultDto here and OrderResultDTO of Order on line 2" + ONE_FILE + dto
                        + "OrderResultDto" + LEFT,
                // Written after the declared one, over it.
                "shop/a.yml:21: [shop] DTO OrderKeyDTO here and OrderKeyDTO of Order on line 2" + are + dto
                        + "OrderKeyDTO" + LEFT,
                "shop/a.yml:25: [shop] DTO itemKeyDTO here and ItemKeyDTO of Item on line 10" + ONE_FILE + dto
                        + "itemKeyDTO" + LEFT,
                "shop/a.yml:6: [shop] OrderShipCommand of Order.ship here and OrderShipCommand of Order.Ship on line 7"
                        + are + dto + "OrderShipCommand" + LEFT);
        // Two entities with one name between them.
        write(
                "shop/a.yml",
                "entity:",
                "  Order:",
                "    meta: entity @dto @service",
                "    fields: { id: long @id }",
                "  OrderSrch:",
                "    meta: entity @dto",
                "    fields: { id: long @id }",
                "  OrderCore:",
                "    meta: entity @expose",
                "    fields: { id: long @id }");
        assertSaid(
                "shop/a.yml:2: [shop] OrderSrchDTO of Order here and OrderSrchDTO of OrderSrch on line 5" + are + dto
                        + "OrderSrchDTO" + LEFT,
                "shop/a.yml:2: [shop] OrderCoreService of Order here and OrderCoreService of OrderCore on line 8" + are
                        + "io.acme.shop.application.OrderCoreService" + LEFT);
    }

    /** Two domains with one package between them. */
    @Test
    public void namesOfTwoDomainsInOnePackageAreSaid() throws IOException {
        String[] shared = {
            "elasticore:",
            "  config:",
            "    domainName: crm",
            "    mode: jpa",
            "  namespace:",
            "    dto: io.acme.dto",
            "    port: io.acme.port"
        };
        write("crm/env.yml", shared);
        write("shop/env.yml", String.join("\n", shared).replace("crm", "shop"));
        String[] model = {
            "dto:",
            "  View:",
            "    fields: { a: string }",
            "  Same:",
            "    fields: { a: string }",
            "port:",
            "  Pay:",
            "    methods: { pay: { return: string } }"
        };
        write("crm/a.yml", model);
        write("shop/a.yml", String.join("\n", model).replace("View", "view"));
        // Same: the run says of a type that two domains have it.
        assertSaid(
                "shop/a.yml:2: [shop] DTO view here and DTO View in " + BLUEPRINT + "crm/a.yml:2" + ONE_FILE
                        + "io.acme.dto.view" + LEFT,
                "shop/a.yml:7: [shop] port Pay here and port Pay in " + BLUEPRINT + "crm/a.yml:7"
                        + " are written as one file, io.acme.port.Pay" + LEFT);
    }

    @Test
    public void twoDomainsOfOneNameAndPackageAreSaid() throws IOException {
        write(
                "shop2/env.yml",
                "elasticore:",
                "  config:",
                "    mode: jpa",
                "    domainName: shop",
                "  namespace:",
                "    base: io.acme.shop");
        String said =
                " - what is named after the domain, and what both declare, is written into one file and left once; give"
                        + " each a name and packages of its own";
        assertSaid("shop2/env.yml:4: [shop] env.yml config.domainName is the name of two domains, here and in "
                + BLUEPRINT + "shop/env.yml:3" + said);
        // One of them named by its folder.
        write("shop/env.yml", "elasticore:", "  config:", "    mode: jpa", "  namespace:", "    base: io.acme.shop");
        assertSaid("shop2/env.yml:4: [shop] env.yml config.domainName is the name of two domains, here and in "
                + BLUEPRINT + "shop" + said);
        // Packages of their own: nothing is written twice.
        write(
                "shop2/env.yml",
                "elasticore:",
                "  config:",
                "    mode: jpa",
                "    domainName: shop",
                "  namespace:",
                "    base: io.acme.other");
        assertSaid();
    }

    /** What the DSL means by one name in two places stays as it was. */
    @Test
    public void whatIsMeantToBeWrittenTwiceIsNotSaid() throws IOException {
        domain("crm", "");
        write("crm/a.yml", "entity:", "  Member:", "    fields: { id: long @id }");
        write(
                "shop/a.yml",
                "entity:",
                "  Order:",
                "    meta: entity @dto @expose(10)",
                "    fields:",
                "      id: long @id",
                "      status: Status",
                "    commands:",
                "      ship: { status: string }",
                "    states:",
                "      status: { initial: NEW, ship: NEW -> NEW }",
                "  Member:",
                "    fields: { id: long @id }",
                "enumeration:",
                "  Status:",
                "    fields: { status: string }",
                "    enum: { NEW: n }",
                "other: { a: 1, a: 2 }",
                "other: { a: 1 }");
        write(
                "shop/b.yml",
                "dto:",
                "  OrderDTO:",
                "    meta: dto @template(Order)",
                "    fields: { status: string }",
                "repository:",
                "  Order:",
                "    methods:",
                "      - id: one",
                "        name: findByStatus",
                "      - id: two",
                "        name: findByStatus",
                "metrics:",
                "  Order: count(Order)");
        assertSaid();
        // A model file of the domain that resource: names as well is one file, not two.
        write(
                "shop/env.yml",
                "elasticore:",
                "  config:",
                "    domainName: shop",
                "    mode: jpa",
                "    resource:",
                "      - "
                        + new File(tmp.toFile(), BLUEPRINT + "shop/../shop/a.yml")
                                .getAbsolutePath()
                                .replace('\\', '/'),
                "  namespace:",
                "    base: io.acme.shop");
        assertSaid();
    }

    /** A shared model is read before the domain's files and again after them: it is the one that is kept, of each kind. */
    @Test
    public void ofANameASharedModelDeclaresTooTheSharedOneIsKept() throws IOException {
        write(
                "shop/env.yml",
                "elasticore:",
                "  config:",
                "    domainName: shop",
                "    mode: jpa",
                "    resource:",
                "      - https://shared.example.com/models.yml",
                "  namespace:",
                "    base: io.acme.shop");
        String[] shared = {
            "entity:",
            "  Order:",
            "    fields: { id: long @id, shared: string }",
            "dto:",
            "  View:",
            "    fields: { shared: string }"
        };
        write("shop/_resource/model-1.yml", shared);
        write("shop/order.yml", String.join("\n", shared).replace("shared:", "own:"));
        String in = ", here and in " + BLUEPRINT + "shop/_resource/model-1.yml:";
        // Without the network: the copy of the last download is read.
        ConsoleLog.setValidationMode(true);
        try {
            assertSaid(
                    "shop/order.yml:2: [shop] entity Order is declared twice" + in + "2 - the entity is the one in"
                            + " model-1.yml, without the fields of this one; rename one, or write them as one",
                    "shop/order.yml:5: [shop] DTO View is declared twice" + in
                            + "5 - the one in model-1.yml is used and"
                            + " this one is not, nor what is under it; rename one, or write them as one");
            ECoreModel model = BlueprintLoader.load(new File(tmp.toFile(), BLUEPRINT).getPath())
                    .allModels()
                    .get(0);
            assertEquals(
                    "shared",
                    model.getEntityModels().getItems().get(0).getItems().get(1).getName());
            assertEquals(
                    "shared",
                    model.getDataTransferModels()
                            .getItems()
                            .get(0)
                            .getItems()
                            .get(0)
                            .getName());
        } finally {
            ConsoleLog.setValidationMode(false);
        }
    }

    /** The 2.x generator fails a build on a DSL warning, and this DSL built there: it is printed and not counted. */
    @Test
    public void theTwoXGeneratorSaysItWithoutFailing() throws Exception {
        BaseFieldType.ruleEngineTypes(false);
        write(
                "shop/a.yml",
                "enumeration:",
                "  Kind:",
                "    { fields: { code: string }, enum: { A: a } }",
                "metrics:",
                "  all: count(Order)",
                "  all: count(Item)");
        write(
                "shop/b.yml",
                "enumeration:",
                "  Kind:",
                "    { fields: { code: string }, enum: { A: a } }",
                "metrics:",
                "  all: count(Order)");
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        List<String> stored;
        try {
            System.setOut(new PrintStream(bytes, true, "UTF-8"));
            stored = load();
        } finally {
            System.setOut(out);
        }
        String log = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(
                log.contains(BLUEPRINT + "shop/a.yml:2: [shop] enum Kind is declared twice, here and in " + BLUEPRINT
                        + "shop/b.yml:2 - the one in b.yml is used"),
                log);
        assertTrue(
                log.contains(BLUEPRINT + "shop/a.yml:5: [shop] metric all is declared twice, here and on line 6"), log);
        // A metric in two files failed it before, and does.
        assertEquals(
                Collections.singletonList(
                        BLUEPRINT + "shop/b.yml:5: [shop] metric all is declared twice; the first is kept."),
                stored);
    }

    /** Only a run of a generator says it, and a second load of the same model in it does not say it again. */
    @Test
    public void aModelAnApplicationLoadsIsNotChecked() throws IOException {
        write(
                "shop/a.yml",
                "enumeration:",
                "  Kind:",
                "    { fields: { code: string }, enum: { A: a } }",
                "  Kind:",
                "    { fields: { code: string }, enum: { A: a } }");
        String blueprint = new File(tmp.toFile(), BLUEPRINT).getPath();
        BlueprintLoader.load(blueprint);
        assertEquals(Collections.emptyList(), ConsoleLog.storedLogs("DSL_WARN"));
        assertEquals(1, load().size());
        BlueprintLoader.load(blueprint);
        DslLocations.start(tmp.toFile().getAbsolutePath());
        BlueprintLoader.load(blueprint);
        assertEquals(1, ConsoleLog.storedLogs("DSL_WARN").size());
    }

    // ---- helpers ----------------------------------------------------------------------

    /** Loads the blueprint and expects these warnings and no other of their kind, whatever their order. */
    private void assertSaid(String... expected) {
        List<String> said = new ArrayList<String>();
        for (String line : load()) {
            if (line.matches("(?s).*( twice|as one file|the name of two domains).*")) said.add(line);
        }
        List<String> all = new ArrayList<String>();
        for (String line : expected) all.add(BLUEPRINT + line);
        Collections.sort(all);
        Collections.sort(said);
        assertEquals(String.join("\n", all), String.join("\n", said));
    }

    private List<String> load() {
        ConsoleLog.clear();
        DslLocations.start(tmp.toFile().getAbsolutePath());
        BlueprintLoader.load(new File(tmp.toFile(), BLUEPRINT).getPath());
        return ConsoleLog.storedLogs("DSL_WARN");
    }

    private void domain(String name, String config) throws IOException {
        write(
                name + "/env.yml",
                "elasticore:",
                "  config:",
                "    domainName: " + name,
                "    mode: jpa" + config,
                "  namespace:",
                "    base: io.acme." + name);
    }

    private void write(String path, String... lines) throws IOException {
        bytes(path, String.join("\n", Arrays.asList(lines)) + "\n");
    }

    private void bytes(String path, String text) throws IOException {
        File f = new File(tmp.toFile(), BLUEPRINT + path);
        assertTrue(f.getParentFile().isDirectory() || f.getParentFile().mkdirs());
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }
}
