package com.shoplite.product.catalog;

import java.math.BigDecimal;

public record ProductResponse(Long id, String name, BigDecimal price, int stockQuantity, Long version) {

    static ProductResponse from(Product product) {
        return new ProductResponse(product.getId(), product.getName(), product.getPrice(),
                product.getStockQuantity(), product.getVersion());
    }

    static ProductResponse from(ProductDetails product) {
        return new ProductResponse(product.id(), product.name(), product.price(),
                product.stockQuantity(), product.version());
    }
}
