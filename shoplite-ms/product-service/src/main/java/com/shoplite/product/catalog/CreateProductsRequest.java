package com.shoplite.product.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateProductsRequest(
        @NotEmpty @Size(max = 1000) List<@Valid CreateProductRequest> products) {
}
