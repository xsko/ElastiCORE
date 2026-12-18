package ktdddmongo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.elasticore.sample.ktdddmongo.shop.application.OrderService;
import io.elasticore.sample.ktdddmongo.shop.application.port.inbound.OrderUseCase;
import io.elasticore.sample.ktdddmongo.shop.domain.event.OrderCancelledEvent;
import io.elasticore.sample.ktdddmongo.shop.domain.event.OrderPlacedEvent;
import io.elasticore.sample.ktdddmongo.shop.domain.model.Order;
import io.elasticore.sample.ktdddmongo.shop.domain.model.OrderItem;
import io.elasticore.sample.ktdddmongo.shop.domain.model.Product;
import io.elasticore.sample.ktdddmongo.shop.domain.repository.OrderRepositoryPort;
import io.elasticore.sample.ktdddmongo.shop.infrastructure.persistence.OrderRepositoryAdapter;
import io.elasticore.sample.ktdddmongo.shop.infrastructure.persistence.ShopOutboxRelay;
import io.elasticore.springboot3.domain.Lookup;
import io.elasticore.springboot3.outbox.OutboxEnvelope;
import io.elasticore.springboot3.validation.InvariantViolationException;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The domain model and the hexagon over MongoDB in Kotlin (issue 412) - the
 * tests of elasticore-template-ddd-mongo, in Java - over HTTP, the
 * ports and a real MongoDB replica set: an aggregate is one document, its
 * members inside it; its invariants, commands and events hold as over JPA;
 * the outbox records an event in the transaction of the change. What is
 * stored is read back with MongoTemplate, to show how it is kept.
 * KtDddMongoApiTest runs it on a replica set Testcontainers starts;
 * KtDddMongoApiOnServerTest on the one ELASTICORE_IT_MONGODB_URI names.
 */
