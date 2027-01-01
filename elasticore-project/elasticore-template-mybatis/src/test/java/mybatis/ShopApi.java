package mybatis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The generated MyBatis shop, over HTTP and a real database: what a JPA domain
 * answers, a MyBatis one answers the same way. Run on H2 (MyBatisApiTest) and
 * on Oracle, PostgreSQL and SQL Server (ShopApiOn*Test), each on the schema
 * the generator wrote for it.
 */
@SpringBootTest(classes = MyBatisSampleApp.class)
@AutoConfigureMockMvc
public abstract class ShopApi {

    private static final String API = "/api/shop";

    @Autowired
    MockMvc mvc;

    @Autowired
    org.apache.ibatis.session.SqlSessionFactory sessions;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MyBatisSampleApp.StatementCounter statements;

    @Autowired
    io.elasticore.sample.mybatis.shop.application.HandoverService handovers;

    // ---- one row and the rows it points at -----------------------------------

    @Autowired
    io.elasticore.sample.mybatis.shop.infrastructure.persistence.ShopRepositoryHelper tables;

    /** @repository: code of its own reads and writes the table through the helper; no service, no search, no API. */
    @Test
    public void aTableOnlyOurOwnCodeUses() throws Exception {
        io.elasticore.sample.mybatis.shop.infrastructure.persistence.CredentialRepository credentials =
                tables.getCredential();
        io.elasticore.sample.mybatis.shop.domain.model.Credential row =
                new io.elasticore.sample.mybatis.shop.domain.model.Credential();
        row.setUserId("kim-359");
        row.setSecret("first");
        assertEquals(1, credentials.insert(row));
        assertEquals("first", credentials.findById("kim-359").orElseThrow().getSecret());
        row.setSecret("second");
        assertEquals(1, credentials.update(row));
        assertEquals("second", jdbc.queryForObject(
                "SELECT secret FROM credential WHERE user_id = ?", String.class, "kim-359"));
        assertEquals(1, credentials.findAll(null).size());
        assertEquals(1, credentials.deleteById("kim-359"));
        assertEquals(0, credentials.countById("kim-359"));

        perform(get(API + "/credential/kim-359"), 404);
        for (String none : new String[] {
            "application.CredentialCoreService", "application.dto.CredentialSrchDTO",
            "application.dto.CredentialKeyDTO", "adapter.in.web.CredentialController"
        }) {
            org.junit.jupiter.api.Assertions.assertThrows(ClassNotFoundException.class,
                    () -> Class.forName("io.elasticore.sample.mybatis.shop." + none), none);
        }
    }

    @Test
    public void aRowIsReadWithTheRowsItPointsAt() throws Exception {
        long food = id(create("category", "{\"name\":\"Food\"}"), "categoryId");
        long fruit = id(create("category", "{\"name\":\"Fruit\",\"parentCategoryId\":" + food + "}"), "categoryId");
        JsonNode product = create("product", "{\"name\":\"Apple\",\"price\":1200,\"categoryCategoryId\":" + fruit + "}");
        // @genid: the service makes the key, as JPA's @PrePersist did.
        String code = product.get("productCode").asText();
        assertEquals(12, code.length(), product.toString());
        assertEquals(fruit, product.get("categoryCategoryId").asLong(), product.toString());

        JsonNode customer = create("customer", "{\"name\":\"Kim\",\"email\":\"" + unique() + "@a.com\"}");
        // The default of the model, and the creation time JPA's auditing set.
        assertEquals(1, customer.get("grade").asInt(), customer.toString());
        assertFalse(customer.get("joinedAt").isNull(), customer.toString());

        JsonNode order = create("purchaseOrder", order(customer.get("customerId").asLong(), code, "N", 5000, "first"));
        JsonNode read = body(perform(get(API + "/purchaseOrder/" + order.get("orderId").asLong()), 200));
        assertEquals("Kim", read.get("customer").get("name").asText(), read.toString());
        assertEquals("Apple", read.get("product").get("name").asText(), read.toString());
        // A relation of the joined row comes with its key.
        assertEquals(fruit, read.get("product").get("categoryCategoryId").asLong(), read.toString());
        assertEquals("N", read.get("status").asText(), read.toString());
        // The enum is stored by its code, as the JPA converter stores it.
        assertEquals("N", jdbc.queryForObject("SELECT status FROM purchase_order WHERE order_id = ?",
                String.class, order.get("orderId").asLong()));
        assertEquals(0L, read.get("version").asLong(), read.toString());

        // A tree: a category read with its parent.
        JsonNode child = body(perform(get(API + "/category/" + fruit), 200));
        assertEquals("Food", child.get("parent").get("name").asText(), child.toString());
    }

    // ---- an enumeration whose code is a number --------------------------------

    @Autowired
    io.elasticore.sample.mybatis.shop.application.port.out.ErrandDb errands;

    @Test
    public void aNumberCodeIsKeptAndComparedAsText() throws Exception {
        String name = unique();
        long errandId = id(create("errand", "{\"name\":\"" + name + "\",\"urgency\":20}"), "errandId");
        assertEquals(
                "20", jdbc.queryForObject("SELECT urgency FROM errand WHERE errand_id = ?", String.class, errandId));
        assertEquals(
                20,
                body(perform(get(API + "/errand/" + errandId), 200))
                        .get("urgency")
                        .asInt());
        assertEquals(1, total("errand", "{\"name\":\"" + name + "\",\"urgency\":20}"));
        assertEquals(0, total("errand", "{\"name\":\"" + name + "\",\"urgency\":10}"));

        var low = io.elasticore.sample.mybatis.shop.domain.model.Urgency.LOW;
        var high = io.elasticore.sample.mybatis.shop.domain.model.Urgency.HIGH;
        assertEquals(List.of(name), errands.namesOf(high, name));
        assertTrue(errands.namesIn(List.of(low, high)).contains(name));
        assertEquals(1, errands.updateUrgency(name, low));
        assertEquals(
                10,
                body(perform(get(API + "/errand/" + errandId), 200))
                        .get("urgency")
                        .asInt());
        create("errand", "{\"name\":\"" + unique() + "\"}");
    }

    /** A project that made the column a number itself: the same statements write and find it. */
    @Test
    public void aNumberCodeInAColumnThatIsANumber() {
        jdbc.execute("CREATE TABLE own_errand (id INTEGER, urgency INTEGER)");
        try {
            var high = io.elasticore.sample.mybatis.shop.domain.model.Urgency.HIGH;
            assertEquals(1, errands.insertOwn(7L, high));
            assertEquals(20, jdbc.queryForObject("SELECT urgency FROM own_errand", Integer.class));
            assertEquals(List.of(7L), errands.ownOf(high));
            assertEquals(1, errands.insertOwn(8L, null));
            assertEquals(
                    1, jdbc.queryForObject("SELECT COUNT(*) FROM own_errand WHERE urgency IS NULL", Integer.class));
        } finally {
            jdbc.execute("DROP TABLE own_errand");
        }
    }

