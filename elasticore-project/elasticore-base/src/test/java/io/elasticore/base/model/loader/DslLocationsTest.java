package io.elasticore.base.model.loader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.elasticore.base.model.pub.rules.verify.BlueprintLoader;
import io.elasticore.base.util.ConsoleLog;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The file and line a DSL warning points at, looked up from its text (issue 527) - or none where it is not certain. */
public class DslLocationsTest {

    private static final String BLUEPRINT = "src/main/resources/blueprint/";

    @TempDir
    Path tmp;

    @BeforeEach
    @AfterEach
    void reset() {
        DslLocations.stop();
        ConsoleLog.clear();
    }

    /** One line of each kind, among the comments, blank lines and long texts that move the lines below them. */
    private static final String SHOP = lines(
            "# The shop's model",
            "",
            "entity:",
            "  # what a customer buys",
            "  Order:",
            "    meta: entity @root @expose(20)",
            "          @access(read=owner, create=user)",
            "    desc: |",
            "      An order,",
            "        status: not a key, a text",
            "",
            "      and its lines.",
            "    fields:",
            "      orderId: long @id",
            "",
            "      \"status\": OrderStatus   # the lifecycle's",
            "      'note': string(200) @s(like)",
            "      reason: string(20)",
            "      memo: >-",
            "        string(10)",
            "        @serch(like)",
            "      total: money @count(Item.order)",
            "    commands:",
            "      cancel: { reason: string(100) }",
            "      ship:",
            "        courier: string(20) @requird",
            "    states:",
            "      status:",
            "        initial: NEW",
            "        ship: NEW -> SHIPPED",
            "        close: NEW",
            "  Member:",
            "    fields:",
            "      memberId: long @id",
            "",
            "enumeration:",
            "  OrderStatus:",
            "    meta: enum @db(code)",
            "    fields:",
            "      code: string(3)",
            "      name_ko: string(20)",
            "    enum:",
            "      NEW: N, new",
            "      SHIPPED: S, shipped",
            "",
            "metrics:",
            "  revenue: sum(Order.total) -- Revenue",
            "",
            "port:",
            "  Payment:",
            "    meta: port",
            "    methods:",
            "      pay:",
            "        input: OrderDTO",
            "",
            "repository:",
            "  Order:",
            "    methods:",
            "      - id: findByNote",
            "        return: List<Order>",
            "      - id: byStatus",
            "        name: findByStatus",
            "",
            "domainService:",
            "  Pricing:",
            "    uses: Order",
            "");

    private static final String VIEWS = lines(
            "dto:",
            "  OrderView:",
            "    meta: dto @template(Order[note, status])",
            "    fields:",
            "      total: decimal @dtype(int)",
            "  OrderFind:",
            "    meta: dto @searchable(entity=Order, pageSize=10) @sort(note)",
            "    fields:",
            "      note: string @search(likee)",
            "      words: string @search(words:note, reason)",
            "      total: string @ref(member.pin)",
            "");

    @Test
    public void aWarningAboutAFieldPointsAtItsLine() throws IOException {
        shop();
        assertLine("shop/model/order.yml", 16, "[shop] Order.status: unresolved type 'OrderStatuss' - no match");
        assertLine("shop/model/order.yml", 17, "[Shop] Order.note @search(like) is said of a field in quotes");
        // A value over several lines is where its key is, and moves none below it.
        assertLine("shop/model/order.yml", 19, "[shop] Order.memo: @serch is not an annotation ElastiCORE reads");
        assertLine("shop/model/order.yml", 22, "[shop] Order.total: @count( is not closed");
        // The domain written before the entity, or no domain at all.
        assertLine("shop/model/order.yml", 22, "[elcore3] Shop.Order.total: mode: mybatis reads no such thing");
        assertLine("shop/model/order.yml", 22, "Order.total: the type says length 3");
        // The domain named again as the entity.
        assertLine("shop/model/order.yml", 22, "[Order] Order.total: @count(Item.order) names no option");
        assertLine(
                "shop/model/order.yml", 22, "[Shop] @count of Item rows (Order.total) is not kept under mode: mybatis");
        assertLine("shop/model/order.yml", 22, "[elcore3] ddl: Order.total: no column type for money - left out");
        // The code the line stands for is quoted, not a word of the DSL.
        assertLine(
                "shop/model/order.yml",
                22,
                "[Order] Order.total: @io.acme.Mask(io.acme.MaskType.X) - X changes nothing");
        // More than the field is named: the first of the path is on the line.
        assertLine("shop/model/order.yml", 16, "[shop] Order.status.name: is too long");
    }

