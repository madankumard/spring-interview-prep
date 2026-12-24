package com.shoplite.product.catalog;

import java.math.BigDecimal;
import java.time.Instant;

public record ProductResponseV2(Long id, String name, Money price, Audit audit) {

    private static final String CURRENCY = "USD";

    public record Money(BigDecimal amount, String currency) {
    }

    public record Audit(Instant createdAt, String createdBy, Instant updatedAt, String updatedBy) {
    }

    public static ProductResponseV2 from(Product product) {
        return new ProductResponseV2(product.getId(), product.getName(),
                new Money(product.getPrice(), CURRENCY),
                new Audit(product.getCreatedAt(), product.getCreatedBy(),
                        product.getUpdatedAt(), product.getUpdatedBy()));
    }

    public static ProductResponseV2 from(ProductDetails product) {
        return new ProductResponseV2(product.id(), product.name(),
                new Money(product.price(), CURRENCY),
                new Audit(product.createdAt(), product.createdBy(), product.updatedAt(), product.updatedBy()));
    }
}
