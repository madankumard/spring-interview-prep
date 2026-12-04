package com.shoplite.product;

import java.math.BigDecimal;

public record PriceAdjustmentResponse(int updatedCount, BigDecimal catalogAveragePrice) {
}