    @Test
    public void aWarningAboutADeclarationPointsAtItsMetaLineOrItsName() throws IOException {
        shop();
        assertLine("shop/model/order.yml", 6, "[shop] Order meta: @expose is on it");
        assertLine("shop/model/order.yml", 6, "[Shop] Order @access: 'x' is not operation=level");
        assertLine("shop/model/order.yml", 6, "[Order] @expose(size=1): @expose takes pageSize=N");
        assertLine("shop/model/order.yml", 6, "[Shop] Order declares @access, which the rules do not enforce");
        assertLine("shop/model/order.yml", 22, "[Shop] Order @count(Item.order) is on one field of it");
        assertLine("shop/model/order.yml", 5, "[Shop] Order: the table order is a reserved word");
        assertLine("shop/model/order.yml", 5, "[Shop] Order has no @owner, and its parent's is not inherited");
        assertLine("shop/model/order.yml", 5, "[Shop] the search of Order answers with no DTO of this model");
        assertLine("shop/model/order.yml", 32, "[shop] Member: unresolved @extend parent 'Person'");
        assertLine(
                "shop/model/order.yml", 32, "[shop] duplicate type 'Member' is defined in multiple domains: shop, crm");
        assertLine(
                "shop/model/order.yml",
                32,
                "[shop] duplicate type 'MemberDTO' is defined in multiple domains: shop, crm");
        assertLine(
                "shop/model/order.yml",
                25,
                "[shop] duplicate type 'OrderShipCommand' is defined in multiple domains: shop, crm");
    }

    @Test
    public void aLifecycleACommandAnEnumAMetricAPortAndARepositoryPointAtTheirLines() throws IOException {
        shop();
        assertLine(
                "shop/model/order.yml", 28, "[Shop] Order states.status names NEWW, which OrderStatus does not have");
        assertLine("shop/model/order.yml", 28, "[Shop] Order states names status, which is not an enum of the model");
        assertLine(
                "shop/model/order.yml",
                31,
                "[Order] states.status.close: 'NEW' is not FROM -> TO; the move is left out.");
        assertLine("shop/model/order.yml", 31, "[Shop] Order states.status.close: written only for a root");
        assertLine("shop/model/order.yml", 25, "[Shop] Order.ship: states.status moves it");
        // close: a command commands: leaves out, declared by its move.
        assertLine("shop/model/order.yml", 31, "[Shop] Order.close is a move of states:, but it still has the stub");
        assertLine("shop/model/order.yml", 26, "[shop] Order.ship(courier): @requird is not an annotation");
        assertLine("shop/model/order.yml", 25, "[Shop] Order.ship(a, b): the generated move does not keep a");
        assertLine("shop/model/order.yml", 26, "[shop] OrderShipCommand.courier: unresolved type 'x'");
        assertLine("shop/model/order.yml", 25, "[shop] OrderShipCommand: said of the whole command");

        assertLine(
                "shop/model/order.yml", 44, "[shop] enum OrderStatus.SHIPPED: field 'code' value 'SHPD' is too long");
        assertLine(
                "shop/model/order.yml", 41, "[shop] enum OrderStatus: column 'name_ko' is not a translation of 'name'");
        assertLine("shop/model/order.yml", 43, "enum OrderStatus: column 'name_ko' of NEW is 3, which is not a string");
        assertLine("shop/model/order.yml", 37, "[Shop] OrderStatus: with enumInputByName two constants mean both");
        assertLine("shop/model/order.yml", 43, "[Shop] OrderStatus.NEW cannot be named in @access: a level");

        assertLine(
                "shop/model/order.yml",
                47,
                "[ossie] [shop] metric revenue: Order has no field totals; it is left out.");
        assertLine("shop/model/order.yml", 46, "[shop] metrics: is a list of name: line entries; it is left out.");
        assertLine("shop/model/order.yml", 50, "[Shop] shop.Payment sends OrderDTO, and leaves out note");
        assertLine("shop/model/order.yml", 53, "[elcore3] port shop.Payment.pay returns no row");
        assertLine(
                "shop/model/order.yml",
                59,
                "[Shop] repository Order.findByNote: a native projection cannot be counted");
        assertLine("shop/model/order.yml", 61, "[elcore3] Shop repository Order.findByStatus reads no such field");
        assertLine(
                "shop/model/order.yml", 57, "[Shop] repository Order: under mode: mongo the queries are not written");
        assertLine("shop/model/order.yml", 57, "[repository] Order: no 'methods' list, so nothing is generated");
        assertLine("shop/model/order.yml", 65, "[shop] domainService Pricing is no longer read since 3.1");
        assertLine("shop/model/order.yml", 64, "[shop] domainService: is no longer read since 3.1");
    }

