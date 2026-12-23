package com.shoplite.order.ordering;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AddOrderNoteRequest(@NotBlank @Size(max = 1000) String text) {
}
