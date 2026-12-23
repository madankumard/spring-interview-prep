package com.shoplite.order.payment;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentAttemptResponse(Long id, String reference, BigDecimal amount,
                                     PaymentAttempt.Outcome outcome, String detail, Instant attemptedAt) {

    static PaymentAttemptResponse from(PaymentAttempt attempt) {
        return new PaymentAttemptResponse(attempt.getId(), attempt.getReference(), attempt.getAmount(),
                attempt.getOutcome(), attempt.getDetail(), attempt.getAttemptedAt());
    }
}
