package io.elasticore.springboot3.graphql.fixture;

import io.elasticore.springboot3.graphql.GraphQlDomain;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

import java.util.List;

/**
 * A declared @searchable DTO that keeps a relation under @search - the entity Customer - while the DTO sends
 * the customer by its key: no other class takes the name CustomerInput, so the search input keeps it.
 */
public final class DeclaredSearch {

    private DeclaredSearch() {}

    @jakarta.persistence.Entity
    public static class Customer {
        @jakarta.persistence.Id
        private String customerId;

        private String name;

        public String getCustomerId() {
            return customerId;
        }

        public void setCustomerId(String customerId) {
            this.customerId = customerId;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }

    public static class OrderDTO {
        private Long orderId;
        private String customerId;

        public Long getOrderId() {
            return orderId;
        }

        public void setOrderId(Long orderId) {
            this.orderId = orderId;
        }

        public String getCustomerId() {
            return customerId;
        }

        public void setCustomerId(String customerId) {
            this.customerId = customerId;
        }
    }

    public static class OrderSrchDTO {
        private String note;
        private Customer customer;

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }

        public Customer getCustomer() {
            return customer;
        }

        public void setCustomer(Customer customer) {
            this.customer = customer;
        }
    }

    @Controller
    @GraphQlDomain("sales")
    public static class OrderGraphQlController {
        @QueryMapping("orders")
        public List<OrderDTO> orders(@Argument("search") OrderSrchDTO search) {
            return null;
        }

        @MutationMapping
        public OrderDTO createOrder(@Argument("input") OrderDTO input) {
            return input;
        }
    }
}
