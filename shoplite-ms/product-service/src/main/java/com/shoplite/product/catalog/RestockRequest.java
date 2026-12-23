package com.shoplite.product.catalog;

import jakarta.validation.constraints.Positive;

public record RestockRequest(@Positive int quantity) {
}
