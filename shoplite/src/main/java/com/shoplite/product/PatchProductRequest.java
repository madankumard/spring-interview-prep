package com.shoplite.product;

import com.shoplite.validation.NoHtml;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record PatchProductRequest(
        @Size(min = 1, max = 100) @NoHtml String name,
        @Positive BigDecimal price) {
}
