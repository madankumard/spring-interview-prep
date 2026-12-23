package com.shoplite.order.ordering;

import java.math.BigDecimal;

public record ProductSale(Long orderId, Long orderItemId, int quantity,
                          BigDecimal unitPrice, BigDecimal lineTotal) {

    static ProductSale from(OrderItem item) {
        return new ProductSale(
                item.getOrder().getId(),
                item.getId(),
                item.getQuantity(),
                item.getUnitPrice(),
                item.getLineTotal());
    }
}
