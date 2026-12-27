package com.shoplite.order.catalog;

import java.util.List;
import java.util.UUID;

/** Body of product-service's POST /api/products/reservations. */
public record StockReservationRequest(UUID reservationId, List<Line> items) {

    public record Line(Long productId, int quantity) {
    }
}