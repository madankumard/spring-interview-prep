package com.shoplite.order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AddOrderNoteRequest(@NotBlank @Size(max = 1000) String text) {
}
