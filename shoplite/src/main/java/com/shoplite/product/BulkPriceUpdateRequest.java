package com.shoplite.product;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record BulkPriceUpdateRequest(
        @NotEmpty @Size(max = 100) List<@Valid PriceChange> changes) {
}
