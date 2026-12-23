package com.shoplite.order.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class PaymentAttemptService {

    private static final Logger log = LoggerFactory.getLogger(PaymentAttemptService.class);

    private final PaymentAttemptRepository repository;
    private final Clock clock;


    public PaymentAttemptService(PaymentAttemptRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordApproved(String reference, BigDecimal amount, String receipt) {
        save(reference, amount, PaymentAttempt.Outcome.APPROVED, receipt);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDeclined(String reference, BigDecimal amount, String reason) {
        save(reference, amount, PaymentAttempt.Outcome.DECLINED, reason);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('payment:read')")
    public List<PaymentAttemptResponse> findByReference(String reference) {
        return repository.findByReferenceOrderByAttemptedAtAsc(reference).stream()
                .map(PaymentAttemptResponse::from)
                .toList();
    }

    private void save(String reference, BigDecimal amount, PaymentAttempt.Outcome outcome, String detail) {
        repository.save(new PaymentAttempt(reference, amount, outcome, detail, Instant.now(clock)));
        log.info("Recorded {} payment attempt for {} ({})", outcome, reference, amount);
    }
}
