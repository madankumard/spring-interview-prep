package com.shoplite.order.outbox;

import com.shoplite.order.catalog.ProductCatalog;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * Polling relay: sends due outbox rows and marks them sent. Delivery is AT LEAST ONCE: a crash after the
 * call but before the commit sends the same row again, so every receiver must be idempotent (MS 8).
 */
@Component
public class OutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    // from here on a person should look at it (wrong data, product-service down for minutes)
    private static final int ALERT_AFTER_ATTEMPTS = 10;

    private final OutboxEventRepository outboxEventRepository;
    private final ProductCatalog productCatalog;
    private final ObservationRegistry observationRegistry;
    private final Clock clock;
    private final int batchSize;

    public OutboxRelay(OutboxEventRepository outboxEventRepository,
                       ProductCatalog productCatalog,
                       ObservationRegistry observationRegistry,
                       Clock clock,
                       @Value("${shoplite.outbox.relay.batch-size}") int batchSize) {
        this.outboxEventRepository = outboxEventRepository;
        this.productCatalog = productCatalog;
        this.observationRegistry = observationRegistry;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    // one short transaction per run: the row locks are held only while this small batch is sent

    @Scheduled(fixedDelayString = "${shoplite.outbox.relay.fixed-delay}")
    @Transactional
    public void relayDueEvents() {
        List<OutboxEvent> due = outboxEventRepository.lockDueBatch(clock.instant(), batchSize);
        for (OutboxEvent event : due) {
            try {
                // a span only when there is work: an empty run every 2s would flood Zipkin
                Observation.createNotStarted("shoplite.outbox.relay", observationRegistry)
                        .lowCardinalityKeyValue("event.type", event.getType().name())
                        .highCardinalityKeyValue("order.id", String.valueOf(event.getOrderId()))
                        .observe(() -> send(event));
                event.markSent(clock.instant());
                log.info("Outbox event {} sent: {} for order {} (reservation {})",
                        event.getId(), event.getType(), event.getOrderId(), event.getReservationId());
            }catch (RuntimeException ex) {
                event.markFailed(ex.toString(), clock.instant());
                if (event.getAttempts() >= ALERT_AFTER_ATTEMPTS) {
                    log.error("Outbox event {} for order {} still failing after {} attempts, next try at {}: {}",
                            event.getId(), event.getOrderId(), event.getAttempts(), event.getNextAttemptAt(), ex.toString());
                } else {
                    log.warn("Outbox event {} for order {} failed (attempt {}), next try at {}: {}",
                            event.getId(), event.getOrderId(), event.getAttempts(), event.getNextAttemptAt(), ex.toString());
                }
            }
        }
    }

    private void send(OutboxEvent event){
        switch (event.getType()) {
            case STOCK_RELEASE_REQUESTED -> productCatalog.release(event.getReservationId());
        }
    }
}



























