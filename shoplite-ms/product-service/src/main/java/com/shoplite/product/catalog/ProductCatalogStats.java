package com.shoplite.product.catalog;

import java.math.BigDecimal;

public record ProductCatalogStats(long productCount, BigDecimal averagePrice) {
}
