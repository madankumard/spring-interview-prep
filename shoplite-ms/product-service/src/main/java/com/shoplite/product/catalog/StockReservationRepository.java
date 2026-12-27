package com.shoplite.product.catalog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;
import java.util.UUID;

public interface StockReservationRepository extends JpaRepository<StockReservation, UUID> {

    // SELECT ... FOR UPDATE: two concurrent releases of the same reservation run one after the other
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<StockReservation> findForUpdateById(UUID id);
}
