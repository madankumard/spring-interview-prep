package com.shoplite.order.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * Locks the due, unsent rows for this relay run. SKIP LOCKED: a second order-service instance
     * skips the rows this one holds and takes the next ones, so no event is sent twice in parallel.
     */
    @Query(value = """
            SELECT * FROM outbox_events
            WHERE sent_at IS NULL AND next_attempt_at <= :now
            ORDER BY created_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> lockDueBatch(Instant now, int limit);
}
