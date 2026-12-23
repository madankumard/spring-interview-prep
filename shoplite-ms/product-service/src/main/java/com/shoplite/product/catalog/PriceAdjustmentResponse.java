package com.shoplite.product.catalog;

import java.math.BigDecimal;

public record PriceAdjustmentResponse(int updatedCount, BigDecimal catalogAveragePrice) {
}
