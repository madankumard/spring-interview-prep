package com.shoplite.order.ordering;

import com.shoplite.order.common.Address;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderResponse(Long id, String customerEmail, Instant placedAt, OrderStatus status,
                            PaymentMethod paymentMethod, Address shippingAddress,
                            BigDecimal total, List<Item> items) {

    public record Item(Long id, Long productId, String productName, int quantity,
                       BigDecimal unitPrice, BigDecimal lineTotal) {
    }

    static OrderResponse from(Order order) {
        List<Item> items = order.getItems().stream()
                .map(item -> new Item(
                        item.getId(),
                        item.getProductId(),
                        item.getProductName(),
                        item.getQuantity(),
                        item.getUnitPrice(),
                        item.getLineTotal()))
                .toList();
        return new OrderResponse(order.getId(), order.getCustomerEmail(), order.getPlacedAt(),
                order.getStatus(), order.getPaymentMethod(), order.getShippingAddress(),
                order.getTotal(), items);
    }
}
