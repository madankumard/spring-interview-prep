package com.shoplite.product.catalog;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record PriceAdjustmentRequest(
        @NotBlank @Size(max = 100) String nameContains,
        @NotNull @DecimalMin("-50.0") @DecimalMax("100.0")BigDecimal percent) {
}
