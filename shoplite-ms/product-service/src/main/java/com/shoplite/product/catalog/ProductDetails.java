package com.shoplite.product.catalog;

import java.math.BigDecimal;
import java.time.Instant;

/** Read model of one product, cached in Redis as JSON (never cache the JPA entity itself). */
public record ProductDetails(Long id, String name, BigDecimal price, int stockQuantity, Long version,
                             Instant createdAt, String createdBy, Instant updatedAt, String updatedBy) {

    static ProductDetails from(Product product) {
        return new ProductDetails(product.getId(), product.getName(), product.getPrice(),
                product.getStockQuantity(), product.getVersion(),
                product.getCreatedAt(), product.getCreatedBy(), product.getUpdatedAt(), product.getUpdatedBy());
    }
}