    @Test
    public void aDtoPointsAtItsOwnLineAndAGeneratedOneAtItsEntitys() throws IOException {
        shop();
        assertLine("shop/model/views.yml", 5, "[shop] OrderView.total @dtype(int) is not used: a decimal does not");
        assertLine("shop/model/views.yml", 3, "[shop] OrderView: @template(Order[note, status]): names no field");
        assertLine(
                "shop/model/views.yml", 7, "[shop] @sort(note) of OrderFind orders by note, which no response shows");
        assertLine("shop/model/order.yml", 5, "[shop] @sort(note) of Order orders by note, which is kept encrypted");
        // Not a field of the DTO: the entity its @template names has it.
        assertLine("shop/model/order.yml", 17, "[shop] OrderView.note: a list of values is left out");
        assertLine("shop/model/order.yml", 16, "[shop] OrderSrchDTO.status: unresolved type 'x'");
        assertLine("shop/model/order.yml", 16, "[shop] OrderDTO.status: unresolved type 'x'");
        assertLine("shop/model/order.yml", 6, "[Shop] OrderDTO @expose of the entity it is made from");
        // Said of the entity, on a line only the search DTO has.
        assertLine(
                "shop/model/views.yml",
                10,
                "[Shop] Order.words @search(words: ...): x - y, so the search does not look");
        // Both have @search on note: the line with the condition the warning quotes, by any of its names.
        assertLine("shop/model/views.yml", 9, "[Shop] Order.note @search(likee) is not a search condition");
        assertLine("shop/model/order.yml", 17, "[Shop] Order.note @search(like) is not a search condition");
        assertLine(
                "shop/model/views.yml",
                11,
                "[Shop] Order DTO field total is left out: @ref(member.pin) reads a @password");
    }

