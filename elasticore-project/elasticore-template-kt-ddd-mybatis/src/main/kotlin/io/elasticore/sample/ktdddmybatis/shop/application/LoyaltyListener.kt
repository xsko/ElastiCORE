package io.elasticore.sample.ktdddmybatis.shop.application

import io.elasticore.sample.ktdddmybatis.shop.domain.event.OrderPlacedEvent
import io.elasticore.sample.ktdddmybatis.shop.domain.repository.CustomerRepositoryPort
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * What an order being placed means for the customer: counts the orders a
 * customer has placed.
 *
 * Plain Spring code, written by hand. It runs after the order's transaction
 * has committed, in a transaction of its own, so a failure here does not undo
 * the order. A step that must run in the caller's transaction - to see what
 * the signed-in user may do - is a plain @EventListener instead.
 */
@Component
// Open: its transaction is a proxy, made by subclassing.
open class LoyaltyListener(private val customers: CustomerRepositoryPort) {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    open fun on(event: OrderPlacedEvent) {
        // The next step goes here, with customers.
    }
}
