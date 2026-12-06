package com.shoplite.product;

import jakarta.validation.constraints.Positive;

public record RestockRequest(@Positive int quantity) {
}
