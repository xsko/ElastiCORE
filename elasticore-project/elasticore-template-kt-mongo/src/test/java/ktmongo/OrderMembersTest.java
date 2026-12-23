package ktmongo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.elasticore.sample.ktmongo.shop.application.PurchaseOrderService;
import io.elasticore.sample.ktmongo.shop.application.dto.LineGiftDTO;
import io.elasticore.sample.ktmongo.shop.application.dto.OrderLineDTO;
import io.elasticore.sample.ktmongo.shop.application.dto.PurchaseOrderDTO;
import io.elasticore.sample.ktmongo.shop.domain.model.LineGift;
import io.elasticore.sample.ktmongo.shop.domain.model.OrderLine;
import io.elasticore.sample.ktmongo.shop.domain.model.PurchaseOrder;
import io.elasticore.sample.ktmongo.shop.infrastructure.persistence.CustomerRepository;
import io.elasticore.sample.ktmongo.shop.infrastructure.persistence.ProductRepository;
import io.elasticore.sample.ktmongo.shop.infrastructure.persistence.PurchaseOrderRepository;
import io.elasticore.sample.ktmongo.shop.infrastructure.persistence.ShopRepositoryHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.UpdateDefinition;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The lines a request sends with their order, over the generated MongoDB service without a database: an entry with the
 * key of a line the document holds changes that line, any other is a new one with a number of its own - and so for the
 * gifts of a line. The same over HTTP and a real MongoDB is ShopApi, where Docker or a server is at hand.
 */
class OrderMembersTest {

    private final PurchaseOrderRepository orders = mock(PurchaseOrderRepository.class);
    private final PurchaseOrderService service = new PurchaseOrderService(new ShopRepositoryHelper(
            mock(CustomerRepository.class), mock(ProductRepository.class), orders));
    private final PurchaseOrder stored = new PurchaseOrder();

    OrderMembersTest() {
        AtomicLong next = new AtomicLong(100);
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.findAndModify(
                        any(Query.class),
                        any(UpdateDefinition.class),
                        any(FindAndModifyOptions.class),
                        any(Class.class),
                        anyString()))
                .thenAnswer(call -> new Document("value", next.incrementAndGet()));
        ReflectionTestUtils.setField(service, "mongo", mongo);
        stored.setOrderId(7L);
        stored.setLines(new ArrayList<>(List.of(line(1L, "SKU-1"), line(2L, "SKU-2"))));
        when(orders.findById(7L)).thenReturn(Optional.of(stored));
        when(orders.save(any(PurchaseOrder.class))).thenAnswer(call -> call.getArgument(0));
    }

    private static OrderLine line(long id, String sku) {
        OrderLine line = new OrderLine();
        line.setLineId(id);
        line.setSku(sku);
        line.setQty(1);
        line.setPackedBy("kim");
        line.setContact("keeper@example.com");
        LineGift gift = new LineGift();
        gift.setGiftId(id * 10);
        gift.setText("card");
        gift.setPackedBy("lee");
        line.setGifts(new ArrayList<>(List.of(gift)));
        return line;
    }

    private static OrderLineDTO entry(Long id, Integer qty) {
        OrderLineDTO dto = new OrderLineDTO();
        dto.setLineId(id);
        dto.setQty(qty);
        return dto;
    }

    private List<OrderLine> send(OrderLineDTO... entries) {
        PurchaseOrderDTO dto = new PurchaseOrderDTO();
        dto.setOrderId(7L);
        dto.setLines(new ArrayList<>(List.of(entries)));
        service.update(dto);
        return new ArrayList<>(stored.getLines());
    }

    @Test
    void anEntryChangesTheLineItNamesAndLeavesWhatItDoesNotCarry() {
        OrderLine second = stored.getLines().get(1);
        OrderLineDTO entry = entry(2L, 5);
        entry.setContact("ke****@example.com");

        List<OrderLine> lines = send(entry);
        assertEquals(1, lines.size(), "the line no entry names is gone");
        assertSame(second, lines.get(0));
        assertEquals(5, second.getQty());
        assertEquals("SKU-2", second.getSku());
        assertEquals("kim", second.getPackedBy());
        assertEquals("keeper@example.com", second.getContact(), "the masked text sent back as shown");
        assertEquals("lee", second.getGifts().get(0).getPackedBy());

        entry.setContact("moved@example.com");
        assertEquals("moved@example.com", send(entry).get(0).getContact());
    }

    @Test
    void anyOtherEntryIsANewLineWithANumberOfItsOwn() {
        OrderLineDTO unknown = entry(99L, 3);
        unknown.setSku("SKU-3");
        OrderLineDTO again = entry(1L, 4);
        again.setSku("SKU-4");

        List<OrderLine> lines = send(entry(1L, 2), again, unknown);
        assertEquals(List.of(1L, 101L, 102L), lines.stream().map(OrderLine::getLineId).toList());
        assertEquals(List.of(2, 4, 3), lines.stream().map(OrderLine::getQty).toList());
        assertEquals("kim", lines.get(0).getPackedBy());
        assertNull(lines.get(1).getPackedBy());
    }

    @Test
    void theGiftsOfALineGoByTheSameRules() {
        LineGiftDTO kept = new LineGiftDTO();
        kept.setGiftId(10L);
        kept.setText("ribbon");
        LineGiftDTO unknown = new LineGiftDTO();
        unknown.setGiftId(20L);
        unknown.setText("box");
        OrderLineDTO entry = entry(1L, null);
        entry.setGifts(new ArrayList<>(List.of(unknown, kept)));

        List<LineGift> gifts = new ArrayList<>(send(entry).get(0).getGifts());
        assertEquals(List.of("box", "ribbon"), gifts.stream().map(LineGift::getText).toList());
        assertEquals("lee", gifts.get(1).getPackedBy());
        assertNull(gifts.get(0).getPackedBy());
        assertNotNull(gifts.get(0).getGiftId(), "drawn from the sequence");
        assertTrue(gifts.get(0).getGiftId() > 100, "not the one the request sent");
    }

    @Test
    void anEmptyListRemovesTheLinesAndNoListLeavesThem() {
        PurchaseOrderDTO dto = new PurchaseOrderDTO();
        dto.setOrderId(7L);
        dto.setMemo("only the memo");
        service.update(dto);
        assertEquals(2, stored.getLines().size());
        assertEquals(0, send().size());
    }
}
