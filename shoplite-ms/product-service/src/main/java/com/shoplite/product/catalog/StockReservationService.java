package com.shoplite.product.catalog;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.shoplite.product.config.CacheConfig.PRODUCTS_CACHE;

@Service
public class StockReservationService {

    private static final Logger log = LoggerFactory.getLogger(StockReservationService.class);

    private final ProductRepository productRepository;
    private final StockReservationRepository reservationRepository;
    private final Cache productsCache;
    private final Clock clock;

    public StockReservationService(ProductRepository productRepository,
                                   StockReservationRepository reservationRepository,
                                   CacheManager cacheManager,
                                   Clock clock) {
        this.productRepository = productRepository;
        this.reservationRepository = reservationRepository;
        this.productsCache = Objects.requireNonNull(cacheManager.getCache(PRODUCTS_CACHE));
        this.clock = clock;
    }

    /**
     * Reserves stock for all lines of one order in ONE local transaction: either every line is
     * decremented and the reservation is recorded, or nothing is (OutOfStockException / ProductNotFoundException).
     * Rows are locked in id order so two concurrent orders can't deadlock each other.
     * Idempotent: a retry with the same reservation id returns the first result and takes no stock.
     */
    @Transactional
    public List<ReservedProduct> reserve(UUID reservationId, List<StockReservationRequest.Line> lines) {
        Map<Long, Integer> quantityByProduct = lines.stream()
                .collect(Collectors.toMap(StockReservationRequest.Line::productId,
                        StockReservationRequest.Line::quantity, Integer::sum, TreeMap::new));

        // the reservation id is the idempotency key: order-service retries a timed-out call with the same id
        Optional<StockReservation> existing = reservationRepository.findById(reservationId);
        if (existing.isPresent()) {
            return replay(existing.get(), quantityByProduct);
        }

        List<ReservedProduct> reserved = new ArrayList<>();
        quantityByProduct.forEach((productId, quantity) -> {
           Product product = productRepository.findForUpdateById(productId)
                   .orElseThrow(() -> new ProductNotFoundException(productId));
           product.reserveStock(quantity);
           reserved.add(ReservedProduct.from(product));
        });
        reservationRepository.save(new StockReservation(reservationId, quantityByProduct,  Instant.now(clock)));

        // several products per call, so evict them one by one (deferred until commit: the cache is transaction-aware)
        quantityByProduct.keySet().forEach(productsCache::evict);
        log.info("Reserved stock {} as reservation {}", quantityByProduct, reservationId);
        return reserved;
    }

    private List<ReservedProduct> replay(StockReservation reservation, Map<Long, Integer> quantityByProduct) {
        if (!reservation.hasSameLines(quantityByProduct)) {
            throw new ReservationConflictException(reservation.getId(),
                    "Reservation " + reservation.getId() + " already exists with different items");
        }
        if (reservation.getStatus() == StockReservation.Status.RELEASED) {
            throw new ReservationConflictException(reservation.getId(),
                    "Reservation " + reservation.getId() + " was already released");
        }
        log.info("Reservation {} already exists: returning it again, stock unchanged", reservation.getId());
        // same shape as the first answer; name and price are read again (a change in between shows up here)
        return reservation.getLines().stream()
                .map(line -> productRepository.findById(line.productId())
                        .map(ReservedProduct::from)
                        .orElseThrow(() -> new ProductNotFoundException(line.productId())))
                .toList();
    }

    /**
     * Compensation for {@link #reserve}: puts the reserved stock back and marks the reservation RELEASED.
     * @return false if the reservation doesn't exist; true if released now or already released earlier
     */
    @Transactional
    public boolean release(UUID reservationId){
        Optional<StockReservation> found = reservationRepository.findForUpdateById(reservationId);
        if(found.isEmpty()){
            return false;
        }
        StockReservation reservation = found.get();
        if(!reservation.release(Instant.now(clock))){
            log.info("Reservation {} was already released: stock unchanged", reservationId);
            return true;
        }
        for(ReservationLine line: reservation.getLines()){
            Product product = productRepository.findForUpdateById(line.productId())
                    .orElseThrow(() -> new ProductNotFoundException(line.productId()));
            product.releaseStock(line.quantity());
            productsCache.evict(line.productId());
        }
        log.info("Released reservation {}: {}", reservationId, reservation.getLines());
        return true;
    }
}