@SpringBootTest(classes = KtDddMongoSampleApp.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class KtDddMongoApi {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final String SHOP = "/api/v1/shop";

    @LocalServerPort
    int port;

    @Autowired
    ObjectMapper json;

    @Autowired
    MongoTemplate mongo;

    @Autowired
    OrderRepositoryPort orders;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    ShopOutboxRelay relay;

    @Autowired
    KtDddMongoSampleApp.SentMessages sent;

    @Autowired
    Lookup lookup;

    @Autowired
    OrderUseCase orderUseCase;

    /** A database of its own for each run, so that runs never see each other's documents. */
    static String database() {
        return "ktdddshop_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    @AfterEach
    void disarm() {
        KtDddMongoSampleApp.CommitRefuser.armed = false;
    }

    // ---- one document per aggregate -----------------------------------------------------

    @Test
    public void anAggregateIsOneDocumentWithItsMembersInside() throws Exception {
        String productId = product("Apple", "12.50");
        JsonNode customer = create("customer", "{\"firstName\":\"Kim\",\"lastName\":\"Min\",\"email\":\"" + unique()
                + "@a.com\",\"vipProfile\":{\"tier\":\"GOLD\",\"discountRate\":5}}");
        long customerId = customer.get("customerId").asLong();
        assertTrue(customerId >= 1, customer.toString());
        // The member's key from its own sequence, drawn by the adapter.
        assertTrue(customer.get("vipProfile").get("profileId").asLong() >= 1, customer.toString());

        String orderId = order(customerId, productId, 2);
        JsonNode read = body(send("GET", SHOP + "/order/" + orderId, null), 200);
        // The other aggregates the order names by their ids, read with it.
        assertEquals(customerId, read.get("customerId").asLong(), read.toString());
        assertEquals("Kim", read.get("customerFirstName").asText(), read.toString());
        JsonNode items = read.get("items");
        assertEquals(1, items.size(), read.toString());
        assertEquals(productId, items.get(0).get("productId").asText(), read.toString());
        assertEquals("Apple", items.get(0).get("productName").asText(), read.toString());
        assertEquals(0, read.get("version").asLong(), read.toString());

        // How it is stored: the items inside the order's document, without their way back to it;
        // the customer and the product by their ids; no collection of items.
        Document stored = mongo.getCollection("shop_order").find(new Document("_id", orderId)).first();
        assertNotNull(stored);
        assertEquals(customerId, ((Number) stored.get("customerId")).longValue(), stored.toJson());
        assertFalse(stored.containsKey("customer"), stored.toJson());
        List<?> embedded = (List<?>) stored.get("items");
        assertEquals(1, embedded.size(), stored.toJson());
        Document item = (Document) embedded.get(0);
        assertEquals(productId, item.get("productId"), stored.toJson());
        assertFalse(item.containsKey("order"), stored.toJson());
        assertFalse(item.containsKey("product"), stored.toJson());
        assertFalse(mongo.collectionExists("shop_order_item"));
        Document storedCustomer = mongo.getCollection("shop_customer").find(new Document("_id", customerId)).first();
        assertNotNull(storedCustomer);
        assertEquals("GOLD", ((Document) storedCustomer.get("vipProfile")).get("tier"), storedCustomer.toJson());
        assertFalse(mongo.collectionExists("shop_vip_profile"));

        // Read through the port, each member knows its root again, and the root that it was loaded.
        Order loaded = orders.findById(orderId).orElseThrow();
        assertSame(loaded, loaded.getItems().get(0).getOrder());
    }

    // ---- what the aggregate promises -------------------------------------------------------

    @Test
    public void anInvariantIsKeptOnCreateAndOnUpdate() throws Exception {
        String productId = product("Pear", "3.00");
        long customerId = customer();
        long before = mongo.getCollection("shop_order").countDocuments();
        HttpResponse<String> empty = send("POST", SHOP + "/order", "{\"orderDate\":\"2026-12-07 10:00:00\","
                + "\"customerId\":" + customerId + ",\"items\":[]}", 422);
        assertTrue(empty.body().contains("an order has at least one line"), empty.body());
        assertEquals(before, mongo.getCollection("shop_order").countDocuments());

        // The domain lets the last item go; the port refuses to write the order so.
        String orderId = order(customerId, productId, 1);
        Order order = orders.findById(orderId).orElseThrow();
        order.removeOrderItem(order.getItems().get(0));
        InvariantViolationException emptied = assertThrows(InvariantViolationException.class, () -> orders.save(order));
        assertEquals("invariant.Order.items-size-gt-0", emptied.getCode());
        Document stored = mongo.getCollection("shop_order").find(new Document("_id", orderId)).first();
        assertEquals(1, ((List<?>) stored.get("items")).size(), stored.toJson());

        // A product without a price: its own invariant.
        send("POST", SHOP + "/product", "{\"name\":\"Free\",\"sku\":\"" + unique() + "\",\"price\":0}", 422);
    }

    @Test
    public void aReferenceByIdentityMustExist() throws Exception {
        String productId = product("Plum", "1.00");
        HttpResponse<String> missing = send("POST", SHOP + "/order", "{\"orderDate\":\"2026-12-07 10:00:00\","
                + "\"customerId\":987654321,\"items\":[{\"productId\":\"" + productId
                + "\",\"quantity\":1,\"unitPrice\":1}]}", 404);
        assertTrue(missing.body().contains("Customer 987654321 does not exist"), missing.body());
        long customerId = customer();
        send("POST", SHOP + "/order", "{\"orderDate\":\"2026-12-07 10:00:00\",\"customerId\":" + customerId
                + ",\"items\":[{\"productId\":\"no-such-product\",\"quantity\":1,\"unitPrice\":1}]}", 404);
    }

    @Test
    public void aStaleVersionIsRefused() throws Exception {
        String orderId = order(customer(), product("Fig", "2.00"), 1);
        JsonNode shipped = body(send("POST", SHOP + "/order/" + orderId + "/ship", "{\"trackingNumber\":\"T-9\"}"), 200);
        assertEquals(1, shipped.get("version").asLong(), shipped.toString());
        HttpResponse<String> stale = send("PUT", SHOP + "/order", "{\"orderId\":\"" + orderId
                + "\",\"version\":0,\"notes\":\"late\"}", 409);
        assertEquals("stale", json.readTree(stale.body()).get("code").asText(), stale.body());
        send("PUT", SHOP + "/order", "{\"orderId\":\"" + orderId + "\",\"version\":1,\"notes\":\"on time\"}", 200);
    }

    // ---- commands and lifecycles -----------------------------------------------------------

    @Test
    public void aCommandIsTheAggregatesRule() throws Exception {
        String orderId = order(customer(), product("Kiwi", "4.00"), 3);
        JsonNode shipped = body(send("POST", SHOP + "/order/" + orderId + "/ship", "{\"trackingNumber\":\"TRK-1\"}"), 200);
        assertEquals("SHP", shipped.get("status").asText(), shipped.toString());
        assertEquals("TRK-1", shipped.get("trackingNumber").asText(), shipped.toString());
        // The rule refuses what the state does not allow (409), and the document stays as it was.
        send("POST", SHOP + "/order/" + orderId + "/cancel", null, 409);
        send("POST", SHOP + "/order/" + orderId + "/ship", "{\"trackingNumber\":\"TRK-2\"}", 409);
        assertEquals("TRK-1", mongo.getCollection("shop_order").find(new Document("_id", orderId)).first()
                .get("trackingNumber"));
        // A command for an order that is not there is a 404.
        send("POST", SHOP + "/order/no-such-order/cancel", null, 404);
    }

    @Test
    public void aLifecycleMovesStampsAndKeepsADeletedDocument() throws Exception {
        JsonNode shipment = create("shipment", "{\"carrier\":\"DHL\"}");
        String id = shipment.get("shipmentId").asText();
        assertEquals("RDY", shipment.get("status").asText(), shipment.toString());
        assertEquals("DUE", shipment.get("fee").asText(), shipment.toString());
        JsonNode sent = body(send("POST", SHOP + "/shipment/" + id + "/send", null), 200);
        assertEquals("SNT", sent.get("status").asText(), sent.toString());
        assertFalse(sent.get("sentAt").isNull(), sent.toString());
        // Not from SENT: the lifecycle says READY -> CANCELLED only.
        send("POST", SHOP + "/shipment/" + id + "/cancel", null, 409);

        send("DELETE", SHOP + "/shipment/" + id, null, 200);
        send("GET", SHOP + "/shipment/" + id, null, 404);
        Document stored = mongo.getCollection("shop_shipment").find(new Document("_id", id)).first();
        assertNotNull(stored, "a deleted shipment is kept (@deleted)");
        assertNotNull(stored.get("deletedAt"), stored.toJson());
    }

    // ---- events and the outbox -------------------------------------------------------------

    @Test
    public void anEventIsRecordedWithItsChangeAndRelayed() throws Exception {
        long customerId = customer();
        String productId = product("Melon", "7.00");
        Order order = newOrder(customerId, productId);
        order.raisePlaced();
        Order saved = new TransactionTemplate(transactions).execute(status -> orders.save(order));
        String orderId = saved.getOrderId();

        // Recorded in the transaction of the order, numbered from a sequence.
        List<Document> messages = outbox(orderId);
        assertEquals(1, messages.size());
        assertEquals(OrderPlacedEvent.class.getName(), messages.get(0).get("eventType"));
        assertNull(messages.get(0).get("publishedAt"));
        assertTrue(((Number) messages.get(0).get("_id")).longValue() >= 1);
        // Billing heard it once the order was committed: a receipt of its own.
        Document receipt = mongo.getCollection("bill_receipt").find(new Document("orderId", orderId)).first();
        assertNotNull(receipt, "billing's listener writes a receipt");

        // The relay sends it and marks it sent.
        sent.sent.clear();
        assertTrue(relay.relay() >= 1);
        List<String> relayed = new ArrayList<String>();
        for (OutboxEnvelope envelope : sent.sent) relayed.add(envelope.getAggregateId());
        assertTrue(relayed.contains(orderId), relayed.toString());
        assertNotNull(outbox(orderId).get(0).get("publishedAt"));

        // A command's event through the API: the order cancelled is recorded too.
        send("POST", SHOP + "/order/" + orderId + "/cancel", null, 200);
        assertEquals(2, outbox(orderId).size());
        assertEquals(OrderCancelledEvent.class.getName(), outbox(orderId).get(1).get("eventType"));
    }

    @Test
    public void aChangeRefusedAtCommitLeavesNoMessageBehind() throws Exception {
        long customerId = customer();
        Order order = newOrder(customerId, product("Lime", "1.50"));
        order.raisePlaced();
        order.cancel();
        KtDddMongoSampleApp.CommitRefuser.armed = true;
        assertThrows(IllegalStateException.class,
                () -> new TransactionTemplate(transactions).execute(status -> orders.save(order)));
        // Neither the order nor the Placed message the outbox recorded before the refusal.
        String orderId = order.getOrderId();
        assertNotNull(orderId);
        assertEquals(0, mongo.getCollection("shop_order").countDocuments(new Document("_id", orderId)));
        assertTrue(outbox(orderId).isEmpty(), outbox(orderId).toString());
    }

    @Test
    public void theOutboxWritesInAMongoTransaction() {
        assertInstanceOf(MongoTransactionManager.class, transactions);
    }

    // ---- the hexagon -------------------------------------------------------------------------

    @Test
    public void theApplicationIsEnteredThroughItsPortsAndReachesStorageThroughThem() throws Exception {
        assertInstanceOf(OrderService.class, orderUseCase);
        assertInstanceOf(OrderRepositoryAdapter.class, orders);
        String productId = product("Grape", "9.00");
        Object found = lookup.find(Product.class, productId);
        assertInstanceOf(Product.class, found);
        assertEquals("Grape", ((Product) found).getName());
        assertNull(lookup.find(Product.class, "no-such-product"));

        JsonNode page = body(send("POST", SHOP + "/product/search", "{\"name\":\"Grap\"}"), 200);
        assertTrue(page.get("totalElements").asLong() >= 1, page.toString());
    }

    // ---- search -------------------------------------------------------------------------------

    /**
     * {@code @searchFlag} over MongoDB under the hexagon, in Kotlin: noVip (isNull on the member the customer's
     * document holds) and awaitingShipment (isNull on a value of the order's document) - true asks the condition,
     * false its pair, absent nothing.
     */
    @Test
    public void aSearchFlagAsksTheDocumentWithoutAValue() throws Exception {
        String last = "Flag" + unique();
        long plain = create("customer", "{\"firstName\":\"Lee\",\"lastName\":\"" + last + "\",\"email\":\"" + unique()
                + "@a.com\"}").get("customerId").asLong();
        long vip = create("customer", "{\"firstName\":\"Kim\",\"lastName\":\"" + last + "\",\"email\":\"" + unique()
                + "@a.com\",\"vipProfile\":{\"tier\":\"GOLD\",\"discountRate\":5}}").get("customerId").asLong();
        String byName = "\"lastName\":\"" + last + "\"";
        assertEquals(2, total("customer", "{" + byName + "}"));
        assertEquals(List.of(plain), ids("customer", "{" + byName + ",\"noVip\":true}", "customerId"));
        assertEquals(List.of(vip), ids("customer", "{" + byName + ",\"noVip\":false}", "customerId"));

        String productId = product("Flagged", "3.00");
        String waiting = order(vip, productId, 1);
        String shipped = order(vip, productId, 1);
        send("POST", SHOP + "/order/" + shipped + "/ship", "{\"trackingNumber\":\"TRK-F\"}", 200);
        String mine = "\"customerId\":" + vip;
        assertEquals(2, total("order", "{" + mine + "}"));
        assertEquals(List.of(waiting), ids("order", "{" + mine + ",\"awaitingShipment\":true}", "orderId"));
        assertEquals(List.of(shipped), ids("order", "{" + mine + ",\"awaitingShipment\":false}", "orderId"));
    }

    private long total(String entity, String search) throws Exception {
        return body(send("POST", SHOP + "/" + entity + "/search", search), 200).get("totalElements").asLong();
    }

    /** The keys a search finds, as numbers when they are numbers. */
    private List<Object> ids(String entity, String search, String key) throws Exception {
        List<Object> out = new ArrayList<Object>();
        for (JsonNode row : body(send("POST", SHOP + "/" + entity + "/search", search), 200).get("content")) {
            JsonNode id = row.get(key);
            out.add(id.isNumber() ? (Object) id.asLong() : id.asText());
        }
        return out;
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private Order newOrder(long customerId, String productId) {
        Order order = new Order();
        order.creation().setOrderDate(LocalDateTime.now());
        order.creation().setCustomerId(customerId);
        order.creation().setTotalAmount(new BigDecimal("7.00"));
        OrderItem item = new OrderItem();
        item.setProductId(productId);
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal("7.00"));
        order.addOrderItem(item);
        return order;
    }

    private List<Document> outbox(String orderId) {
        List<Document> out = new ArrayList<Document>();
        mongo.getCollection("shop_outbox").find(new Document("aggregateId", orderId)).sort(new Document("_id", 1))
                .into(out);
        return out;
    }

    private String product(String name, String price) throws Exception {
        return create("product", "{\"name\":\"" + name + "\",\"sku\":\"" + unique() + "\",\"price\":" + price + "}")
                .get("productId").asText();
    }

    private long customer() throws Exception {
        return create("customer", "{\"firstName\":\"Lee\",\"lastName\":\"Ann\",\"email\":\"" + unique() + "@a.com\"}")
                .get("customerId").asLong();
    }

    private String order(long customerId, String productId, int quantity) throws Exception {
        return create("order", "{\"orderDate\":\"2026-12-07 10:00:00\",\"customerId\":" + customerId
                + ",\"items\":[{\"productId\":\"" + productId + "\",\"quantity\":" + quantity + ",\"unitPrice\":2.5}]}")
                .get("orderId").asText();
    }

    private JsonNode create(String entity, String body) throws Exception {
        return body(send("POST", SHOP + "/" + entity, body), 200);
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> send(String method, String path, String body, int status) throws Exception {
        HttpResponse<String> response = send(method, path, body);
        assertEquals(status, response.statusCode(), method + " " + path + ": " + response.body());
        return response;
    }

    private JsonNode body(HttpResponse<String> response, int status) throws Exception {
        assertEquals(status, response.statusCode(), response.body());
        return json.readTree(response.body());
    }
}
