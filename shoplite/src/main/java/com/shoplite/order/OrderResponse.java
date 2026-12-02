package com.shoplite.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderResponse(Long id, String customerEmail, Instant placedAt,
                            BigDecimal total, List<Item> items) {

    public record Item(Long id, Long productId, String productName, int quantity,
                       BigDecimal unitPrice, BigDecimal lineTotal) {
    }

    static OrderResponse from(Order order) {
        List<Item> items = order.getItems().stream()
                .map(item -> new Item(
                        item.getId(),
                        item.getProduct().getId(),
                        item.getProduct().getName(),
                        item.getQuantity(),
                        item.getUnitPrice(),
                        item.getLineTotal()))
                .toList();
        return new OrderResponse(order.getId(), order.getCustomerEmail(), order.getPlacedAt(),
                order.getTotal(), items);
    }
}
