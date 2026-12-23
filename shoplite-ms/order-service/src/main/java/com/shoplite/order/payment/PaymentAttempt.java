package com.shoplite.order.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payment_attempts")
public class PaymentAttempt {

    public enum Outcome { APPROVED, DECLINED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50, updatable = false)
    private String reference;

    @Column(nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private Outcome outcome;

    @Column(length = 500, updatable = false)
    private String detail;

    @Column(name = "attempted_at", nullable = false, updatable = false)
    private Instant attemptedAt;

    protected PaymentAttempt() {
    }

    public PaymentAttempt(String reference, BigDecimal amount, Outcome outcome, String detail, Instant attemptedAt) {
        this.reference = reference;
        this.amount = amount;
        this.outcome = outcome;
        this.detail = detail;
        this.attemptedAt = attemptedAt;
    }

    public Long getId() { return id; }
    public String getReference() { return reference; }
    public BigDecimal getAmount() { return amount; }
    public Outcome getOutcome() { return outcome; }
    public String getDetail() { return detail; }
    public Instant getAttemptedAt() { return attemptedAt; }
}
