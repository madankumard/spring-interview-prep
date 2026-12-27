package com.shoplite.order.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    public enum Type { STOCK_RELEASE_REQUESTED }

    private static final Duration MAX_BACKOFF = Duration.ofSeconds(60);
    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type",nullable = false, length = 50, updatable = false)
    private Type type;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "reservation_id", nullable = false, updatable = false)
    private UUID reservationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(name = "sent_at")
    private Instant sentAt;

    protected OutboxEvent() {
    }

    private OutboxEvent(Type type, Long orderId, UUID reservationId, Instant now) {
        this.type = type;
        this.orderId = orderId;
        this.reservationId = reservationId;
        this.createdAt = now;
        this.nextAttemptAt = now;   // due right away
    }

    public static OutboxEvent stockReleaseRequested(Long orderId, UUID reservationId, Instant now) {
        return new OutboxEvent(Type.STOCK_RELEASE_REQUESTED, orderId, reservationId, now);
    }

    public void markSent(Instant now) {
        this.sentAt = now;
        this.lastError = null;
    }

    /** Backoff 2s, 4s, 8s ... capped at 60s: a long outage costs one call per minute, not one per relay run. */
    public void markFailed(String error,Instant now) {
        this.attempts++;
        this.lastError = error.length() > MAX_ERROR_LENGTH ? error.substring(0, MAX_ERROR_LENGTH) : error;
        long backoffSeconds = Math.min(1L << Math.min(attempts, 6), MAX_BACKOFF.toSeconds());
        this.nextAttemptAt = now.plusSeconds(backoffSeconds);
    }

    public UUID getId() {
        return id;
    }

    public Type getType() {
        return type;
    }

    public Long getOrderId() {
        return orderId;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }
}