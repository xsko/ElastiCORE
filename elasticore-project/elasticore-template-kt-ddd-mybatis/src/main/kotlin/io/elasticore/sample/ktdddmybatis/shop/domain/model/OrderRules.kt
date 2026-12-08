package io.elasticore.sample.ktdddmybatis.shop.domain.model

import java.math.BigDecimal
import java.util.function.Predicate

/**
 * Named rules about an order, asked of one already in hand.
 *
 * Predicates rather than boolean functions, so that two combine into a third:
 * highValue().and(hasLines()). A rule asked about nothing (null) answers no.
 */
object OrderRules {

    private val HIGH_VALUE = BigDecimal("100")

    /** More than 100. */
    @JvmStatic
    fun highValue(): Predicate<Order?> = Predicate { order ->
        order?.totalAmount != null && order.totalAmount!! > HIGH_VALUE
    }

    /** At least one line. */
    @JvmStatic
    fun hasLines(): Predicate<Order?> = Predicate { order -> !order?.items.isNullOrEmpty() }
}
