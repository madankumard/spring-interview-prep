package com.shoplite.product.catalog;

import java.util.UUID;

/** A reservation id that already exists was sent again, but it can't be replayed (other items, or released). */
public class ReservationConflictException extends RuntimeException {

    private final UUID reservationId;

    public ReservationConflictException(UUID reservationId, String message) {
        super(message);
        this.reservationId = reservationId;
    }

    public UUID getReservationId() {
        return reservationId;
    }
}
