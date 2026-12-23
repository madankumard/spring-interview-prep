package com.shoplite.product.catalog;

import java.math.BigDecimal;

/** Snapshot returned for each reserved product: order-service stores it on its order items. */
public record ReservedProduct(Long productId, String name, BigDecimal unitPrice) {

    static ReservedProduct from(Product product) {
        return new ReservedProduct(product.getId(), product.getName(), product.getPrice());
    }
}
