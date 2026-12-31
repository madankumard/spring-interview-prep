package com.shoplite.product.catalog;

import com.shoplite.product.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

// NOT @Transactional: every reserve() must really commit, or the other threads would never see it.
// Same annotations as ProductApiIntegrationTest, so both share one cached context and one container.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(TestcontainersConfiguration.class)
class ConcurrentStockReservationTest {

    private static final int THREADS = 10;

    @Autowired
    private StockReservationService reservations;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private StockReservationRepository reservationRepository;

    // committed reservations survive the test: remembered here and released afterwards
    private final ConcurrentLinkedQueue<UUID> committed = new ConcurrentLinkedQueue<>();

    @AfterEach
    void putTheStockBack() {
        // no rollback to rely on: without this, product 4 stays at 0 for every later test in this context
        committed.forEach(reservations::release);
    }

    @Test
    void tenOrdersForTheLastEightMonitorsSellExactlyEight() throws Exception {
        // product 4 (27-inch Monitor) is seeded with stock 8
        List<Outcome> outcomes = runConcurrently(() -> {
            UUID reservationId = UUID.randomUUID();
            try {
                reservations.reserve(reservationId, List.of(new StockReservationRequest.Line(4L, 1)));
                committed.add(reservationId);
                return Outcome.RESERVED;
            } catch (OutOfStockException ex) {
                return Outcome.OUT_OF_STOCK;
            }
        });

        assertThat(outcomes).filteredOn(Outcome.RESERVED::equals).hasSize(8);
        assertThat(outcomes).filteredOn(Outcome.OUT_OF_STOCK::equals).hasSize(2);
        assertThat(productRepository.findById(4L).orElseThrow().getStockQuantity()).isZero();
    }

    @Test
    void tenRetriesOfTheSameReservationTakeTheStockOnce() throws Exception {
        UUID reservationId = UUID.randomUUID();

        // order-service timing out and retrying, all at once: the same id and items every time
        List<Outcome> outcomes = runConcurrently(() -> {
            try {
                reservations.reserve(reservationId, List.of(new StockReservationRequest.Line(1L, 2)));
                return Outcome.RESERVED;
            } catch (DataIntegrityViolationException ex) {
                // lost the race to insert the same primary key (the service is called directly here);
                // over HTTP, ProductController catches this and runs reserve once more, which returns the replay
                return Outcome.DUPLICATE_KEY;
            }
        });
        committed.add(reservationId);

        assertThat(outcomes).contains(Outcome.RESERVED);
        assertThat(productRepository.findById(1L).orElseThrow().getStockQuantity()).isEqualTo(48);   // seeded 50
        assertThat(reservationRepository.findById(reservationId)).isPresent();
        System.out.println("Outcomes of the retries: " + outcomes);
    }

    // starts all tasks at the same moment, each on its own thread, so each runs in its own transaction
    private static List<Outcome> runConcurrently(Callable<Outcome> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        }
    }

    private enum Outcome { RESERVED, OUT_OF_STOCK, DUPLICATE_KEY }
}