    /** Any letter Java takes in a name, and no name out of the "--" text, whatever it says. */
    @Test
    public void aNameInAnyScriptHasALine() throws IOException {
        domain("shop");
        write(
                "shop/model.yml",
                lines(
                        "entity:",
                        "  고객:",
                        "    meta: entity @root @expose(20) -- 고객.이름 설명",
                        "    fields:",
                        "      고객번호: long @id -- 이름 @search(like) 로 찾는다",
                        "      이름: \"string(20) @search(like) -- 주소: 설명\"",
                        "      이름2: string(20) -- 이름 다음",
                        "      상태: 고객상태",
                        "      total: decimal @count(주문.고객)",
                        "    commands:",
                        "      발송: { 택배사: string(20) }",
                        "    states:",
                        "      상태:",
                        "        initial: 신규",
                        "        완료: 신규 -> 완료",
                        "  Größe:",
                        "    fields:",
                        "      größeId: long @id",
                        "enumeration:",
                        "  고객상태:",
                        "    fields:",
                        "      코드: string(3)",
                        "    enum:",
                        "      신규: N",
                        "      완료: D",
                        "metrics:",
                        "  매출: count(고객)",
                        "port:",
                        "  결제:",
                        "    methods:",
                        "      승인: { return: string }",
                        "repository:",
                        "  고객:",
                        "    methods:",
                        "      - id: findBy이름",
                        ""));
        load();
        assertLine("shop/model.yml", 6, "[shop] 고객.이름: unresolved type 'x'");
        assertLine("shop/model.yml", 7, "[shop] 고객.이름2: unresolved type 'x'");
        assertLine("shop/model.yml", 6, "[Shop] 고객.이름 @search(like) is said of a field in quotes");
        assertLine("shop/model.yml", 6, "[고객] 고객.이름: the entity in the brackets");
        assertLine("shop/model.yml", 6, "[elcore3] Shop.고객.이름: the domain in front");
        assertLine("shop/model.yml", 3, "[shop] 고객 @expose: is on the meta line");
        assertLine("shop/model.yml", 2, "[shop] 고객: the entity");
        assertLine("shop/model.yml", 2, "[shop] the search of 고객 answers with no DTO");
        assertLine("shop/model.yml", 2, "[shop] duplicate type '고객DTO' is defined in multiple domains: shop, crm");
        assertLine("shop/model.yml", 6, "[shop] 고객SrchDTO.이름: of a generated DTO");
        assertLine("shop/model.yml", 9, "[Shop] @count of 주문 rows (고객.total) is not kept");
        assertLine("shop/model.yml", 11, "[shop] 고객.발송(택배사): of a command");
        assertLine("shop/model.yml", 11, "[shop] 고객발송Command.택배사: of its DTO");
        assertLine("shop/model.yml", 13, "[Shop] 고객 states.상태 names 신규, which is no constant");
        assertLine("shop/model.yml", 15, "[고객] states.상태.완료: is a move");
        assertLine("shop/model.yml", 18, "[shop] Größe.größeId: is not ASCII either");
        assertLine("shop/model.yml", 25, "[shop] enum 고객상태.완료: field '코드' is too long");
        assertLine("shop/model.yml", 22, "[shop] enum 고객상태: column '코드' is not a translation");
        assertLine("shop/model.yml", 27, "[ossie] [shop] metric 매출: no such field");
        assertLine("shop/model.yml", 31, "[elcore3] port shop.결제.승인 returns no row");
        assertLine("shop/model.yml", 35, "[Shop] repository 고객.findBy이름: reads no such field");
        // A name ends where it did: what follows it is no part of it, and a part of one is no name.
        none("[shop] 고객.이: is no field");
        none("[shop] 고객.이름3: is no field");
        none("[shop] 고: is no entity");
        none("[shop] 고객상: is no enum");
        // What stands after "--" alone.
        none("[shop] 고객.설명: is no field");
        none("[shop] 고객.주소: is no field");
        none("[shop] 이름: is no entity");
        none("설명: 고객.이름 is said later in the sentence");
    }

    @Test
    public void aSettingPointsAtTheEnvFileThatHasIt() throws IOException {
        write("env.yml", lines("elasticore:", "  config:", "    testCode: maybe", "    maxPageSize: many", ""));
        domain(
                "shop",
                "    testCode: ",
                "    # the reference's column",
                "    referenceColumn: fk",
                "    publisher:",
                "      rules: { java: x }");
        load();
        assertLine("shop/env.yml", 9, "[shop] referenceColumn: fk is read by architecture = 'ddd' only");
        assertLine("shop/env.yml", 11, "[shop] publisher.rules has a key no run reads: java");
        assertLine("shop/env.yml", 5, "[shop] mode jpa is not written");
        assertLine("shop/env.yml", 9, "[shop] Order: config: referenceColumn: is not in the skeleton");
        assertLine("env.yml", 4, "[shop] env.yml config.maxPageSize=many: maxPageSize is a whole number");
        // No value in the domain's file: the root's is the one read.
        assertLine("env.yml", 3, "[shop] testCode: 'maybe' is not a value it takes");
        assertLine("shop/env.yml", 13, "[shop] namespace.base (io.acme.shop) is not a package");
        none("[shop] nothing.like: this is set");
        none("[elcore3] mode jpa of no domain in particular");
    }

