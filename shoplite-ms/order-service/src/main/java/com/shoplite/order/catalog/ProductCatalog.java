package com.shoplite.order.catalog;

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

    private final ProductCatalogClient client;

    public ProductCatalog(ProductCatalogClient client) {
        this.client = client;
    }

    public List<ReservedProduct> reserve(List<StockReservationRequest.Line> lines) {
        try {
            List<ReservedProduct> reserved = client.reserve(new StockReservationRequest(lines));
            log.info("Reserved stock in product-service for {} products", reserved.size());
            return reserved;
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.Conflict ex) {
            // a business answer from product-service (unknown product, out of stock): pass it on to the client
            ProblemDetail upstream = ex.getResponseBodyAs(ProblemDetail.class);
            throw new ProductReservationRejectedException(ex.getStatusCode(), upstream);
        } catch (RestClientException ex) {
            log.warn("Stock reservation in product-service failed: {}", ex.getMessage());
            throw new ProductCatalogUnavailableException(ex);
        }
    }
}
