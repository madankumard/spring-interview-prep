package com.shoplite.product.catalog;

import jakarta.persistence.*;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.*;

/** Stock held for one order. The Saga's compensation releases it and puts the stock back. */
@Entity
@Table(name = "stock_reservations")
public class StockReservation implements Persistable<UUID> {

    public enum Status { RESERVED, RELEASED }

    // assigned by order-service, not generated: Persistable tells Spring Data it's new anyway (persist, no SELECT + merge)
    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    @ElementCollection
    @CollectionTable(name = "stock_reservation_lines", joinColumns = @JoinColumn(name = "reservation_id"))
    @OrderBy("productId")
    private List<ReservationLine> lines = new ArrayList<>();

    @Transient
    private boolean isNew = true;

    protected StockReservation() {
    }

    public StockReservation(UUID id, Map<Long, Integer> quantityByProduct, Instant createdAt) {
        this.id = id;
        this.status = Status.RESERVED;
        this.createdAt = createdAt;
        quantityByProduct.forEach((productId, quantity) -> lines.add(new ReservationLine(productId, quantity)));
    }

    /** @return false when it was already released: the stock went back once and must not go back twice */
    public boolean release(Instant now){
        if(status == Status.RELEASED){
            return false;
        }
        this.status = Status.RELEASED;
        this.releasedAt = now;
        return true;
    }

    /** true when this reservation holds exactly these quantities: a retry of the same request, not a reused id */
    public boolean hasSameLines(Map<Long, Integer> quantityByProduct) {
        List<ReservationLine> requested = quantityByProduct.entrySet().stream()
                .map(entry -> new ReservationLine(entry.getKey(), entry.getValue()))
                .toList();
        // copy first: Hibernate's PersistentBag.equals compares references, not elements
        return List.copyOf(lines).equals(requested);
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public Status getStatus() {
        return status;
    }

    public List<ReservationLine> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
