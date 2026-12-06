package com.shoplite.product;

import com.shoplite.validation.NoHtml;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record UpdateProductRequest(
        @NotBlank @Size(max = 100) @NoHtml String name,
        @NotNull @Positive BigDecimal price,
        @NotNull Long version) {
}
