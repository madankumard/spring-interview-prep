package com.shoplite.product.catalog;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record PriceChange(
        @NotNull Long productId,
        @NotNull @Positive BigDecimal price) {
}
