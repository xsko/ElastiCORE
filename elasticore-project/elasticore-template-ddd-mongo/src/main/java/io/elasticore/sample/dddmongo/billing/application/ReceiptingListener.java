package io.elasticore.sample.dddmongo.billing.application;

import io.elasticore.sample.dddmongo.billing.domain.model.Receipt;
import io.elasticore.sample.dddmongo.billing.domain.repository.ReceiptRepositoryPort;
import io.elasticore.sample.dddmongo.shop.domain.event.OrderPlacedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Billing's reaction to shop's order being placed: a receipt per order.
 *
 * One bounded context reacting to another's event, in plain Spring code. The
 * event is shop's published language - shop's env.yml publishes OrderPlaced
 * and billing's says it uses shop. It runs once shop's transaction has
 * committed; the receipt is one document, written on its own.
 */
@Component
public class ReceiptingListener {

    private final ReceiptRepositoryPort receipts;

    public ReceiptingListener(ReceiptRepositoryPort receipts) {
        this.receipts = receipts;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(OrderPlacedEvent event) {
        Receipt receipt = new Receipt();
        receipt.creation().setOrderId(event.getOrderId());
        receipt.creation().setAmount(event.getTotalAmount());
        receipts.save(receipt);
    }
}
