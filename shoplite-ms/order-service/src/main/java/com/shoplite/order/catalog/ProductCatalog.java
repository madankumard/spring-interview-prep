package com.shoplite.order.catalog;

import com.shoplite.order.serviceauth.ServiceTokenProvider;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.UUID;

/** order-service's view of the catalog: turns HTTP outcomes from product-service into domain exceptions. */
@Component
public class ProductCatalog {

    private static final Logger log = LoggerFactory.getLogger(ProductCatalog.class);

    private static final String PRODUCT_SERVICE = "productService";

    private final ProductCatalogClient client;
    private final ServiceTokenProvider serviceTokens;

    public ProductCatalog(ProductCatalogClient client, ServiceTokenProvider serviceTokens) {
        this.client = client;
        this.serviceTokens = serviceTokens;
    }

    @Retry(name = PRODUCT_SERVICE)
    @CircuitBreaker(name = PRODUCT_SERVICE, fallbackMethod = "reserveWhenCircuitOpen")
    public List<ReservedProduct> reserve(UUID reservationId, List<StockReservationRequest.Line> lines) {
        try {
            List<ReservedProduct> reserved = client.reserve(new StockReservationRequest(reservationId, lines));
            log.info("Reserved stock in product-service for {} products as reservation {}", reserved.size(), reservationId);
            return reserved;
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.Conflict ex) {
            // a business answer from product-service (unknown product, out of stock): pass it on to the client
            ProblemDetail upstream = ex.getResponseBodyAs(ProblemDetail.class);
            throw new ProductReservationRejectedException(ex.getStatusCode(), upstream);
        } catch (RestClientException | IllegalStateException ex) {
            // RestClientException: product-service unreachable, timed out or 5xx
            // IllegalStateException: LoadBalancer found no registered product-service instance in Eureka
            log.warn("Stock reservation in product-service failed: {}", ex.getMessage());
            throw new ProductCatalogUnavailableException(ex);
        }
    }

    /**
     * Saga compensation: releases a reservation made by {@link #reserve}.
     * product-service answers 204 for a reservation it already released, so calling this twice is harmless.
     */
    @Retry(name = PRODUCT_SERVICE)
    @CircuitBreaker(name = PRODUCT_SERVICE)
    public void release(UUID reservationId) {
        // outside the try: an auth-service failure must not count against the productService circuit
        String authorization = "Bearer " + serviceTokens.accessToken();
        try {
            client.release(reservationId, authorization);
            log.info("Released stock reservation {} in product-service", reservationId);
        } catch (HttpClientErrorException.NotFound ex) {
            // the reserve call never committed: nothing is held, so there is nothing to give back
            log.warn("Stock reservation {} not found in product-service: nothing to release", reservationId);
        } catch (HttpClientErrorException.Unauthorized ex) {
            // expired or rejected token: drop it, so the next attempt logs in again
            serviceTokens.invalidate();
            throw new ProductCatalogUnavailableException(ex);
        } catch (RestClientException | IllegalStateException ex) {
            log.warn("Releasing stock reservation {} in product-service failed: {}", reservationId, ex.getMessage());
            throw new ProductCatalogUnavailableException(ex);
        }
    }

    // Called only for an open circuit; every other exception propagates unchanged.
    // No fake data: "pretend it's reserved" would oversell, so the order fails fast with 503.
    private List<ReservedProduct> reserveWhenCircuitOpen(UUID reservationId, List<StockReservationRequest.Line> lines,
                                                         CallNotPermittedException ex) {
        log.warn("Circuit '{}' is open: not calling product-service", PRODUCT_SERVICE);
        throw new ProductCatalogUnavailableException("Product catalog circuit is open", ex);
    }
}
