package com.shoplite.product;

import java.math.BigDecimal;

public record ProductResponseV2(Long id, String name, Money price) {

    private static final String CURRENCY = "USD";

    public record Money(BigDecimal amount, String currency) {
    }

    public static ProductResponseV2 from(Product product) {
        return new ProductResponseV2(product.getId(), product.getName(),
                new Money(product.getPrice(), CURRENCY));
    }
}