    @Test
    public void whatIsNotCertainHasNoLocation() throws IOException {
        shop();
        domain("crm");
        write(
                "crm/model.yml",
                lines(
                        "entity:",
                        "  Member:",
                        "    fields:",
                        "      memberId: long @id",
                        "  Order:",
                        "    fields:",
                        "      total: string",
                        ""));
        load();
        // Two domains have it, and the text says which only sometimes.
        none("Member: is said of no domain");
        assertLine("crm/model.yml", 2, "[crm] Member: is said of one");
        none("[Member] Member.memberId: is in both");
        // An annotation the line does not have: said of something else of that name.
        none("[shop] Order.reason @default is not used");
        none("[crm] Order.total: @count(Item.order) is not kept");
        // No such domain, declaration, field, command, constant, method or metric.
        for (String text : new String[] {
            "[store] Order.total: is in no domain of this name",
            "[shop] Orders.total: is no entity",
            "[shop] Order.totals: is no field",
            "[shop] Order states.state.ship: is no lifecycle",
            "[shop] enum OrderStatus.GONE: is no constant",
            "[shop] repository Order.findAll: is no query",
            "[ossie] [shop] metric profit: is no metric",
            "[Member] @expose(20): is on no meta line",
            "[shop] @onDelete on references to Order is not carried out",
            "[Shop] @count of Item rows (Order.total, Order.reason) is not kept",
            "@label(x=y): a key=value key is not a language tag",
            "[elcore3] ddl: the sources cannot be laid out",
            "src/main/java/io/acme/Order.java is yours and does not serve GET /{id}",
            "[shop] Order, Member are @expose but namespace.control is not set",
            "Order" + ", of a sentence",
            ""
        }) {
            none(text);
        }
        assertNull(DslLocations.located(null));
    }

    /** The loader keeps the last entity and enum of a name, and the first DTO and metric: the line is that one's. */
    @Test
    public void ofANameSeveralFilesDeclareTheLineIsTheOneTheLoaderKeeps() throws IOException {
        domain("shop");
        write(
                "shop/a.yml",
                lines(
                        "entity:",
                        "  Order:",
                        "    fields:",
                        "      id: long @id",
                        "      old: string",
                        "dto:",
                        "  View:",
                        "    fields:",
                        "      x: string",
                        "metrics:",
                        "  all: count(Order)",
                        ""));
        write(
                "shop/b.yml",
                lines(
                        "entity:",
                        "  Item: ",
                        "    fields:",
                        "      itemId: long @id",
                        "  Order:",
                        "    fields:",
                        "      x: long",
                        "      id: long @id",
                        "dto:",
                        "  View:",
                        "    fields:",
                        "      y: string",
                        "      x: string",
                        "metrics:",
                        "  all: sum(Order.x)",
                        ""));
        load();
        assertLine("shop/b.yml", 8, "[shop] Order.id: of the entity generated");
        none("[shop] Order.old: is not in the entity generated");
        assertLine("shop/a.yml", 9, "[shop] View.x: of the DTO generated");
        none("[shop] View.y: is not in the DTO generated");
        assertLine("shop/a.yml", 11, "[ossie] [shop] metric all: of the metric kept");
        // While a file is read, its own: the entry it takes the place of has a line too.
        String a = new File(tmp.toFile(), BLUEPRINT + "shop/a.yml").getAbsolutePath();
        DslLocations.reading(a);
        assertLine("shop/a.yml", 5, "[shop] Order.old: said while a.yml is read");
        assertLine("shop/a.yml", 4, "Order.id: said while a.yml is read");
        DslLocations.reading(null);
        // A key written twice in one file: the last, as YAML is read.
        write(
                "shop/a.yml",
                lines(
                        "entity:",
                        "  Item:",
                        "    fields:",
                        "      itemId: long @id",
                        "  Item:",
                        "    fields:",
                        "      itemId: long @id",
                        "      name: string",
                        ""));
        write("shop/b.yml", "");
        load();
        assertLine("shop/a.yml", 7, "[shop] Item.itemId: of the last");
    }

