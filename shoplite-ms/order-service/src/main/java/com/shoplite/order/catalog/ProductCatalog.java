package com.shoplite.order.catalog;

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

/** order-service's view of the catalog: turns HTTP outcomes from product-service into domain exceptions. */
@Component
public class ProductCatalog {

    private static final Logger log = LoggerFactory.getLogger(ProductCatalog.class);

    private static final String PRODUCT_SERVICE = "productService";

    private final ProductCatalogClient client;

    public ProductCatalog(ProductCatalogClient client) {
        this.client = client;
    }

    @Retry(name = PRODUCT_SERVICE)
    @CircuitBreaker(name = PRODUCT_SERVICE, fallbackMethod = "reserveWhenCircuitOpen")
    public List<ReservedProduct> reserve(List<StockReservationRequest.Line> lines) {
        try {
            List<ReservedProduct> reserved = client.reserve(new StockReservationRequest(lines));
            log.info("Reserved stock in product-service for {} products", reserved.size());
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

    // Called only for an open circuit; every other exception propagates unchanged.
    // No fake data: "pretend it's reserved" would oversell, so the order fails fast with 503.
    private List<ReservedProduct> reserveWhenCircuitOpen(List<StockReservationRequest.Line> lines,
                                                         CallNotPermittedException ex) {
        log.warn("Circuit '{}' is open: not calling product-service", PRODUCT_SERVICE);
        throw new ProductCatalogUnavailableException("Product catalog circuit is open", ex);
    }
}
