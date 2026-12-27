package com.shoplite.order.catalog;

import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.service.annotation.DeleteExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.List;
import java.util.UUID;

/** HTTP interface client for product-service; base URL from spring.http.serviceclient.product-service.*. */
@HttpExchange("/api/products")
public interface ProductCatalogClient {

    @PostExchange("/reservations")
    List<ReservedProduct> reserve(@RequestBody StockReservationRequest request);

    // explicit Authorization: the release is sent with order-service's own token, never a customer's
    @DeleteExchange("/reservations/{reservationId}")
    void release(@PathVariable UUID reservationId,
                 @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization);
}