    /** What a port reads of a table of the project's own: a driver answers a moment or a long value as a class of its own. */
    @Test
    public void aPortReadsTheDatesAndLongValuesOfEveryDatabase() {
        String database = jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>)
                c -> c.getMetaData().getDatabaseProductName());
        boolean oracle = "Oracle".equals(database);
        boolean sqlServer = database.startsWith("Microsoft");
        boolean postgres = "PostgreSQL".equals(database);
        String moment = sqlServer ? "DATETIMEOFFSET" : "TIMESTAMP WITH TIME ZONE";
        String text = sqlServer ? "NVARCHAR(MAX)" : postgres ? "TEXT" : "CLOB";
        String bytes = sqlServer ? "VARBINARY(MAX)" : postgres ? "BYTEA" : "BLOB";
        jdbc.execute("CREATE TABLE own_stint (stint_id INTEGER, work_day DATE, started_at "
                + (sqlServer ? "DATETIME2" : "TIMESTAMP") + ", ended_at " + moment + ", seen_at "
                + (oracle ? "TIMESTAMP WITH LOCAL TIME ZONE" : moment) + ", report " + text + ", photo " + bytes + ")");
        try {
            var day = java.time.LocalDate.of(2026, 10, 3);
            var started = java.time.LocalDateTime.of(2026, 10, 3, 14, 5, 6);
            var ended = java.time.OffsetDateTime.parse("2026-10-03T19:20:30-05:00");
            String report = "A long report. ".repeat(3000);
            byte[] photo = report.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            jdbc.update(
                    "INSERT INTO own_stint (stint_id, work_day, started_at, ended_at, seen_at, report, photo)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?)",
                    1,
                    java.sql.Date.valueOf(day),
                    java.sql.Timestamp.valueOf(started),
                    ended,
                    ended,
                    report,
                    photo);
            jdbc.update("INSERT INTO own_stint (stint_id) VALUES (2)");

            var stints = errands.stints();
            assertEquals(2, stints.size());
            assertEquals(day, stints.get(0).getWorkDay());
            assertEquals(started, stints.get(0).getStartedAt());
            assertEquals(ended.toInstant(), stints.get(0).getEndedAt());
            assertEquals(ended.toInstant(), stints.get(0).getSeenAt());
            assertEquals(report, stints.get(0).getReport());
            org.junit.jupiter.api.Assertions.assertArrayEquals(photo, stints.get(0).getPhoto());
            assertEquals(null, stints.get(1).getEndedAt());
            assertEquals(null, stints.get(1).getReport());
            assertEquals(ended.toInstant(), errands.lastSeen());

            var row = errands.stintRows().get(0);
            for (String name : List.of("workDay", "startedAt", "endedAt", "seenAt")) {
                assertFalse(row.get(name).getClass().getName().startsWith("oracle."), name + ": " + row.get(name).getClass());
            }
            assertEquals(report, row.get("report"));
            org.junit.jupiter.api.Assertions.assertArrayEquals(photo, (byte[]) row.get("photo"));
        } finally {
            jdbc.execute("DROP TABLE own_stint");
        }
    }

    // ---- @deleted -------------------------------------------------------------

    @Test
    public void aDeletedCategoryIsKeptAndWhatNamesItStillReadsIt() throws Exception {
        String tag = unique();
        long retired = id(create("category", "{\"name\":\"" + tag + " Old\",\"retiredAt\":\"2000-01-01 00:00:00\"}"), "categoryId");
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM category WHERE category_id = ? AND retired_at IS NULL",
                Long.class, retired), "a request does not write it");
        long child = id(create("category", "{\"name\":\"" + tag + " Child\",\"parentCategoryId\":" + retired + "}"), "categoryId");
        JsonNode product = create("product", "{\"name\":\"" + tag + "\",\"price\":10,\"categoryCategoryId\":" + retired + "}");

        // Deleted outright, the rows that name it would refuse it; kept, it goes.
        perform(delete(API + "/category/" + retired), 200);
        assertNotNull(jdbc.queryForObject("SELECT retired_at FROM category WHERE category_id = ?", Object.class, retired));
        perform(get(API + "/category/" + retired), 404);
        assertEquals(1, total("category", "{\"name\":\"" + tag + "\"}"), "only the child is found");

        // What names it still reads it.
        assertEquals(tag + " Old", body(perform(get(API + "/category/" + child), 200)).get("parent").get("name").asText());
        String code = product.get("productCode").asText();
        assertEquals(retired, body(perform(get(API + "/product/" + code), 200)).get("categoryCategoryId").asLong());
    }

    // ---- search -----------------------------------------------------------------

    @Test
    public void everySearchConditionOfTheModelNarrowsTheRows() throws Exception {
        long customer = id(create("customer", "{\"name\":\"Park Search\",\"email\":\"" + unique() + "@a.com\",\"grade\":4}"), "customerId");
        String tag = unique();
        long first = id(create("purchaseOrder", order(customer, null, "N", 1000, tag + " Gift Box")), "orderId");
        id(create("purchaseOrder", order(customer, null, "P", 2000, tag + " plain")), "orderId");
        id(create("purchaseOrder", order(customer, null, "P", 3000, tag + " GIFT card")), "orderId");
        jdbc.update("UPDATE purchase_order SET delivered_at = CURRENT_TIMESTAMP WHERE order_id = ?", first);

        assertEquals(3, total("purchaseOrder", "{\"customerCustomerId\":" + customer + "}"));
        assertEquals(2, total("purchaseOrder", "{\"customerCustomerId\":" + customer + ",\"status\":\"P\"}"));
        assertEquals(2, total("purchaseOrder", "{\"customerCustomerId\":" + customer + ",\"amountFrom\":1500,\"amountTo\":3000}"));
        // like on a string: any part, ignoring case.
        assertEquals(2, total("purchaseOrder", "{\"customerCustomerId\":" + customer + ",\"memo\":\"gift\"}"));
        // @searchFlag(deliveredAtEmpty, isNull): a yes or no on whether the column is empty.
        assertEquals(1, total("purchaseOrder", "{\"customerCustomerId\":" + customer + ",\"deliveredAtEmpty\":false}"));
        assertEquals(2, total("purchaseOrder", "{\"customerCustomerId\":" + customer + ",\"deliveredAtEmpty\":true}"));
        // An empty text searches by nothing, as the JPA search does.
        assertEquals(3, total("purchaseOrder", "{\"customerCustomerId\":" + customer + ",\"memo\":\"  \"}"));
        // >= on a number.
        assertTrue(total("customer", "{\"grade\":4,\"name\":\"park search\"}") >= 1);
        assertEquals(0, total("customer", "{\"grade\":5,\"name\":\"park search\"}"));
        // in on a single value: an equality, as JPA's in() over one value is.
        String orderNo = jdbc.queryForObject("SELECT order_no FROM purchase_order WHERE order_id = ?", String.class, first);
        assertEquals(1, total("purchaseOrder", "{\"orderNo\":\"" + orderNo + "\"}"));

        // @searchFlag(hasMemo, isNotNull): true finds the orders with a memo, false the ones without; absent, all.
        long noMemo = id(create("purchaseOrder", order(customer, null, "P", 4000, tag + " none")), "orderId");
        jdbc.update("UPDATE purchase_order SET memo = NULL WHERE order_id = ?", noMemo);
        assertEquals(3, total("purchaseOrder", "{\"customerCustomerId\":" + customer + ",\"hasMemo\":true}"));
        assertEquals(1, total("purchaseOrder", "{\"customerCustomerId\":" + customer + ",\"hasMemo\":false}"));
        assertEquals(4, total("purchaseOrder", "{\"customerCustomerId\":" + customer + "}"));
        // Two flags at once: no memo and not delivered.
        assertEquals(1, total("purchaseOrder",
                "{\"customerCustomerId\":" + customer + ",\"hasMemo\":false,\"deliveredAtEmpty\":true}"));
        assertEquals(0, total("purchaseOrder",
                "{\"customerCustomerId\":" + customer + ",\"hasMemo\":false,\"deliveredAtEmpty\":false}"));

        // @searchFlag(noOrders, isEmpty) on a collection the orders hold by their key: NOT EXISTS / EXISTS.
        String who = "Flag " + unique();
        long without = id(create("customer", "{\"name\":\"" + who + " none\",\"email\":\"" + unique() + "@a.com\"}"),
                "customerId");
        long with = id(create("customer", "{\"name\":\"" + who + " some\",\"email\":\"" + unique() + "@a.com\"}"),
                "customerId");
        create("purchaseOrder", order(with, null, "N", 10, tag + " one"));
        assertEquals(1, total("customer", "{\"name\":\"" + who + "\",\"noOrders\":true}"));
        assertEquals(without, id(first("customer", "{\"name\":\"" + who + "\",\"noOrders\":true}"), "customerId"));
        assertEquals(1, total("customer", "{\"name\":\"" + who + "\",\"noOrders\":false}"));
        assertEquals(with, id(first("customer", "{\"name\":\"" + who + "\",\"noOrders\":false}"), "customerId"));
        assertEquals(2, total("customer", "{\"name\":\"" + who + "\"}"));

        // @searchFlag(inactive, isFalse) on a boolean: true asks = false, false asks = true; an empty one is neither.
        String kind = "Switch " + unique().substring(0, 10);
        create("gadget", "{\"name\":\"" + kind + " on\",\"active\":true}");
        long off = id(create("gadget", "{\"name\":\"" + kind + " off\",\"active\":false}"), "gadgetId");
        create("gadget", "{\"name\":\"" + kind + " unset\"}");
        assertEquals(1, total("gadget", "{\"name\":\"" + kind + "\",\"inactive\":true}"));
        assertEquals(off, id(first("gadget", "{\"name\":\"" + kind + "\",\"inactive\":true}"), "gadgetId"));
        assertEquals(1, total("gadget", "{\"name\":\"" + kind + "\",\"inactive\":false}"));
        assertEquals(3, total("gadget", "{\"name\":\"" + kind + "\"}"));

        // _% matches the start; < compares.
        String slug = unique().substring(0, 8);
        create("category", "{\"name\":\"Slugged\",\"slug\":\"" + slug + "-fruit\"}");
        assertEquals(1, total("category", "{\"slug\":\"" + slug + "\"}"));
        assertEquals(0, total("category", "{\"slug\":\"fruit\"}"));
        String name = "Stocked " + unique();
        create("product", "{\"name\":\"" + name + "\",\"price\":10,\"stock\":3}");
        assertEquals(1, total("product", "{\"name\":\"" + name + "\",\"stock\":4}"));
        assertEquals(0, total("product", "{\"name\":\"" + name + "\",\"stock\":3}"));

        // like and _% look for the value as written: a % or _ in it is a character (issue 159).
        String mark = unique().substring(0, 8);
        create("product", "{\"name\":\"" + mark + " 100% cotton\",\"price\":10}");
        create("product", "{\"name\":\"" + mark + " 1000 cotton\",\"price\":10}");
        assertEquals(2, total("product", "{\"name\":\"" + mark + " 100\"}"));
        assertEquals(1, total("product", "{\"name\":\"" + mark + " 100%\"}"));
        create("category", "{\"name\":\"Under\",\"slug\":\"" + mark + "_x\"}");
        create("category", "{\"name\":\"Under\",\"slug\":\"" + mark + "yx\"}");
        assertEquals(1, total("category", "{\"slug\":\"" + mark + "_\"}"));

        // @search with no condition on text: equal, or like when the value carries a %.
        String label = unique().substring(0, 10);
        create("product", "{\"name\":\"Labelled\",\"price\":10,\"label\":\"" + label + "\"}");
        assertEquals(1, total("product", "{\"label\":\"" + label + "\"}"));
        assertEquals(0, total("product", "{\"label\":\"" + label.substring(0, 5) + "\"}"));
        assertEquals(1, total("product", "{\"label\":\"" + label.substring(0, 5) + "%\"}"));
    }

    @Test
    public void aColumnNotUpdatableKeepsItsValueAndAFormulaReadsNull() throws Exception {
        JsonNode product = create("product", "{\"name\":\"Pear\",\"price\":900,\"origin\":\"Naju\"}");
        String code = product.get("productCode").asText();
        // @formula is JPA's SELECT expression; MyBatis reads the table's columns.
        assertTrue(product.get("rating") == null || product.get("rating").isNull(), product.toString());
        JsonNode updated = body(perform(put(API + "/product").contentType(MediaType.APPLICATION_JSON)
                .content("{\"productCode\":\"" + code + "\",\"price\":950,\"origin\":\"Elsewhere\"}"), 200));
        assertEquals(950, updated.get("price").asInt(), updated.toString());
        assertEquals("Naju", jdbc.queryForObject("SELECT origin FROM product WHERE product_code = ?", String.class, code));
    }

    // ---- page and sort ------------------------------------------------------------

    @Test
    public void aPageIsTwoStatementsSortedAsAskedAndARefusedSortIsA400() throws Exception {
        long customer = id(create("customer", "{\"name\":\"Lee Page\",\"email\":\"" + unique() + "@a.com\"}"), "customerId");
        for (int i = 1; i <= 5; i++) create("purchaseOrder", order(customer, null, "N", i * 100, "page " + i));

        statements.count.set(0);
        JsonNode page = body(perform(post(API + "/purchaseOrder/search").contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerCustomerId\":" + customer + ",\"pageNumber\":1,\"pageSize\":2,\"sortCode\":\"amount-\"}"), 200));
        // The count and the page, each row with its customer: no statement per row.
        assertEquals(2, statements.count.get());
        String last = statements.sql.get(statements.sql.size() - 1).replaceAll("\\s+", " ");
        // The page in the database's own syntax, chosen by the database id the runtime library set.
        String id = sessions.getConfiguration().getDatabaseId();
        boolean fetch = "oracle".equals(id) || "sqlserver".equals(id);
        assertTrue(last.contains(fetch ? "OFFSET ? ROWS FETCH NEXT ? ROWS ONLY" : "LIMIT ? OFFSET ?"), id + ": " + last);
        assertEquals(5, page.get("totalElements").asInt(), page.toString());
        List<Integer> amounts = new ArrayList<Integer>();
        for (JsonNode row : page.get("content")) amounts.add(row.get("amount").asInt());
        assertEquals(java.util.Arrays.asList(300, 200), amounts);

        // Sorting by a column of a joined row.
        perform(post(API + "/purchaseOrder/search").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sortCode\":\"customer.name+,orderId-\"}"), 200);

        // Nothing a request names reaches ORDER BY unless it is a property.
        MvcResult refused = perform(post(API + "/purchaseOrder/search").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sortCode\":\"amount;drop table purchase_order+\"}"), 400);
        assertTrue(refused.getResponse().getContentAsString().contains("cannot be sorted by"));
    }

    // ---- writes -----------------------------------------------------------------

    /** A @default is a new row's: an update that leaves the field out used to send it and set the grade back to 1. */
    @Test
    public void anUpdateThatLeavesADefaultOutKeepsTheValue() throws Exception {
        long made = id(create("customer", "{\"name\":\"Default\"}"), "customerId");
        JsonNode stored = body(perform(get(API + "/customer/" + made), 200));
        assertEquals(1, stored.get("grade").asInt(), stored.toString());

        String key = "{\"customerId\":" + made;
        update("customer", key + ",\"grade\":5}");
        JsonNode renamed = update("customer", key + ",\"name\":\"Renamed\"}");
        assertEquals(5, renamed.get("grade").asInt(), renamed.toString());
    }

    @Test
    public void anUpdateCountsTheVersionUpAndAStaleOneIsA409() throws Exception {
        long customer = id(create("customer", "{\"name\":\"Choi\",\"email\":\"" + unique() + "@a.com\"}"), "customerId");
        long order = id(create("purchaseOrder", order(customer, null, "N", 700, "to ship")), "orderId");

        JsonNode updated = body(perform(put(API + "/purchaseOrder").contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\":" + order + ",\"status\":\"S\",\"version\":0}"), 200));
        assertEquals("S", updated.get("status").asText(), updated.toString());
        assertEquals(1L, updated.get("version").asLong(), updated.toString());
        // What the update did not send is kept.
        assertEquals(700, updated.get("amount").asInt(), updated.toString());
        assertEquals("Choi", updated.get("customer").get("name").asText(), updated.toString());

        perform(put(API + "/purchaseOrder").contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\":" + order + ",\"memo\":\"late\",\"version\":0}"), 409);
        perform(put(API + "/purchaseOrder").contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\":999999,\"memo\":\"x\"}"), 404);
    }

    @Test
    public void aModificationTimeIsStampedOnEveryWrite() throws Exception {
        JsonNode created = create("customer", "{\"name\":\"Jung\",\"email\":\"" + unique() + "@a.com\"}");
        long id = created.get("customerId").asLong();
        String joined = created.get("joinedAt").asText();
        jdbc.update("UPDATE customer SET changed_at = ? WHERE customer_id = ?",
                java.sql.Timestamp.valueOf("2000-01-01 00:00:00"), id);
        JsonNode updated = body(perform(put(API + "/customer").contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerId\":" + id + ",\"grade\":2}"), 200));
        assertEquals(joined, updated.get("joinedAt").asText(), updated.toString());
        assertNotEquals("2000-01-01 00:00:00", updated.get("changedAt").asText(), updated.toString());
    }

    @Test
    public void aRowStillReferencedIsNotDeleted() throws Exception {
        long customer = id(create("customer", "{\"name\":\"Han\",\"email\":\"" + unique() + "@a.com\"}"), "customerId");
        long order = id(create("purchaseOrder", order(customer, null, "N", 100, "keep")), "orderId");

        perform(delete(API + "/customer/" + customer), 409);
        assertEquals("true", perform(delete(API + "/purchaseOrder/" + order), 200).getResponse().getContentAsString());
        perform(get(API + "/purchaseOrder/" + order), 404);
        assertEquals("true", perform(delete(API + "/customer/" + customer), 200).getResponse().getContentAsString());
    }

    @Test
    public void aTakenUniqueValueIsA409() throws Exception {
        String email = unique() + "@a.com";
        create("customer", "{\"name\":\"One\",\"email\":\"" + email + "\"}");
        perform(post(API + "/customer").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Two\",\"email\":\"" + email + "\"}"), 409);
    }

    // ---- every column type -----------------------------------------------------------

    /** Each type is written and read back as it was sent - and so is each one left empty. */
    @Test
    public void everyColumnTypeIsKeptAsSent() throws Exception {
        String text = "줄 하나\n" + "x".repeat(5000);        // longer than any VARCHAR2 / NVARCHAR(n) holds inline
        String sent = "{\"name\":\"Every type\",\"active\":true,\"weight\":1234.5678,\"ratio\":0.25,"
                + "\"amount\":12345.678,\"price\":99.95,\"count\":7,\"notes\":\"" + text.replace("\n", "\\n") + "\","
                + "\"body\":\"본문 - body\",\"image\":\"AQID/w==\",\"madeOn\":\"2026-10-29\","
                + "\"madeAt\":\"2026-10-29 09:30:15\",\"opensAt\":\"09:30:00\",\"stampedAt\":\"2026-10-29T00:30:00Z\"}";
        long id = id(create("gadget", sent), "gadgetId");
        JsonNode read = body(perform(get(API + "/gadget/" + id), 200));
        assertTrue(read.get("active").asBoolean(), read.toString());
        assertEquals(1234.5678, read.get("weight").asDouble(), 0.0, read.toString());
        assertEquals(0.25, read.get("ratio").asDouble(), 0.0, read.toString());
        assertEquals(0, new java.math.BigDecimal("12345.678").compareTo(read.get("amount").decimalValue()), read.toString());
        assertEquals(0, new java.math.BigDecimal("99.95").compareTo(read.get("price").decimalValue()), read.toString());
        assertEquals(7, read.get("count").asInt(), read.toString());
        assertEquals(text, read.get("notes").asText());
        assertEquals("본문 - body", read.get("body").asText(), read.toString());
        assertEquals("AQID/w==", read.get("image").asText(), read.toString());
        assertEquals("2026-10-29", read.get("madeOn").asText(), read.toString());
        assertEquals("2026-10-29 09:30:15", read.get("madeAt").asText(), read.toString());
        assertTrue(read.get("opensAt").asText().startsWith("09:30"), read.toString());
        assertEquals(java.time.Instant.parse("2026-10-29T00:30:00Z"),
                java.time.Instant.parse(read.get("stampedAt").asText()), read.toString());

        // Searched by a boolean, a decimal range and a time range.
        assertEquals(1, total("gadget", "{\"name\":\"Every type\",\"active\":true,\"amountFrom\":12345,\"amountTo\":12346,"
                + "\"madeAtFrom\":\"2026-10-29 00:00:00\",\"madeAtTo\":\"2026-10-29 23:59:59\"}"));
        assertEquals(0, total("gadget", "{\"name\":\"Every type\",\"active\":false}"));

        // Every column left empty: written as NULL of its type, read back as null.
        long empty = id(create("gadget", "{\"name\":\"Nothing\"}"), "gadgetId");
        JsonNode none = body(perform(get(API + "/gadget/" + empty), 200));
        for (String field : new String[]{"active", "weight", "ratio", "amount", "price", "count", "notes", "body",
                "image", "madeOn", "madeAt", "opensAt", "stampedAt"}) {
            assertTrue(none.get(field) == null || none.get(field).isNull(), field + ": " + none);
        }
        // An update naming one field writes every column back as it was read.
        JsonNode renamed = body(perform(put(API + "/gadget").contentType(MediaType.APPLICATION_JSON)
                .content("{\"gadgetId\":" + id + ",\"name\":\"Renamed\"}"), 200));
        assertEquals("Renamed", renamed.get("name").asText(), renamed.toString());
        assertEquals(text, renamed.get("notes").asText());
        assertEquals("AQID/w==", renamed.get("image").asText(), renamed.toString());
        assertEquals(java.time.Instant.parse("2026-10-29T00:30:00Z"),
                java.time.Instant.parse(renamed.get("stampedAt").asText()), renamed.toString());
    }

    /**
     * An html column (issue 183): kept to the relaxed safelist on a create and on an update - an image by https
     * stays, a script and a handler go - and its text without tags written beside it, whatever the request sent.
     */
    @Test
    public void anHtmlColumnIsCleanedAndItsTextKept() throws Exception {
        String sent = "{\"name\":\"Markup\",\"pageText\":\"sent by the request\",\"page\":\"<h2>Specs</h2>"
                + "<table><tbody><tr><td>size</td></tr></tbody></table>"
                + "<img src=\\\"https://example.com/g.png\\\" onerror=\\\"steal()\\\"><script>steal()</script>\"}";
        long id = id(create("gadget", sent), "gadgetId");
        JsonNode read = body(perform(get(API + "/gadget/" + id), 200));
        assertEquals("<h2>Specs</h2><table><tbody><tr><td>size</td></tr></tbody></table>"
                + "<img src=\"https://example.com/g.png\">", read.get("page").asText(), read.toString());
        assertEquals("Specs size", read.get("pageText").asText(), read.toString());

        JsonNode changed = body(perform(put(API + "/gadget").contentType(MediaType.APPLICATION_JSON)
                .content("{\"gadgetId\":" + id + ",\"name\":\"Markup\",\"page\":\"<p onclick=\\\"steal()\\\">new</p>\"}"),
                200));
        assertEquals("<p>new</p>", changed.get("page").asText(), changed.toString());
        assertEquals("new", changed.get("pageText").asText(), changed.toString());
    }

    /**
     * An @encrypt column: the database holds v1:... ciphertext, different for the same value in two rows, and the
     * API the value; the search by equality compares the blind index, so the number with or without its dashes finds
     * the row - after an update too, which writes the new value's index.
     */
    @Test
    public void anEncryptedColumnHoldsCiphertextAndIsFoundByItsIndex() throws Exception {
        String serial = "77" + String.format("%010d", Math.abs(System.nanoTime() % 10_000_000_000L));
        String dashed = serial.substring(0, 4) + "-" + serial.substring(4, 8) + "-" + serial.substring(8);
        long id = id(create("gadget", "{\"name\":\"Sealed\",\"serialNo\":\"" + dashed + "\"}"), "gadgetId");
        long twin = id(create("gadget", "{\"name\":\"Sealed twin\",\"serialNo\":\"" + dashed + "\"}"), "gadgetId");

        String stored = jdbc.queryForObject("SELECT serial_no FROM gadget WHERE gadget_id = ?", String.class, id);
        assertTrue(stored.startsWith("v1:"), stored);
        assertFalse(stored.contains(serial) || stored.contains(dashed), stored);
        assertNotEquals(stored, jdbc.queryForObject("SELECT serial_no FROM gadget WHERE gadget_id = ?", String.class, twin));
        assertEquals(dashed, io.elasticore.springboot3.crypto.FieldCrypto.current().decrypt(stored));
        assertEquals(io.elasticore.springboot3.crypto.Bidx.ofDigits(serial),
                jdbc.queryForObject("SELECT serial_no_bidx FROM gadget WHERE gadget_id = ?", String.class, id));

        JsonNode read = body(perform(get(API + "/gadget/" + id), 200));
        // Also @Mask(CARD): the response shows the first and the last four digits.
        assertEquals(dashed.substring(0, 5) + "****" + dashed.substring(9), read.get("serialNo").asText(), read.toString());
        assertFalse(read.has("serialNoBidx"), read.toString());

        assertEquals(2, total("gadget", "{\"serialNo\":\"" + serial + "\"}"));
        assertEquals(2, total("gadget", "{\"serialNo\":\"" + dashed + "\"}"));

        perform(put(API + "/gadget").contentType(MediaType.APPLICATION_JSON)
                .content("{\"gadgetId\":" + twin + ",\"name\":\"Sealed twin\",\"serialNo\":\"" + serial + "9\"}"), 200);
        assertEquals(1, total("gadget", "{\"serialNo\":\"" + dashed + "\"}"));
        assertEquals(1, total("gadget", "{\"serialNo\":\"" + serial + "9\"}"));

        // PUT /batch writes each row through update(): the index follows there too.
        perform(put(API + "/gadget/batch").contentType(MediaType.APPLICATION_JSON)
                .content("[{\"gadgetId\":" + id + ",\"name\":\"Sealed\",\"serialNo\":\"" + serial + "8\"}]"), 200);
        assertEquals(0, total("gadget", "{\"serialNo\":\"" + dashed + "\"}"));
        assertEquals(1, total("gadget", "{\"serialNo\":\"" + serial + "8\"}"));
    }

    /**
     * Issue 554: Handover.giver and Handover.taker are one value object, Party, embedded twice - the second under the
     * prefix @embedded(taker) - whose phone and e-mail are @encrypt. Each write there is - a create, a PUT, PUT /batch
     * and an update by condition - leaves v1: ciphertext in all four columns, the plain city as it is, and the API
     * answers the values; the columns are as long as the ciphertext of the declared length; neither a search, the
     * export nor a sort takes an encrypted field of the value.
     */
    @Test
    public void anEncryptedFieldOfAValueObjectIsKeptEncryptedInBothColumns() throws Exception {
        String tag = unique();
        // The same values in both: the stored texts still differ.
        String giver = party("010-1000-0001", "giver@example.com", "Seoul");
        String taker = party("010-1000-0001", "giver@example.com", "Busan");
        long id = id(create("handover", "{\"label\":\"" + tag + "\",\"giver\":" + giver + ",\"taker\":" + taker + "}"),
                "handoverId");
        assertPartiesHold(id, "010-1000-0001", "giver@example.com", "Seoul", "010-1000-0001", "giver@example.com", "Busan");
        assertPartiesShown(id, "010-1000-0001", "giver@example.com", "Seoul", "010-1000-0001", "giver@example.com", "Busan");
        java.util.Set<String> stored = new java.util.HashSet<String>();
        for (String column : new String[] {"phone", "email", "taker_phone", "taker_email"}) {
            assertTrue(stored.add(storedColumn(id, column)), column + " is the ciphertext of no other column");
        }
        long again = id(create("handover", "{\"label\":\"" + tag + " again\",\"giver\":" + giver + ",\"taker\":" + taker + "}"),
                "handoverId");
        for (String column : new String[] {"phone", "email", "taker_phone", "taker_email"}) {
            assertNotEquals(storedColumn(id, column), storedColumn(again, column), column);
        }

        // PUT: a new taker, the giver left out - its columns change, the giver's stay as they were.
        String phone = storedColumn(id, "phone");
        String takerPhone = storedColumn(id, "taker_phone");
        update("handover", "{\"handoverId\":" + id + ",\"label\":\"" + tag + " 2\",\"taker\":"
                + party("010-1000-0002", "taker@example.com", "Daegu") + "}");
        assertPartiesHold(id, "010-1000-0001", "giver@example.com", "Seoul", "010-1000-0002", "taker@example.com", "Daegu");
        assertPartiesShown(id, "010-1000-0001", "giver@example.com", "Seoul", "010-1000-0002", "taker@example.com", "Daegu");
        assertNotEquals(takerPhone, storedColumn(id, "taker_phone"));

        // PUT /batch writes each row through update(), both values new.
        perform(put(API + "/handover/batch").contentType(MediaType.APPLICATION_JSON)
                .content("[{\"handoverId\":" + id + ",\"label\":\"" + tag + " 3\",\"giver\":"
                        + party("010-1000-0003", "g3@example.com", "Gwangju") + ",\"taker\":"
                        + party("010-1000-0004", "t3@example.com", "Incheon") + "}]"), 200);
        assertPartiesHold(id, "010-1000-0003", "g3@example.com", "Gwangju", "010-1000-0004", "t3@example.com", "Incheon");
        assertPartiesShown(id, "010-1000-0003", "g3@example.com", "Gwangju", "010-1000-0004", "t3@example.com", "Incheon");

        // An update by condition applies the DTO's values to each row the search finds.
        io.elasticore.sample.mybatis.shop.application.dto.HandoverDTO change =
                json.readValue("{\"giver\":" + party("010-1000-0005", "g5@example.com", "Ulsan") + ",\"taker\":"
                        + party("010-1000-0006", "t5@example.com", "Jeju") + "}",
                        io.elasticore.sample.mybatis.shop.application.dto.HandoverDTO.class);
        io.elasticore.sample.mybatis.shop.application.dto.HandoverSrchDTO where =
                new io.elasticore.sample.mybatis.shop.application.dto.HandoverSrchDTO();
        where.setHandoverId(id);
        assertEquals(1, handovers.updateBySpecification(change, where));
        assertPartiesHold(id, "010-1000-0005", "g5@example.com", "Ulsan", "010-1000-0006", "t5@example.com", "Jeju");
        assertPartiesShown(id, "010-1000-0005", "g5@example.com", "Ulsan", "010-1000-0006", "t5@example.com", "Jeju");
        assertNotEquals(phone, storedColumn(id, "phone"));

        // The search answers the values, and so does the export; a search takes no encrypted field of the value.
        JsonNode found = first("handover", "{\"handoverId\":" + id + "}");
        assertEquals("010-1000-0005", found.get("giver").get("phone").asText(), found.toString());
        assertEquals("t5@example.com", found.get("taker").get("email").asText(), found.toString());
        assertFalse(found.toString().contains("v1:"), found.toString());
        String csv = new String(perform(post(API + "/handover/export").contentType(MediaType.APPLICATION_JSON)
                .content("{\"search\":{\"handoverId\":" + id + "}}"), 200).getResponse().getContentAsByteArray(),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("010-1000-0005") && csv.contains("t5@example.com") && !csv.contains("v1:"), csv);
        assertEquals(1, total("handover", "{\"handoverId\":" + id + ",\"phone\":\"010-1000-0005\",\"city\":\"x\"}"),
                "an unknown property of a request is not a condition");

        // The columns are as long as the ciphertext of the declared length, under the prefix too.
        assertEquals(147, columnSize("handover", "phone"));
        assertEquals(575, columnSize("handover", "email"));
        assertEquals(30, columnSize("handover", "city"));
        assertEquals(147, columnSize("handover", "taker_phone"));
        assertEquals(575, columnSize("handover", "taker_email"));
        assertEquals(30, columnSize("handover", "taker_city"));

        // A sort by an encrypted field of either value is refused as an unknown property is; the plain city sorts.
        MvcResult unknown = perform(post(API + "/handover/search").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sortCode\":\"nosuch+\"}"), 400);
        JsonNode unknownBody = body(unknown);
        assertEquals("no-such-property", unknownBody.path("code").asText(), unknownBody.toString());
        for (String path : new String[] {"giver.phone", "giver.email", "taker.phone", "taker.email", "phone", "taker_phone",
            "giver.phoneBidx"}) {
            JsonNode refused = body(perform(post(API + "/handover/search").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"sortCode\":\"" + path + "+\"}"), 400));
            assertEquals(unknownBody.path("code").asText(), refused.path("code").asText(), path + " " + refused);
            assertEquals(unknownBody.path("detail").asText().replace("'nosuch'", "'" + path + "'"),
                    refused.path("detail").asText(), path);
        }
        assertFalse(unknownBody.path("detail").asText().contains("phone"), unknownBody.toString());
        // The export sorts through the same search: it refuses them the same.
        String exportOfUnknown = body(perform(post(API + "/handover/export").contentType(MediaType.APPLICATION_JSON)
                .content("{\"search\":{},\"sortCode\":\"nosuch+\"}"), 400)).path("detail").asText();
        for (String path : new String[] {"giver.phone", "taker.email"}) {
            assertEquals(exportOfUnknown.replace("'nosuch'", "'" + path + "'"),
                    body(perform(post(API + "/handover/export").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"search\":{},\"sortCode\":\"" + path + "+\"}"), 400)).path("detail").asText(), path);
        }
        perform(post(API + "/handover/search").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sortCode\":\"giver.city+\"}"), 200);
        perform(post(API + "/handover/search").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sortCode\":\"taker.city-\"}"), 200);
    }

    private static String party(String phone, String email, String city) {
        return "{\"phone\":\"" + phone + "\",\"email\":\"" + email + "\",\"city\":\"" + city + "\"}";
    }

    private String storedColumn(long id, String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM handover WHERE handover_id = ?", String.class, id);
    }

    /** All four columns hold ciphertext of the values, the plain ones the values. */
    private void assertPartiesHold(long id, String giverPhone, String giverEmail, String giverCity, String takerPhone,
            String takerEmail, String takerCity) {
        io.elasticore.springboot3.crypto.FieldCrypto crypto = io.elasticore.springboot3.crypto.FieldCrypto.current();
        String[][] columns = {
            {"phone", giverPhone}, {"email", giverEmail}, {"taker_phone", takerPhone}, {"taker_email", takerEmail}
        };
        for (String[] column : columns) {
            String stored = storedColumn(id, column[0]);
            assertTrue(stored.startsWith("v1:"), column[0] + ": " + stored);
            assertFalse(stored.contains(column[1]), column[0] + ": " + stored);
            assertEquals(column[1], crypto.decrypt(stored), column[0]);
        }
        assertEquals(giverCity, storedColumn(id, "city"));
        assertEquals(takerCity, storedColumn(id, "taker_city"));
    }

    private void assertPartiesShown(long id, String giverPhone, String giverEmail, String giverCity, String takerPhone,
            String takerEmail, String takerCity) throws Exception {
        JsonNode read = body(perform(get(API + "/handover/" + id), 200));
        assertEquals(giverPhone, read.get("giver").get("phone").asText(), read.toString());
        assertEquals(giverEmail, read.get("giver").get("email").asText(), read.toString());
        assertEquals(giverCity, read.get("giver").get("city").asText(), read.toString());
        assertEquals(takerPhone, read.get("taker").get("phone").asText(), read.toString());
        assertEquals(takerEmail, read.get("taker").get("email").asText(), read.toString());
        assertEquals(takerCity, read.get("taker").get("city").asText(), read.toString());
        assertFalse(read.toString().contains("v1:") || read.toString().contains("Bidx"), read.toString());
    }

    /** The size the database says a column has, from its metadata: the table and the column in any case. */
    private int columnSize(String table, String column) {
        return jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Integer>) con -> {
            try (java.sql.ResultSet rs = con.getMetaData().getColumns(null, con.getSchema(), null, null)) {
                while (rs.next()) {
                    if (table.equalsIgnoreCase(rs.getString("TABLE_NAME")) && column.equalsIgnoreCase(rs.getString("COLUMN_NAME"))) {
                        return rs.getInt("COLUMN_SIZE");
                    }
                }
            }
            throw new AssertionError(table + "." + column + " is not a column of the schema");
        });
    }

    /**
     * Issue 270: serialNo is @encrypt and @Mask(CARD). The read DTO sent back as it is carries the masked text, which
     * is the stored value - decrypted by the type handler - masked: PUT and PUT /batch keep the stored value and its
     * index. A new value is written, and so is masked text that is not the stored value masked.
     */
    @Test
    public void aMaskedColumnSentBackAsShownKeepsTheStoredValue() throws Exception {
        String serial = "66" + String.format("%010d", Math.abs(System.nanoTime() % 10_000_000_000L));
        String dashed = serial.substring(0, 4) + "-" + serial.substring(4, 8) + "-" + serial.substring(8);
        String masked = dashed.substring(0, 5) + "****" + dashed.substring(9);
        long id = id(create("gadget", "{\"name\":\"Masked\",\"serialNo\":\"" + dashed + "\"}"), "gadgetId");

        com.fasterxml.jackson.databind.node.ObjectNode read =
                (com.fasterxml.jackson.databind.node.ObjectNode) body(perform(get(API + "/gadget/" + id), 200));
        assertEquals(masked, read.get("serialNo").asText(), read.toString());

        read.put("name", "Masked renamed");
        JsonNode updated = body(perform(put(API + "/gadget").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(read)), 200));
        assertEquals("Masked renamed", updated.get("name").asText(), updated.toString());
        assertEquals(masked, updated.get("serialNo").asText(), updated.toString());
        assertEquals(dashed, io.elasticore.springboot3.crypto.FieldCrypto.current().decrypt(
                jdbc.queryForObject("SELECT serial_no FROM gadget WHERE gadget_id = ?", String.class, id)));
        assertEquals(1, total("gadget", "{\"serialNo\":\"" + serial + "\"}"));

        read.put("name", "Masked batched");
        perform(put(API + "/gadget/batch").contentType(MediaType.APPLICATION_JSON)
                .content("[" + json.writeValueAsString(read) + "]"), 200);
        assertEquals(dashed, io.elasticore.springboot3.crypto.FieldCrypto.current().decrypt(
                jdbc.queryForObject("SELECT serial_no FROM gadget WHERE gadget_id = ?", String.class, id)));
        assertEquals(1, total("gadget", "{\"serialNo\":\"" + serial + "\"}"));

        read.put("serialNo", serial + "7");
        perform(put(API + "/gadget").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(read)), 200);
        assertEquals(serial + "7", io.elasticore.springboot3.crypto.FieldCrypto.current().decrypt(
                jdbc.queryForObject("SELECT serial_no FROM gadget WHERE gadget_id = ?", String.class, id)));
        assertEquals(0, total("gadget", "{\"serialNo\":\"" + serial + "\"}"));

        // The old masked text is not the new value masked: written as sent, as any other text.
        read.put("serialNo", masked);
        perform(put(API + "/gadget").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(read)), 200);
        assertEquals(masked, io.elasticore.springboot3.crypto.FieldCrypto.current().decrypt(
                jdbc.queryForObject("SELECT serial_no FROM gadget WHERE gadget_id = ?", String.class, id)));
    }

    /**
     * Issues 355 and 392: Contact.account is @Mask(DIGITS, tail = 4) - masked in every answer; Contact.tel is
     * @Mask(PHONE, scope = LIST) - plain in one row's answer, masked in a search and in the export. Sent back as
     * either answer showed them, an update keeps the stored values (issue 270); a new value replaces them.
     */
    @Test
    public void aMaskWithOptionsAndAListScopeOverHttp() throws Exception {
        String tag = unique().substring(0, 10);
        long id = id(create("contact", "{\"name\":\"" + tag + "\",\"account\":\"110-123-456789\","
                + "\"tel\":\"010-1234-5678\"}"), "contactId");

        com.fasterxml.jackson.databind.node.ObjectNode read =
                (com.fasterxml.jackson.databind.node.ObjectNode) body(perform(get(API + "/contact/" + id), 200));
        assertEquals("***-***-**6789", read.get("account").asText(), read.toString());
        assertEquals("010-1234-5678", read.get("tel").asText(), read.toString());

        JsonNode found = body(perform(post(API + "/contact/search").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + tag + "\"}"), 200));
        com.fasterxml.jackson.databind.node.ObjectNode row =
                (com.fasterxml.jackson.databind.node.ObjectNode) found.get("content").get(0);
        assertEquals("***-***-**6789", row.get("account").asText(), found.toString());
        assertEquals("010-****-5678", row.get("tel").asText(), found.toString());

        MvcResult file = perform(post(API + "/contact/export").contentType(MediaType.APPLICATION_JSON)
                .content("{\"search\":{\"name\":\"" + tag + "\"},\"columns\":[\"contactId\",\"tel\",\"account\"]}"), 200);
        String csv = new String(file.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("\uFEFFcontactId,tel,account\r\n" + id + ",010-****-5678,***-***-**6789\r\n", csv);

        // The single row sent back (account masked, tel plain), then the list's row (both masked): kept.
        read.put("name", tag + " a");
        JsonNode updated = body(perform(put(API + "/contact").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(read)), 200));
        row.put("name", tag + " b");
        perform(put(API + "/contact").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(row)), 200);
        assertEquals(
                "110-123-456789",
                jdbc.queryForObject("SELECT account FROM contact WHERE contact_id = ?", String.class, id));
        assertEquals(
                "010-1234-5678", jdbc.queryForObject("SELECT tel FROM contact WHERE contact_id = ?", String.class, id));
        assertEquals(tag + " b", jdbc.queryForObject("SELECT name FROM contact WHERE contact_id = ?", String.class, id));

        // A new value replaces the stored one.
        row.put("account", "220-333-444444");
        row.put("tel", "010-9999-0000");
        perform(put(API + "/contact").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(row)), 200);
        assertEquals(
                "220-333-444444",
                jdbc.queryForObject("SELECT account FROM contact WHERE contact_id = ?", String.class, id));
        assertEquals(
                "010-9999-0000", jdbc.queryForObject("SELECT tel FROM contact WHERE contact_id = ?", String.class, id));
    }

    // ---- export (issue 271) --------------------------------------------------------

    /**
     * POST /gadget/export: the rows the search finds, in the columns asked for, each value as the response's JSON
     * shows it - serialNo masked by @Mask(CARD) as the application's ObjectMapper masks it, a number as a number -
     * and a text a spreadsheet would run (=SUM...) written as text.
     */
    /**
     * Pickup says @jsonview on its meta line: no answer has the code, a create reads no shelf and an update no code. The
     * phone in its value object is shown masked, the desk's in a list only (scope = LIST); sent back so, the update keeps
     * the stored ones.
     */
    @Test
    public void theViewsAndTheMaskedPartOfAValueObjectHoldInEveryAnswer() throws Exception {
        String name = unique().substring(0, 12);
        String row = "\"name\":\"" + name + "\",\"code\":\"%s\",\"shelf\":\"%s\","
                + "\"contact\":{\"phone\":\"%s\",\"desk\":\"%s\",\"floor\":\"%s\"}}";
        JsonNode made = create("pickup", "{" + String.format(row, "c-1", "s-1", "010-1234-5678", "02-123-4567", "3"));
        long id = id(made, "pickupId");
        JsonNode updated = body(perform(put(API + "/pickup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"pickupId\":" + id + ","
                        + String.format(row, "c-2", "s-2", "010-****-5678", "02-***-4567", "4")), 200));
        JsonNode read = body(perform(get(API + "/pickup/" + id), 200));
        JsonNode listed = first("pickup", "{\"name\":\"" + name + "\"}");
        for (JsonNode answer : new JsonNode[] {made, updated, read, listed}) {
            assertFalse(answer.has("code"), answer.toString());
            // Without a view, and nested: there in every answer.
            assertEquals(name, answer.get("name").asText(), answer.toString());
            assertEquals("010-****-5678", answer.get("contact").get("phone").asText(), answer.toString());
            assertEquals(answer == listed ? "02-***-4567" : "02-123-4567",
                    answer.get("contact").get("desk").asText(), answer.toString());
        }
        assertEquals("s-2", read.get("shelf").asText(), read.toString());
        assertEquals("4", read.get("contact").get("floor").asText(), read.toString());
        assertFalse(made.has("shelf") && !made.get("shelf").isNull(), made.toString());
        assertEquals("c-1", jdbc.queryForObject("SELECT code FROM pickup WHERE pickup_id = ?", String.class, id));
        assertEquals("010-1234-5678",
                jdbc.queryForObject("SELECT phone FROM pickup WHERE pickup_id = ?", String.class, id));

        perform(put(API + "/pickup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"pickupId\":" + id + ","
                        + String.format(row, "", "s-3", "010-9999-0000", "02-999-0000", "4")), 200);
        assertEquals("010-9999-0000",
                jdbc.queryForObject("SELECT phone FROM pickup WHERE pickup_id = ?", String.class, id));
    }

    @Test
    public void anExportWritesWhatTheSearchFindsAsTheResponseShowsIt() throws Exception {
        String tag = unique().substring(0, 10);
        String serial = "55" + String.format("%010d", Math.abs(System.nanoTime() % 10_000_000_000L));
        String dashed = serial.substring(0, 4) + "-" + serial.substring(4, 8) + "-" + serial.substring(8);
        String masked = dashed.substring(0, 5) + "****" + dashed.substring(9);
        long id = id(create("gadget", "{\"name\":\"=SUM(A1) " + tag + "\",\"serialNo\":\"" + dashed
                + "\",\"weight\":-1.5,\"price\":1200.50,\"active\":true,\"madeOn\":\"2026-11-02\"}"), "gadgetId");
        create("gadget", "{\"name\":\"" + tag + " plain\"}");

        String body = "{\"search\":{\"name\":\"" + tag + "\"},\"columns\":[\"gadgetId\",\"name\",\"serialNo\",\"weight\","
                + "\"price\",\"active\",\"madeOn\"]}";
        MvcResult r = perform(post(API + "/gadget/export").contentType(MediaType.APPLICATION_JSON).content(body), 200);
        assertEquals("text/csv;charset=UTF-8", r.getResponse().getContentType());
        assertEquals("attachment; filename=\"Gadget.csv\"", r.getResponse().getHeader("Content-Disposition"));
        String csv = new String(r.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        String[] lines = csv.split("\r\n", -1);
        assertEquals("\uFEFFgadgetId,name,serialNo,weight,price,active,madeOn", lines[0]);
        assertEquals(id + ",'=SUM(A1) " + tag + "," + masked + ",-1.5,1200.50,true,2026-11-02", lines[1], csv);
        assertEquals(4, lines.length, csv);
        assertFalse(csv.contains(serial) || csv.contains(dashed), "the card is masked: " + csv);

        // Every column, in the DTO's order - the blind index is not one of the response's.
        String all = new String(perform(post(API + "/gadget/export").contentType(MediaType.APPLICATION_JSON)
                .content("{\"search\":{\"gadgetId\":" + id + "}}"), 200).getResponse().getContentAsByteArray(),
                java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("\uFEFFgadgetId,name,active,weight,ratio,amount,price,count,notes,body,page,pageText,serialNo,image,"
                + "madeOn,madeAt,opensAt,stampedAt", all.split("\r\n")[0]);
        assertTrue(all.contains(masked) && !all.contains(dashed), all);
    }

    /** As an .xlsx workbook (Apache POI is on this module's test classpath): numbers, dates, text, never a formula. */
    @Test
    public void anExportAsAWorkbook() throws Exception {
        String tag = unique().substring(0, 10);
        String serial = "44" + String.format("%010d", Math.abs(System.nanoTime() % 10_000_000_000L));
        String dashed = serial.substring(0, 4) + "-" + serial.substring(4, 8) + "-" + serial.substring(8);
        create("gadget", "{\"name\":\"=SUM(A1) " + tag + "\",\"serialNo\":\"" + dashed
                + "\",\"weight\":-1.5,\"madeOn\":\"2026-11-02\"}");
        String body = "{\"search\":{\"name\":\"" + tag + "\"},\"columns\":[\"name\",\"serialNo\",\"weight\",\"madeOn\"],"
                + "\"headers\":[\"Name\",\"Serial\",\"Weight\",\"Made on\"]}";
        // Asked for by the Accept header.
        MvcResult r = perform(post(API + "/gadget/export").contentType(MediaType.APPLICATION_JSON)
                .accept("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").content(body), 200);
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", r.getResponse().getContentType());
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook book = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new java.io.ByteArrayInputStream(r.getResponse().getContentAsByteArray()))) {
            org.apache.poi.ss.usermodel.Sheet sheet = book.getSheet("Gadget");
            assertEquals("Made on", sheet.getRow(0).getCell(3).getStringCellValue());
            org.apache.poi.ss.usermodel.Row row = sheet.getRow(1);
            assertEquals(org.apache.poi.ss.usermodel.CellType.STRING, row.getCell(0).getCellType());
            assertEquals("=SUM(A1) " + tag, row.getCell(0).getStringCellValue());
            assertEquals(dashed.substring(0, 5) + "****" + dashed.substring(9), row.getCell(1).getStringCellValue());
            assertEquals(-1.5d, row.getCell(2).getNumericCellValue());
            assertTrue(org.apache.poi.ss.usermodel.DateUtil.isCellDateFormatted(row.getCell(3)));
            assertEquals(java.time.LocalDate.of(2026, 11, 2), row.getCell(3).getLocalDateTimeCellValue().toLocalDate());
            assertEquals(1, sheet.getLastRowNum());
        }
    }

    /** More rows than a page holds: every page is written, each row once, in the key's order where none is asked. */
    @Test
    public void anExportWritesEveryPage() throws Exception {
        String tag = unique().substring(0, 10);
        List<Object[]> rows = new ArrayList<Object[]>();
        for (int i = 0; i < 1_100; i++) rows.add(new Object[] {tag + "-" + i});
        jdbc.batchUpdate("INSERT INTO gadget (name) VALUES (?)", rows);

        String csv = new String(perform(post(API + "/gadget/export").contentType(MediaType.APPLICATION_JSON)
                .content("{\"search\":{\"name\":\"" + tag + "\"},\"columns\":[\"gadgetId\",\"name\"]}"), 200)
                .getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        String[] lines = csv.split("\r\n");
        assertEquals(1_101, lines.length);
        java.util.Set<String> names = new java.util.HashSet<String>();
        long last = 0;
        for (int i = 1; i < lines.length; i++) {
            String[] cells = lines[i].split(",");
            long id = Long.parseLong(cells[0]);
            assertTrue(id > last, "in the key's order: " + lines[i]);
            last = id;
            assertTrue(names.add(cells[1]), "once: " + lines[i]);
        }
        assertEquals(1_100, names.size());
    }

    // ---- the members of an aggregate ------------------------------------------------

    private JsonNode quote(int status, String method, String body) throws Exception {
        MockHttpServletRequestBuilder request = "PUT".equals(method) ? put(API + "/quote") : post(API + "/quote");
        return body(perform(request.contentType(MediaType.APPLICATION_JSON).content(body), status));
    }

    private List<java.util.Map<String, Object>> lines(long quote) {
        return jdbc.queryForList("SELECT * FROM quote_line WHERE quote_quote_id = ? ORDER BY line_id", quote);
    }

    private static List<Object> column(List<java.util.Map<String, Object>> rows, String name) {
        List<Object> out = new ArrayList<>();
        for (java.util.Map<String, Object> row : rows) {
            Object value = row.get(name);
            out.add(value instanceof Number ? (Object) ((Number) value).longValue() : value);
        }
        return out;
    }

    @Test
    public void anUpdateChangesTheMembersItNamesWhereTheyStand() throws Exception {
        String line = "{\"quantity\":%d,\"card\":\"7712-3456-3456\"}";
        long mine = id(quote(200, "POST", "{\"title\":\"a\",\"lines\":[" + String.format(line, 1) + "," + String.format(line, 2)
                + "]}"), "quoteId");
        long theirs = id(quote(200, "POST", "{\"title\":\"b\",\"lines\":[" + String.format(line, 3) + "]}"), "quoteId");
        jdbc.update("UPDATE quote_line SET checked_by = 'kim'");
        List<java.util.Map<String, Object>> before = lines(mine);
        List<java.util.Map<String, Object>> others = lines(theirs);

        // Read, its title changed and sent back whole: nothing of a line is lost - its key, what no request carries,
        // the card shown masked - and only what a write counts moves on.
        com.fasterxml.jackson.databind.node.ObjectNode read =
                (com.fasterxml.jackson.databind.node.ObjectNode) body(perform(get(API + "/quote/" + mine), 200));
        assertEquals("7712-****-3456", read.get("lines").get(0).get("card").asText(), read.toString());
        quote(200, "PUT", read.put("title", "changed").toString());
        List<java.util.Map<String, Object>> after = lines(mine);
        for (String kept : new String[] {"LINE_ID", "QUANTITY", "CARD", "CHECKED_BY", "MADE_AT"}) {
            assertEquals(column(before, kept), column(after, kept), kept);
        }
        assertEquals(List.of(1L, 1L), column(after, "VERSION"));

        // One line changed, one gone, and one with the other quote's key: a new line of this quote.
        Object first = before.get(0).get("LINE_ID");
        quote(200, "PUT", "{\"quoteId\":" + mine + ",\"lines\":[{\"lineId\":" + others.get(0).get("LINE_ID")
                + ",\"quantity\":7},{\"lineId\":" + first + ",\"card\":\"1111-2222-3333-4444\"}]}");
        after = lines(mine);
        assertEquals(List.of(1L, 7L), column(after, "QUANTITY"));
        assertEquals(column(before, "LINE_ID").get(0), column(after, "LINE_ID").get(0));
        assertEquals("1111-2222-3333-4444", after.get(0).get("CARD"));
        assertEquals("kim", after.get(0).get("CHECKED_BY"));
        assertEquals(others, lines(theirs));

        // Two entries with one key: the second does not write over the first. A new one is checked whole.
        quote(200, "PUT", "{\"quoteId\":" + mine + ",\"lines\":[{\"lineId\":" + first + ",\"quantity\":5},{\"lineId\":" + first
                + ",\"quantity\":6}]}");
        assertEquals(List.of(5L, 6L), column(lines(mine), "QUANTITY"));
        quote(400, "PUT", "{\"quoteId\":" + mine + ",\"lines\":[{\"lineId\":" + first + "},{\"card\":\"1\"}]}");
        assertEquals(2, lines(mine).size());
        quote(200, "PUT", "{\"quoteId\":" + mine + ",\"title\":\"no lines said\"}");
        assertEquals(2, lines(mine).size());
        quote(200, "PUT", "{\"quoteId\":" + mine + ",\"lines\":[]}");
        assertEquals(0, lines(mine).size());
    }

    @Test
    public void aMembersKeyTheRequestGivesIsTheQuotesOwnOrRefused() throws Exception {
        String t = unique().substring(0, 8);
        long mine = id(quote(200, "POST", "{\"labels\":[{\"labelNo\":\"" + t + "-1\",\"text\":\"a\"},{\"labelNo\":\"" + t
                + "-2\",\"text\":\"b\"}]}"), "quoteId");
        quote(200, "POST", "{\"labels\":[{\"labelNo\":\"" + t + "-9\",\"text\":\"theirs\"}]}");
        String labels = "SELECT text FROM quote_label WHERE label_no LIKE '" + t + "%' ORDER BY label_no";

        quote(409, "PUT", "{\"quoteId\":" + mine + ",\"labels\":[{\"labelNo\":\"" + t + "-1\",\"text\":\"x\"},{\"labelNo\":\"" + t
                + "-9\",\"text\":\"x\"}]}");
        quote(409, "PUT", "{\"quoteId\":" + mine + ",\"labels\":[{\"labelNo\":\"" + t + "-3\"},{\"labelNo\":\"" + t + "-3\"}]}");
        assertEquals(List.of("a", "b", "theirs"), jdbc.queryForList(labels, String.class));

        quote(200, "PUT", "{\"quoteId\":" + mine + ",\"labels\":[{\"labelNo\":\"" + t + "-1\",\"text\":\"changed\"},{\"labelNo\":\""
                + t + "-3\",\"text\":\"c\"}]}");
        assertEquals(List.of("changed", "c", "theirs"), jdbc.queryForList(labels, String.class));
    }

    // ---- helpers ------------------------------------------------------------------

    private static String order(long customer, String product, String status, int amount, String memo) {
        return "{\"orderNo\":\"" + unique().substring(0, 12) + "\",\"status\":\"" + status + "\",\"amount\":" + amount
                + ",\"orderedAt\":\"2026-10-01 10:00:00\",\"customerCustomerId\":" + customer
                + (product == null ? "" : ",\"productProductCode\":\"" + product + "\"")
                + ",\"memo\":\"" + memo + "\"}";
    }

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private JsonNode create(String entity, String body) throws Exception {
        return body(perform(post(API + "/" + entity).contentType(MediaType.APPLICATION_JSON).content(body), 200));
    }

    private JsonNode update(String entity, String body) throws Exception {
        return body(perform(
                put(API + "/" + entity).contentType(MediaType.APPLICATION_JSON).content(body), 200));
    }

    private long total(String entity, String search) throws Exception {
        return body(perform(post(API + "/" + entity + "/search").contentType(MediaType.APPLICATION_JSON)
                .content(search), 200)).get("totalElements").asLong();
    }

    /** The first row of a search's page. */
    private JsonNode first(String entity, String search) throws Exception {
        JsonNode content = body(perform(post(API + "/" + entity + "/search").contentType(MediaType.APPLICATION_JSON)
                .content(search), 200)).get("content");
        assertNotNull(content, search);
        return content.get(0);
    }

    private static long id(JsonNode node, String field) {
        assertNotNull(node.get(field), node.toString());
        return node.get(field).asLong();
    }

    private MvcResult perform(MockHttpServletRequestBuilder request, int status) throws Exception {
        MvcResult r = mvc.perform(request).andReturn();
        assertEquals(status, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return r;
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }
}
