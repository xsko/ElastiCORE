package io.elasticore.sample.ktdddmybatis.shop.domain.service

import io.elasticore.sample.ktdddmybatis.shop.domain.repository.OrderRepositoryPort
import io.elasticore.sample.ktdddmybatis.shop.domain.repository.ProductRepositoryPort
import org.springframework.stereotype.Service

/**
 * What an order costs once the products it names are priced: an operation of
 * no single aggregate, so a domain service.
 *
 * Plain Spring code, written by hand: the repository ports of the aggregates
 * it spans in its constructor. It sits in the domain.service package
 * (namespace.domainService), which the architecture test checks as domain
 * code - it may name no outer layer.
 */
@Service
class PricingService(
    private val orders: OrderRepositoryPort,
    private val products: ProductRepositoryPort
) {
    // The operation goes here, with orders and products.
}