    @Test
    public void whatTheLoaderSaysIsLocatedInTheFileItReads() throws IOException {
        domain("crm");
        write(
                "crm/customer.yml",
                lines(
                        "entity:",
                        "  Customer:",
                        "    meta: entity",
                        "    fields:",
                        "      customerId: long @id",
                        "      name: string @ManyToOne",
                        ""));
        domain("shop");
        write(
                "shop/customer.yml",
                lines(
                        "",
                        "entity:",
                        "  Customer:",
                        "    meta: entity",
                        "    fields:",
                        "      customerId: long @id @label(title=No) -- key",
                        "      name: string @ManyToOne",
                        "      state: string @Wrong!",
                        "    commands:",
                        "      move:",
                        "        reason: string @Wrong!",
                        "metrics: none",
                        ""));
        load();
        List<String> said = ConsoleLog.storedLogs("DSL_WARN");
        // The same words in both domains, and no domain in them.
        assertTrue(
                said.stream().anyMatch(w -> w.startsWith(BLUEPRINT + "crm/customer.yml:6: Customer.name: rel")),
                said.toString());
        assertTrue(
                said.stream().anyMatch(w -> w.startsWith(BLUEPRINT + "shop/customer.yml:7: Customer.name: rel")),
                said.toString());
        assertTrue(
                said.stream().anyMatch(w -> w.startsWith(BLUEPRINT + "shop/customer.yml:8: Customer.state: inv")),
                said.toString());
        // A command's parameter, which the loader names as a field.
        assertTrue(
                said.stream().anyMatch(w -> w.startsWith(BLUEPRINT + "shop/customer.yml:11: Customer.reason: inv")),
                said.toString());
        // Neither an entity nor a field in the text, only what is written on the line.
        assertTrue(
                said.stream().anyMatch(w -> w.startsWith(BLUEPRINT + "shop/customer.yml:6: @label(title=No): ")),
                said.toString());
        assertTrue(
                said.stream().anyMatch(w -> w.startsWith(BLUEPRINT + "shop/customer.yml:12: [shop] metrics: is")),
                said.toString());
        // The 2.x generator lists a domain's warnings by the domain they start with.
        assertEquals(1, ConsoleLog.countByPrefix("DSL_WARN", "[shop] metrics:"));
        assertEquals(1, ConsoleLog.printAndRemoveByPrefix("DSL_WARN", "[shop]", "  ", true));
        assertEquals(0, ConsoleLog.countByPrefix("DSL_WARN", "[shop]"));
    }

    /** CRLF, a byte order mark, tabs in texts and two documents' marker move no line. */
    @Test
    public void aFileOfAnyLineEndsHasTheSameLines() throws IOException {
        domain("shop");
        String[] model = {
            "---",
            "# a comment",
            "entity:",
            "",
            "  Order:",
            "    desc: >",
            "      a",
            "",
            "      b",
            "    fields:",
            "      note: \"string(20)",
            "        -- a label \\",
            "        on three lines\"",
            "      status: string",
            ""
        };
        write("shop/crlf.yml", String.join("\r\n", model));
        load();
        assertLine("shop/crlf.yml", 14, "[shop] Order.status: with CRLF");
        write("shop/crlf.yml", "﻿" + String.join("\n", model).replace("---\n", "# 한글\n"));
        load();
        assertLine("shop/crlf.yml", 14, "[shop] Order.status: after a byte order mark");
    }

    @Test
    public void aParentsFieldIsTheParentsLine() throws IOException {
        domain("shop");
        write(
                "shop/base.yml",
                lines(
                        "entity:",
                        "  Base:",
                        "    meta: entity @abstract",
                        "    fields:",
                        "      createdBy: string @createdBy",
                        "  Order:",
                        "    meta: entity @extend(Base)",
                        "    fields:",
                        "      id: long @id",
                        "dto:",
                        "  Line:",
                        "    fields:",
                        "      qty: int",
                        "  BigLine:",
                        "    meta: dto @extend(shop:Line)",
                        "    fields:",
                        "      note: string",
                        ""));
        load();
        assertLine("shop/base.yml", 5, "[shop] Order.createdBy: comes from its parent");
        assertLine("shop/base.yml", 13, "[shop] BigLine.qty: comes from its parent");
    }

