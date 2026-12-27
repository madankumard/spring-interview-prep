package com.shoplite.product.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** order-service asks to reserve stock for every line of one order, all or nothing, under its own reservation id. */
public record StockReservationRequest(@NotNull UUID reservationId,
                                      @NotEmpty @Size(max = 50) List<@Valid Line> items) {

    public record Line(@NotNull Long productId, @Min(1) int quantity) {
    }
}
