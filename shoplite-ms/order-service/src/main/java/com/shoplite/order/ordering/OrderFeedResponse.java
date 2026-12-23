package com.shoplite.order.ordering;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderFeedResponse(List<Item> orders, String nextCursor) {
    public record Item(Long id, Instant placedAt, OrderStatus status, BigDecimal total) {
        static Item from(Order order) {
            return new Item(order.getId(), order.getPlacedAt(), order.getStatus(), order.getTotal());
        }
    }
}
