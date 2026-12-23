package com.shoplite.order.catalog;

import java.util.List;

/** Body of product-service's POST /api/products/reservations. */
public record StockReservationRequest(List<Line> items) {

    public record Line(Long productId, int quantity) {
    }
}
