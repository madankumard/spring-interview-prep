package com.shoplite.product.catalog;

import com.shoplite.product.TestcontainersConfiguration;
import com.shoplite.product.config.AppConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// JPA slice on the real PostgreSQL container; Flyway creates the schema and seeds products 1-5
@DataJpaTest
@Import({TestcontainersConfiguration.class, StockReservationService.class, AppConfig.class})
class StockReservationServiceTest {

    private static final UUID RESERVATION_ID = UUID.fromString("0b9e6c1a-2f4d-4e8b-9c3a-5d7f1e2a4b60");

    @Autowired
    private StockReservationService reservations;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private StockReservationRepository reservationRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    void reserveTakesStockAndRecordsTheReservation() {
        List<ReservedProduct> reserved = reservations.reserve(RESERVATION_ID, List.of(line(3L, 1), line(1L, 2)));

        assertThat(reserved).extracting(ReservedProduct::productId).containsExactly(1L, 3L);
        flushAndClear();

        assertThat(stockOf(1L)).isEqualTo(48);   // seeded with 50
        assertThat(stockOf(3L)).isEqualTo(34);   // seeded with 35
        StockReservation saved = reservationRepository.findById(RESERVATION_ID).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(StockReservation.Status.RESERVED);
        assertThat(saved.getLines()).containsExactly(new ReservationLine(1L, 2), new ReservationLine(3L, 1));
    }

    @Test
    void retryWithTheSameIdReturnsTheFirstResultAndTakesNoMoreStock() {
        reservations.reserve(RESERVATION_ID, List.of(line(1L, 2), line(3L, 1)));
        flushAndClear();   // the retry must load the reservation from the database, like a real second request

        List<ReservedProduct> replayed = reservations.reserve(RESERVATION_ID, List.of(line(3L, 1), line(1L, 2)));

        assertThat(replayed).extracting(ReservedProduct::name).containsExactly("Wireless Mouse", "USB-C Hub");
        flushAndClear();
        assertThat(stockOf(1L)).isEqualTo(48);
        assertThat(stockOf(3L)).isEqualTo(34);
    }

    @Test
    void sameIdWithOtherItemsIsAConflict() {
        reservations.reserve(RESERVATION_ID, List.of(line(1L, 2)));
        flushAndClear();

        assertThatThrownBy(() -> reservations.reserve(RESERVATION_ID, List.of(line(1L, 5))))
                .isInstanceOf(ReservationConflictException.class)
                .hasMessageContaining("already exists with different items");
    }

    @Test
    void releasePutsTheStockBackOnlyOnce() {
        reservations.reserve(RESERVATION_ID, List.of(line(1L, 2), line(3L, 1)));
        flushAndClear();

        assertThat(reservations.release(RESERVATION_ID)).isTrue();
        flushAndClear();
        assertThat(reservations.release(RESERVATION_ID)).isTrue();   // a second compensation call is harmless
        flushAndClear();

        assertThat(stockOf(1L)).isEqualTo(50);
        assertThat(stockOf(3L)).isEqualTo(35);
        assertThat(reservationRepository.findById(RESERVATION_ID).orElseThrow().getStatus())
                .isEqualTo(StockReservation.Status.RELEASED);
    }

    @Test
    void releasedReservationCannotBeReservedAgain() {
        reservations.reserve(RESERVATION_ID, List.of(line(1L, 2)));
        reservations.release(RESERVATION_ID);
        flushAndClear();

        assertThatThrownBy(() -> reservations.reserve(RESERVATION_ID, List.of(line(1L, 2))))
                .isInstanceOf(ReservationConflictException.class)
                .hasMessageContaining("was already released");
    }

    @Test
    void releaseOfAnUnknownReservationReturnsFalse() {
        assertThat(reservations.release(UUID.randomUUID())).isFalse();
    }

    // the slice loads no cache configuration; the service only evicts, so a cache that keeps nothing is enough
    @TestConfiguration(proxyBeanMethods = false)
    static class NoCacheConfiguration {

        @Bean
        CacheManager cacheManager() {
            return new NoOpCacheManager();
        }
    }

    private static StockReservationRequest.Line line(Long productId, int quantity) {
        return new StockReservationRequest.Line(productId, quantity);
    }

    // writes pending SQL, then empties the persistence context so the next read really hits PostgreSQL
    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private int stockOf(Long productId) {
        return productRepository.findById(productId).orElseThrow().getStockQuantity();
    }
}
