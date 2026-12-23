package com.shoplite.order.catalog;

import java.math.BigDecimal;

/** What product-service returns per reserved product: the snapshot an OrderItem stores. */
public record ReservedProduct(Long productId, String name, BigDecimal unitPrice) {
}
