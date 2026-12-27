package com.shoplite.product.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** One line of a stock reservation: how many units of one product it holds. */
@Embeddable
public record ReservationLine(
        @Column(name = "product_id", nullable = false) Long productId,
        @Column(nullable = false) int quantity) {
}
