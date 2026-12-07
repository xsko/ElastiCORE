package io.elasticore.sample.ktdddmongo.billing.application

import io.elasticore.sample.ktdddmongo.billing.domain.model.Receipt
import io.elasticore.sample.ktdddmongo.billing.domain.repository.ReceiptRepositoryPort
import io.elasticore.sample.ktdddmongo.shop.domain.event.OrderPlacedEvent
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * Billing's reaction to shop's order being placed: a receipt per order.
 *
 * One bounded context reacting to another's event, in plain Spring code. It
 * runs once shop's transaction has committed; the receipt is one document,
 * written on its own.
 */
@Component
class ReceiptingListener(private val receipts: ReceiptRepositoryPort) {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun on(event: OrderPlacedEvent) {
        val receipt = Receipt()
        receipt.creation().orderId = event.orderId
        receipt.creation().amount = event.totalAmount
        receipts.save(receipt)
    }
}