    @Test
    public void aModulesFolderIsInFront() throws IOException {
        for (String module : new String[] {"order", "member"}) {
            File dir = new File(tmp.toFile(), module + "/" + BLUEPRINT + "shop");
            assertTrue(dir.mkdirs());
            Files.write(new File(dir, "env.yml").toPath(), env("shop").getBytes(StandardCharsets.UTF_8));
            Files.write(
                    new File(dir, "model.yml").toPath(),
                    ("entity:\n  " + module + "Row:\n    fields:\n      id: long @id\n      same: string\n")
                            .getBytes(StandardCharsets.UTF_8));
        }
        String base = System.getProperty("elasticore.base.path");
        DslLocations.start(tmp.toFile().getAbsolutePath());
        try {
            BlueprintLoader.loadModules(new File(tmp.toFile(), "order").getAbsolutePath() + ","
                    + new File(tmp.toFile(), "member").getAbsolutePath());
        } finally {
            if (base == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", base);
        }
        assertEquals(
                "member/" + BLUEPRINT + "shop/model.yml:5: [shop] memberRow.same: x",
                DslLocations.located("[shop] memberRow.same: x"));
        // A module beside the project is named whole.
        DslLocations.start(new File(tmp.toFile(), "order").getAbsolutePath());
        try {
            BlueprintLoader.loadModules(new File(tmp.toFile(), "member").getAbsolutePath());
        } finally {
            if (base == null) System.clearProperty("elasticore.base.path");
            else System.setProperty("elasticore.base.path", base);
        }
        String outside = DslLocations.located("[shop] memberRow.same: x");
        assertEquals("[shop] memberRow.same: x", DslLocations.textOf(outside));
        assertEquals(5, DslLocations.lineOf(outside));
        assertTrue(new File(DslLocations.fileOf(outside)).isAbsolute(), outside);
        assertTrue(new File(DslLocations.fileOf(outside)).isFile(), outside);
    }

    @Test
    public void nothingIsLocatedOutsideARun() throws IOException {
        shop();
        String text = "[shop] Order.total: x";
        String located = DslLocations.located(text);
        assertEquals(BLUEPRINT + "shop/model/order.yml:22: " + text, located);
        assertEquals(located, DslLocations.located(located), "located once");
        assertEquals(text, DslLocations.textOf(located));
        assertEquals(BLUEPRINT + "shop/model/order.yml", DslLocations.fileOf(located));
        assertEquals(22, DslLocations.lineOf(located));
        assertEquals(text, DslLocations.textOf(text));
        assertNull(DslLocations.fileOf(text));
        assertEquals(0, DslLocations.lineOf(text));
        // Only what is said of the DSL.
        ConsoleLog.storeLog("PUBLISH", text);
        ConsoleLog.storeLog("DSL_NOTICE", text);
        assertEquals(text, ConsoleLog.storedLogs("PUBLISH").get(0));
        assertEquals(located, ConsoleLog.storedLogs("DSL_NOTICE").get(0));

        DslLocations.stop();
        assertEquals(text, DslLocations.located(text));
        // A model loaded by an application, not by a run of the generator, leaves nothing.
        BlueprintLoader.load(new File(tmp.toFile(), BLUEPRINT).getPath());
        assertEquals(text, DslLocations.located(text));
    }

    // ---- helpers ----------------------------------------------------------------------

    private static String lines(String... lines) {
        return String.join("\n", lines);
    }

    private void shop() throws IOException {
        domain("shop");
        write("shop/model/order.yml", SHOP);
        write("shop/model/views.yml", VIEWS);
        load();
    }

    private void load() {
        DslLocations.start(tmp.toFile().getAbsolutePath());
        BlueprintLoader.load(new File(tmp.toFile(), BLUEPRINT).getPath());
    }

    private static String env(String domain, String... config) {
        StringBuilder more = new StringBuilder();
        for (String line : config) more.append(line).append('\n');
        return lines(
                "elasticore:",
                "  enable: true",
                "  config:",
                "    domainName: " + domain,
                "    mode: jpa",
                "    j2ee: jakarta",
                more + "  namespace:",
                "    base: io.acme." + domain,
                "");
    }

    private void domain(String name, String... config) throws IOException {
        write(name + "/env.yml", env(name, config));
    }

    private void write(String path, String text) throws IOException {
        File f = new File(tmp.toFile(), BLUEPRINT + path);
        assertTrue(f.getParentFile().isDirectory() || f.getParentFile().mkdirs());
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertLine(String file, int line, String text) {
        assertEquals(BLUEPRINT + file + ":" + line + ": " + text, DslLocations.located(text));
    }

    private static void none(String text) {
        assertEquals(text, DslLocations.located(text));
    }
}
