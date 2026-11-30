package com.shoplite.product;

import java.math.BigDecimal;

public record ProductCatalogStats(long productCount, BigDecimal averagePrice) {
}
